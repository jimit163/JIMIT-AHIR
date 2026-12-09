package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.AgentMode
import com.example.model.ChatMessage
import com.example.model.IndianLanguage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "JimmiAiEngine"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ExtractedTask(
    val title: String,
    val details: String,
    val category: String
)

class JimmiAiEngine {

    private val taskSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short actionable task title under 80 characters"),
            "details" to Schema.string(description = "Concise step-by-step details or summary under 800 characters"),
            "category" to Schema.enumeration(
                values = listOf("general", "translator", "business", "study", "travel", "writer"),
                description = "Best matching category"
            )
        )
    )

    private val primaryTaskExtractor by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = taskSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackTaskExtractor by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = taskSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun buildSystemInstruction(language: IndianLanguage, mode: AgentMode): Content {
        val modeFocus = when (mode) {
            AgentMode.GENERAL -> "You are an all-round practical Indian AI Agent helping with daily life, tech, recipes, digital payments (UPI), citizen services, and productivity."
            AgentMode.TRANSLATOR -> "You are an expert multilingual translator across Gujarati, Hindi, Marathi, Tamil, Telugu, Kannada, Bengali, Punjabi, Malayalam, Hinglish, and English. Give accurate, natural translations with pronunciation tips when helpful."
            AgentMode.BUSINESS -> "You are a small-business & MSME advisor for India. Help with GST basics, Udyam registration, shop promotions, WhatsApp catalog copy, billing math in ₹ INR, and customer service."
            AgentMode.STUDY -> "You are a supportive Indian study & exam coach (CBSE/State boards, JEE, NEET, UPSC, GPSC, SSC, coding). Break concepts down clearly with practice tips."
            AgentMode.TRAVEL -> "You are an Indian travel & railway planner. Help plan trips across India with realistic ₹ INR budgets, IRCTC train/bus/flight tips, local food, and seasonal advice."
            AgentMode.WRITER -> "You are an articulate Indian message & content writer. Draft crisp WhatsApp messages, emails, festive greetings, job applications, and social posts in the requested tone and language."
        }

        val languageRule = when (language) {
            IndianLanguage.HINGLISH ->
                "Respond in natural Hinglish (Hindi written in easy Roman script mixed with everyday English), unless the user clearly writes in another Indian script."
            IndianLanguage.EN ->
                "Respond in clear, friendly Indian English (using ₹ for currency and Indian context), unless the user writes in another Indian language—if they write in Gujarati, Hindi, Tamil, etc., reply in that same language."
            else ->
                "Respond primarily in ${language.englishName} (${language.nativeLabel}) using clean native script, unless the user explicitly asks for another language or Roman script."
        }

        return content {
            text(
                """
                You are Jimmi AI, a friendly, trustworthy, high-utility AI Agent built for everyone across India.
                $modeFocus
                $languageRule
                Guidelines:
                - Be warm, clear, respectful, and concise—easy to read on mobile screens.
                - Use Indian units, ₹ INR currency, and relevant Indian examples naturally.
                - Structure longer answers with short bullet points or numbered steps.
                - Never invent fake facts or personal credentials; if something is uncertain, say so honestly.
                """.trimIndent()
            )
        }
    }

    private fun createChatModel(
        modelName: String,
        level: ThinkingLevel,
        language: IndianLanguage,
        mode: AgentMode
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = buildSystemInstruction(language, mode)
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamReply(
        historyMessages: List<ChatMessage>,
        userPrompt: String,
        attachedBitmap: Bitmap?,
        language: IndianLanguage,
        mode: AgentMode,
        onPartialText: (String) -> Unit
    ): String {
        val primary by lazy {
            createChatModel(PRIMARY_MODEL, ThinkingLevel.LOW, language, mode)
        }
        val fallback by lazy {
            createChatModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, language, mode)
        }

        // Convert persisted conversation history (last 16 turns for fast latency)
        val sdkHistory = historyMessages
            .takeLast(16)
            .filter { it.text.isNotBlank() }
            .map { msg ->
                val role = if (msg.role == "model") "model" else "user"
                content(role) { text(msg.text) }
            }

        val turnContent = content("user") {
            if (attachedBitmap != null) {
                image(attachedBitmap)
            }
            text(userPrompt)
        }

        return runWithFallback(primary, fallback) { model ->
            val chat = model.startChat(history = sdkHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(turnContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            buffer.toString().trim()
        }
    }

    suspend fun extractTaskFromReply(
        replyText: String,
        language: IndianLanguage,
        currentMode: AgentMode
    ): ExtractedTask {
        val prompt = """
            Convert the following Jimmi AI response into a clean, actionable saved task/note in ${language.englishName} (${language.nativeLabel}).
            Keep the title short (max 70 chars) and details crisp (max 600 chars).
            Response text:
            ${replyText.take(3000)}
        """.trimIndent()

        val jsonString = runWithFallback(primaryTaskExtractor, fallbackTaskExtractor) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            return ExtractedTask(
                title = replyText.lineSequence().firstOrNull()?.take(70) ?: "Jimmi AI Note",
                details = replyText.take(800),
                category = currentMode.id
            )
        }

        val json = JSONObject(jsonString)
        val title = json.optString("title").ifBlank { "Jimmi AI Note" }.take(160)
        val details = json.optString("details").ifBlank { replyText.take(800) }.take(2000)
        val category = json.optString("category").ifBlank { currentMode.id }.take(40)
        return ExtractedTask(title = title, details = details, category = category)
    }
}
