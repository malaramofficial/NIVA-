package com.example.control

import android.provider.Settings
import android.util.Log
import com.example.data.model.AiEngineMode
import com.example.data.remote.GeminiRestClient
import com.example.data.remote.NivaContextTurn
import com.example.data.remote.NivaWebhookClient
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
    SETTINGS_MOBILE_DATA,
    SETTINGS_GENERAL,
    DIAL
}

data class AiCursorRoutingResult(
    val command: DeviceCommand?,
    val preSpokenHindi: String? = null
)

/**
 * AI-driven Cursor Brain that interprets natural-language Hindi / Hinglish / English
 * intents (including multi-turn contextual requests) and routes them to NIVA's live cursor.
 * Uses Gemini REST or the configured n8n Webhook when available, plus smart on-device fallback.
 */
class NivaAiCursorRouter(
    private val geminiClient: GeminiRestClient = GeminiRestClient(),
    private val webhookClient: NivaWebhookClient = NivaWebhookClient()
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
        cursorEnabled: Boolean,
        aiEngineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
        webhookUrl: String = "",
        sessionId: String = ""
    ): AiCursorRoutingResult {
        val trimmed = userMessage.trim()
        if (trimmed.isEmpty() || looksPureChitChat(trimmed)) {
            return AiCursorRoutingResult(command = null)
        }

        // Fast local contextual routing first (zero extra network latency)
        val localResult = localContextualFallback(trimmed, recentConversation, currentScreen, installedAppNames)
        if (localResult.command != null) {
            return localResult
        }

        val shouldQueryAiRouter = geminiClient.isConfigured ||
            (aiEngineMode != AiEngineMode.GEMINI && webhookUrl.isNotBlank() && looksLikeDeviceActionCandidate(trimmed, installedAppNames))

        if (shouldQueryAiRouter) {
            val prompt = buildRouterPrompt(
                trimmed = trimmed,
                recentConversation = recentConversation,
                installedAppNames = installedAppNames,
                currentScreen = currentScreen,
                cursorEnabled = cursorEnabled
            )

            if (aiEngineMode != AiEngineMode.N8N_WEBHOOK && geminiClient.isConfigured) {
                tryGeminiRoute(prompt, trimmed)?.let { return it }
            }
            if (aiEngineMode != AiEngineMode.GEMINI && webhookUrl.isNotBlank()) {
                tryWebhookRoute(prompt, trimmed, webhookUrl, sessionId)?.let { return it }
            }
            if (geminiClient.isConfigured) {
                tryGeminiRoute(prompt, trimmed)?.let { return it }
            }
        }

        return AiCursorRoutingResult(command = null)
    }

    private fun buildRouterPrompt(
        trimmed: String,
        recentConversation: List<NivaContextTurn>,
        installedAppNames: List<String>,
        currentScreen: ScreenSnapshot?,
        cursorEnabled: Boolean
    ): String = buildString {
        appendLine("You are NIVA's Autonomous Phone & AI Cursor Controller.")
        appendLine("Return ONLY strict JSON with keys: actionType, appName, cursorGoal, hour24, minute, timerSeconds, phoneNumber, spokenAckHindi.")
        appendLine("Valid actionType values: ${AiRoutedActionType.entries.joinToString(", ") { it.name }}")
        appendLine()
        appendLine("Accessibility Cursor enabled right now: $cursorEnabled")
        if (installedAppNames.isNotEmpty()) {
            appendLine("Installed apps sample: ${installedAppNames.take(30).joinToString(", ")}")
        }
        if (currentScreen != null && currentScreen.elements.isNotEmpty()) {
            appendLine("External device screen package: ${currentScreen.packageName}")
            appendLine(
                "Visible elements preview: " +
                    currentScreen.elements.take(18).joinToString(" | ") {
                        "[${it.index}] ${it.label.ifBlank { it.viewId }}"
                    }
            )
        } else {
            appendLine("Note: NIVA is currently open; NIVA will minimize itself to background to view the real phone screen for any device task.")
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
        appendLine("Rules:")
        appendLine("1. Use OPEN_APP_AND_GOAL when user wants to open/install an app/browser AND do something inside it (search, play, create account, message, check). DO NOT say NONE even if that app is missing from 'Installed apps sample' — NIVA will automatically install it from Play Store first and then complete the task!")
        appendLine("2. Use OPEN_APP when user only asks to launch or install an app.")
        appendLine("3. Use SCREEN_GOAL when user wants NIVA to minimize and operate the real device screen / home screen / current app.")
        appendLine("4. Use SET_ALARM or SET_TIMER for alarms/timers.")
        appendLine("5. Use SETTINGS_WIFI, SETTINGS_BLUETOOTH, SETTINGS_MOBILE_DATA, or SETTINGS_GENERAL for device toggles/settings.")
        appendLine("6. Use NONE ONLY if the user is purely chatting or asking a general knowledge question without wanting device control.")
    }

    private suspend fun tryGeminiRoute(prompt: String, originalMessage: String): AiCursorRoutingResult? {
        return try {
            val json = withTimeout(12_000L) {
                geminiClient.generateJson(prompt = prompt, responseSchema = routerSchema).getOrThrow()
            }
            jsonToRoutingResult(json, originalMessage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini Cursor Router fallback: ${e.localizedMessage}")
            null
        }
    }

    private suspend fun tryWebhookRoute(
        prompt: String,
        originalMessage: String,
        webhookUrl: String,
        sessionId: String
    ): AiCursorRoutingResult? {
        return try {
            val raw = withTimeout(12_000L) {
                webhookClient.sendRequest(
                    webhookUrl = webhookUrl,
                    message = prompt,
                    sessionId = sessionId.ifBlank { "niva-router" },
                    mode = "cursor_route",
                    recentConversation = emptyList(),
                    memories = emptyList(),
                    openTasks = emptyList(),
                    localTime = ""
                ).getOrThrow()
            }
            val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val json = JSONObject(cleaned.substring(start, end + 1))
            jsonToRoutingResult(json, originalMessage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Webhook Cursor Router fallback: ${e.localizedMessage}")
            null
        }
    }

    private fun jsonToRoutingResult(json: JSONObject, originalMessage: String): AiCursorRoutingResult {
        val actionType = AiRoutedActionType.entries.firstOrNull {
            it.name == json.optString("actionType", "NONE").trim().uppercase(Locale.ROOT)
        } ?: AiRoutedActionType.NONE

        val ack = json.optString("spokenAckHindi", "").trim().takeIf { it.isNotEmpty() }
        val appName = json.optString("appName", "").trim()
        val goal = json.optString("cursorGoal", "").trim()

        val command: DeviceCommand? = when (actionType) {
            AiRoutedActionType.NONE -> null
            AiRoutedActionType.SET_ALARM -> {
                val h = json.optInt("hour24", -1)
                val m = json.optInt("minute", 0).coerceIn(0, 59)
                if (h in 0..23) DeviceCommand.SetAlarm(h, m, "NIVA Alarm", originalMessage) else null
            }
            AiRoutedActionType.SET_TIMER -> {
                val sec = json.optInt("timerSeconds", 0)
                if (sec > 0) DeviceCommand.SetTimer(sec, "NIVA Timer", originalMessage) else null
            }
            AiRoutedActionType.OPEN_APP -> {
                if (appName.isNotBlank()) DeviceCommand.OpenAppAndAct(appName, null, originalMessage) else null
            }
            AiRoutedActionType.OPEN_APP_AND_GOAL -> {
                val resolvedApp = appName.ifBlank { "browser" }
                val resolvedGoal = goal.ifBlank { originalMessage }
                DeviceCommand.OpenAppAndAct(resolvedApp, resolvedGoal, resolvedGoal)
            }
            AiRoutedActionType.SCREEN_GOAL -> DeviceCommand.AutonomousUiGoal(goal.ifBlank { originalMessage })
            AiRoutedActionType.SETTINGS_WIFI ->
                DeviceCommand.OpenSettingsAndAct(
                    settingsAction = Settings.ACTION_WIFI_SETTINGS,
                    fallbackActions = listOf(Settings.ACTION_SETTINGS),
                    titleHindi = "Wi-Fi सेटिंग्स",
                    goal = goal.ifBlank { originalMessage }
                )
            AiRoutedActionType.SETTINGS_BLUETOOTH ->
                DeviceCommand.OpenSettingsAndAct(
                    settingsAction = Settings.ACTION_BLUETOOTH_SETTINGS,
                    fallbackActions = listOf(Settings.ACTION_SETTINGS),
                    titleHindi = "Bluetooth सेटिंग्स",
                    goal = goal.ifBlank { originalMessage }
                )
            AiRoutedActionType.SETTINGS_MOBILE_DATA ->
                DeviceCommand.OpenSettingsAndAct(
                    settingsAction = Settings.ACTION_DATA_ROAMING_SETTINGS,
                    fallbackActions = listOf(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS),
                    titleHindi = "मोबाइल डेटा सेटिंग्स",
                    goal = goal.ifBlank { originalMessage }
                )
            AiRoutedActionType.SETTINGS_GENERAL ->
                DeviceCommand.OpenSettingsAndAct(
                    settingsAction = Settings.ACTION_SETTINGS,
                    fallbackActions = emptyList(),
                    titleHindi = "डिवाइस सेटिंग्स",
                    goal = goal.ifBlank { originalMessage }
                )
            AiRoutedActionType.DIAL -> {
                val num = json.optString("phoneNumber", "").trim()
                if (num.isNotBlank()) DeviceCommand.DialNumber(num) else null
            }
        }

        return AiCursorRoutingResult(command = command, preSpokenHindi = ack)
    }

    private fun localContextualFallback(
        trimmed: String,
        recentConversation: List<NivaContextTurn>,
        currentScreen: ScreenSnapshot?,
        installedAppNames: List<String>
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

        // If user mentions an installed app name alongside an action verb (e.g., "Telegram में चैनल खोजो")
        val matchedApp = installedAppNames.firstOrNull { appLabel ->
            appLabel.length >= 3 && lower.contains(appLabel.lowercase(Locale.ROOT))
        }
        if (matchedApp != null && looksLikeDeviceActionCandidate(trimmed, installedAppNames)) {
            return AiCursorRoutingResult(
                command = DeviceCommand.OpenAppAndAct(matchedApp, trimmed, trimmed),
                preSpokenHindi = "ठीक है, $matchedApp खोलकर काम पूरा करती हूँ।"
            )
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

    private fun looksLikeDeviceActionCandidate(trimmed: String, installedAppNames: List<String>): Boolean {
        val lower = trimmed.lowercase(Locale.ROOT)
        val keywords = listOf(
            "खोल", "khol", "open", "बंद", "band", "ऑफ", "off", "चालू", "chalu", "ऑन", " on",
            "सर्च", "search", "क्लिक", "click", "tap", "दबा", "स्क्रॉल", "scroll",
            "लगा", "laga", "सेट", "set", "चला", "chalao", "play", "भेज", "send",
            "डायल", "dial", "कॉल", "call", "डेटा", "data", "वाईफाई", "wifi", "ब्लूटूथ", "bluetooth",
            "सेटिंग", "settings", "ब्राउज़र", "browser", "youtube", "यूट्यूब", "whatsapp",
            "स्क्रीन", "screen", "मोबाइल", "mobile", "फोन", "phone", "कर्सर", "cursor",
            "डाउनलोड", "download", "इंस्टॉल", "install", "हॉटस्पॉट", "hotspot", "डार्क मोड", "dark mode"
        )
        if (keywords.any { lower.contains(it) }) return true
        return installedAppNames.any { it.length >= 3 && lower.contains(it.lowercase(Locale.ROOT)) }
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
