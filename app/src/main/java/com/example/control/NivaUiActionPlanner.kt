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
    SCROLL_DOWN,
    SCROLL_UP,
    BACK,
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
    val statusHindi: String
)

/**
 * Inspects the live device screen UI tree (never NIVA's own UI) and decides the next cursor step.
 * Uses fast deterministic local heuristics for known UI patterns (toggles, search bars, alarms,
 * dialogs), plus the active AI Engine (Gemini Direct API or n8n Webhook) for general multi-app tasks.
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
                    put(
                        "action",
                        JSONObject()
                            .put("type", "STRING")
                            .put("enum", JSONArray(PlannedUiActionType.entries.map { it.name }))
                    )
                    put("targetIndex", JSONObject().put("type", "INTEGER").put("nullable", true))
                    put("inputText", JSONObject().put("type", "STRING").put("nullable", true))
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

        // 1. Try high-confidence deterministic step first (fast & works offline)
        val deterministic = tryDeterministicStep(goal, snapshot, previousSteps)
        if (deterministic != null) {
            return deterministic
        }

        // 2. Ask configured AI Engine (Gemini or n8n Webhook) to inspect the live screen tree
        val aiPrompt = buildAiPlannerPrompt(goal, snapshot, previousSteps)
        val aiDecision = askAiForNextStep(
            prompt = aiPrompt,
            aiEngineMode = aiEngineMode,
            webhookUrl = webhookUrl,
            sessionId = sessionId
        )
        if (aiDecision != null && aiDecision.action != PlannedUiActionType.FAILED) {
            return aiDecision
        }

        // 3. Recovery fallback: explore screen via scroll or token matching before failing
        return recoveryFallback(goal, snapshot, previousSteps)
    }

    private suspend fun askAiForNextStep(
        prompt: String,
        aiEngineMode: AiEngineMode,
        webhookUrl: String,
        sessionId: String
    ): PlannedUiStep? {
        if (aiEngineMode != AiEngineMode.N8N_WEBHOOK && geminiClient.isConfigured) {
            askGeminiStep(prompt)?.let { return it }
        }
        if (aiEngineMode != AiEngineMode.GEMINI && webhookUrl.isNotBlank()) {
            askWebhookStep(prompt, webhookUrl, sessionId)?.let { return it }
        }
        if (geminiClient.isConfigured) {
            askGeminiStep(prompt)?.let { return it }
        }
        return null
    }

    private suspend fun askGeminiStep(prompt: String): PlannedUiStep? {
        return try {
            val json = withTimeout(14_000L) {
                geminiClient.generateJson(prompt = prompt, responseSchema = plannerSchema).getOrThrow()
            }
            parseStepJson(json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini UI planner failed: ${e.localizedMessage}")
            null
        }
    }

    private suspend fun askWebhookStep(
        prompt: String,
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
                    localTime = ""
                ).getOrThrow()
            }
            val jsonObj = extractJsonObjectFromText(rawReply) ?: return null
            parseStepJson(jsonObj)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "n8n UI planner failed: ${e.localizedMessage}")
            null
        }
    }

    private fun parseStepJson(json: JSONObject): PlannedUiStep? {
        val actionName = json.optString("action", "").trim().uppercase(Locale.ROOT)
        val action = PlannedUiActionType.entries.firstOrNull { it.name == actionName } ?: return null
        val idx = if (!json.has("targetIndex") || json.isNull("targetIndex")) {
            null
        } else {
            json.optInt("targetIndex", -1).takeIf { it >= 0 }
        }
        val input = json.optString("inputText", "").trim()
        val submit = json.optBoolean("submitSearch", false)
        val status = json.optString("statusHindi", "अगला कदम कर रही हूँ").trim()
            .ifEmpty { "अगला कदम कर रही हूँ" }

        return PlannedUiStep(
            action = action,
            targetIndex = idx,
            inputText = input,
            submitSearch = submit,
            statusHindi = status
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
        previousSteps: List<String>
    ): String = buildString {
        appendLine("You are NIVA's Android UI Cursor Agent controlling the REAL device screen step-by-step.")
        appendLine("Return ONLY a strict JSON object with keys: action, targetIndex, inputText, submitSearch, statusHindi.")
        appendLine("Valid actions: CLICK, TYPE, SCROLL_DOWN, SCROLL_UP, BACK, OPEN_QUICK_SETTINGS, WAIT, DONE, FAILED.")
        appendLine("User goal: \"$goal\"")
        if (previousSteps.isNotEmpty()) {
            appendLine("Previous steps already taken:")
            previousSteps.takeLast(8).forEach { appendLine("- $it") }
        }
        appendLine()
        appendLine(snapshot.toCompactPromptText())
        appendLine()
        appendLine("Rules:")
        appendLine("1. Choose CLICK with targetIndex to tap buttons, settings rows, toggles/switches, links, search results, tabs, or confirmation dialogs.")
        appendLine("2. Choose TYPE with targetIndex of an editable field (or tappable search box) + inputText when typing or searching. Set submitSearch=true when searching.")
        appendLine("3. Dismiss welcome/consent/permission dialogs ('Accept & continue', 'Use without an account', 'No thanks', 'Allow', 'While using the app') first.")
        appendLine("4. If a target toggle/item isn't visible yet on a scrollable screen, use SCROLL_DOWN.")
        appendLine("5. For connectivity/system toggles (Mobile data, Wi-Fi, Bluetooth, Dark mode, Airplane mode), check checkable/checked/state first; use OPEN_QUICK_SETTINGS if Settings navigation doesn't show it.")
        appendLine("6. Never repeat a CLICK on the exact same label & index that just failed or didn't change the screen.")
        appendLine("7. Choose DONE ONLY after the requested goal is clearly completed on screen.")
        appendLine("8. Write statusHindi in short natural Hindi describing this action.")
    }

    private fun tryDeterministicStep(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>
    ): PlannedUiStep? {
        val lowerGoal = goal.lowercase(Locale.ROOT)

        // 1. Dismiss browser/app onboarding & permission popups
        val onboardingButton = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT)
            el.clickable && (
                l.contains("use without an account") ||
                    l.contains("accept & continue") ||
                    l.contains("no thanks") ||
                    l.contains("got it") ||
                    l.contains("while using the app") ||
                    l.contains("only this time") ||
                    l == "skip" ||
                    l == "allow" ||
                    l == "not now" ||
                    l == "continue"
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
            listOf("mobile data", "network data", "internet data", "cellular data", "मोबाइल डेटा", "नेटवर्क डेटा", "इंटरनेट डेटा", "डेटा बंद", "डेटा चालू", "data off", "data on")
                .any { lowerGoal.contains(it) } -> SystemToggleKind.MOBILE_DATA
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

        // A. Handle system confirmation dialogs after clicking a toggle ("Turn off mobile data?" -> "Turn off" / "OK")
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

        // B. Look for the actual toggle switch / checkable row (or Quick Settings tile!)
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

        // C. Special case: On Stock Android / Pixel "Internet" panel, carrier row (Jio/Airtel/SIM) or gear icon leads to Mobile data switch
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

        // D. Navigate Settings hierarchy using semantic label scoring, skipping already-clicked rows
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

        // E. Use Settings Search bar if visible and not yet searched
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

        // F. Scroll down to find off-screen toggle/menu rows
        val scrollCount = previousSteps.count { it.contains("SCROLL_DOWN") }
        if (scrollCount < 2) {
            return PlannedUiStep(
                action = PlannedUiActionType.SCROLL_DOWN,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "${kind.hindiName} ढूंढने के लिए स्क्रीन नीचे स्क्रॉल कर रही हूँ"
            )
        }

        // G. Open Android Quick Settings panel as reliable universal fallback for connectivity toggles
        val quickSettingsTried = previousSteps.any { it.contains("OPEN_QUICK_SETTINGS") }
        if (!quickSettingsTried && snapshot.packageName != "com.android.systemui") {
            return PlannedUiStep(
                action = PlannedUiActionType.OPEN_QUICK_SETTINGS,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "त्वरित सेटिंग्स (Quick Settings) पैनल खोल रही हूँ"
            )
        }

        return PlannedUiStep(
            action = PlannedUiActionType.FAILED,
            targetIndex = null,
            inputText = "",
            submitSearch = false,
            statusHindi = "${kind.hindiName} का स्विच स्क्रीन पर नहीं मिला"
        )
    }

    private fun recoveryFallback(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>
    ): PlannedUiStep {
        val goalTokens = goal.lowercase(Locale.ROOT)
            .split(Regex("[\\s,.;:!?\"'()]+"))
            .filter { it.length >= 3 }
            .filterNot { it in STOP_WORDS }

        if (goalTokens.isNotEmpty()) {
            val bestElement = snapshot.elements
                .asSequence()
                .filter { (it.clickable || it.editable) && !wasRecentlyClicked(it, previousSteps) }
                .map { el ->
                    val haystack = "${el.label} ${el.viewId}".lowercase(Locale.ROOT)
                    val hits = goalTokens.count { token -> haystack.contains(token) }
                    el to hits
                }
                .filter { it.second > 0 }
                .maxByOrNull { it.second }
                ?.first

            if (bestElement != null) {
                return PlannedUiStep(
                    action = PlannedUiActionType.CLICK,
                    targetIndex = bestElement.index,
                    inputText = "",
                    submitSearch = false,
                    statusHindi = "\"${bestElement.label.ifBlank { "विकल्प" }}\" पर क्लिक कर रही हूँ"
                )
            }
        }

        val scrollDownCount = previousSteps.count { it.contains("SCROLL_DOWN") }
        val hasScrollable = snapshot.elements.any { it.scrollable }
        if (scrollDownCount < 2 && (hasScrollable || snapshot.elements.size >= 8)) {
            return PlannedUiStep(
                action = PlannedUiActionType.SCROLL_DOWN,
                targetIndex = null,
                inputText = "",
                submitSearch = false,
                statusHindi = "नीचे और विकल्प देख रही हूँ"
            )
        }

        return PlannedUiStep(
            action = PlannedUiActionType.FAILED,
            targetIndex = null,
            inputText = "",
            submitSearch = false,
            statusHindi = "स्क्रीन पर उपयुक्त विकल्प नहीं मिला"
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
