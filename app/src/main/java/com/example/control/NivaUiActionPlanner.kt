package com.example.control

import android.util.Log
import com.example.data.model.AiEngineMode
import com.example.data.remote.GeminiRestClient
import com.example.data.remote.NivaWebhookClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class PlannedUiActionType {
    CLICK,
    TYPE,
    OPEN_APP,
    SCROLL_DOWN,
    SCROLL_UP,
    BACK,
    GO_HOME,
    OPEN_QUICK_SETTINGS,
    WAIT,
    DONE,
    FAILED
}

data class PlannedUiStep(
    val action: PlannedUiActionType,
    val targetIndex: Int?,
    val inputText: String,
    val submitSearch: Boolean,
    val statusHindi: String,
    val appName: String = "",
    val fromAi: Boolean = false,
    val reasoning: String = ""
)

/**
 * AI-first UI Step Planner:
 * On every screen observation, sends the live device UI tree + action history to the active AI
 * (n8n Webhook or Gemini REST) so AI reasons about what is visible and picks ONE strategic step
 * (`CLICK`, `TYPE`, `OPEN_APP`, `SCROLL`, `GO_HOME`, `OPEN_QUICK_SETTINGS`, `BACK`, `WAIT`, `DONE`)
 * to keep progressing toward the goal — never quitting prematurely just because the final option
 * isn't directly on screen yet.
 */
class NivaUiActionPlanner(
    private val geminiClient: GeminiRestClient = GeminiRestClient(),
    private val webhookClient: NivaWebhookClient = NivaWebhookClient()
) {
    private val plannerSchema by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("reasoning", JSONObject().put("type", "STRING").put("nullable", true))
                    put(
                        "action",
                        JSONObject()
                            .put("type", "STRING")
                            .put(
                                "enum",
                                JSONArray(
                                    PlannedUiActionType.entries
                                        .filter { it != PlannedUiActionType.FAILED }
                                        .map { it.name }
                                )
                            )
                    )
                    put("targetIndex", JSONObject().put("type", "INTEGER").put("nullable", true))
                    put("targetLabel", JSONObject().put("type", "STRING").put("nullable", true))
                    put("inputText", JSONObject().put("type", "STRING").put("nullable", true))
                    put("appName", JSONObject().put("type", "STRING").put("nullable", true))
                    put("submitSearch", JSONObject().put("type", "BOOLEAN").put("nullable", true))
                    put("statusHindi", JSONObject().put("type", "STRING"))
                }
            )
            put("required", JSONArray(listOf("action", "statusHindi")))
        }
    }

    suspend fun decideNextStep(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>,
        installedApps: List<String> = emptyList(),
        aiEngineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK,
        webhookUrl: String = "",
        sessionId: String = ""
    ): PlannedUiStep {
        if (snapshot.elements.isEmpty()) {
            return PlannedUiStep(
                action = PlannedUiActionType.WAIT,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "स्क्रीन लोड होने का इंतज़ार"
            )
        }

        // 1. Always consult the AI (n8n Webhook / Gemini) first with live screen UI so AI reasons what to do next
        val aiPrompt = buildAiPlannerPrompt(goal, snapshot, previousSteps, installedApps)
        val aiDecision = askAiForNextStep(
            prompt = aiPrompt,
            snapshot = snapshot,
            installedApps = installedApps,
            aiEngineMode = aiEngineMode,
            webhookUrl = webhookUrl,
            sessionId = sessionId
        )

        if (aiDecision != null) {
            val isRepeatedClick = aiDecision.action == PlannedUiActionType.CLICK &&
                aiDecision.targetIndex != null &&
                wasIndexRepeatedWithoutChange(aiDecision.targetIndex, previousSteps)

            val isRepeatedScroll = (aiDecision.action == PlannedUiActionType.SCROLL_DOWN ||
                aiDecision.action == PlannedUiActionType.SCROLL_UP) &&
                wasActionRepeatedWithoutChange(aiDecision.action.name, previousSteps)

            val isPrematureDone = aiDecision.action == PlannedUiActionType.DONE &&
                previousSteps.isEmpty() &&
                detectToggleGoal(goal.lowercase(Locale.ROOT)) == null &&
                !goal.lowercase(Locale.ROOT).contains("क्या")

            if (!isRepeatedClick &&
                !isRepeatedScroll &&
                !isPrematureDone &&
                aiDecision.action != PlannedUiActionType.FAILED
            ) {
                return aiDecision
            }
        }

        // 2. Smart deterministic + exploratory recovery keeps progressing toward the goal without giving up
        val deterministic = tryDeterministicStep(goal, snapshot, previousSteps)
        if (deterministic != null && deterministic.action != PlannedUiActionType.FAILED) {
            return deterministic
        }

        return exploreAlternativeStep(goal, snapshot, previousSteps, installedApps)
    }

    private suspend fun askAiForNextStep(
        prompt: String,
        snapshot: ScreenSnapshot,
        installedApps: List<String>,
        aiEngineMode: AiEngineMode,
        webhookUrl: String,
        sessionId: String
    ): PlannedUiStep? {
        if (aiEngineMode != AiEngineMode.N8N_WEBHOOK && geminiClient.isConfigured) {
            askGeminiStep(prompt, snapshot)?.let { return it }
        }
        if (aiEngineMode != AiEngineMode.GEMINI && webhookUrl.isNotBlank()) {
            askWebhookStep(prompt, snapshot, installedApps, webhookUrl, sessionId)?.let { return it }
        }
        if (geminiClient.isConfigured) {
            askGeminiStep(prompt, snapshot)?.let { return it }
        }
        return null
    }

    private suspend fun askGeminiStep(prompt: String, snapshot: ScreenSnapshot): PlannedUiStep? {
        return try {
            val json = withTimeout(14_000L) {
                geminiClient.generateJson(prompt = prompt, responseSchema = plannerSchema).getOrThrow()
            }
            parseStepJson(json, snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini UI planner failed: ${e.localizedMessage}")
            null
        }
    }

    private suspend fun askWebhookStep(
        prompt: String,
        snapshot: ScreenSnapshot,
        installedApps: List<String>,
        webhookUrl: String,
        sessionId: String
    ): PlannedUiStep? {
        return try {
            val rawReply = withTimeout(16_000L) {
                webhookClient.sendRequest(
                    webhookUrl = webhookUrl,
                    message = prompt,
                    sessionId = sessionId.ifBlank { "niva-cursor" },
                    mode = "ui_cursor_step",
                    recentConversation = emptyList(),
                    memories = emptyList(),
                    openTasks = emptyList(),
                    localTime = "",
                    cursorEnabled = true,
                    installedApps = installedApps,
                    currentScreenSummary = snapshot.toCompactPromptText()
                ).getOrThrow()
            }
            parseFlexibleWebhookReply(rawReply, snapshot, installedApps)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "n8n UI planner failed: ${e.localizedMessage}")
            null
        }
    }

    internal fun parseFlexibleWebhookReply(
        rawReply: String,
        snapshot: ScreenSnapshot,
        installedApps: List<String> = emptyList()
    ): PlannedUiStep? {
        val jsonObj = extractJsonObjectFromText(rawReply)
        if (jsonObj != null) {
            parseStepJson(jsonObj, snapshot)?.let { return it }
        }

        // Plain-text guidance fallback: if n8n returned natural text instead of JSON,
        // extract whichever UI element, action keyword, or app it recommends!
        val lower = rawReply.lowercase(Locale.ROOT)
        if (lower.isBlank()) return null

        val indexMatch = Regex("\\[(\\d{1,3})\\]|index\\s*[:=]?\\s*(\\d{1,3})", RegexOption.IGNORE_CASE)
            .find(rawReply)
        val parsedIdx = (indexMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: indexMatch?.groupValues?.getOrNull(2)?.toIntOrNull())
            ?.takeIf { it in snapshot.elements.indices }

        if (parsedIdx != null && (lower.contains("type") || lower.contains("टाइप") || lower.contains("लिख"))) {
            val quoted = Regex("\"([^\"]+)\"").find(rawReply)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (quoted.isNotEmpty()) {
                return PlannedUiStep(
                    action = PlannedUiActionType.TYPE,
                    targetIndex = parsedIdx,
                    inputText = quoted,
                    submitSearch = true,
                    statusHindi = "\"$quoted\" लिख रही हूँ",
                    fromAi = true,
                    reasoning = rawReply.take(140)
                )
            }
        }

        if (parsedIdx != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = parsedIdx,
                inputText = "",
                submitSearch = false,
                statusHindi = "AI के बताए विकल्प पर क्लिक कर रही हूँ",
                fromAi = true,
                reasoning = rawReply.take(140)
            )
        }

        val quotedText = Regex("[\"“']([^\"”']{2,60})[\"”']").find(rawReply)?.groupValues?.getOrNull(1)?.trim()
        if (!quotedText.isNullOrBlank()) {
            val matchedByQuote = snapshot.elements.firstOrNull {
                it.label.contains(quotedText, ignoreCase = true)
            }
            if (matchedByQuote != null) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = matchedByQuote.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "\"${matchedByQuote.label}\" चुन रही हूँ",
                    fromAi = true,
                    reasoning = rawReply.take(140)
                )
            }
        }

        val labelMatch = snapshot.elements
            .filter { it.label.trim().length >= 3 }
            .sortedByDescending { it.label.length }
            .firstOrNull { lower.contains(it.label.lowercase(Locale.ROOT).trim()) }
        if (labelMatch != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = labelMatch.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "\"${labelMatch.label}\" पर क्लिक कर रही हूँ",
                fromAi = true,
                reasoning = rawReply.take(140)
            )
        }

        return when {
            lower.contains("quick settings") || lower.contains("त्वरित सेटिंग") -> PlannedUiStep(
                action = PlannedUiActionType.OPEN_QUICK_SETTINGS,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "Quick Settings खोल रही हूँ",
                fromAi = true
            )
            lower.contains("scroll down") || lower.contains("नीचे स्क्रॉल") -> PlannedUiStep(
                action = PlannedUiActionType.SCROLL_DOWN,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "नीचे स्क्रॉल कर रही हूँ",
                fromAi = true
            )
            lower.contains("scroll up") || lower.contains("ऊपर स्क्रॉल") -> PlannedUiStep(
                action = PlannedUiActionType.SCROLL_UP,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "ऊपर स्क्रॉल कर रही हूँ",
                fromAi = true
            )
            lower.contains("go back") || lower.contains("पिछली स्क्रीन") -> PlannedUiStep(
                action = PlannedUiActionType.BACK,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "पीछे जा रही हूँ",
                fromAi = true
            )
            else -> {
                val appHit = installedApps.firstOrNull {
                    it.length >= 3 && lower.contains(it.lowercase(Locale.ROOT))
                }
                if (appHit != null && (lower.contains("open") || lower.contains("खोल"))) {
                    PlannedUiStep(
                        action = PlannedUiActionType.OPEN_APP,
                        targetIndex = null,
                        inputText = "",
                        submitSearch = false,
                        statusHindi = "$appHit खोल रही हूँ",
                        appName = appHit,
                        fromAi = true
                    )
                } else {
                    null
                }
            }
        }
    }

    internal fun parseStepJson(json: JSONObject, snapshot: ScreenSnapshot): PlannedUiStep? {
        val rawAction = listOf("action", "command", "nextAction", "next_action")
            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotEmpty() } }
            ?.uppercase(Locale.ROOT)
            ?: return null

        val action = when (rawAction) {
            "TAP", "PRESS" -> PlannedUiActionType.CLICK
            "INPUT", "ENTER_TEXT", "SEARCH" -> PlannedUiActionType.TYPE
            "HOME", "MINIMIZE", "CLOSE_APP" -> PlannedUiActionType.GO_HOME
            "QUICK_SETTINGS" -> PlannedUiActionType.OPEN_QUICK_SETTINGS
            else -> PlannedUiActionType.entries.firstOrNull { it.name == rawAction } ?: return null
        }

        val idxKey = listOf("targetIndex", "target_index", "elementIndex", "index")
            .firstOrNull { json.has(it) && !json.isNull(it) }
        var idx = idxKey?.let { json.optInt(it, -1).takeIf { v -> v in snapshot.elements.indices } }

        val targetLabel = listOf("targetLabel", "target_label", "elementLabel", "label")
            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotEmpty() } }
            .orEmpty()

        if (idx == null && targetLabel.isNotBlank()) {
            idx = snapshot.elements.firstOrNull {
                it.label.equals(targetLabel, ignoreCase = true)
            }?.index ?: snapshot.elements.firstOrNull {
                it.label.contains(targetLabel, ignoreCase = true)
            }?.index
        }

        val input = listOf("inputText", "input_text", "text", "query")
            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotEmpty() } }
            .orEmpty()

        val appName = listOf("appName", "app_name", "app", "packageName")
            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotEmpty() } }
            .orEmpty()

        val reasoning = listOf("reasoning", "thought", "analysis", "plan")
            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotEmpty() } }
            .orEmpty()

        val submit = json.optBoolean("submitSearch", json.optBoolean("submit_search", false))
        val status = listOf("statusHindi", "status", "reason", "message")
            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotEmpty() } }
            ?: "अगला कदम कर रही हूँ"

        return PlannedUiStep(
            action = action,
            targetIndex = idx,
            inputText = input,
            submitSearch = submit,
            statusHindi = status,
            appName = appName,
            fromAi = true,
            reasoning = reasoning
        )
    }

    private fun extractJsonObjectFromText(raw: String): JSONObject? {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        runCatching { return JSONObject(trimmed) }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            runCatching { return JSONObject(trimmed.substring(start, end + 1)) }
        }
        return null
    }

    private fun buildAiPlannerPrompt(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>,
        installedApps: List<String>
    ): String = buildString {
        appendLine("You are NIVA's Live Autonomous Android Screen Agent.")
        appendLine("Observe what is currently visible on the phone screen, think about how to reach the user's goal even indirectly, and return STRICT JSON for ONE concrete next action.")
        appendLine("JSON schema: {\"reasoning\":\"think: what options are on screen and which path moves closer to goal\",\"action\":\"CLICK|TYPE|OPEN_APP|SCROLL_DOWN|SCROLL_UP|BACK|GO_HOME|OPEN_QUICK_SETTINGS|WAIT|DONE\",\"targetIndex\":number_or_null,\"targetLabel\":\"optional visible label\",\"inputText\":\"string\",\"appName\":\"string\",\"submitSearch\":boolean,\"statusHindi\":\"short Hindi status\"}")
        appendLine("User goal: \"$goal\"")
        if (installedApps.isNotEmpty()) {
            appendLine("Installed apps: ${installedApps.take(28).joinToString(", ")}")
        }
        if (previousSteps.isNotEmpty()) {
            appendLine("Actions taken so far:")
            previousSteps.takeLast(12).forEach { appendLine("- $it") }
        }
        appendLine()
        appendLine(snapshot.toCompactPromptText())
        appendLine()
        appendLine("Critical Thinking & Prerequisite Problem-Solving Rules:")
        appendLine("1. THINK ABOUT PREREQUISITES FIRST: If the user's goal needs an app that is NOT in 'Installed apps' (or OPEN_APP reported NOT_INSTALLED_ON_DEVICE), DO NOT give up! Solve the prerequisite first:")
        appendLine("   a) Open Play Store (OPEN_APP \"Play Store\"), search for the missing app if needed (TYPE), tap the official app listing (CLICK), and tap 'Install' (CLICK).")
        appendLine("   b) While downloading/installing ('%', 'Pending', 'Downloading', 'Installing', 'Cancel'), keep returning WAIT until 'Open' appears.")
        appendLine("   c) Tap 'Open' (CLICK), accept onboarding/permissions, and THEN continue completing the user's main goal inside that app!")
        appendLine("2. NEVER give up just because the direct button isn't on THIS screen! Inspect ALL visible options (`[...]`) and pick which menu, category, tab, card, icon, Search bar, or Settings row moves closer to the goal.")
        appendLine("3. If a search box or Search icon is visible on the current screen, using TYPE/Search is often the fastest path.")
        appendLine("4. If the target isn't in view, use SCROLL_DOWN (or SCROLL_UP); if a page is a dead-end, use BACK / GO_HOME / OPEN_APP / OPEN_QUICK_SETTINGS to try an alternate path.")
        appendLine("5. Dismiss onboarding, consent, download-over-any-network, or permission popups ('Agree and continue', 'Get started', 'Accept & continue', 'Use without an account', 'Allow', 'While using the app', 'Download over any network', 'OK', 'Save').")
        appendLine("6. Never repeat a CLICK [idx] or SCROLL that just produced SCREEN_UNCHANGED.")
        appendLine("7. Return DONE ONLY when the goal is visibly completed on THIS screen — OR if the screen now requires private user-only input not provided (such as phone number, OTP, or password), clearly state in statusHindi what the user should enter next.")
    }

    private fun wasIndexRepeatedWithoutChange(targetIndex: Int, previousSteps: List<String>): Boolean {
        val lastThree = previousSteps.takeLast(3)
        return lastThree.any {
            it.contains("CLICK [$targetIndex]") && it.contains("SCREEN_UNCHANGED")
        }
    }

    private fun wasActionRepeatedWithoutChange(actionName: String, previousSteps: List<String>): Boolean {
        val lastTwo = previousSteps.takeLast(2)
        return lastTwo.isNotEmpty() && lastTwo.all {
            it.contains(actionName) && it.contains("SCREEN_UNCHANGED")
        }
    }

    private fun tryDeterministicStep(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>
    ): PlannedUiStep? {
        val lowerGoal = goal.lowercase(Locale.ROOT)

        // 1. Dismiss browser/app onboarding, Play Store prompts & permission popups
        val onboardingButton = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT).trim()
            el.clickable && (
                l.contains("use without an account") ||
                    l.contains("accept & continue") ||
                    l.contains("agree and continue") ||
                    l.contains("download over any network") ||
                    l.contains("over any network") ||
                    l == "get started" ||
                    l.contains("no thanks") ||
                    l.contains("got it") ||
                    l.contains("while using the app") ||
                    l.contains("only this time") ||
                    l == "skip" ||
                    l == "allow" ||
                    l == "not now" ||
                    l == "continue" ||
                    l == "अनुमति दें"
                ) && !wasRecentlyClicked(el, previousSteps)
        }
        if (onboardingButton != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = onboardingButton.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "स्क्रीन प्रॉम्प्ट आगे बढ़ा रही हूँ"
            )
        }

        // 1b. Play Store / App Installer prerequisite flow (Search -> Install -> Wait -> Open)
        val pkgLower = snapshot.packageName.lowercase(Locale.ROOT)
        if (pkgLower.contains("vending") || pkgLower.contains("packageinstaller")) {
            planPlayStoreStep(goal, snapshot, previousSteps)?.let { return it }
        }

        // 2. Connectivity & system toggle goals (Mobile Data, Wi-Fi, Bluetooth, Hotspot, Airplane, Dark Mode)
        val toggleGoal = detectToggleGoal(lowerGoal)
        if (toggleGoal != null) {
            return planSystemToggleStep(toggleGoal, snapshot, previousSteps)
        }

        // 3. Clock / Alarm confirmation & add flow
        if (lowerGoal.contains("alarm") || lowerGoal.contains("अलार्म")) {
            val saveOrOk = snapshot.elements.firstOrNull { el ->
                val l = el.label.lowercase(Locale.ROOT)
                el.clickable && (l == "ok" || l == "save" || l == "done" || l.contains("सेव")) &&
                    !wasRecentlyClicked(el, previousSteps)
            }
            if (saveOrOk != null && previousSteps.any { it.contains("CLICK") }) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = saveOrOk.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "अलार्म सेव कर रही हूँ"
                )
            }
            val addAlarmBtn = snapshot.elements.firstOrNull { el ->
                val l = el.label.lowercase(Locale.ROOT)
                val id = el.viewId.lowercase(Locale.ROOT)
                el.clickable && (l.contains("add alarm") || id.contains("fab") || l == "add") &&
                    !wasRecentlyClicked(el, previousSteps)
            }
            if (addAlarmBtn != null && previousSteps.none { it.contains("Add") || it.contains("fab") }) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = addAlarmBtn.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "नया अलार्म जोड़ रही हूँ"
                )
            }
        }

        // 4. Search inside any app / browser
        val searchQuery = extractSearchQueryFromGoal(goal)
        if (!searchQuery.isNullOrBlank()) {
            val alreadyTyped = previousSteps.any { it.contains("TYPE ") && it.contains("-> true") }
            if (alreadyTyped) {
                val suggestionOrGo = snapshot.elements.firstOrNull { el ->
                    val id = el.viewId.lowercase(Locale.ROOT)
                    val label = el.label.lowercase(Locale.ROOT)
                    el.clickable && !el.editable && (
                        id.contains("line_1") ||
                            id.contains("suggestion") ||
                            id.contains("search_button") ||
                            id.contains("go") ||
                            label.contains(searchQuery.lowercase(Locale.ROOT))
                        ) && !wasRecentlyClicked(el, previousSteps)
                }
                if (suggestionOrGo != null) {
                    return PlannedUiStep(
                        action = PlannedUiActionType.CLICK,
                        targetIndex = suggestionOrGo.index,
                        inputText = "",
                        submitSearch = false,
                        statusHindi = "सर्च परिणाम खोल रही हूँ"
                    )
                }
                return PlannedUiStep(
                    action = PlannedUiActionType.DONE,
                    targetIndex = null,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "\"$searchQuery\" सर्च हो गया"
                )
            }

            val editableTarget = snapshot.elements.firstOrNull { el ->
                val id = el.viewId.lowercase(Locale.ROOT)
                val label = el.label.lowercase(Locale.ROOT)
                el.editable ||
                    id.contains("url_bar") ||
                    id.contains("search_box") ||
                    id.contains("search_src_text") ||
                    id.contains("search_bar") ||
                    label.contains("search or type") ||
                    label.contains("search youtube") ||
                    label.contains("search")
            }
            if (editableTarget != null) {
                return PlannedUiStep(
                    action = PlannedUiActionType.TYPE,
                    targetIndex = editableTarget.index,
                    inputText = searchQuery,
                    submitSearch = true,
                    statusHindi = "\"$searchQuery\" सर्च कर रही हूँ"
                )
            }

            val searchIcon = snapshot.elements.firstOrNull { el ->
                val label = el.label.lowercase(Locale.ROOT)
                val id = el.viewId.lowercase(Locale.ROOT)
                el.clickable && (label.contains("search") || label.contains("खोज") || id.contains("search")) &&
                    !wasRecentlyClicked(el, previousSteps)
            }
            if (searchIcon != null) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = searchIcon.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "सर्च बॉक्स खोल रही हूँ"
                )
            }
        }

        // 5. Direct clickable match for explicit button/item names mentioned in goal
        val clickableMatch = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT).trim()
            l.length >= 3 && el.clickable && lowerGoal.contains(l) && !wasRecentlyClicked(el, previousSteps)
        }
        if (clickableMatch != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = clickableMatch.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "\"${clickableMatch.label}\" पर क्लिक कर रही हूँ"
            )
        }

        return null
    }

    private fun planPlayStoreStep(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>
    ): PlannedUiStep? {
        val combinedText = snapshot.elements.joinToString(" ") { it.label.lowercase(Locale.ROOT) }
        val hasOpenBtn = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT).trim()
            el.clickable && (l == "open" || l == "खोलें" || l == "play")
        }
        val hasCancelBtn = snapshot.elements.any { el ->
            val l = el.label.lowercase(Locale.ROOT).trim()
            el.clickable && (l == "cancel" || l == "रद्द करें")
        }
        val isInstalling = listOf(
            "installing", "downloading", "pending", "waiting for", "%",
            "इंस्टॉल हो", "डाउनलोड"
        ).any { combinedText.contains(it) } || (hasCancelBtn && hasOpenBtn == null)

        if (isInstalling) {
            return PlannedUiStep(
                action = PlannedUiActionType.WAIT,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "Play Store से ऐप डाउनलोड/इंस्टॉल होने का इंतज़ार कर रही हूँ"
            )
        }

        val networkOk = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT).trim()
            el.clickable && (
                l == "now" || l == "ok" || l == "accept" ||
                    l.contains("any network") || l.contains("download")
                ) && combinedText.contains("wi-fi") && !wasRecentlyClicked(el, previousSteps)
        }
        if (networkOk != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = networkOk.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "डाउनलोड शुरू करने की पुष्टि कर रही हूँ"
            )
        }

        val didInstallOrWait = previousSteps.any {
            it.contains("Install", ignoreCase = true) ||
                it.contains("इंस्टॉल") ||
                it.contains("WAIT")
        }
        val hasUninstall = snapshot.elements.any {
            it.label.equals("Uninstall", ignoreCase = true) || it.label.contains("हटाएं")
        }
        if (hasOpenBtn != null && (didInstallOrWait || hasUninstall) && !wasRecentlyClicked(hasOpenBtn, previousSteps)) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = hasOpenBtn.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "ऐप इंस्टॉल हो गया! अब इसे खोल रही हूँ"
            )
        }

        val installBtn = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT).trim()
            el.clickable && (l == "install" || l == "इंस्टॉल करें" || l == "update") &&
                !wasRecentlyClicked(el, previousSteps)
        }
        if (installBtn != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = installBtn.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "Play Store से ऐप इंस्टॉल कर रही हूँ"
            )
        }

        val appQuery = extractMissingAppHintFromGoal(goal)
        if (!appQuery.isNullOrBlank()) {
            val alreadyTypedApp = previousSteps.any {
                it.contains("TYPE") && it.contains(appQuery, ignoreCase = true)
            }
            val editBox = snapshot.elements.firstOrNull { it.editable }
            if (editBox != null && !alreadyTypedApp) {
                return PlannedUiStep(
                    action = PlannedUiActionType.TYPE,
                    targetIndex = editBox.index,
                    inputText = appQuery,
                    submitSearch = true,
                    statusHindi = "Play Store में \"$appQuery\" खोज रही हूँ"
                )
            }

            val resultCard = snapshot.elements.firstOrNull { el ->
                val l = el.label.lowercase(Locale.ROOT)
                el.clickable && !el.editable &&
                    l.contains(appQuery.lowercase(Locale.ROOT)) &&
                    !l.contains("search") &&
                    !wasRecentlyClicked(el, previousSteps)
            }
            if (resultCard != null) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = resultCard.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "\"$appQuery\" ऐप पेज खोल रही हूँ"
                )
            }

            val storeSearchBtn = snapshot.elements.firstOrNull { el ->
                val l = el.label.lowercase(Locale.ROOT)
                val id = el.viewId.lowercase(Locale.ROOT)
                el.clickable && (l.contains("search") || id.contains("search")) &&
                    !wasRecentlyClicked(el, previousSteps)
            }
            if (storeSearchBtn != null && !alreadyTypedApp) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = storeSearchBtn.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "Play Store सर्च बार खोल रही हूँ"
                )
            }
        }

        return null
    }

    private fun extractMissingAppHintFromGoal(goal: String): String? {
        val singleQuoted = Regex("'([^']{2,40})'").find(goal)?.groupValues?.getOrNull(1)?.trim()
        if (!singleQuoted.isNullOrBlank() && !singleQuoted.equals("Play Store", ignoreCase = true)) {
            return singleQuoted
        }
        val doubleQuoted = Regex("\"([^\"]{2,40})\"").find(goal)?.groupValues?.getOrNull(1)?.trim()
        if (!doubleQuoted.isNullOrBlank() && !doubleQuoted.equals("Play Store", ignoreCase = true)) {
            return doubleQuoted
        }
        val appAliases = listOf(
            "whatsapp" to "WhatsApp",
            "व्हाट्सऐप" to "WhatsApp",
            "telegram" to "Telegram",
            "टेलीग्राम" to "Telegram",
            "instagram" to "Instagram",
            "इंस्टाग्राम" to "Instagram",
            "spotify" to "Spotify",
            "chrome" to "Chrome",
            "youtube" to "YouTube",
            "snapchat" to "Snapchat",
            "facebook" to "Facebook",
            "amazon" to "Amazon",
            "अमेज़न" to "Amazon",
            "flipkart" to "Flipkart",
            "फ्लिपकार्ट" to "Flipkart",
            "zomato" to "Zomato",
            "ज़ोमैटो" to "Zomato",
            "swiggy" to "Swiggy",
            "स्विगी" to "Swiggy",
            "paytm" to "Paytm",
            "पेटीएम" to "Paytm",
            "phonepe" to "PhonePe",
            "फोनपे" to "PhonePe",
            "twitter" to "X",
            "ट्विटर" to "X",
            "uber" to "Uber",
            "ola" to "Ola",
            "ओला" to "Ola",
            "meesho" to "Meesho",
            "मीशो" to "Meesho",
            "hotstar" to "JioHotstar",
            "हॉटस्टार" to "JioHotstar",
            "netflix" to "Netflix",
            "नेटफ्लिक्स" to "Netflix",
            "truecaller" to "Truecaller",
            "ट्रूकॉलर" to "Truecaller",
            "linkedin" to "LinkedIn",
            "लिंक्डइन" to "LinkedIn"
        )
        val lower = goal.lowercase(Locale.ROOT)
        return appAliases.firstOrNull { (k, _) -> lower.contains(k) }?.second
    }

    private enum class SystemToggleKind(
        val matchLabels: List<String>,
        val navHints: List<String>,
        val searchTerm: String,
        val hindiName: String
    ) {
        MOBILE_DATA(
            matchLabels = listOf("mobile data", "cellular data", "मोबाइल डेटा", "mobile_data", "mobiledata", "internet_data"),
            navHints = listOf(
                "sim cards & mobile networks", "sim cards and mobile networks",
                "sim card & mobile data", "sim cards & mobile data", "sim & mobile data",
                "sim and mobile data", "sim manager", "sim management", "sim card", "sims",
                "mobile network", "mobile networks", "mobile data", "cellular",
                "network & internet", "network and internet", "connections", "data usage", "internet",
                "सिम कार्ड", "सिम प्रबंधक", "मोबाइल नेटवर्क", "मोबाइल डेटा",
                "नेटवर्क और इंटरनेट", "कनेक्शन", "इंटरनेट"
            ),
            searchTerm = "Mobile data",
            hindiName = "मोबाइल डेटा"
        ),
        WIFI(
            matchLabels = listOf("wi-fi", "wifi", "wlan", "वाई-फ़ाई", "वाईफाई"),
            navHints = listOf("wi-fi", "wifi", "wlan", "network & internet", "connections", "internet", "नेटवर्क", "वाई-फ़ाई"),
            searchTerm = "Wi-Fi",
            hindiName = "Wi-Fi"
        ),
        BLUETOOTH(
            matchLabels = listOf("bluetooth", "ब्लूटूथ"),
            navHints = listOf("bluetooth", "connected devices", "connections", "ब्लूटूथ", "कनेक्ट किए गए डिवाइस"),
            searchTerm = "Bluetooth",
            hindiName = "Bluetooth"
        ),
        AIRPLANE(
            matchLabels = listOf("airplane mode", "aeroplane mode", "flight mode", "फ्लाइट मोड", "एयरप्लेन"),
            navHints = listOf("airplane mode", "aeroplane mode", "network & internet", "connections", "फ्लाइट मोड"),
            searchTerm = "Airplane mode",
            hindiName = "फ्लाइट मोड"
        ),
        HOTSPOT(
            matchLabels = listOf("hotspot", "portable hotspot", "wi-fi hotspot", "personal hotspot", "हॉटस्पॉट"),
            navHints = listOf("hotspot & tethering", "mobile hotspot", "portable hotspot", "network & internet", "connections", "हॉटस्पॉट"),
            searchTerm = "Hotspot",
            hindiName = "हॉटस्पॉट"
        ),
        DARK_MODE(
            matchLabels = listOf("dark theme", "dark mode", "डार्क मोड", "डार्क थीम"),
            navHints = listOf("display", "display & brightness", "dark theme", "dark mode", "डिस्प्ले", "डार्क"),
            searchTerm = "Dark theme",
            hindiName = "डार्क मोड"
        )
    }

    private data class ToggleGoal(val kind: SystemToggleKind, val desiredState: Boolean?)

    private fun detectToggleGoal(lowerGoal: String): ToggleGoal? {
        val kind = when {
            listOf(
                "mobile data", "network data", "internet data", "cellular data",
                "मोबाइल डेटा", "नेटवर्क डेटा", "इंटरनेट डेटा",
                "डेटा बंद", "डेटा चालू", "नेट बंद", "नेट चालू", "data off", "data on"
            ).any { lowerGoal.contains(it) } -> SystemToggleKind.MOBILE_DATA
            listOf("wi-fi", "wifi", "वाईफाई", "वाई-फ़ाई").any { lowerGoal.contains(it) } -> SystemToggleKind.WIFI
            listOf("bluetooth", "ब्लूटूथ").any { lowerGoal.contains(it) } -> SystemToggleKind.BLUETOOTH
            listOf("airplane", "aeroplane", "flight mode", "एयरप्लेन", "फ्लाइट मोड").any { lowerGoal.contains(it) } -> SystemToggleKind.AIRPLANE
            listOf("hotspot", "हॉटस्पॉट").any { lowerGoal.contains(it) } -> SystemToggleKind.HOTSPOT
            listOf("dark mode", "dark theme", "डार्क मोड", "डार्क थीम").any { lowerGoal.contains(it) } -> SystemToggleKind.DARK_MODE
            else -> return null
        }

        val wantsOff = listOf("off", "ऑफ", "ऑफ़", "बंद", "disable", "turn off", "band", "hata")
            .any { lowerGoal.contains(it) }
        val wantsOn = listOf(" on", "ऑन", "चालू", "enable", "turn on", "chalu", "karo on")
            .any { lowerGoal.contains(it) } || lowerGoal.startsWith("on ")

        val desired = when {
            wantsOff -> false
            wantsOn -> true
            else -> null
        }
        return ToggleGoal(kind, desired)
    }

    private fun planSystemToggleStep(
        toggleGoal: ToggleGoal,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>
    ): PlannedUiStep {
        val kind = toggleGoal.kind
        val desired = toggleGoal.desiredState

        val confirmWord = if (desired == false) {
            snapshot.elements.firstOrNull { el ->
                val l = el.label.lowercase(Locale.ROOT).trim()
                el.clickable && (
                    l == "turn off" || l == "off" || l == "disable" || l == "ok" ||
                        l == "confirm" || l == "yes" || l == "बंद करें" || l == "ठीक है" || l == "हाँ"
                    ) && !wasRecentlyClicked(el, previousSteps)
            }
        } else if (desired == true) {
            snapshot.elements.firstOrNull { el ->
                val l = el.label.lowercase(Locale.ROOT).trim()
                el.clickable && (
                    l == "turn on" || l == "on" || l == "enable" || l == "ok" ||
                        l == "confirm" || l == "yes" || l == "चालू करें" || l == "ठीक है" || l == "हाँ"
                    ) && !wasRecentlyClicked(el, previousSteps)
            }
        } else {
            null
        }
        if (confirmWord != null && previousSteps.any { it.contains("CLICK") }) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = confirmWord.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "${kind.hindiName} बदलाव की पुष्टि कर रही हूँ"
            )
        }

        val toggleNode = snapshot.elements.firstOrNull { el ->
            val label = el.label.lowercase(Locale.ROOT)
            val id = el.viewId.lowercase(Locale.ROOT)
            val matchesName = kind.matchLabels.any { kw ->
                label.contains(kw) || id.contains(kw.replace(" ", "_").replace("-", ""))
            }
            val isSwitchLike = el.checkable ||
                el.className.contains("Switch", ignoreCase = true) ||
                el.className.contains("Toggle", ignoreCase = true) ||
                el.stateDescription.isNotBlank() ||
                (snapshot.packageName == "com.android.systemui" && el.clickable)
            matchesName && isSwitchLike
        }

        if (toggleNode != null) {
            val currentChecked = toggleNode.checked
            val clickedBefore = previousSteps.any { it.contains("CLICK [${toggleNode.index}]") }
            if (desired == null) {
                return if (clickedBefore) {
                    PlannedUiStep(
                        action = PlannedUiActionType.DONE,
                        targetIndex = null,
                        inputText = "",
                        submitSearch = false,
                        statusHindi = "${kind.hindiName} अपडेट हो गया"
                    )
                } else {
                    PlannedUiStep(
                        action = PlannedUiActionType.CLICK,
                        targetIndex = toggleNode.index,
                        inputText = "",
                        submitSearch = false,
                        statusHindi = "${kind.hindiName} टॉगल कर रही हूँ"
                    )
                }
            }

            if (currentChecked == desired) {
                return PlannedUiStep(
                    action = PlannedUiActionType.DONE,
                    targetIndex = null,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = if (desired) "${kind.hindiName} चालू होने की पुष्टि हो गई" else "${kind.hindiName} बंद होने की पुष्टि हो गई"
                )
            }

            if (!clickedBefore) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = toggleNode.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = if (desired) "${kind.hindiName} चालू कर रही हूँ" else "${kind.hindiName} बंद कर रही हूँ"
                )
            }
        }

        if (kind == SystemToggleKind.MOBILE_DATA) {
            val simDetails = snapshot.elements.firstOrNull { el ->
                val label = el.label.lowercase(Locale.ROOT)
                val id = el.viewId.lowercase(Locale.ROOT)
                el.clickable && !wasRecentlyClicked(el, previousSteps) && (
                    id.contains("settings_button") ||
                        label.contains("sim 1") ||
                        label.contains("sim1") ||
                        label.contains("jio") ||
                        label.contains("airtel") ||
                        label.contains("vi ") ||
                        label.contains("bsnl")
                    )
            }
            if (simDetails != null) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = simDetails.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "SIM नेटवर्क विकल्प खोल रही हूँ"
                )
            }
        }

        val navTarget = snapshot.elements
            .asSequence()
            .filter { el -> el.clickable && !wasRecentlyClicked(el, previousSteps) }
            .map { el ->
                val label = el.label.lowercase(Locale.ROOT)
                val id = el.viewId.lowercase(Locale.ROOT)
                val score = kind.navHints.mapIndexedNotNull { index, hint ->
                    when {
                        label.contains(hint) -> 120 - index
                        id.contains(hint.replace(" ", "_")) -> 85 - index
                        else -> null
                    }
                }.maxOrNull() ?: 0
                el to score
            }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first

        if (navTarget != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = navTarget.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "${navTarget.label} खोल रही हूँ"
            )
        }

        val searchField = snapshot.elements.firstOrNull { el ->
            val label = el.label.lowercase(Locale.ROOT)
            val id = el.viewId.lowercase(Locale.ROOT)
            el.editable ||
                label.contains("search settings") ||
                label.contains("सेटिंग खोजें") ||
                (id.contains("search") && (el.clickable || el.editable))
        }
        val searchAlreadyTyped = previousSteps.any { it.contains("TYPE") && it.contains(kind.searchTerm) }
        if (searchField != null && !searchAlreadyTyped) {
            return PlannedUiStep(
                action = PlannedUiActionType.TYPE,
                targetIndex = searchField.index,
                inputText = kind.searchTerm,
                submitSearch = true,
                statusHindi = "सेटिंग्स में ${kind.searchTerm} खोज रही हूँ"
            )
        }

        val scrollCount = previousSteps.count { it.contains("SCROLL_DOWN") }
        val scrollStuck = wasActionRepeatedWithoutChange("SCROLL_DOWN", previousSteps)
        if (scrollCount < 4 && !scrollStuck) {
            return PlannedUiStep(
                action = PlannedUiActionType.SCROLL_DOWN,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "${kind.hindiName} ढूंढने के लिए स्क्रीन नीचे स्क्रॉल कर रही हूँ"
            )
        }

        val quickSettingsTried = previousSteps.any { it.contains("OPEN_QUICK_SETTINGS") }
        if (!quickSettingsTried && snapshot.packageName != "com.android.systemui") {
            return PlannedUiStep(
                action = PlannedUiActionType.OPEN_QUICK_SETTINGS,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "त्वरित सेटिंग्स (Quick Settings) पैनल खोलकर रास्ता देख रही हूँ"
            )
        }

        return PlannedUiStep(
            action = PlannedUiActionType.BACK,
            targetIndex = null,
            inputText = "",
            submitSearch = false,
            statusHindi = "${kind.hindiName} के लिए दूसरा रास्ता देखने पीछे जा रही हूँ"
        )
    }

    /**
     * When the direct option is not visible yet and AI fallback wasn't decisive,
     * actively explores alternative paths visible on screen (semantic match -> search bar ->
     * menu/more options -> unexhausted scroll -> Back / Quick Settings / Home) instead of halting.
     */
    internal fun exploreAlternativeStep(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>,
        installedApps: List<String> = emptyList()
    ): PlannedUiStep {
        val goalTokens = goal.lowercase(Locale.ROOT)
            .split(Regex("[\\s,.;:!?\"'()]+"))
            .filter { it.length >= 3 }
            .filterNot { it in STOP_WORDS }

        if (goalTokens.isNotEmpty()) {
            val bestElement = snapshot.elements
                .asSequence()
                .filter { !wasRecentlyClicked(it, previousSteps) && (it.clickable || it.editable || it.label.isNotBlank()) }
                .map { el ->
                    val haystack = "${el.label} ${el.viewId}".lowercase(Locale.ROOT)
                    val hits = goalTokens.count { token -> haystack.contains(token) }
                    val bonus = if (el.clickable || el.editable) 1 else 0
                    el to (hits * 10 + bonus)
                }
                .filter { it.second >= 10 }
                .maxByOrNull { it.second }
                ?.first

            if (bestElement != null) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = bestElement.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "\"${bestElement.label.ifBlank { "विकल्प" }}\" खोलकर आगे बढ़ रही हूँ"
                )
            }
        }

        // Try typing or opening an unclicked Search option on the current screen
        val unclickedSearch = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT)
            val id = el.viewId.lowercase(Locale.ROOT)
            (el.editable || el.clickable) &&
                (l.contains("search") || l.contains("खोज") || id.contains("search")) &&
                !wasRecentlyClicked(el, previousSteps)
        }
        if (unclickedSearch != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = unclickedSearch.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "सर्च विकल्प से रास्ता ढूंढ रही हूँ"
            )
        }

        // Scroll down further if screen hasn't stopped changing yet
        val scrollDownCount = previousSteps.count { it.contains("SCROLL_DOWN") }
        val scrollDownStuck = wasActionRepeatedWithoutChange("SCROLL_DOWN", previousSteps)
        val hasScrollable = snapshot.elements.any { it.scrollable }
        if (scrollDownCount < 4 && !scrollDownStuck && (hasScrollable || snapshot.elements.size >= 6)) {
            return PlannedUiStep(
                action = PlannedUiActionType.SCROLL_DOWN,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "बाकी विकल्प देखने के लिए नीचे स्क्रॉल कर रही हूँ"
            )
        }

        // Try clicking an unvisited navigation / menu / settings / more options button
        val navExplorationHints = listOf(
            "more", "menu", "options", "settings", "सेटिंग", "अधिक", "मेनू",
            "more options", "drawer", "navigation", "network", "connections", "advanced", "next", "continue"
        )
        val exploreButton = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT)
            val id = el.viewId.lowercase(Locale.ROOT)
            el.clickable && !wasRecentlyClicked(el, previousSteps) &&
                navExplorationHints.any { hint -> l.contains(hint) || id.contains(hint) }
        }
        if (exploreButton != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = exploreButton.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "\"${exploreButton.label.ifBlank { "मेनू" }}\" में आगे का रास्ता देख रही हूँ"
            )
        }

        // If recent steps got stuck on same screen, step BACK or go HOME to try an alternate path
        val recentBacked = previousSteps.takeLast(2).any { it.contains("BACK") }
        if (!recentBacked) {
            return PlannedUiStep(
                action = PlannedUiActionType.BACK,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "इस स्क्रीन पर रास्ता नहीं दिखा, पीछे जाकर दूसरा विकल्प देख रही हूँ"
            )
        }

        val matchingApp = installedApps.firstOrNull { label ->
            label.length >= 3 && goal.lowercase(Locale.ROOT).contains(label.lowercase(Locale.ROOT))
        }
        if (matchingApp != null && previousSteps.none { it.contains("OPEN_APP \"$matchingApp\"") }) {
            return PlannedUiStep(
                action = PlannedUiActionType.OPEN_APP,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "$matchingApp ऐप खोलकर फिर से कोशिश कर रही हूँ",
                appName = matchingApp
            )
        }

        return PlannedUiStep(
            action = PlannedUiActionType.GO_HOME,
            targetIndex = null,
            inputText = "",
            submitSearch = false,
            statusHindi = "होम स्क्रीन से नया रास्ता आज़मा रही हूँ"
        )
    }

    private fun wasRecentlyClicked(el: UiNodeSummary, previousSteps: List<String>): Boolean {
        val labelPart = el.label.take(30)
        return previousSteps.any { step ->
            step.contains("CLICK [${el.index}]") ||
                (labelPart.isNotBlank() && step.contains("CLICK") && step.contains("\"$labelPart"))
        }
    }

    private fun extractSearchQueryFromGoal(goal: String): String? {
        val cleaned = goal.trim()
        val quoted = Regex("\"([^\"]+)\"").find(cleaned)?.groupValues?.getOrNull(1)?.trim()
        if (!quoted.isNullOrBlank()) return quoted

        val patterns = listOf(
            Regex("(?:और|aur|and|then)?\\s*(.+?)\\s*(?:सर्च करो|सर्च करें|सर्च|खोजो|खोजें|search karo|search kro|search kar|search)", RegexOption.IGNORE_CASE),
            Regex("(?:search for|search)\\s+(.+)", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val match = p.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
            if (!match.isNullOrBlank()) {
                return match
                    .replace(Regex("^(browser|chrome|youtube|google|play store)\\s*(kh[ou]l(?:kar|o|ke)?|open|me|mein|par|pe)\\s*", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private companion object {
        const val TAG = "NivaUiActionPlanner"
        val STOP_WORDS = setOf(
            "the", "and", "for", "with", "into", "from", "that", "this", "karo", "kro",
            "kar", "kholo", "open", "click", "tap", "band", "chalu", "turn", "mein", "par"
        )
    }
}
