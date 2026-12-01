package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AiEngineMode
import com.example.data.model.CompanionPresence
import com.example.data.model.CompanionSettings
import com.example.data.model.CreatorIdea
import com.example.data.model.NivaMemory
import com.example.data.model.NivaMessage
import com.example.data.model.NivaTask
import com.example.data.model.ProactiveTopic
import com.example.data.model.ResearchReport
import com.example.data.model.UiState
import com.example.data.preferences.CompanionPreferences
import com.example.data.remote.NivaContextTurn
import com.example.data.repository.ChatStreamEvent
import com.example.data.repository.NivaAiRepository
import com.example.data.repository.NivaDataRepository
import com.example.control.DeviceCommand
import com.example.control.DeviceExecutionResult
import com.example.control.NivaAccessibilityService
import com.example.control.NivaAiCursorRouter
import com.example.control.NivaDeviceController
import com.example.notifications.NivaNotificationHelper
import com.example.voice.NivaVoiceManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

class NivaViewModel(
    private val dataRepo: NivaDataRepository,
    private val aiRepo: NivaAiRepository,
    private val prefs: CompanionPreferences,
    private val voiceManager: NivaVoiceManager,
    private val notificationHelper: NivaNotificationHelper,
    private val deviceController: NivaDeviceController,
    private val currentUserId: String
) : ViewModel() {

    val settings: StateFlow<CompanionSettings> = prefs.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = CompanionSettings()
        )

    val memoriesState: StateFlow<UiState<List<NivaMemory>>> = dataRepo.observeMemories(currentUserId)
        .map<List<NivaMemory>, UiState<List<NivaMemory>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError("observeMemories", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val tasksState: StateFlow<UiState<List<NivaTask>>> = dataRepo.observeTasks(currentUserId)
        .map<List<NivaTask>, UiState<List<NivaTask>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError("observeTasks", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val messagesState: StateFlow<UiState<List<NivaMessage>>> = dataRepo.observeMessages(currentUserId)
        .map<List<NivaMessage>, UiState<List<NivaMessage>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError("observeMessages", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val creatorIdeasState: StateFlow<UiState<List<CreatorIdea>>> = dataRepo.observeCreatorIdeas(currentUserId)
        .map<List<CreatorIdea>, UiState<List<CreatorIdea>>> { UiState.Success(it) }
        .catch { error -> emit(unwrapFirestoreError("observeCreatorIdeas", error)) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    private val _isChatBusy = MutableStateFlow(false)
    val isChatBusy: StateFlow<Boolean> = _isChatBusy.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _companionStatusText = MutableStateFlow("आपके जवाब का इंतज़ार")
    val companionStatusText: StateFlow<String> = _companionStatusText.asStateFlow()

    private val _proactiveStatusText = MutableStateFlow("खुद बातचीत: चालू · 2 मिनट")
    val proactiveStatusText: StateFlow<String> = _proactiveStatusText.asStateFlow()

    private val _awaitingVoiceReply = MutableStateFlow(false)
    val awaitingVoiceReply: StateFlow<Boolean> = _awaitingVoiceReply.asStateFlow()

    private val _micPermissionNeededForAutoListen = MutableStateFlow(false)
    val micPermissionNeededForAutoListen: StateFlow<Boolean> = _micPermissionNeededForAutoListen.asStateFlow()

    private val _activeProactiveTopic = MutableStateFlow<ProactiveTopic?>(null)
    val activeProactiveTopic: StateFlow<ProactiveTopic?> = _activeProactiveTopic.asStateFlow()

    private val _isGeneratingIdeas = MutableStateFlow(false)
    val isGeneratingIdeas: StateFlow<Boolean> = _isGeneratingIdeas.asStateFlow()

    private val _researchState = MutableStateFlow<UiState<ResearchReport?>?>(null)
    val researchState: StateFlow<UiState<ResearchReport?>?> = _researchState.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val isAccessibilityEnabled: StateFlow<Boolean> = NivaAccessibilityService.isConnected
    val isAutomating: StateFlow<Boolean> = deviceController.isAutomating
    val automationStatus: StateFlow<String?> = deviceController.automationStatus

    private val _showAccessibilitySetupPrompt = MutableStateFlow(false)
    val showAccessibilitySetupPrompt: StateFlow<Boolean> = _showAccessibilitySetupPrompt.asStateFlow()

    private var activeAutomationJob: Job? = null

    val presence: StateFlow<CompanionPresence> = combine(
        isListening,
        _isChatBusy,
        isSpeaking,
        _proactiveStatusText
    ) { listening, thinking, speaking, proactiveText ->
        when {
            listening -> CompanionPresence.LISTENING
            thinking -> CompanionPresence.THINKING
            speaking -> CompanionPresence.SPEAKING
            proactiveText.contains("संदेश भेजा") || proactiveText.contains("बात शुरू") -> CompanionPresence.PROACTIVE
            else -> CompanionPresence.PRESENT
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = CompanionPresence.PRESENT
    )

    private var lastActivityMs = System.currentTimeMillis()
    private var proactiveBusy = false
    private var hasAutoGreeted = false
    private var proactiveTopicIndex = 0

    init {
        viewModelScope.launch {
            prefs.ensureSessionId()
        }
        voiceManager.warmUp()
        viewModelScope.launch {
            settings.collect { current ->
                if (!current.proactiveEnabled) {
                    _proactiveStatusText.value = "खुद बातचीत: बंद"
                } else if (_proactiveStatusText.value == "खुद बातचीत: बंद" ||
                    _proactiveStatusText.value.startsWith("खुद बातचीत: चालू")
                ) {
                    _proactiveStatusText.value = "खुद बातचीत: चालू · ${current.idleMinutes} मिनट"
                }
            }
        }
        viewModelScope.launch {
            messagesState.collect { state ->
                if (!hasAutoGreeted && state is UiState.Success) {
                    hasAutoGreeted = true
                    if (state.data.isEmpty() && settings.value.voiceRepliesEnabled) {
                        speakWithAutoListen(
                            text = INITIAL_GREETING_TEXT,
                            isProactiveQuestion = true
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            NivaAccessibilityService.stopRequestedEvents.collect {
                stopDeviceAutomation()
                _toastEvents.tryEmit("कर्सर कंट्रोल रोका गया")
            }
        }
        startProactiveLoop()
    }

    private fun startProactiveLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(PROACTIVE_POLL_INTERVAL_MS)
                triggerProactiveCheckIfDue()
            }
        }
    }

    fun triggerProactiveNow() {
        triggerProactiveCheckIfDue(forceIgnoreIdle = true)
    }

    fun triggerProactiveCheckIfDue(forceIgnoreIdle: Boolean = false) {
        val currentSettings = settings.value
        if (!currentSettings.proactiveEnabled && !forceIgnoreIdle) return
        if (proactiveBusy || _isChatBusy.value || isListening.value || isSpeaking.value) return

        val now = System.currentTimeMillis()
        val idleFor = now - lastActivityMs
        val requiredIdleMs = currentSettings.idleMinutes * 60_000L
        val dynamicCooldownMs = maxOf(MIN_PROACTIVE_COOLDOWN_MS, requiredIdleMs)
        val sinceLastProactive = now - currentSettings.lastProactiveTimestamp

        if (!forceIgnoreIdle && idleFor < requiredIdleMs) return
        if (!forceIgnoreIdle && sinceLastProactive < dynamicCooldownMs) return

        viewModelScope.launch {
            proactiveBusy = true
            val memories = currentMemoriesList().take(30).map { it.text }
            val openTasks = currentOpenTasksList().take(15).map { it.text }
            val recentConversation = buildRecentConversation()
            val selectedTopic = pickNextProactiveTopic(
                memories = memories,
                openTasks = openTasks,
                recentConversation = recentConversation
            )
            _activeProactiveTopic.value = selectedTopic
            _proactiveStatusText.value = "NIVA सोच रही है · ${selectedTopic.hindiLabel}…"

            try {
                val sid = currentSettings.sessionId.ifBlank { prefs.ensureSessionId() }
                val result = aiRepo.checkProactiveMessage(
                    engineMode = currentSettings.aiEngineMode,
                    webhookUrl = currentSettings.webhookUrl,
                    sessionId = sid,
                    topic = selectedTopic,
                    recentConversation = recentConversation,
                    memories = memories,
                    openTasks = openTasks,
                    localTime = formattedLocalTime()
                )
                val message = result.getOrNull()
                if (!message.isNullOrBlank()) {
                    dataRepo.addMessage(
                        sender = "ai",
                        text = message,
                        note = "NIVA · ${selectedTopic.hindiLabel}"
                    )
                    _companionStatusText.value = "NIVA ने बात शुरू की (${selectedTopic.hindiLabel})"
                    _proactiveStatusText.value = "खुद बातचीत: ${selectedTopic.hindiLabel} · बात शुरू की"
                    lastActivityMs = System.currentTimeMillis()
                    prefs.setLastProactiveTimestamp(lastActivityMs)
                    _awaitingVoiceReply.value = true
                    if (currentSettings.voiceRepliesEnabled) {
                        speakWithAutoListen(
                            text = message,
                            isProactiveQuestion = true
                        )
                    } else if (currentSettings.autoListenAfterQuestion) {
                        _companionStatusText.value = "जवाब देने के लिए माइक या होलोग्राम टैप करें"
                    }
                    notificationHelper.showProactiveNotification(message)
                } else if (result.isFailure) {
                    _proactiveStatusText.value = "कनेक्शन में समस्या · फिर कोशिश होगी"
                } else {
                    _proactiveStatusText.value = "खुद बातचीत: चालू · ${currentSettings.idleMinutes} मिनट"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Proactive check failed", e)
                _proactiveStatusText.value = "कनेक्शन में समस्या · फिर कोशिश होगी"
            } finally {
                proactiveBusy = false
            }
        }
    }

    fun sendChatMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _isChatBusy.value) return
        lastActivityMs = System.currentTimeMillis()
        _awaitingVoiceReply.value = false
        _micPermissionNeededForAutoListen.value = false

        viewModelScope.launch {
            _isChatBusy.value = true
            _streamingReply.value = ""
            _companionStatusText.value = "आपकी बात समझ रही हूँ…"

            val saveUserResult = dataRepo.addMessage(sender = "user", text = text)
            if (saveUserResult.isFailure) {
                _toastEvents.tryEmit("संदेश सेव नहीं हो सका।")
            }

            try {
                val currentSettings = settings.value
                val recentHistory = buildRecentConversation()
                val detectedCmd = deviceController.detectCommand(text)
                // App launches and multi-step searches go through the selected AI engine (n8n/Gemini),
                // which returns the [[CURSOR: ...]] handoff consumed below. Keep deterministic
                // system actions local so alarms, timers and navigation remain fast.
                val instantCmd = when (detectedCmd) {
                    is DeviceCommand.OpenAppAndAct,
                    is DeviceCommand.AutonomousUiGoal -> null
                    else -> detectedCmd
                }
                val deviceCmd = instantCmd

                if (deviceCmd != null) {
                    _streamingReply.value = null
                    _companionStatusText.value = "डिवाइस कमांड चला रही हूँ…"
                    executeDeviceCommandTracked(
                        command = deviceCmd,
                        voiceEnabled = currentSettings.voiceRepliesEnabled
                    )
                    return@launch
                }

                val sid = currentSettings.sessionId.ifBlank { prefs.ensureSessionId() }
                var finalText = ""
                var sourceNote = "NIVA · Gemini AI"

                aiRepo.streamChatReply(
                    userMessage = text,
                    engineMode = currentSettings.aiEngineMode,
                    webhookUrl = currentSettings.webhookUrl,
                    sessionId = sid,
                    recentConversation = recentHistory,
                    memories = currentMemoriesList().take(30).map { it.text },
                    openTasks = currentOpenTasksList().take(15).map { it.text },
                    localTime = formattedLocalTime(),
                    cursorEnabled = isAccessibilityEnabled.value,
                    installedApps = deviceController.getInstalledAppLabels(),
                    currentScreenSummary = deviceController.currentScreenSummaryForAi()
                ).collect { event ->
                    when (event) {
                        is ChatStreamEvent.Partial -> _streamingReply.value = event.accumulatedText
                        is ChatStreamEvent.Completed -> {
                            finalText = event.finalText
                            sourceNote = event.sourceNote
                        }
                    }
                }

                _streamingReply.value = null
                if (finalText.isNotBlank()) {
                    val (cleanReply, aiCursorGoal) = NivaAiCursorRouter.extractCursorGoalTag(finalText)
                    if (cleanReply.isNotBlank()) {
                        dataRepo.addMessage(sender = "ai", text = cleanReply, note = sourceNote)
                    }
                    lastActivityMs = System.currentTimeMillis()

                    if (!aiCursorGoal.isNullOrBlank()) {
                        var nextGoal: String? = aiCursorGoal
                        var finalAnswer = ""
                        var actionCount = 0
                        while (!nextGoal.isNullOrBlank() && actionCount < 3) {
                            val actionGoal = nextGoal ?: break
                            val actionCommand = NivaDeviceController.detectCommand(actionGoal)
                                ?: DeviceCommand.AutonomousUiGoal(actionGoal)
                            val execution = executeDeviceCommandTracked(
                                command = actionCommand,
                                voiceEnabled = false
                            )
                            val screenAfterAction = deviceController.currentScreenSummaryForAi()
                                ?: "स्क्रीन से पढ़ने योग्य टेक्स्ट उपलब्ध नहीं है।"
                            val observation = buildString {
                                appendLine("PHONE_ACTION_OBSERVATION")
                                appendLine("User's original request: $text")
                                appendLine("Previous cursor goal: $actionGoal")
                                appendLine("Device execution result: ${execution.replyText}")
                                appendLine("Visible screen after execution:")
                                appendLine(screenAfterAction)
                                appendLine("Use the observed screen content to answer the original request. If another phone action is necessary, append one [[CURSOR: ...]] tag. Never invent unseen screen content.")
                            }
                            var followupText = ""
                            var followupSource = "NIVA · n8n AI"
                            aiRepo.streamChatReply(
                                userMessage = observation,
                                engineMode = currentSettings.aiEngineMode,
                                webhookUrl = currentSettings.webhookUrl,
                                sessionId = sid,
                                recentConversation = buildRecentConversation() + NivaContextTurn(
                                    role = "user",
                                    content = observation
                                ),
                                memories = currentMemoriesList().take(30).map { it.text },
                                openTasks = currentOpenTasksList().take(15).map { it.text },
                                localTime = formattedLocalTime(),
                                cursorEnabled = isAccessibilityEnabled.value,
                                installedApps = deviceController.getInstalledAppLabels(),
                                currentScreenSummary = screenAfterAction
                            ).collect { event ->
                                if (event is ChatStreamEvent.Completed) {
                                    followupText = event.finalText
                                    followupSource = event.sourceNote
                                }
                            }
                            if (followupText.isBlank()) {
                                finalAnswer = execution.replyText
                                nextGoal = null
                            } else {
                                val (answerText, followupGoal) =
                                    NivaAiCursorRouter.extractCursorGoalTag(followupText)
                                if (answerText.isNotBlank()) {
                                    dataRepo.addMessage(
                                        sender = "ai",
                                        text = answerText,
                                        note = followupSource
                                    )
                                    finalAnswer = answerText
                                } else {
                                    finalAnswer = execution.replyText
                                }
                                nextGoal = followupGoal?.takeIf { it.isNotBlank() }
                            }
                            actionCount++
                        }
                        if (!nextGoal.isNullOrBlank()) {
                            finalAnswer = "मैंने कुछ कदम पूरे कर लिए हैं, लेकिन आगे के लिए और स्क्रीन जाँच की ज़रूरत है।"
                        }
                        _companionStatusText.value = "बातचीत जारी है"
                        if (currentSettings.voiceRepliesEnabled && finalAnswer.isNotBlank()) {
                            speakWithAutoListen(finalAnswer, isProactiveQuestion = false)
                        } else if (finalAnswer.isNotBlank() && looksLikeQuestion(finalAnswer)) {
                            _awaitingVoiceReply.value = true
                        }
                    } else {
                        _companionStatusText.value = "बातचीत जारी है"
                        if (currentSettings.voiceRepliesEnabled) {
                            speakWithAutoListen(
                                text = cleanReply,
                                isProactiveQuestion = false
                            )
                        } else if (looksLikeQuestion(cleanReply)) {
                            _awaitingVoiceReply.value = true
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _streamingReply.value = null
                Log.e(TAG, "Chat reply failed", e)
                val errorText = e.localizedMessage ?: "AI सर्वर से संपर्क नहीं हो सका।"
                dataRepo.addMessage(
                    sender = "ai",
                    text = "अभी जवाब प्राप्त नहीं हो सका: $errorText",
                    note = "Connection error"
                )
                _companionStatusText.value = "कनेक्शन की जाँच जरूरी है"
                _toastEvents.tryEmit(errorText)
            } finally {
                _isChatBusy.value = false
            }
        }
    }

    fun toggleVoiceInput() {
        if (isListening.value) {
            voiceManager.stopListening()
            _companionStatusText.value = if (_awaitingVoiceReply.value) {
                "जवाब देने के लिए होलोग्राम टैप करें"
            } else {
                "आपके जवाब का इंतज़ार"
            }
            return
        }
        startVoiceListening(silentOnTimeout = false)
    }

    fun onMicPermissionGrantedForAutoListen() {
        _micPermissionNeededForAutoListen.value = false
        if (_awaitingVoiceReply.value && !isListening.value && !isSpeaking.value && !_isChatBusy.value) {
            startVoiceListening(silentOnTimeout = true)
        }
    }

    private fun startVoiceListening(silentOnTimeout: Boolean) {
        if (!voiceManager.isRecognitionAvailable()) {
            if (!silentOnTimeout) {
                _toastEvents.tryEmit("इस डिवाइस पर voice recognition उपलब्ध नहीं है।")
            }
            return
        }
        _micPermissionNeededForAutoListen.value = false
        _companionStatusText.value = if (silentOnTimeout) {
            "जवाब सुन रही हूँ… बोलिए"
        } else {
            "सुन रही हूँ…"
        }
        voiceManager.startListening(
            onResult = { spoken ->
                _awaitingVoiceReply.value = false
                _companionStatusText.value = "बातचीत जारी है"
                sendChatMessage(spoken)
            },
            onError = { err ->
                _companionStatusText.value = "आपके जवाब का इंतज़ार"
                _toastEvents.tryEmit(err)
            },
            silentOnTimeout = silentOnTimeout,
            onQuietTimeout = {
                _companionStatusText.value = if (_awaitingVoiceReply.value) {
                    "जवाब सुनने को तैयार · बोलने के लिए टैप करें"
                } else {
                    "आपके जवाब का इंतज़ार"
                }
            }
        )
    }

    private fun speakWithAutoListen(
        text: String,
        isProactiveQuestion: Boolean
    ) {
        voiceManager.speak(
            text = text,
            onError = { err -> _toastEvents.tryEmit(err) },
            onDone = {
                val shouldAwait = isProactiveQuestion || looksLikeQuestion(text)
                if (shouldAwait) {
                    lastActivityMs = System.currentTimeMillis()
                    _awaitingVoiceReply.value = true
                    if (settings.value.autoListenAfterQuestion) {
                        viewModelScope.launch {
                            delay(AUTO_LISTEN_START_DELAY_MS)
                            if (voiceManager.hasAudioPermission()) {
                                if (!isListening.value && !isSpeaking.value && !_isChatBusy.value) {
                                    startVoiceListening(silentOnTimeout = true)
                                }
                            } else {
                                _micPermissionNeededForAutoListen.value = true
                                _companionStatusText.value = "जवाब सुनने के लिए माइक अनुमति दें"
                            }
                        }
                    } else {
                        _companionStatusText.value = "जवाब देने के लिए होलोग्राम टैप करें"
                    }
                }
            }
        )
    }

    fun stopSpeaking() {
        voiceManager.stopSpeaking()
    }

    fun speakMessage(text: String) {
        speakWithAutoListen(
            text = text,
            isProactiveQuestion = false
        )
    }

    fun addMemory(text: String, category: String) {
        viewModelScope.launch {
            val result = dataRepo.addMemory(text, category)
            if (result.isSuccess) {
                _toastEvents.tryEmit("Memory सहेज दी गई")
            } else {
                _toastEvents.tryEmit(result.exceptionOrNull()?.localizedMessage ?: "Memory save failed")
            }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            val result = dataRepo.deleteMemory(memoryId)
            if (result.isFailure) {
                _toastEvents.tryEmit("Memory delete failed")
            }
        }
    }

    fun addTask(text: String, reminder: String = "") {
        viewModelScope.launch {
            val result = dataRepo.addTask(text, reminder)
            if (result.isSuccess) {
                _toastEvents.tryEmit("Task जोड़ दिया गया")
            } else {
                _toastEvents.tryEmit(result.exceptionOrNull()?.localizedMessage ?: "Task save failed")
            }
        }
    }

    fun toggleTask(task: NivaTask) {
        viewModelScope.launch {
            val newState = !task.completed
            val result = dataRepo.toggleTask(task.id, newState)
            if (result.isSuccess) {
                _toastEvents.tryEmit(if (newState) "काम पूरा!" else "Task फिर से खुला")
            } else {
                _toastEvents.tryEmit("Task update failed")
            }
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            val result = dataRepo.deleteTask(taskId)
            if (result.isFailure) {
                _toastEvents.tryEmit("Task delete failed")
            }
        }
    }

    fun generateCreatorIdeas(topicHint: String) {
        if (_isGeneratingIdeas.value) return
        viewModelScope.launch {
            _isGeneratingIdeas.value = true
            try {
                val res = aiRepo.generateCreatorIdeas(
                    topicHint = topicHint,
                    memories = currentMemoriesList().map { it.text },
                    openTasks = currentOpenTasksList().map { it.text }
                )
                val drafts = res.getOrElse { err ->
                    _toastEvents.tryEmit(err.localizedMessage ?: "Ideas generation failed")
                    return@launch
                }
                val saveRes = dataRepo.saveCreatorIdeas(drafts)
                if (saveRes.isSuccess) {
                    _toastEvents.tryEmit("नए Creator Ideas तैयार हो गए!")
                } else {
                    _toastEvents.tryEmit("Ideas generated, but failed to save to cloud.")
                }
            } finally {
                _isGeneratingIdeas.value = false
            }
        }
    }

    fun deleteCreatorIdea(ideaId: String) {
        viewModelScope.launch {
            dataRepo.deleteCreatorIdea(ideaId)
        }
    }

    fun exploreResearch(topic: String) {
        val clean = topic.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _researchState.value = UiState.Loading
            val result = aiRepo.exploreResearchTopic(clean)
            result.fold(
                onSuccess = { report ->
                    _researchState.value = UiState.Success(report)
                },
                onFailure = { err ->
                    _researchState.value = UiState.Error(
                        err.localizedMessage ?: "Research failed. Please try again."
                    )
                }
            )
        }
    }

    fun setVoiceRepliesEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setVoiceRepliesEnabled(enabled)
            if (!enabled) voiceManager.stopSpeaking()
            _toastEvents.tryEmit(if (enabled) "Voice replies enabled" else "Voice replies disabled")
        }
    }

    fun setProactiveEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setProactiveEnabled(enabled)
            if (enabled) {
                _proactiveStatusText.value = "खुद बातचीत: चालू · ${settings.value.idleMinutes} मिनट"
                triggerProactiveCheckIfDue()
            } else {
                _proactiveStatusText.value = "खुद बातचीत: बंद"
            }
        }
    }

    fun setAutoListenAfterQuestion(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setAutoListenAfterQuestion(enabled)
            _toastEvents.tryEmit(
                if (enabled) "सवाल के बाद माइक अपने आप जवाब सुनने को तैयार रहेगा"
                else "सवाल के बाद ऑटो-माइक बंद किया गया"
            )
        }
    }

    fun saveIdleMinutes(minutes: Int) {
        if (minutes !in 1..1440) {
            _toastEvents.tryEmit("1 से 1440 मिनट के बीच समय डालें")
            return
        }
        viewModelScope.launch {
            prefs.setIdleMinutes(minutes)
            _toastEvents.tryEmit("समय सेव: $minutes मिनट")
            if (settings.value.proactiveEnabled) {
                _proactiveStatusText.value = "खुद बातचीत: चालू · $minutes मिनट"
                triggerProactiveCheckIfDue()
            }
        }
    }

    fun setAiEngineMode(mode: AiEngineMode) {
        viewModelScope.launch {
            prefs.setAiEngineMode(mode)
            _toastEvents.tryEmit("AI Engine: ${mode.label}")
        }
    }

    fun setWebhookUrl(url: String) {
        viewModelScope.launch {
            prefs.setWebhookUrl(url)
            _toastEvents.tryEmit("Webhook URL saved")
        }
    }

    fun clearAllUserData() {
        viewModelScope.launch {
            val res = dataRepo.clearAllUserData()
            if (res.isSuccess) {
                _toastEvents.tryEmit("सभी नोट्स, टास्क और चैट साफ़ कर दिए गए")
            } else {
                _toastEvents.tryEmit("डेटा साफ़ करने में समस्या आई")
            }
        }
    }

    fun notifyToast(message: String) {
        _toastEvents.tryEmit(message)
    }

    fun openCursorAccessibilitySettings() {
        _showAccessibilitySetupPrompt.value = false
        deviceController.openAccessibilitySettings()
    }

    fun dismissAccessibilityPrompt() {
        _showAccessibilitySetupPrompt.value = false
    }

    fun stopDeviceAutomation() {
        deviceController.requestStopAutomation()
        activeAutomationJob?.cancel()
        activeAutomationJob = null
        _companionStatusText.value = "कर्सर कंट्रोल रोका गया"
    }

    fun testLiveCursor() {
        if (!isAccessibilityEnabled.value) {
            _showAccessibilitySetupPrompt.value = true
            return
        }
        viewModelScope.launch {
            val ok = deviceController.runCursorDemo()
            if (ok) {
                _toastEvents.tryEmit("AI कर्सर बिल्कुल सही काम कर रहा है!")
            } else {
                _showAccessibilitySetupPrompt.value = true
            }
        }
    }

    private suspend fun executeDeviceCommandTracked(
        command: DeviceCommand,
        voiceEnabled: Boolean,
        preAckText: String? = null
    ): DeviceExecutionResult {
        if (voiceEnabled && !preAckText.isNullOrBlank()) {
            voiceManager.speak(text = preAckText)
        }
        var executionResult = DeviceExecutionResult(
            handled = false,
            replyText = "डिवाइस कमांड पूरी होने की पुष्टि नहीं मिली।"
        )
        val job = viewModelScope.launch {
            val result = deviceController.executeCommand(command)
            executionResult = result
            dataRepo.addMessage(
                sender = "ai",
                text = result.replyText,
                note = "NIVA · AI Cursor"
            )
            _companionStatusText.value = "कमांड पूरी हुई"
            lastActivityMs = System.currentTimeMillis()
            if (result.needsAccessibilityPrompt) {
                _showAccessibilitySetupPrompt.value = true
            }
            if (voiceEnabled) {
                speakWithAutoListen(
                    text = result.replyText,
                    isProactiveQuestion = false
                )
            }
        }
        activeAutomationJob = job
        try {
            job.join()
        } finally {
            if (activeAutomationJob === job) {
                activeAutomationJob = null
            }
        }
        return executionResult
    }

    private fun pickNextProactiveTopic(
        memories: List<String>,
        openTasks: List<String>,
        recentConversation: List<NivaContextTurn>
    ): ProactiveTopic {
        val topics = ProactiveTopic.entries
        for (offset in topics.indices) {
            val candidate = topics[(proactiveTopicIndex + offset) % topics.size]
            val usable = when (candidate) {
                ProactiveTopic.CONVERSATION_HISTORY -> recentConversation.isNotEmpty()
                ProactiveTopic.SAVED_MEMORIES -> memories.isNotEmpty()
                ProactiveTopic.TASK_CHECKIN -> openTasks.isNotEmpty() || offset == topics.lastIndex
                ProactiveTopic.FRESH_DISCUSSION, ProactiveTopic.DAILY_WELLBEING -> true
            }
            if (usable) {
                proactiveTopicIndex = (proactiveTopicIndex + offset + 1) % topics.size
                return candidate
            }
        }
        proactiveTopicIndex = (proactiveTopicIndex + 1) % topics.size
        return ProactiveTopic.FRESH_DISCUSSION
    }

    private fun looksLikeQuestion(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.contains("?") ||
            trimmed.contains("？") ||
            trimmed.endsWith("बताओ") ||
            trimmed.endsWith("बताइए") ||
            trimmed.contains("क्या आप") ||
            trimmed.contains("क्या तुम")
    }

    private fun currentMemoriesList(): List<NivaMemory> =
        (memoriesState.value as? UiState.Success)?.data ?: emptyList()

    private fun currentOpenTasksList(): List<NivaTask> =
        ((tasksState.value as? UiState.Success)?.data ?: emptyList()).filter { !it.completed }

    private fun buildRecentConversation(): List<NivaContextTurn> {
        val msgs = (messagesState.value as? UiState.Success)?.data ?: emptyList()
        return msgs.takeLast(16).map {
            NivaContextTurn(
                role = if (it.sender == "user") "user" else "assistant",
                content = it.text
            )
        }
    }

    private fun formattedLocalTime(): String {
        return DateFormat.getDateTimeInstance(
            DateFormat.MEDIUM,
            DateFormat.SHORT,
            Locale.forLanguageTag("hi-IN")
        ).format(Date())
    }

    private fun unwrapFirestoreError(op: String, error: Throwable): UiState.Error {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error in $op", rootError)
        return UiState.Error(rootError.localizedMessage ?: "Failed to load data")
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }

    private companion object {
        const val TAG = "NivaViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val PROACTIVE_POLL_INTERVAL_MS = 15_000L
        const val MIN_PROACTIVE_COOLDOWN_MS = 60_000L
        const val AUTO_LISTEN_START_DELAY_MS = 350L
        const val INITIAL_GREETING_TEXT = "नमस्ते! मैं निवा हूँ, आपकी साथी। बताइए आज मैं आपकी क्या मदद कर सकती हूँ?"
    }
}
