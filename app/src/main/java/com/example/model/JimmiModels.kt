package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class IndianLanguage(
    val code: String,
    val nativeLabel: String,
    val englishName: String,
    val speechLocale: String,
    val regionTag: String
) {
    EN("en", "English (India)", "English", "en-IN", "Pan-India"),
    GU("gu", "ગુજરાતી", "Gujarati", "gu-IN", "Gujarat"),
    HI("hi", "हिन्दी", "Hindi", "hi-IN", "North & Central"),
    HINGLISH("hinglish", "Hinglish", "Hinglish Mix", "en-IN", "Pan-India"),
    MR("mr", "मराठी", "Marathi", "mr-IN", "Maharashtra"),
    TA("ta", "தமிழ்", "Tamil", "ta-IN", "Tamil Nadu"),
    TE("te", "తెలుగు", "Telugu", "te-IN", "AP & Telangana"),
    KN("kn", "ಕನ್ನಡ", "Kannada", "kn-IN", "Karnataka"),
    BN("bn", "বাংলা", "Bengali", "bn-IN", "West Bengal"),
    PA("pa", "ਪੰਜਾਬੀ", "Punjabi", "pa-IN", "Punjab"),
    ML("ml", "മലയാളം", "Malayalam", "ml-IN", "Kerala");

    companion object {
        fun fromCode(code: String?): IndianLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN
    }
}

enum class AgentMode(val id: String) {
    GENERAL("general"),
    TRANSLATOR("translator"),
    BUSINESS("business"),
    STUDY("study"),
    TRAVEL("travel"),
    WRITER("writer");

    companion object {
        fun fromId(id: String?): AgentMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GENERAL
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    val preferredLanguage: String = IndianLanguage.EN.code,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val agentMode: String = AgentMode.GENERAL.id,
    val languageCode: String = IndianLanguage.EN.code,
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val text: String = "",
    val hasImage: Boolean = false,
    val languageCode: String = IndianLanguage.EN.code,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AgentTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val details: String = "",
    val category: String = AgentMode.GENERAL.id,
    val completed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
