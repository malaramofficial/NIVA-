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

data class MeetingCallNote(
    val id: String = "",
    val title: String = "",
    val category: String = "Call / Brand Deal",
    val summary: String = "",
    val budget: String = "",
    val deadline: String = "",
    val deliverables: String = "",
    val actionItems: List<String> = emptyList(),
    val rawInput: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class MarketHeadline(
    val title: String,
    val source: String,
    val publishedAt: String,
    val link: String = ""
)

data class PreMarketBrief(
    val fetchedAtLabel: String,
    val aiSummary: String,
    val themes: List<String>,
    val watchpoints: List<String>,
    val headlines: List<MarketHeadline>,
    val disclaimer: String = "केवल जानकारी व शैक्षिक उद्देश्य के लिए — वित्तीय सलाह नहीं।"
)

data class CreatorGoal(
    val targetVideosPerWeek: Int = 3,
    val videosDoneThisWeek: Int = 0,
    val channelNiche: String = "",
    val monetizationFocus: String = ""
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

enum class VoiceEngineMode(val label: String, val description: String) {
    KOKORO_ON_DEVICE(
        "Kokoro-82M (On-Device Free AI)",
        "100% ऑफलाइन, फ्री और अनलिमिटेड ह्यूमन-लाइक आवाज़ (hf_alpha)"
    ),
    KOKORO_SERVER(
        "Kokoro-82M FastAPI Server",
        "आपके अपने Kokoro-FastAPI (/v1/audio/speech) सर्वर से"
    ),
    SYSTEM_TTS(
        "Android System Voice",
        "डिवाइस की बिल्ट-इन ऑफलाइन वॉइस"
    )
}

enum class KokoroVoicePreset(val id: String, val label: String, val hintHindi: String) {
    HF_ALPHA("hf_alpha", "Alpha (Hindi Female)", "मधुर और स्पष्ट हिंदी महिला आवाज़"),
    HF_BETA("hf_beta", "Beta (Hindi Female)", "सौम्य और भावपूर्ण हिंदी महिला आवाज़"),
    AF_HEART("af_heart", "Heart (English Female)", "नेचुरल अंग्रेज़ी/हिंग्लिश महिला आवाज़")
}

data class CompanionSettings(
    val voiceRepliesEnabled: Boolean = true,
    val proactiveEnabled: Boolean = true,
    val autoListenAfterQuestion: Boolean = true,
    val idleMinutes: Int = 2,
    val aiEngineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
    val webhookUrl: String = DEFAULT_NIVA_WEBHOOK_URL,
    val sessionId: String = "",
    val lastProactiveTimestamp: Long = 0L,
    val voiceEngineMode: VoiceEngineMode = VoiceEngineMode.KOKORO_ON_DEVICE,
    val kokoroVoiceId: String = KokoroVoicePreset.HF_ALPHA.id,
    val kokoroServerUrl: String = "",
    val kokoroSpeechSpeed: Float = 1.0f,
    val morningBriefEnabled: Boolean = false,
    val morningBriefHour: Int = 9,
    val morningBriefMinute: Int = 0,
    val creatorGoal: CreatorGoal = CreatorGoal()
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
