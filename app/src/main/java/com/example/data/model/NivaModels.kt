package com.example.data.model

data class NivaMemory(
    val id: String = "",
    val userId: String = "",
    val text: String = "",
    val category: String = "Personal note",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class NivaTask(
    val id: String = "",
    val userId: String = "",
    val text: String = "",
    val completed: Boolean = false,
    val reminder: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class NivaMessage(
    val id: String = "",
    val userId: String = "",
    val sender: String = "ai",
    val text: String = "",
    val note: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class CreatorIdea(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val hook: String = "",
    val script: String = "",
    val caption: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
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
    HYBRID("n8n + Gemini Direct Fallback", "Tries your n8n webhook first, falls back to direct Gemini API"),
    GEMINI("Gemini Direct API", "Fast responses via Gemini REST API (set GEMINI_API_KEY in Secrets)")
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
