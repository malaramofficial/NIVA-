package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

/**
 * Temporary development toggle to bypass Google Sign-In until the app is ready for release.
 * Set to false later to restore the Google Sign-In gate and cloud Firestore sync.
 */
const val DEV_BYPASS_GOOGLE_SIGN_IN: Boolean = true

@Keep
@IgnoreExtraProperties
data class NivaMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val text: String = "",
    val category: String = "Personal note",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NivaTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val text: String = "",
    val completed: Boolean = false,
    val reminder: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NivaMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sender: String = "ai",
    val text: String = "",
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CreatorIdea(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val hook: String = "",
    val script: String = "",
    val caption: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class GeneratedIdeaDraft(
    val title: String,
    val hook: String,
    val script: String,
    val caption: String
)

data class ResearchReport(
    val topic: String,
    val summary: String,
    val keyPoints: List<String>,
    val risksAndLimitations: List<String>,
    val alternatives: List<String>
)

enum class AiEngineMode(val label: String, val description: String) {
    N8N_WEBHOOK("NIVA n8n Webhook (Default)", "Connects directly to your n8n workflow webhook"),
    HYBRID("n8n + Gemini Fallback", "Tries your n8n webhook first, falls back to Gemini AI"),
    GEMINI("Gemini AI (Built-in)", "Fast streaming responses via Firebase AI Logic")
}

enum class CompanionPresence {
    PRESENT,
    LISTENING,
    THINKING,
    SPEAKING,
    PROACTIVE
}

enum class ProactiveTopic(val hindiLabel: String) {
    CONVERSATION_HISTORY("पिछली बातचीत"),
    SAVED_MEMORIES("यादें और नोट्स"),
    TASK_CHECKIN("टास्क अपडेट"),
    FRESH_DISCUSSION("नया टॉपिक"),
    DAILY_WELLBEING("दिनचर्या और मदद")
}

data class CompanionSettings(
    val voiceRepliesEnabled: Boolean = true,
    val proactiveEnabled: Boolean = true,
    val autoListenAfterQuestion: Boolean = true,
    val idleMinutes: Int = 2,
    val aiEngineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
    val webhookUrl: String = DEFAULT_NIVA_WEBHOOK_URL,
    val sessionId: String = "",
    val lastProactiveTimestamp: Long = 0L
) {
    companion object {
        const val DEFAULT_NIVA_WEBHOOK_URL = "https://malaramofficial.app.n8n.cloud/webhook/niva-chat"
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
