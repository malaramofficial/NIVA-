package com.example.control

import android.provider.Settings
import android.util.Log
import com.example.data.remote.NivaContextTurn
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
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
 * AI-driven Cursor Brain that empowers the AI itself to interpret ANY natural-language
 * Hindi / Hinglish / English intent (even multi-turn contextual requests like
 * "ab isme pehle result par click karo") and drive NIVA's live cursor across Android apps.
 */
class NivaAiCursorRouter {

    private val routerModel by lazy {
        val schema = Schema.obj(
            properties = mapOf(
                "actionType" to Schema.enumeration(
                    values = AiRoutedActionType.entries.map { it.name },
                    description = "Whether the user wants NIVA's AI cursor to control the phone, or NONE for normal conversation"
                ),
                "appName" to Schema.string(
                    description = "Target app name such as browser, chrome, youtube, whatsapp, clock, settings, maps, calculator, etc.",
                    nullable = true
                ),
                "cursorGoal" to Schema.string(
                    description = "Clear concrete step-by-step goal for the live UI cursor (resolve any pronouns like 'ye'/'it' from recent conversation).",
                    nullable = true
                ),
                "hour24" to Schema.integer(
                    description = "0-23 hour for SET_ALARM",
                    nullable = true
                ),
                "minute" to Schema.integer(
                    description = "0-59 minute for SET_ALARM",
                    nullable = true
                ),
                "timerSeconds" to Schema.integer(
                    description = "Total seconds for SET_TIMER",
                    nullable = true
                ),
                "phoneNumber" to Schema.string(
                    description = "Digits for DIAL",
                    nullable = true
                ),
                "spokenAckHindi" to Schema.string(
                    description = "Short natural Hindi acknowledgement (e.g. 'ठीक है, कर्सर से ब्राउज़र खोलकर सर्च करती हूँ।')",
                    nullable = true
                )
            ),
            optionalProperties = listOf(
                "appName",
                "cursorGoal",
                "hour24",
                "minute",
                "timerSeconds",
                "phoneNumber",
                "spokenAckHindi"
            )
        )
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
            }
        )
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

        return try {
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

            val response = withTimeout(12_000L) {
                routerModel.generateContent(prompt)
            }
            val json = JSONObject(response.text ?: return AiCursorRoutingResult(null))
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
                    if (h in 0..23) {
                        DeviceCommand.SetAlarm(h, m, "NIVA Alarm", trimmed)
                    } else null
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
                AiRoutedActionType.SCREEN_GOAL -> {
                    DeviceCommand.AutonomousUiGoal(goal.ifBlank { trimmed })
                }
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

            AiCursorRoutingResult(command = command, preSpokenHindi = ack)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "AI Cursor Router skipped/fallback: ${e.localizedMessage}")
            AiCursorRoutingResult(command = null)
        }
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
