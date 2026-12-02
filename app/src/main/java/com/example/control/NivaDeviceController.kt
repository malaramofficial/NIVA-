package com.example.control

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import android.util.Log
import com.example.data.model.AiEngineMode
import com.example.data.remote.NivaContextTurn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

sealed interface DeviceCommand {
    data class SetAlarm(
        val hour24: Int,
        val minute: Int,
        val label: String,
        val rawCommand: String
    ) : DeviceCommand

    data class SetTimer(
        val seconds: Int,
        val label: String,
        val rawCommand: String
    ) : DeviceCommand

    data class OpenAppAndAct(
        val appQuery: String,
        val followUpGoal: String?,
        val rawCommand: String
    ) : DeviceCommand

    data class OpenSettingsScreen(
        val settingsAction: String,
        val titleHindi: String
    ) : DeviceCommand

    data class OpenSettingsAndAct(
        val settingsAction: String,
        val fallbackActions: List<String>,
        val titleHindi: String,
        val goal: String
    ) : DeviceCommand

    data class ClickOnScreen(val targetLabel: String) : DeviceCommand
    data class TypeTextOnScreen(val text: String) : DeviceCommand
    data class ScrollScreen(val down: Boolean) : DeviceCommand
    data class GlobalNav(val action: Int, val spokenSummary: String) : DeviceCommand
    data class DialNumber(val phoneNumber: String) : DeviceCommand
    data class AutonomousUiGoal(val goal: String) : DeviceCommand
}

data class DeviceExecutionResult(
    val handled: Boolean,
    val replyText: String,
    val needsAccessibilityPrompt: Boolean = false
)

class NivaDeviceController(
    private val context: Context,
    private val planner: NivaUiActionPlanner = NivaUiActionPlanner(),
    private val aiRouter: NivaAiCursorRouter = NivaAiCursorRouter()
) {
    private val appContext = context.applicationContext

    private val _isAutomating = MutableStateFlow(false)
    val isAutomating: StateFlow<Boolean> = _isAutomating.asStateFlow()

    private val _automationStatus = MutableStateFlow<String?>(null)
    val automationStatus: StateFlow<String?> = _automationStatus.asStateFlow()

    @Volatile
    private var stopRequested = false

    @Volatile
    private var activeAiEngineMode: AiEngineMode = AiEngineMode.N8N_WEBHOOK

    @Volatile
    private var activeWebhookUrl: String = ""

    @Volatile
    private var activeSessionId: String = ""

    fun updateAiConfig(mode: AiEngineMode, webhookUrl: String, sessionId: String) {
        activeAiEngineMode = mode
        activeWebhookUrl = webhookUrl.trim()
        activeSessionId = sessionId.trim()
    }

    fun requestStopAutomation() {
        stopRequested = true
        NivaAccessibilityService.activeService?.hideOverlayNow()
        _isAutomating.value = false
        _automationStatus.value = null
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
            .onFailure { Log.e(TAG, "Unable to open Accessibility settings", it) }
    }

    fun detectCommand(rawInput: String): DeviceCommand? = Companion.detectCommand(rawInput)

    suspend fun resolveWithAiCursor(
        userMessage: String,
        recentConversation: List<NivaContextTurn>
    ): AiCursorRoutingResult {
        val service = NivaAccessibilityService.activeService
        val externalScreen = service?.readScreenSnapshot(allowOwnPackage = false)
            ?.takeIf { it.elements.isNotEmpty() }
        return aiRouter.routeNaturalIntent(
            userMessage = userMessage,
            recentConversation = recentConversation,
            installedAppNames = getInstalledAppLabels(),
            currentScreen = externalScreen,
            cursorEnabled = service != null,
            aiEngineMode = activeAiEngineMode,
            webhookUrl = activeWebhookUrl,
            sessionId = activeSessionId
        )
    }

    suspend fun runCursorDemo(): Boolean {
        val service = NivaAccessibilityService.activeService ?: return false
        _isAutomating.value = true
        _automationStatus.value = "AI कर्सर परीक्षण चल रहा है…"
        return try {
            service.runCursorDemo()
            true
        } finally {
            _isAutomating.value = false
            _automationStatus.value = null
        }
    }

    fun getInstalledAppLabels(): List<String> {
        val pm = appContext.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrNull().orEmpty()
        return activities
            .asSequence()
            .filter { it.activityInfo.packageName != appContext.packageName }
            .mapNotNull { runCatching { it.loadLabel(pm).toString().trim() }.getOrNull() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .take(35)
            .toList()
    }

    fun currentScreenSummaryForAi(): String? {
        val snapshot = NivaAccessibilityService.activeService
            ?.readScreenSnapshot(allowOwnPackage = false)
            ?: return null
        if (snapshot.elements.isEmpty()) return null
        return snapshot.toCompactPromptText()
    }

    suspend fun executeCommand(command: DeviceCommand): DeviceExecutionResult {
        stopRequested = false
        _isAutomating.value = true
        return try {
            when (command) {
                is DeviceCommand.SetAlarm -> executeSetAlarm(command)
                is DeviceCommand.SetTimer -> executeSetTimer(command)
                is DeviceCommand.OpenAppAndAct -> executeOpenAppAndAct(command)
                is DeviceCommand.OpenSettingsScreen -> executeOpenSettings(command)
                is DeviceCommand.OpenSettingsAndAct -> executeOpenSettingsAndAct(command)
                is DeviceCommand.ClickOnScreen -> executeClickOnScreen(command)
                is DeviceCommand.TypeTextOnScreen -> executeTypeOnScreen(command)
                is DeviceCommand.ScrollScreen -> executeScroll(command)
                is DeviceCommand.GlobalNav -> executeGlobalNav(command)
                is DeviceCommand.DialNumber -> executeDialNumber(command)
                is DeviceCommand.AutonomousUiGoal -> executeAutonomousGoal(command.goal, maxSteps = DEFAULT_MAX_STEPS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Device command execution failed", e)
            DeviceExecutionResult(
                handled = true,
                replyText = "डिवाइस कंट्रोल करने में समस्या आई: ${e.localizedMessage ?: "अज्ञात त्रुटि"}"
            )
        } finally {
            _isAutomating.value = false
            _automationStatus.value = null
            NivaAccessibilityService.activeService?.scheduleOverlayHide(1_500L)
        }
    }

    private suspend fun executeSetAlarm(cmd: DeviceCommand.SetAlarm): DeviceExecutionResult {
        val formattedTime = formatTimeHindi(cmd.hour24, cmd.minute)
        val service = NivaAccessibilityService.activeService

        if (service != null) {
            _automationStatus.value = "घड़ी खोलकर $formattedTime का अलार्म लगा रही हूँ…"
            service.showOverlayStatus("घड़ी खोल रही हूँ ($formattedTime)…")

            val clockLaunched = launchInstalledApp("clock") || launchAction(AlarmClock.ACTION_SHOW_ALARMS)
            if (clockLaunched) {
                service.waitForTargetAppWindow(avoidPackage = appContext.packageName, maxWaitMs = 2_800L)
                runAutonomousGoalInternal(
                    service = service,
                    goal = "Clock app me Alarm tab par jao, Add (+) dabao, aur ${cmd.hour24}:${cmd.minute.toString().padStart(2, '0')} (24h) ka alarm set karke OK/Save dabao.",
                    maxSteps = 5
                )
            }

            val setIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, cmd.hour24)
                putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, cmd.label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val guaranteed = runCatching {
                appContext.startActivity(setIntent)
                true
            }.getOrDefault(false)

            return if (guaranteed || clockLaunched) {
                service.updateOverlayStatus("$formattedTime का अलार्म सेट!")
                DeviceExecutionResult(
                    handled = true,
                    replyText = "$formattedTime का अलार्म सेट कर दिया गया है।"
                )
            } else {
                DeviceExecutionResult(
                    handled = true,
                    replyText = "घड़ी ऐप नहीं मिल पाई। कृपया अपने फोन में Clock ऐप जांचें।"
                )
            }
        } else {
            val setIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, cmd.hour24)
                putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, cmd.label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching {
                appContext.startActivity(setIntent)
                true
            }.getOrDefault(false)

            return if (started) {
                DeviceExecutionResult(
                    handled = true,
                    replyText = "$formattedTime का अलार्म घड़ी में खोल दिया है। लाइव कर्सर से अपने आप क्लिक करवाने के लिए 'NIVA AI Cursor & Control' चालू करें।",
                    needsAccessibilityPrompt = true
                )
            } else {
                DeviceExecutionResult(
                    handled = true,
                    replyText = "इस डिवाइस पर अलार्म सेट करने के लिए पहले Accessibility Settings में NIVA AI Cursor चालू करें।",
                    needsAccessibilityPrompt = true
                )
            }
        }
    }

    private suspend fun executeSetTimer(cmd: DeviceCommand.SetTimer): DeviceExecutionResult {
        val service = NivaAccessibilityService.activeService
        service?.showOverlayStatus("${cmd.seconds} सेकंड का टाइमर सेट कर रही हूँ…")

        val timerIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, cmd.seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, cmd.label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, service != null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching {
            appContext.startActivity(timerIntent)
            true
        }.getOrDefault(false)

        val readable = if (cmd.seconds >= 60 && cmd.seconds % 60 == 0) {
            "${cmd.seconds / 60} मिनट"
        } else {
            "${cmd.seconds} सेकंड"
        }
        return if (started) {
            DeviceExecutionResult(
                handled = true,
                replyText = "$readable का टाइमर सेट कर दिया गया है।"
            )
        } else {
            DeviceExecutionResult(
                handled = true,
                replyText = "इस डिवाइस पर टाइमर सेट करने के लिए Clock ऐप उपलब्ध नहीं है।"
            )
        }
    }

    private suspend fun executeOpenAppAndAct(cmd: DeviceCommand.OpenAppAndAct): DeviceExecutionResult {
        val followUp = cmd.followUpGoal?.takeIf { it.isNotBlank() }
        val service = NivaAccessibilityService.activeService

        if (followUp != null && service == null) {
            return DeviceExecutionResult(
                handled = true,
                replyText = "कर्सर से ${cmd.appQuery} खोलकर \"$followUp\" पूरा करने के लिए कृपया पहले Accessibility Settings में 'NIVA AI Cursor & Control' चालू करें।",
                needsAccessibilityPrompt = true
            )
        }

        _automationStatus.value = "${cmd.appQuery} खोल रही हूँ…"
        service?.showOverlayStatus("${cmd.appQuery} खोल रही हूँ…")
        val launched = launchInstalledApp(cmd.appQuery)
        if (!launched) {
            return DeviceExecutionResult(
                handled = true,
                replyText = "डिवाइस में \"${cmd.appQuery}\" ऐप नहीं मिला।"
            )
        }

        if (followUp != null && service != null) {
            service.updateOverlayStatus("${cmd.appQuery} में कर्सर काम शुरू कर रहा है…")
            service.waitForTargetAppWindow(avoidPackage = appContext.packageName, maxWaitMs = 3_500L)
            return runAutonomousGoalInternal(service, cmd.rawCommand, maxSteps = DEFAULT_MAX_STEPS)
        }

        return DeviceExecutionResult(
            handled = true,
            replyText = "${cmd.appQuery} ऐप खोल दिया गया है।"
        )
    }

    private suspend fun executeOpenSettings(cmd: DeviceCommand.OpenSettingsScreen): DeviceExecutionResult {
        val ok = launchAction(cmd.settingsAction) || launchAction(Settings.ACTION_SETTINGS)
        return if (ok) {
            DeviceExecutionResult(handled = true, replyText = "${cmd.titleHindi} खोल दी गई हैं।")
        } else {
            DeviceExecutionResult(handled = true, replyText = "${cmd.titleHindi} नहीं खोली जा सकीं।")
        }
    }

    private suspend fun executeOpenSettingsAndAct(cmd: DeviceCommand.OpenSettingsAndAct): DeviceExecutionResult {
        val service = NivaAccessibilityService.activeService
        if (service == null) {
            launchAction(cmd.settingsAction) || cmd.fallbackActions.any { launchAction(it) }
            return DeviceExecutionResult(
                handled = true,
                replyText = "${cmd.titleHindi} खोल दी गई हैं। कर्सर से बटन अपने आप दबाने के लिए 'NIVA AI Cursor & Control' चालू करें।",
                needsAccessibilityPrompt = true
            )
        }

        _automationStatus.value = "${cmd.titleHindi} खोल रही हूँ…"
        service.showOverlayStatus("${cmd.titleHindi} खोल रही हूँ…")

        val launched = launchAction(cmd.settingsAction) || cmd.fallbackActions.any { launchAction(it) }
        if (!launched) {
            // Minimize NIVA and use Quick Settings if Settings intents aren't available
            minimizeNivaIfForeground(service, "त्वरित सेटिंग्स खोल रही हूँ…")
            service.performGlobalNavigation(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "त्वरित सेटिंग्स खोल रही हूँ…")
            delay(900L)
        } else {
            service.waitForTargetAppWindow(avoidPackage = appContext.packageName, maxWaitMs = 3_500L)
        }

        return runAutonomousGoalInternal(service, cmd.goal, maxSteps = DEFAULT_MAX_STEPS)
    }

    private suspend fun executeClickOnScreen(cmd: DeviceCommand.ClickOnScreen): DeviceExecutionResult {
        val service = NivaAccessibilityService.activeService ?: return DeviceExecutionResult(
            handled = true,
            replyText = "स्क्रीन पर क्लिक करने के लिए पहले Accessibility Settings में NIVA AI Cursor चालू करें।",
            needsAccessibilityPrompt = true
        )

        minimizeNivaIfForeground(service, "डिवाइस स्क्रीन पर जा रही हूँ…")
        service.showOverlayStatus("\"${cmd.targetLabel}\" ढूंढ रही हूँ…")
        val snapshot = service.readScreenSnapshot(allowOwnPackage = false)
        val needle = cmd.targetLabel.lowercase(Locale.ROOT)
        val directMatch = snapshot.elements.firstOrNull {
            it.label.lowercase(Locale.ROOT).contains(needle) ||
                it.viewId.lowercase(Locale.ROOT).contains(needle)
        }

        if (directMatch != null) {
            val clicked = service.clickElement(directMatch, "क्लिक: ${directMatch.label.ifBlank { cmd.targetLabel }}")
            return if (clicked) {
                DeviceExecutionResult(true, "\"${cmd.targetLabel}\" पर क्लिक कर दिया है।")
            } else {
                DeviceExecutionResult(true, "\"${cmd.targetLabel}\" पर क्लिक नहीं हो पाया।")
            }
        }

        return runAutonomousGoalInternal(service, "स्क्रीन पर \"${cmd.targetLabel}\" पर क्लिक करो", maxSteps = 8)
    }

    private suspend fun executeTypeOnScreen(cmd: DeviceCommand.TypeTextOnScreen): DeviceExecutionResult {
        val service = NivaAccessibilityService.activeService ?: return DeviceExecutionResult(
            handled = true,
            replyText = "स्क्रीन पर टाइप करने के लिए पहले Accessibility Settings में NIVA AI Cursor चालू करें।",
            needsAccessibilityPrompt = true
        )

        minimizeNivaIfForeground(service, "डिवाइस स्क्रीन पर जा रही हूँ…")
        val snapshot = service.readScreenSnapshot(allowOwnPackage = false)
        val editable = snapshot.elements.firstOrNull { it.editable }
            ?: return runAutonomousGoalInternal(service, "सर्च या टेक्स्ट बॉक्स ढूंढकर \"${cmd.text}\" टाइप करो", maxSteps = 8)

        val (ok, _) = service.typeIntoElement(
            element = editable,
            text = cmd.text,
            submitSearch = true,
            statusText = "लिख रही हूँ: ${cmd.text}"
        )
        return if (ok) {
            DeviceExecutionResult(true, "\"${cmd.text}\" टाइप कर दिया है।")
        } else {
            DeviceExecutionResult(true, "टेक्स्ट बॉक्स में लिखने में समस्या आई।")
        }
    }

    private suspend fun executeScroll(cmd: DeviceCommand.ScrollScreen): DeviceExecutionResult {
        val service = NivaAccessibilityService.activeService ?: return DeviceExecutionResult(
            handled = true,
            replyText = "स्क्रॉल करने के लिए पहले Accessibility Settings में NIVA AI Cursor चालू करें।",
            needsAccessibilityPrompt = true
        )
        minimizeNivaIfForeground(service, "डिवाइस स्क्रीन पर जा रही हूँ…")
        val label = if (cmd.down) "नीचे स्क्रॉल कर रही हूँ…" else "ऊपर स्क्रॉल कर रही हूँ…"
        service.showOverlayStatus(label)
        val ok = service.scrollScreen(cmd.down, label)
        return DeviceExecutionResult(
            handled = true,
            replyText = if (ok) {
                if (cmd.down) "स्क्रीन नीचे स्क्रॉल कर दी है।" else "स्क्रीन ऊपर स्क्रॉल कर दी है।"
            } else {
                "अभी स्क्रीन स्क्रॉल नहीं हो सकी।"
            }
        )
    }

    private fun executeGlobalNav(cmd: DeviceCommand.GlobalNav): DeviceExecutionResult {
        val service = NivaAccessibilityService.activeService ?: return DeviceExecutionResult(
            handled = true,
            replyText = "इस नेविगेशन के लिए पहले Accessibility Settings में NIVA AI Cursor चालू करें।",
            needsAccessibilityPrompt = true
        )
        service.showOverlayStatus(cmd.spokenSummary)
        val ok = service.performGlobalNavigation(cmd.action, cmd.spokenSummary)
        return DeviceExecutionResult(
            handled = true,
            replyText = if (ok) cmd.spokenSummary else "यह सिस्टम एक्शन अभी पूरा नहीं हो सका।"
        )
    }

    private fun executeDialNumber(cmd: DeviceCommand.DialNumber): DeviceExecutionResult {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${cmd.phoneNumber}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)

        return DeviceExecutionResult(
            handled = true,
            replyText = if (ok) "${cmd.phoneNumber} डायलर में खोल दिया है।" else "डायलर नहीं खुल पाया।"
        )
    }

    private suspend fun executeAutonomousGoal(goal: String, maxSteps: Int): DeviceExecutionResult {
        val service = NivaAccessibilityService.activeService ?: return DeviceExecutionResult(
            handled = true,
            replyText = "कर्सर से स्क्रीन कंट्रोल करने के लिए कृपया Accessibility Settings में 'NIVA AI Cursor & Control' चालू करें।",
            needsAccessibilityPrompt = true
        )
        service.showOverlayStatus("टास्क समझ रही हूँ…")
        prepareRealDeviceScreenForGoal(service, goal)
        return runAutonomousGoalInternal(service, goal, maxSteps)
    }

    /**
     * Understands whether a general AI cursor goal targets a Settings page, a specific app,
     * or the device Home/current external screen, and ensures NIVA moves into the background
     * before reading/clicking anything — so NIVA NEVER searches or clicks inside itself!
     */
    private suspend fun prepareRealDeviceScreenForGoal(
        service: NivaAccessibilityService,
        goal: String
    ) {
        val lower = goal.lowercase(Locale.ROOT)
        var launchedExternal = false

        // 1. Direct Settings shortcuts if goal mentions system toggles/settings
        when {
            listOf("mobile data", "network data", "internet data", "cellular data", "मोबाइल डेटा", "नेटवर्क डेटा", "इंटरनेट डेटा")
                .any { lower.contains(it) } -> {
                launchedExternal = launchAction(Settings.ACTION_DATA_ROAMING_SETTINGS) ||
                    launchAction(Settings.ACTION_WIRELESS_SETTINGS) ||
                    launchAction(Settings.ACTION_SETTINGS)
            }
            listOf("wi-fi", "wifi", "वाईफाई", "वाई-फ़ाई").any { lower.contains(it) } -> {
                launchedExternal = launchAction(Settings.ACTION_WIFI_SETTINGS) || launchAction(Settings.ACTION_SETTINGS)
            }
            listOf("bluetooth", "ब्लूटूथ").any { lower.contains(it) } -> {
                launchedExternal = launchAction(Settings.ACTION_BLUETOOTH_SETTINGS) || launchAction(Settings.ACTION_SETTINGS)
            }
            listOf("dark mode", "dark theme", "डार्क मोड", "डार्क थीम").any { lower.contains(it) } -> {
                launchedExternal = launchAction(Settings.ACTION_DISPLAY_SETTINGS) || launchAction(Settings.ACTION_SETTINGS)
            }
            listOf("airplane", "aeroplane", "flight mode", "एयरप्लेन", "फ्लाइट मोड").any { lower.contains(it) } -> {
                launchedExternal = launchAction(Settings.ACTION_AIRPLANE_MODE_SETTINGS) || launchAction(Settings.ACTION_SETTINGS)
            }
            listOf("सेटिंग", "settings").any { lower.contains(it) } -> {
                launchedExternal = launchAction(Settings.ACTION_SETTINGS)
            }
        }

        // 2. If not a settings screen, check if goal names a known/installed app (e.g., Chrome, YouTube, Play Store, WhatsApp)
        if (!launchedExternal) {
            val targetApp = detectNamedAppInGoal(lower)
            if (targetApp != null) {
                service.updateOverlayStatus("$targetApp खोल रही हूँ…")
                launchedExternal = launchInstalledApp(targetApp)
            }
        }

        if (launchedExternal) {
            service.waitForTargetAppWindow(avoidPackage = appContext.packageName, maxWaitMs = 3_500L)
            return
        }

        // 3. Otherwise minimize NIVA cleanly to background (Android Home Screen) so real device screen is inspected
        minimizeNivaIfForeground(service, "NIVA बैकग्राउंड में जा रही है…")
    }

    private suspend fun minimizeNivaIfForeground(
        service: NivaAccessibilityService,
        statusText: String
    ) {
        if (service.isOwnAppInForeground() ||
            service.readScreenSnapshot(allowOwnPackage = false).elements.isEmpty()
        ) {
            _automationStatus.value = statusText
            service.updateOverlayStatus(statusText)
            service.performGlobalNavigation(AccessibilityService.GLOBAL_ACTION_HOME, statusText)
            service.waitForTargetAppWindow(avoidPackage = appContext.packageName, maxWaitMs = 2_800L)
        }
    }

    private fun detectNamedAppInGoal(lowerGoal: String): String? {
        val quickAliases = listOf(
            "youtube" to "youtube",
            "यूट्यूब" to "youtube",
            "chrome" to "chrome",
            "क्रोम" to "chrome",
            "browser" to "browser",
            "ब्राउज़र" to "browser",
            "ब्राउजर" to "browser",
            "google" to "browser",
            "गूगल" to "browser",
            "whatsapp" to "whatsapp",
            "व्हाट्सऐप" to "whatsapp",
            "play store" to "play store",
            "प्ले स्टोर" to "play store",
            "instagram" to "instagram",
            "इंस्टाग्राम" to "instagram",
            "telegram" to "telegram",
            "टेलीग्राम" to "telegram",
            "maps" to "maps",
            "मैप" to "maps",
            "clock" to "clock",
            "घड़ी" to "clock",
            "camera" to "camera",
            "कैमरा" to "camera",
            "gmail" to "gmail",
            "spotify" to "spotify",
            "calculator" to "calculator",
            "कैलकुलेटर" to "calculator"
        )
        for ((token, alias) in quickAliases) {
            if (lowerGoal.contains(token)) return alias
        }
        return getInstalledAppLabels().firstOrNull { label ->
            label.length >= 3 && lowerGoal.contains(label.lowercase(Locale.ROOT))
        }
    }

    private suspend fun runAutonomousGoalInternal(
        service: NivaAccessibilityService,
        goal: String,
        maxSteps: Int
    ): DeviceExecutionResult {
        val history = mutableListOf<String>()
        var lastStatus = "कार्य पूरा कर रही हूँ"

        for (stepIdx in 1..maxSteps) {
            if (stopRequested) {
                return DeviceExecutionResult(true, "आपकी कमांड पर कर्सर कंट्रोल रोक दिया गया है।")
            }

            // Always read external device screen (NEVER NIVA's own UI)
            val snapshot = service.readScreenSnapshot(allowOwnPackage = false)
            if (snapshot.elements.isEmpty() && service.isOwnAppInForeground()) {
                minimizeNivaIfForeground(service, "NIVA बैकग्राउंड में जा रही है…")
            }

            val activeSnapshot = if (snapshot.elements.isNotEmpty()) {
                snapshot
            } else {
                service.waitForTargetAppWindow(avoidPackage = appContext.packageName, maxWaitMs = 1_800L)
            }

            val decision = planner.decideNextStep(
                goal = goal,
                snapshot = activeSnapshot,
                previousSteps = history,
                aiEngineMode = activeAiEngineMode,
                webhookUrl = activeWebhookUrl,
                sessionId = activeSessionId
            )
            lastStatus = decision.statusHindi.ifBlank { lastStatus }
            _automationStatus.value = lastStatus
            service.updateOverlayStatus(lastStatus)

            when (decision.action) {
                PlannedUiActionType.WAIT -> {
                    val waitMarker = when {
                        lastStatus.contains("खोज परिणाम") -> "WAIT (settings search results)"
                        lastStatus.contains("दोबारा पढ़") -> "WAIT (settings refresh)"
                        else -> "WAIT (screen loading)"
                    }
                    history.add("Step $stepIdx: $waitMarker")
                    delay(1_100L)
                }

                PlannedUiActionType.DONE -> {
                    return DeviceExecutionResult(true, "पूरा हुआ: $lastStatus")
                }

                PlannedUiActionType.FAILED -> {
                    return DeviceExecutionResult(true, "स्क्रीन पर अगला कदम नहीं मिला: $lastStatus")
                }

                PlannedUiActionType.CLICK -> {
                    val idx = decision.targetIndex
                    val target = idx?.let { activeSnapshot.elements.getOrNull(it) }
                    if (target == null) {
                        history.add("Step $stepIdx: CLICK failed (invalid index $idx)")
                        delay(450L)
                        continue
                    }
                    val ok = service.clickElement(target, lastStatus)
                    history.add("Step $stepIdx: CLICK [${target.index}] \"${target.label}\" -> $ok")
                    delay(850L)
                }

                PlannedUiActionType.TYPE -> {
                    val idx = decision.targetIndex
                    val target = idx?.let { activeSnapshot.elements.getOrNull(it) }
                        ?: activeSnapshot.elements.firstOrNull { it.editable }
                    if (target == null || decision.inputText.isBlank()) {
                        history.add("Step $stepIdx: TYPE failed (no editable node)")
                        delay(450L)
                        continue
                    }
                    val (ok, submitted) = service.typeIntoElement(
                        element = target,
                        text = decision.inputText,
                        submitSearch = decision.submitSearch,
                        statusText = lastStatus
                    )
                    history.add("Step $stepIdx: TYPE \"${decision.inputText}\" -> $ok (submitted=$submitted)")
                    delay(950L)
                    val isSettingsFlow = activeSnapshot.packageName.contains("settings") ||
                        listOf("mobile data", "network data", "internet data", "मोबाइल डेटा", "wi-fi", "wifi", "bluetooth", "hotspot", "dark mode")
                            .any { goal.lowercase(Locale.ROOT).contains(it) }
                    if (ok && submitted && decision.submitSearch && !isSettingsFlow) {
                        service.updateOverlayStatus("\"${decision.inputText}\" सर्च हो गया")
                        return DeviceExecutionResult(true, "कर्सर ने \"${decision.inputText}\" सर्च कर दिया है।")
                    }
                }

                PlannedUiActionType.SCROLL_DOWN -> {
                    service.scrollScreen(down = true, statusText = lastStatus)
                    history.add("Step $stepIdx: SCROLL_DOWN")
                    delay(750L)
                }

                PlannedUiActionType.SCROLL_UP -> {
                    service.scrollScreen(down = false, statusText = lastStatus)
                    history.add("Step $stepIdx: SCROLL_UP")
                    delay(750L)
                }

                PlannedUiActionType.OPEN_QUICK_SETTINGS -> {
                    service.performGlobalNavigation(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, lastStatus)
                    history.add("Step $stepIdx: OPEN_QUICK_SETTINGS")
                    delay(1_100L)
                }

                PlannedUiActionType.BACK -> {
                    service.performGlobalNavigation(AccessibilityService.GLOBAL_ACTION_BACK, lastStatus)
                    history.add("Step $stepIdx: BACK")
                    delay(700L)
                }
            }
        }

        return DeviceExecutionResult(
            handled = true,
            replyText = "कार्य अभी पूरा होने की पुष्टि नहीं हुई। आखिरी स्थिति: $lastStatus। स्क्रीन पर विकल्प नहीं मिला या कदमों की सीमा पूरी हो गई।"
        )
    }

    private fun launchInstalledApp(rawQuery: String): Boolean {
        val query = rawQuery.trim().lowercase(Locale.ROOT)
        val pm = appContext.packageManager

        val isBrowserRequest = query.contains("browser") || query.contains("ब्राउज़र") ||
            query.contains("ब्राउजर") || query.contains("chrome") || query.contains("क्रोम") ||
            query.contains("internet") || query.contains("इंटरनेट") || query == "web" || query == "google"

        val aliasKeywords = when {
            query.contains("घड़ी") || query.contains("ghadi") || query.contains("clock") || query.contains("अलार्म") ->
                listOf("clock", "deskclock", "alarm", "timer")
            isBrowserRequest ->
                listOf("chrome", "browser", "sbrowser", "firefox", "brave", "edge", "opera", "duckduckgo", "webview", "internet")
            query.contains("यूट्यूब") || query.contains("youtube") -> listOf("youtube")
            query.contains("व्हाट्सऐप") || query.contains("whatsapp") -> listOf("whatsapp")
            query.contains("सेटिंग") || query.contains("settings") -> listOf("settings")
            query.contains("कैमरा") || query.contains("camera") -> listOf("camera")
            query.contains("कैलकुलेटर") || query.contains("calculator") -> listOf("calculator")
            query.contains("गैलरी") || query.contains("photos") || query.contains("gallery") -> listOf("photos", "gallery")
            query.contains("प्ले स्टोर") || query.contains("play store") -> listOf("vending", "play store")
            query.contains("मैप") || query.contains("maps") -> listOf("maps")
            query.contains("मैसेज") || query.contains("messages") -> listOf("messaging", "messages")
            query.contains("फोन") || query.contains("dialer") -> listOf("dialer", "phone")
            else -> listOf(query)
        }

        if (aliasKeywords.contains("settings")) {
            val sIntent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { appContext.startActivity(sIntent); true }.getOrDefault(false)) return true
        }

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrNull().orEmpty()

        for (kw in aliasKeywords) {
            val matched = activities.firstOrNull { resolveInfo ->
                val pkg = resolveInfo.activityInfo.packageName.lowercase(Locale.ROOT)
                if (pkg == appContext.packageName.lowercase(Locale.ROOT)) return@firstOrNull false
                val label = resolveInfo.loadLabel(pm).toString().lowercase(Locale.ROOT)
                label.contains(kw) || pkg.contains(kw)
            }
            if (matched != null) {
                val launch = pm.getLaunchIntentForPackage(matched.activityInfo.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (runCatching { appContext.startActivity(launch); true }.getOrDefault(false)) {
                        return true
                    }
                }
            }
        }

        if (isBrowserRequest) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val browserHandlers = runCatching { pm.queryIntentActivities(viewIntent, 0) }.getOrNull().orEmpty()
            val candidatePkg = browserHandlers.firstOrNull {
                val pkg = it.activityInfo.packageName
                pkg != appContext.packageName && !pkg.contains("resolver")
            }?.activityInfo?.packageName
            if (!candidatePkg.isNullOrBlank()) {
                val launch = pm.getLaunchIntentForPackage(candidatePkg)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (launch != null && runCatching { appContext.startActivity(launch); true }.getOrDefault(false)) {
                    return true
                }
            }
            return runCatching { appContext.startActivity(viewIntent); true }.getOrDefault(false)
        }

        return false
    }

    private fun launchAction(action: String): Boolean {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun formatTimeHindi(hour24: Int, minute: Int): String {
        val period = when (hour24) {
            in 4..11 -> "सुबह"
            in 12..16 -> "दोपहर"
            in 17..20 -> "शाम"
            else -> "रात"
        }
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val minStr = minute.toString().padStart(2, '0')
        return "$period $hour12:$minStr"
    }

    companion object {
        private const val TAG = "NivaDeviceController"
        private const val DEFAULT_MAX_STEPS = 12

        fun detectCommand(rawInput: String): DeviceCommand? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return null
            val lower = trimmed.lowercase(Locale.ROOT)

            val hasDeviceActionVerb = lower.contains("खोल") || lower.contains("khol") || lower.contains("open") ||
                lower.contains("लगा") || lower.contains("laga") || lower.contains("lgao") ||
                lower.contains("सेट") || lower.contains("set") ||
                lower.contains("बंद") || lower.contains("band") || lower.contains("ऑफ") || lower.contains("off") ||
                lower.contains("चालू") || lower.contains("chalu") || lower.contains("ऑन") ||
                lower.contains("क्लिक") || lower.contains("click") || lower.contains("tap") || lower.contains("dabao") ||
                lower.contains("सर्च") || lower.contains("search") ||
                lower.contains("टाइप") || lower.contains("type") || lower.contains("likho") ||
                lower.contains("स्क्रॉल") || lower.contains("scroll") ||
                lower.contains("चला") || lower.contains("chalao") || lower.contains("play") ||
                lower.contains("कॉल") || lower.contains("call")
            val isInformationalQuestion = (lower.contains("कैसे काम") || lower.contains("क्या होता") ||
                lower.contains("समझाओ") || lower.contains("how does") || lower.contains("what is") ||
                lower.contains("kya hota") || lower.contains("samjhao")) && !hasDeviceActionVerb
            if (isInformationalQuestion) return null

            // 1. Alarm command (Hindi, Hinglish & English)
            if (lower.contains("अलार्म") || lower.contains("alarm")) {
                val hasActionIntent = lower.contains("लगा") || lower.contains("laga") || lower.contains("lgao") ||
                    lower.contains("सेट") || lower.contains("बजा") || lower.contains("set") ||
                    lower.contains("add") || lower.contains("create") || lower.contains("kar") ||
                    lower.contains("kro") || lower.contains("है") || Regex("\\d").containsMatchIn(lower)
                if (hasActionIntent) {
                    val parsed = parseAlarmTime(lower)
                    if (parsed != null) {
                        return DeviceCommand.SetAlarm(
                            hour24 = parsed.first,
                            minute = parsed.second,
                            label = "NIVA Alarm",
                            rawCommand = trimmed
                        )
                    }
                }
            }

            // 2. Timer command (Hindi, Hinglish & English)
            if (lower.contains("टाइमर") || lower.contains("timer")) {
                val seconds = parseTimerSeconds(lower)
                if (seconds != null && seconds > 0) {
                    return DeviceCommand.SetTimer(
                        seconds = seconds,
                        label = "NIVA Timer",
                        rawCommand = trimmed
                    )
                }
            }

            // 3. Global system navigation / cursor gestures
            when {
                lower.contains("बैक जाओ") || lower.contains("पीछे जाओ") || lower.contains("back jao") ||
                    lower.contains("piche jao") || lower.contains("wapas jao") || lower == "back" || lower == "go back" ->
                    return DeviceCommand.GlobalNav(AccessibilityService.GLOBAL_ACTION_BACK, "पिछली स्क्रीन पर वापस जा रही हूँ।")
                lower.contains("होम स्क्रीन") || lower.contains("होम पर जाओ") || lower.contains("home screen") ||
                    lower.contains("home par jao") || lower.contains("home pe jao") || lower == "home" || lower == "go home" ->
                    return DeviceCommand.GlobalNav(AccessibilityService.GLOBAL_ACTION_HOME, "होम स्क्रीन पर जा रही हूँ।")
                lower.contains("रीसेंट ऐप") || lower.contains("recent apps") || lower == "recents" ->
                    return DeviceCommand.GlobalNav(AccessibilityService.GLOBAL_ACTION_RECENTS, "रीसेंट ऐप्स खोल रही हूँ।")
                lower.contains("नोटिफिकेशन पैनल") || lower.contains("नोटिफिकेशन खोल") ||
                    lower.contains("notification kholo") || lower.contains("notifications kholo") ||
                    lower.contains("open notifications") ->
                    return DeviceCommand.GlobalNav(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "नोटिफिकेशन पैनल खोल रही हूँ।")
                lower.contains("स्क्रीनशॉट") || lower.contains("screenshot") -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        return DeviceCommand.GlobalNav(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "स्क्रीनशॉट ले रही हूँ।")
                    }
                }
            }

            // 4. Scroll commands
            if (lower.contains("नीचे स्क्रॉल") || lower.contains("स्क्रॉल डाउन") ||
                lower.contains("niche scroll") || lower.contains("neeche scroll") ||
                lower.contains("scroll down") || lower.contains("scroll niche")
            ) {
                return DeviceCommand.ScrollScreen(down = true)
            }
            if (lower.contains("ऊपर स्क्रॉल") || lower.contains("स्क्रॉल अप") ||
                lower.contains("upar scroll") || lower.contains("ooper scroll") ||
                lower.contains("scroll up") || lower.contains("scroll upar")
            ) {
                return DeviceCommand.ScrollScreen(down = false)
            }

            // 5. Connectivity & System Settings Toggles (Mobile Data, Wi-Fi, Bluetooth, Hotspot, Airplane, Dark Mode)
            // Checked BEFORE extractOpenAppCommand so "चालू करो" doesn't misroute to opening an app!
            val isToggleVerb = lower.contains("चालू") || lower.contains("chalu") ||
                lower.contains("बंद") || lower.contains("band") ||
                lower.contains("ऑन") || lower.contains(" on") ||
                lower.contains("ऑफ") || lower.contains("ऑफ़") || lower.contains("off") ||
                lower.contains("enable") || lower.contains("disable") ||
                lower.contains("turn on") || lower.contains("turn off")
            val isOpenVerb = lower.contains("खोल") || lower.contains("khol") || lower.contains("open")

            when {
                listOf("mobile data", "network data", "internet data", "cellular data", "मोबाइल डेटा", "नेटवर्क डेटा", "इंटरनेट डेटा")
                    .any { lower.contains(it) } && (isToggleVerb || isOpenVerb) ->
                    return DeviceCommand.OpenSettingsAndAct(
                        settingsAction = Settings.ACTION_DATA_ROAMING_SETTINGS,
                        fallbackActions = listOf(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS),
                        titleHindi = "मोबाइल डेटा सेटिंग्स",
                        goal = trimmed
                    )

                (lower.contains("वाईफाई") || lower.contains("वाई-फ़ाई") || lower.contains("wi-fi") || lower.contains("wifi")) -> {
                    if (isToggleVerb) {
                        return DeviceCommand.OpenSettingsAndAct(
                            settingsAction = Settings.ACTION_WIFI_SETTINGS,
                            fallbackActions = listOf(Settings.ACTION_SETTINGS),
                            titleHindi = "Wi-Fi सेटिंग्स",
                            goal = trimmed
                        )
                    } else if (isOpenVerb) {
                        return DeviceCommand.OpenSettingsScreen(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi सेटिंग्स")
                    }
                }

                (lower.contains("ब्लूटूथ") || lower.contains("bluetooth")) -> {
                    if (isToggleVerb) {
                        return DeviceCommand.OpenSettingsAndAct(
                            settingsAction = Settings.ACTION_BLUETOOTH_SETTINGS,
                            fallbackActions = listOf(Settings.ACTION_SETTINGS),
                            titleHindi = "Bluetooth सेटिंग्स",
                            goal = trimmed
                        )
                    } else if (isOpenVerb) {
                        return DeviceCommand.OpenSettingsScreen(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth सेटिंग्स")
                    }
                }

                (lower.contains("हॉटस्पॉट") || lower.contains("hotspot")) && (isToggleVerb || isOpenVerb) ->
                    return DeviceCommand.OpenSettingsAndAct(
                        settingsAction = Settings.ACTION_WIRELESS_SETTINGS,
                        fallbackActions = listOf(Settings.ACTION_SETTINGS),
                        titleHindi = "Hotspot सेटिंग्स",
                        goal = trimmed
                    )

                (lower.contains("फ्लाइट मोड") || lower.contains("एयरप्लेन") || lower.contains("airplane mode") || lower.contains("flight mode")) &&
                    (isToggleVerb || isOpenVerb) ->
                    return DeviceCommand.OpenSettingsAndAct(
                        settingsAction = Settings.ACTION_AIRPLANE_MODE_SETTINGS,
                        fallbackActions = listOf(Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS),
                        titleHindi = "फ्लाइट मोड सेटिंग्स",
                        goal = trimmed
                    )

                (lower.contains("डार्क मोड") || lower.contains("डार्क थीम") || lower.contains("dark mode") || lower.contains("dark theme")) &&
                    (isToggleVerb || isOpenVerb) ->
                    return DeviceCommand.OpenSettingsAndAct(
                        settingsAction = Settings.ACTION_DISPLAY_SETTINGS,
                        fallbackActions = listOf(Settings.ACTION_SETTINGS),
                        titleHindi = "डिस्प्ले सेटिंग्स",
                        goal = trimmed
                    )
            }

            // 6. Open app (possibly with a follow-up task: "browser kholkar ye search kro")
            extractOpenAppCommand(trimmed)?.let { (appQuery, followUp) ->
                return DeviceCommand.OpenAppAndAct(
                    appQuery = appQuery,
                    followUpGoal = followUp,
                    rawCommand = trimmed
                )
            }

            // 7. Explicit screen click
            extractClickTarget(trimmed)?.let { target ->
                return DeviceCommand.ClickOnScreen(target)
            }

            // 8. Explicit type command
            extractTypePayload(trimmed)?.let { payload ->
                return DeviceCommand.TypeTextOnScreen(payload)
            }

            // 9. Standalone search commands
            extractStandaloneSearch(trimmed)?.let { (appHint, query) ->
                if (lower.contains("स्क्रीन पर") || lower.contains("screen par") || lower.contains("screen pe") || lower.contains("isme")) {
                    return DeviceCommand.AutonomousUiGoal(trimmed)
                }
                return DeviceCommand.OpenAppAndAct(
                    appQuery = appHint ?: "browser",
                    followUpGoal = "\"$query\" search karo",
                    rawCommand = trimmed
                )
            }

            // 10. Phone dial command
            if (lower.contains("कॉल") || lower.contains("call")) {
                val digits = Regex("(\\+?\\d[\\d\\s-]{6,14}\\d)").find(trimmed)?.value?.replace(Regex("[\\s-]"), "")
                if (!digits.isNullOrBlank()) {
                    return DeviceCommand.DialNumber(digits)
                }
            }

            // 11. Multi-step UI command targeting screen elements or cursor
            if (lower.contains("स्क्रीन पर") || lower.contains("मोबाइल में") || lower.contains("कर्सर") ||
                lower.contains("cursor") || lower.contains("screen par") || lower.contains("screen pe") ||
                lower.contains("mobile me") || lower.contains("mobile mein") || lower.contains("phone me")
            ) {
                return DeviceCommand.AutonomousUiGoal(trimmed)
            }

            return null
        }

        private fun parseAlarmTime(lower: String): Pair<Int, Int>? {
            val timeRegex = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.|बजे|baje)?")
            val match = timeRegex.find(lower) ?: return null
            var hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val meridiem = match.groupValues[3]

            if (hour !in 0..23 || minute !in 0..59) return null

            val isMorning = lower.contains("सुबह") || lower.contains("subah") || lower.contains("morning") || meridiem.startsWith("a")
            val isEveningOrNight = lower.contains("शाम") || lower.contains("shaam") || lower.contains("sham") ||
                lower.contains("रात") || lower.contains("raat") || lower.contains("दोपहर") || lower.contains("dopahar") ||
                lower.contains("evening") || lower.contains("night") || meridiem.startsWith("p")

            if (isEveningOrNight && hour in 1..11) {
                hour += 12
            } else if (isMorning && hour == 12) {
                hour = 0
            }
            return hour to minute
        }

        private fun parseTimerSeconds(lower: String): Int? {
            val match = Regex("(\\d+)\\s*(घंट|ghant|hour|hr|मिनट|min|minute|सेकंड|sec|second)").find(lower)
                ?: return null
            val qty = match.groupValues[1].toIntOrNull() ?: return null
            val unit = match.groupValues[2]
            return when {
                unit.startsWith("घंट") || unit.startsWith("ghant") || unit.startsWith("h") -> qty * 3600
                unit.startsWith("मिनट") || unit.startsWith("m") -> qty * 60
                else -> qty
            }
        }

        private fun extractClickTarget(trimmed: String): String? {
            val hindiAndHinglish = Regex(
                "(.+?)\\s+(?:पर|पे|को|par|pe|ko)\\s*(?:क्लिक|टैप|दबाओ|दबाएं|click|tap|press|dabao|daba)\\s*(?:करो|करें|kro|karo|do)?",
                RegexOption.IGNORE_CASE
            )
            hindiAndHinglish.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                return it.removePrefix("स्क्रीन पर ").removePrefix("screen par ").removePrefix("screen pe ").trim()
            }
            val engPattern = Regex("(?:click|tap|press)\\s+(?:on\\s+)?(.+)", RegexOption.IGNORE_CASE)
            return engPattern.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        }

        private fun extractTypePayload(trimmed: String): String? {
            val hindiAndHinglish = Regex(
                "(.+?)\\s+(?:टाइप करो|टाइप करें|लिखो|लिखें|type karo|type kro|type kar|likho)",
                RegexOption.IGNORE_CASE
            )
            hindiAndHinglish.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                return it.removeSurrounding("\"").removeSurrounding("'")
            }
            val engPattern = Regex("type\\s+(.+)", RegexOption.IGNORE_CASE)
            return engPattern.find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        }

        private fun extractStandaloneSearch(trimmed: String): Pair<String?, String>? {
            val appSearch = Regex(
                "^(browser|chrome|youtube|google|ब्राउज़र|ब्राउजर|क्रोम|यूट्यूब)\\s+(?:में|मे|पर|पे|me|mein|par|pe)\\s+(.+?)\\s*(?:सर्च करो|सर्च करें|सर्च|search karo|search kro|search kar|search)$",
                RegexOption.IGNORE_CASE
            )
            appSearch.find(trimmed)?.let { m ->
                val app = m.groupValues[1].trim()
                val q = m.groupValues[2].trim()
                if (q.isNotEmpty()) return app to q
            }

            val hindiSearch = Regex("^(.+?)\\s+(?:सर्च करो|सर्च करें|search karo|search kro|search kar)$", RegexOption.IGNORE_CASE)
            hindiSearch.find(trimmed)?.let { m ->
                val q = m.groupValues[1].trim()
                if (q.isNotEmpty()) return null to q
            }

            val engSearch = Regex("^search\\s+(?:for\\s+)?(.+)$", RegexOption.IGNORE_CASE)
            engSearch.find(trimmed)?.let { m ->
                val q = m.groupValues[1].trim()
                if (q.isNotEmpty()) return null to q
            }
            return null
        }

        private fun extractOpenAppCommand(trimmed: String): Pair<String, String?>? {
            val clean = trimmed
                .replace(Regex("^(?:कृपया|जरा|प्लीज|please|मेरे फोन में|मोबाइल में|mere phone me|mobile me|mobile mein)\\s+", RegexOption.IGNORE_CASE), "")
                .trim()

            val compoundHindiHinglish = Regex(
                "(.+?)\\s+(?:खोलो|खोलें|खोलकर|खोल कर|खोलके|खोल के|खोल|kholo|kholkar|khol kar|kholke|khol ke|khol|chalu karo|chalu kro)\\s*(?:और|करके|के बाद|फिर|aur|karke|ke baad|fir|phir|and|then|,)?\\s*(.*)",
                RegexOption.IGNORE_CASE
            )
            compoundHindiHinglish.find(clean)?.let { m ->
                val app = m.groupValues[1].trim()
                val rest = m.groupValues[2].trim()
                    .takeIf { it.isNotEmpty() && it != "दो" && it != "दें" && !it.equals("do", ignoreCase = true) }
                val lowerApp = app.lowercase(Locale.ROOT)
                val isToggleNoun = listOf(
                    "अलार्म", "alarm", "मोबाइल डेटा", "डेटा", "data", "वाईफाई", "wifi", "wi-fi",
                    "ब्लूटूथ", "bluetooth", "हॉटस्पॉट", "hotspot", "डार्क मोड", "dark mode",
                    "फ्लाइट मोड", "airplane", "लोकेशन", "location"
                ).any { lowerApp.contains(it) }
                if (app.isNotEmpty() && !isToggleNoun) {
                    return app to rest
                }
            }

            val openEng = Regex(
                "^open\\s+([a-zA-Z0-9 _-]+?)(?:\\s+(?:and|then|to|aur)\\s+(.+))?$",
                RegexOption.IGNORE_CASE
            )
            openEng.find(clean)?.let { m ->
                val app = m.groupValues[1].trim()
                val rest = m.groupValues[2].trim().takeIf { it.isNotEmpty() }
                if (app.isNotEmpty()) return app to rest
            }

            return null
        }
    }
}
