package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.JimmiAiEngine
import com.example.data.JimmiFirestoreRepository
import com.example.model.AgentMode
import com.example.model.AgentTask
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.IndianLanguage
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DataState<out T> {
    data object Loading : DataState<Nothing>
    data class Success<T>(val data: T) : DataState<T>
    data class Error(val message: String) : DataState<Nothing>
}

sealed interface AiGenerationState {
    data object Idle : AiGenerationState
    data object Loading : AiGenerationState
    data class Streaming(val text: String) : AiGenerationState
    data class Error(val message: String) : AiGenerationState
}

@OptIn(ExperimentalCoroutinesApi::class)
class JimmiViewModel(
    private val repository: JimmiFirestoreRepository,
    private val aiEngine: JimmiAiEngine,
    private val currentUserId: String,
    initialLanguage: IndianLanguage
) : ViewModel() {

    private val _selectedLanguage = MutableStateFlow(initialLanguage)
    val selectedLanguage: StateFlow<IndianLanguage> = _selectedLanguage.asStateFlow()

    private val _selectedMode = MutableStateFlow(AgentMode.GENERAL)
    val selectedMode: StateFlow<AgentMode> = _selectedMode.asStateFlow()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _aiState = MutableStateFlow<AiGenerationState>(AiGenerationState.Idle)
    val aiState: StateFlow<AiGenerationState> = _aiState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isSavingTask = MutableStateFlow(false)
    val isSavingTask: StateFlow<Boolean> = _isSavingTask.asStateFlow()

    val userProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { error ->
            val firestoreError = unwrapFirestoreException(error)
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing user profile", firestoreError ?: error)
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = null
        )

    val conversationsState: StateFlow<DataState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .map<List<Conversation>, DataState<List<Conversation>>> { DataState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing conversations", rootError)
                emit(DataState.Error(rootError.localizedMessage ?: "Failed to load chat history"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = DataState.Loading
            )

    val messagesState: StateFlow<DataState<List<ChatMessage>>> =
        _activeConversationId.flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf(DataState.Success(emptyList()))
            } else {
                repository.observeMessages(currentUserId, convId)
                    .map<List<ChatMessage>, DataState<List<ChatMessage>>> { DataState.Success(it) }
                    .catch { error ->
                        val firestoreError = unwrapFirestoreException(error)
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing messages", rootError)
                        emit(DataState.Error(rootError.localizedMessage ?: "Failed to load messages"))
                    }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = DataState.Success(emptyList())
        )

    val tasksState: StateFlow<DataState<List<AgentTask>>> =
        repository.observeTasks(currentUserId)
            .map<List<AgentTask>, DataState<List<AgentTask>>> { DataState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing tasks", rootError)
                emit(DataState.Error(rootError.localizedMessage ?: "Failed to load tasks"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = DataState.Loading
            )

    init {
        syncProfileOnStart(initialLanguage)
        viewModelScope.launch {
            userProfile.collect { profile ->
                if (profile != null && profile.preferredLanguage.isNotBlank()) {
                    _selectedLanguage.value = IndianLanguage.fromCode(profile.preferredLanguage)
                }
            }
        }
    }

    private fun syncProfileOnStart(initialLanguage: IndianLanguage) {
        val currentUser = Firebase.auth.currentUser ?: return
        if (currentUser.uid != currentUserId) return
        viewModelScope.launch {
            val result = repository.syncGoogleUserProfile(currentUser, initialLanguage.code)
            result.onFailure { e ->
                Log.w(TAG, "Profile sync warning: ${e.message}")
            }
        }
    }

    fun selectLanguage(language: IndianLanguage) {
        _selectedLanguage.value = language
        viewModelScope.launch {
            repository.updatePreferredLanguage(currentUserId, language.code)
        }
    }

    fun selectMode(mode: AgentMode) {
        _selectedMode.value = mode
    }

    fun startNewChat() {
        _activeConversationId.value = null
        _aiState.value = AiGenerationState.Idle
    }

    fun openConversation(conversation: Conversation) {
        _activeConversationId.value = conversation.id
        _selectedMode.value = AgentMode.fromId(conversation.agentMode)
        _aiState.value = AiGenerationState.Idle
    }

    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            if (_activeConversationId.value == conversationId) {
                _activeConversationId.value = null
            }
            val res = repository.deleteConversation(conversationId)
            res.onFailure { e ->
                _statusMessage.value = e.localizedMessage ?: "Could not delete conversation."
            }
        }
    }

    fun sendMessage(promptText: String, attachedBitmap: Bitmap?) {
        val trimmed = promptText.trim()
        if (trimmed.isEmpty() && attachedBitmap == null) return
        if (_aiState.value is AiGenerationState.Loading || _aiState.value is AiGenerationState.Streaming) {
            return
        }

        val effectivePrompt = trimmed.ifEmpty { "Please analyze this image and explain clearly." }
        val lang = _selectedLanguage.value
        val mode = _selectedMode.value
        val existingHistory = (messagesState.value as? DataState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _aiState.value = AiGenerationState.Loading
            try {
                var convId = _activeConversationId.value
                if (convId.isNullOrBlank()) {
                    val createdResult = repository.createConversation(
                        title = effectivePrompt.take(60),
                        agentMode = mode.id,
                        languageCode = lang.code,
                        firstMessagePreview = effectivePrompt
                    )
                    convId = createdResult.getOrElse { error ->
                        _aiState.value = AiGenerationState.Error(
                            error.localizedMessage ?: "Failed to create conversation in cloud."
                        )
                        return@launch
                    }
                    _activeConversationId.value = convId
                }

                val userSaveResult = repository.appendMessage(
                    conversationId = convId,
                    role = "user",
                    text = effectivePrompt,
                    hasImage = attachedBitmap != null,
                    languageCode = lang.code,
                    agentMode = mode.id
                )
                userSaveResult.onFailure { error ->
                    _aiState.value = AiGenerationState.Error(
                        error.localizedMessage ?: "Failed to save message to Firestore."
                    )
                    return@launch
                }

                val fullReply = aiEngine.streamReply(
                    historyMessages = existingHistory,
                    userPrompt = effectivePrompt,
                    attachedBitmap = attachedBitmap,
                    language = lang,
                    mode = mode,
                    onPartialText = { partial ->
                        if (partial.isNotBlank()) {
                            _aiState.value = AiGenerationState.Streaming(partial)
                        }
                    }
                )

                if (fullReply.isBlank()) {
                    _aiState.value = AiGenerationState.Error("Jimmi AI returned an empty response. Please try again.")
                    return@launch
                }

                val modelSaveResult = repository.appendMessage(
                    conversationId = convId,
                    role = "model",
                    text = fullReply,
                    hasImage = false,
                    languageCode = lang.code,
                    agentMode = mode.id
                )
                modelSaveResult.onFailure { error ->
                    _statusMessage.value = error.localizedMessage ?: "Reply generated, but cloud save failed."
                }
                _aiState.value = AiGenerationState.Idle
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Jimmi AI timed out", e)
                _aiState.value = AiGenerationState.Error("Request timed out. Please check your connection and try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Jimmi AI failed", e)
                _aiState.value = AiGenerationState.Error(
                    e.localizedMessage ?: "Could not reach Jimmi AI. Please try again."
                )
            }
        }
    }

    fun saveReplyAsTask(replyText: String, successNotice: String) {
        if (replyText.isBlank() || _isSavingTask.value) return
        val lang = _selectedLanguage.value
        val mode = _selectedMode.value

        viewModelScope.launch {
            _isSavingTask.value = true
            try {
                val extracted = try {
                    aiEngine.extractTaskFromReply(replyText, lang, mode)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Structured extraction fallback used: ${e.message}")
                    null
                }
                val title = extracted?.title
                    ?: replyText.lineSequence().firstOrNull { it.isNotBlank() }?.take(70)
                    ?: "Jimmi AI Note"
                val details = extracted?.details ?: replyText.take(1500)
                val category = extracted?.category ?: mode.id

                val result = repository.addTask(title = title, details = details, category = category)
                result.onSuccess {
                    _statusMessage.value = successNotice
                }.onFailure { e ->
                    _statusMessage.value = e.localizedMessage ?: "Could not save task."
                }
            } finally {
                _isSavingTask.value = false
            }
        }
    }

    fun addManualTask(title: String, details: String) {
        if (title.isBlank()) return
        val mode = _selectedMode.value
        viewModelScope.launch {
            val result = repository.addTask(title = title, details = details, category = mode.id)
            result.onFailure { e ->
                _statusMessage.value = e.localizedMessage ?: "Could not add task."
            }
        }
    }

    fun toggleTaskCompleted(task: AgentTask) {
        viewModelScope.launch {
            val result = repository.toggleTaskCompleted(task.id, !task.completed)
            result.onFailure { e ->
                _statusMessage.value = e.localizedMessage ?: "Could not update task."
            }
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            val result = repository.deleteTask(taskId)
            result.onFailure { e ->
                _statusMessage.value = e.localizedMessage ?: "Could not delete task."
            }
        }
    }

    fun dismissAiError() {
        if (_aiState.value is AiGenerationState.Error) {
            _aiState.value = AiGenerationState.Idle
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private companion object {
        const val TAG = "JimmiViewModel"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
