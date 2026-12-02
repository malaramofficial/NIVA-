package com.example.control

import android.util.Log
import com.example.data.remote.GeminiRestClient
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
 * Inspects the live screen UI tree and decides the next cursor step for multi-step goals
 * (e.g. opening Browser -> Search box -> Type query -> Submit, or Clock -> Alarm -> Save).
 * Uses direct Gemini REST API when configured, with an on-device UI heuristic engine that
 * works completely without Firebase or external API keys.
 */
class NivaUiActionPlanner(
    private val geminiClient: GeminiRestClient = GeminiRestClient()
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
        previousSteps: List<String>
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

        if (geminiClient.isConfigured) {
            try {
                val prompt = buildString {
                    appendLine("You are NIVA's Android UI Cursor Agent controlling the screen step-by-step.")
                    appendLine("User goal: \"$goal\"")
                    if (previousSteps.isNotEmpty()) {
                        appendLine("Steps already taken:")
                        previousSteps.takeLast(6).forEach { appendLine("- $it") }
                    }
                    appendLine()
                    appendLine(snapshot.toCompactPromptText())
                    appendLine()
                    appendLine("Rules:")
                    appendLine("1. Choose CLICK with targetIndex to tap a button, tab, icon, search bar placeholder, suggestion row, hour/minute, AM/PM, OK, Save.")
                    appendLine("2. Choose TYPE with targetIndex of an editable field (or tappable search box) + inputText when typing or searching. Set submitSearch=true when searching.")
                    appendLine("3. In browsers (like Chrome), if a welcome/onboarding/sign-in/consent dialog appears ('Accept & continue', 'Use without an account', 'No thanks', 'Got it', 'Allow'), CLICK to dismiss it first.")
                    appendLine("4. In browsers or apps, if you see a search box ('Search or type URL', 'url_bar', 'search_box_text', 'Search'), TYPE into it with submitSearch=true (or CLICK it first if not editable). After typing, if search results haven't loaded yet and a suggestion or Go/Search button is shown, CLICK that suggestion/button.")
                    appendLine("5. Choose SCROLL_DOWN or SCROLL_UP if the target item isn't visible yet.")
                    appendLine("6. Choose WAIT if an app is still loading / transitioning.")
                    appendLine("7. Choose DONE only AFTER the goal is visibly completed on screen (e.g., search results loaded, alarm saved, target opened).")
                    appendLine("8. Never repeat the exact same failed click twice in a row.")
                }

                val json = withTimeout(15_000L) {
                    geminiClient.generateJson(prompt = prompt, responseSchema = plannerSchema).getOrThrow()
                }
                val actionName = json.optString("action", "WAIT")
                val action = PlannedUiActionType.entries.firstOrNull { it.name == actionName }
                    ?: PlannedUiActionType.WAIT
                val idx = if (json.isNull("targetIndex")) null else json.optInt("targetIndex", -1).takeIf { it >= 0 }
                val input = json.optString("inputText", "").trim()
                val submit = json.optBoolean("submitSearch", false)
                val status = json.optString("statusHindi", "कदम पूरा कर रही हूँ").trim()

                return PlannedUiStep(
                    action = action,
                    targetIndex = idx,
                    inputText = input,
                    submitSearch = submit,
                    statusHindi = status
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gemini REST UI planner failed, using local heuristic fallback", e)
            }
        }

        return localHeuristicFallback(goal, snapshot, previousSteps)
    }

    private fun localHeuristicFallback(
        goal: String,
        snapshot: ScreenSnapshot,
        previousSteps: List<String>
    ): PlannedUiStep {
        val onboardingButton = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT)
            el.clickable && (
                l.contains("use without an account") ||
                    l.contains("accept & continue") ||
                    l.contains("no thanks") ||
                    l.contains("got it") ||
                    l == "skip" ||
                    l == "allow" ||
                    l == "continue"
                )
        }
        if (onboardingButton != null) {
            return PlannedUiStep(
                action = PlannedUiActionType.CLICK,
                targetIndex = onboardingButton.index,
                inputText = "",
                submitSearch = false,
                statusHindi = "शुरुआती स्क्रीन आगे बढ़ा रही हूँ"
            )
        }

        val lowerGoal = goal.lowercase(Locale.ROOT)

        // Clock / Alarm step heuristics
        if (lowerGoal.contains("alarm") || lowerGoal.contains("अलार्म")) {
            val saveOrOk = snapshot.elements.firstOrNull { el ->
                val l = el.label.lowercase(Locale.ROOT)
                el.clickable && (l == "ok" || l == "save" || l == "done" || l.contains("सेव"))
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
                el.clickable && (l.contains("add alarm") || id.contains("fab") || l == "add")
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

        val alreadyTyped = previousSteps.any { it.contains("TYPE ") && it.contains("-> true") }
        val searchQuery = extractSearchQueryFromGoal(goal)

        if (!searchQuery.isNullOrBlank()) {
            if (alreadyTyped) {
                val suggestionOrGo = snapshot.elements.firstOrNull { el ->
                    val id = el.viewId.lowercase(Locale.ROOT)
                    val label = el.label.lowercase(Locale.ROOT)
                    el.clickable && (
                        id.contains("line_1") ||
                            id.contains("suggestion") ||
                            id.contains("search_button") ||
                            id.contains("go") ||
                            label.contains(searchQuery.lowercase(Locale.ROOT))
                        )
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
                    label.contains("search or type") ||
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
                el.clickable && (label.contains("search") || label.contains("खोज") || id.contains("search"))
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

        // Direct click matching against words in the goal
        val clickableMatch = snapshot.elements.firstOrNull { el ->
            val l = el.label.lowercase(Locale.ROOT).trim()
            l.length >= 2 && el.clickable && lowerGoal.contains(l) &&
                previousSteps.none { it.contains("CLICK [${el.index}]") }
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

        return PlannedUiStep(
            action = PlannedUiActionType.FAILED,
            targetIndex = null,
            inputText = "",
            submitSearch = false,
            statusHindi = "स्क्रीन पर उपयुक्त विकल्प नहीं मिला"
        )
    }

    private fun extractSearchQueryFromGoal(goal: String): String? {
        val cleaned = goal.trim()
        val quoted = Regex("\"([^\"]+)\"").find(cleaned)?.groupValues?.getOrNull(1)?.trim()
        if (!quoted.isNullOrBlank()) return quoted

        val patterns = listOf(
            Regex("(?:और|aur|and|then)?\\s*(.+?)\\s*(?:सर्च करो|सर्च करें|सर्च|search karo|search kro|search kar|search)", RegexOption.IGNORE_CASE),
            Regex("(?:search for|search)\\s+(.+)", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val match = p.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
            if (!match.isNullOrBlank()) {
                return match
                    .replace(Regex("^(browser|chrome|youtube|google)\\s*(kh[ou]l(?:kar|o|ke)?|open|me|mein|par|pe)\\s*", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private companion object {
        const val TAG = "NivaUiActionPlanner"
    }
}
