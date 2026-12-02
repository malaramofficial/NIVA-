package com.example.control

import android.provider.Settings
import android.util.Log
import com.example.data.remote.GeminiRestClient
import com.example.data.remote.NivaContextTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class AiRoutedActionType {
    NONE,
    SET_ALARM,
    SET_TIMER,
    OPEN_APP,
    OPEN_APP_AND_GOAL,
    SCREEN_GOAL,
    SETTINGS_WIFI,
    SETTINGS_BLUETOOTH,
    SETTINGS_GENERAL,
    DIAL
}

data class AiCursorRoutingResult(
    val command: DeviceCommand?,
    val preSpokenHindi: String? = null
)

/**
 * AI-driven Cursor Brain that interprets natural-language Hindi / Hinglish / English
 * intents (including multi-turn contextual requests like "ab isme pehle result par click karo")
 * and drives NIVA's live cursor across Android apps.
 * Uses direct Gemini REST API when configured, plus smart on-device contextual routing fallback.
 */
class NivaAiCursorRouter(
    private val geminiClient: GeminiRestClient = GeminiRestClient()
) {
    private val routerSchema by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "actionType",
                        JSONObject()
                            .put("type", "STRING")
                            .put("enum", JSONArray(AiRoutedActionType.entries.map { it.name }))
                    )
                    put("appName", JSONObject().put("type", "STRING").put("nullable", true))
                    put("cursorGoal", JSONObject().put("type", "STRING").put("nullable", true))
                    put("hour24", JSONObject().put("type", "INTEGER").put("nullable", true))
                    put("minute", JSONObject().put("type", "INTEGER").put("nullable", true))
                    put("timerSeconds", JSONObject().put("type", "INTEGER").put("nullable", true))
                    put("phoneNumber", JSONObject().put("type", "STRING").put("nullable", true))
                    put("spokenAckHindi", JSONObject().put("type", "STRING").put("nullable", true))
                }
            )
            put("required", JSONArray(listOf("actionType")))
        }
    }

    suspend fun routeNaturalIntent(
        userMessage: String,
        recentConversation: List<NivaContextTurn>,
        installedAppNames: List<String>,
        currentScreen: ScreenSnapshot?,
        cursorEnabled: Boolean
    ): AiCursorRoutingResult {
        val trimmed = userMessage.trim()
        if (trimmed.isEmpty() || looksPureChitChat(trimmed)) {
            return AiCursorRoutingResult(command = null)
        }

        if (geminiClient.isConfigured) {
            try {
                val prompt = buildString {
                    appendLine("You are NIVA's Autonomous Phone & AI Cursor Controller.")
                    appendLine("Decide if the user wants NIVA to control the Android phone/apps/screen using the live cursor, or if it is purely a chat/knowledge/memory/creative question (NONE).")
                    appendLine()
                    appendLine("Accessibility Cursor enabled right now: $cursorEnabled")
                    if (installedAppNames.isNotEmpty()) {
                        appendLine("Installed apps sample: ${installedAppNames.take(30).joinToString(", ")}")
                    }
                    if (currentScreen != null && currentScreen.elements.isNotEmpty()) {
                        appendLine("Current foreground package: ${currentScreen.packageName}")
                        appendLine(
                            "Visible elements preview: " +
                                currentScreen.elements.take(18).joinToString(" | ") {
                                    "[${it.index}] ${it.label.ifBlank { it.viewId }}"
                                }
                        )
                    }
                    if (recentConversation.isNotEmpty()) {
                        appendLine("Recent conversation:")
                        recentConversation.takeLast(6).forEach { turn ->
                            appendLine("- ${turn.role}: ${turn.content.take(180)}")
                        }
                    }
                    appendLine()
                    appendLine("Latest user request: \"$trimmed\"")
                    appendLine()
                    appendLine("Decision guidelines:")
                    appendLine("1. Use OPEN_APP_AND_GOAL when user asks to open an app/browser AND do something inside it (e.g., search, play video, check something, open a link, send message draft). Resolve pronouns like 'ye', 'isko', 'that', 'weather' from recent conversation into a concrete cursorGoal.")
                    appendLine("2. Use OPEN_APP when user only asks to launch an app.")
                    appendLine("3. Use SCREEN_GOAL when user asks to click, tap, type, scroll, read screen, select an item, or navigate the currently open app.")
                    appendLine("4. Use SET_ALARM or SET_TIMER for alarms/timers.")
                    appendLine("5. Use SETTINGS_WIFI, SETTINGS_BLUETOOTH, or SETTINGS_GENERAL for device settings.")
                    appendLine("6. Use NONE if the user is just chatting, greeting, asking a general question, asking about NIVA's feelings/memories/ideas, or NOT asking to touch/open/control the phone.")
                }

                val json = withTimeout(12_000L) {
                    geminiClient.generateJson(prompt = prompt, responseSchema = routerSchema).getOrThrow()
                }
                val actionType = AiRoutedActionType.entries.firstOrNull {
                    it.name == json.optString("actionType", "NONE")
                } ?: AiRoutedActionType.NONE

                val ack = json.optString("spokenAckHindi", "").trim().takeIf { it.isNotEmpty() }
                val appName = json.optString("appName", "").trim()
                val goal = json.optString("cursorGoal", "").trim()

                val command: DeviceCommand? = when (actionType) {
                    AiRoutedActionType.NONE -> null
                    AiRoutedActionType.SET_ALARM -> {
                        val h = json.optInt("hour24", -1)
                        val m = json.optInt("minute", 0).coerceIn(0, 59)
                        if (h in 0..23) DeviceCommand.SetAlarm(h, m, "NIVA Alarm", trimmed) else null
                    }
                    AiRoutedActionType.SET_TIMER -> {
                        val sec = json.optInt("timerSeconds", 0)
                        if (sec > 0) DeviceCommand.SetTimer(sec, "NIVA Timer", trimmed) else null
                    }
                    AiRoutedActionType.OPEN_APP -> {
                        if (appName.isNotBlank()) DeviceCommand.OpenAppAndAct(appName, null, trimmed) else null
                    }
                    AiRoutedActionType.OPEN_APP_AND_GOAL -> {
                        val resolvedApp = appName.ifBlank { "browser" }
                        val resolvedGoal = goal.ifBlank { trimmed }
                        DeviceCommand.OpenAppAndAct(resolvedApp, resolvedGoal, resolvedGoal)
                    }
                    AiRoutedActionType.SCREEN_GOAL -> DeviceCommand.AutonomousUiGoal(goal.ifBlank { trimmed })
                    AiRoutedActionType.SETTINGS_WIFI ->
                        DeviceCommand.OpenSettingsScreen(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi सेटिंग्स")
                    AiRoutedActionType.SETTINGS_BLUETOOTH ->
                        DeviceCommand.OpenSettingsScreen(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth सेटिंग्स")
                    AiRoutedActionType.SETTINGS_GENERAL ->
                        DeviceCommand.OpenSettingsScreen(Settings.ACTION_SETTINGS, "डिवाइस सेटिंग्स")
                    AiRoutedActionType.DIAL -> {
                        val num = json.optString("phoneNumber", "").trim()
                        if (num.isNotBlank()) DeviceCommand.DialNumber(num) else null
                    }
                }

                return AiCursorRoutingResult(command = command, preSpokenHindi = ack)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gemini REST Cursor Router fallback: ${e.localizedMessage}")
            }
        }

        return localContextualFallback(trimmed, recentConversation, currentScreen)
    }

    private fun localContextualFallback(
        trimmed: String,
        recentConversation: List<NivaContextTurn>,
        currentScreen: ScreenSnapshot?
    ): AiCursorRoutingResult {
        val lower = trimmed.lowercase(Locale.ROOT)
        // Resolve vague search like "ye search kro" / "isko search karo" using previous user message
        val hasPronounSearch = (lower.contains("सर्च") || lower.contains("search")) &&
            (lower.contains("ये") || lower.contains("यह") || lower.contains("ye") || lower.contains("isko") || lower.contains("this") || lower.contains("that"))
        if (hasPronounSearch) {
            val prevTopic = recentConversation.lastOrNull { it.role == "user" && it.content.trim() != trimmed }?.content?.trim()
            if (!prevTopic.isNullOrBlank()) {
                val app = when {
                    lower.contains("youtube") || lower.contains("यूट्यूब") -> "youtube"
                    else -> "browser"
                }
                val goal = "\"${prevTopic.take(80)}\" search karo"
                return AiCursorRoutingResult(
                    command = DeviceCommand.OpenAppAndAct(app, goal, goal),
                    preSpokenHindi = "ठीक है, कर्सर से \"$prevTopic\" सर्च करती हूँ।"
                )
            }
        }

        if (currentScreen != null && currentScreen.elements.isNotEmpty() &&
            (lower.contains("पहला") || lower.contains("pehla") || lower.contains("first") || lower.contains("इस पर"))
        ) {
            return AiCursorRoutingResult(
                command = DeviceCommand.AutonomousUiGoal(trimmed),
                preSpokenHindi = "ठीक है, स्क्रीन पर देखती हूँ।"
            )
        }

        return AiCursorRoutingResult(command = null)
    }

    private fun looksPureChitChat(trimmed: String): Boolean {
        val lower = trimmed.lowercase(Locale.ROOT)
        val tinyGreetings = setOf(
            "hi", "hii", "hello", "hey", "namaste", "नमस्ते", "हां", "हाँ", "yes", "no",
            "ok", "okay", "ठीक है", "धन्यवाद", "thanks", "thank you", "bye", "good morning",
            "good night", "kaise ho", "कैसी हो", "कैसे हो"
        )
        return lower in tinyGreetings
    }

    companion object {
        private const val TAG = "NivaAiCursorRouter"
        private val CURSOR_TAG_REGEX = Regex("\\[\\[CURSOR:\\s*(.+?)\\]\\]", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        fun extractCursorGoalTag(aiReply: String): Pair<String, String?> {
            val match = CURSOR_TAG_REGEX.find(aiReply) ?: return aiReply.trim() to null
            val goal = match.groupValues[1].trim().takeIf { it.isNotEmpty() }
            val cleanedText = aiReply.replace(match.value, "").trim()
            return cleanedText to goal
        }
    }
}
