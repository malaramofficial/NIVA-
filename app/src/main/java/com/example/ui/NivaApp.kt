package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.control.NivaDeviceController
import com.example.data.model.UiState
import com.example.data.preferences.CompanionPreferences
import com.example.data.repository.NivaAiRepository
import com.example.data.repository.NivaDataRepository
import com.example.notifications.MorningBriefScheduler
import com.example.notifications.NivaNotificationHelper
import com.example.ui.components.NivaMiniOrb
import com.example.ui.components.cosmicBackground
import com.example.ui.screens.BriefingScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.CreatorStudioScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.ResearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.theme.NivaPanel
import com.example.ui.theme.NivaViolet
import com.example.voice.NivaVoiceManager

object NivaRoutes {
    const val CHAT = "chat"
    const val MEMORY = "memory"
    const val TASKS = "tasks"
    const val CREATOR = "creator"
    const val BRIEFING = "briefing"
    const val RESEARCH = "research"
    const val SETTINGS = "settings"
}

private data class NavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val PrimaryBottomNavItems = listOf(
    NavItem(NivaRoutes.CHAT, "Chat", Icons.Rounded.Forum, Icons.Outlined.Forum),
    NavItem(NivaRoutes.MEMORY, "Memory", Icons.Rounded.Bookmark, Icons.Outlined.BookmarkBorder),
    NavItem(NivaRoutes.TASKS, "Tasks", Icons.Rounded.CheckCircle, Icons.Outlined.CheckCircle),
    NavItem(NivaRoutes.CREATOR, "Studio", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
    NavItem(NivaRoutes.BRIEFING, "Today", Icons.Rounded.WbSunny, Icons.Outlined.WbSunny)
)

private val RailNavItems = PrimaryBottomNavItems + listOf(
    NavItem(NivaRoutes.RESEARCH, "Research", Icons.Rounded.Search, Icons.Outlined.Search),
    NavItem(NivaRoutes.SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
)

@Composable
fun AppContent(
    launchAction: String? = null,
    onLaunchActionConsumed: () -> Unit = {}
) {
    val viewModel: NivaViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                NivaViewModel(
                    dataRepo = NivaDataRepository(app),
                    aiRepo = NivaAiRepository(),
                    prefs = CompanionPreferences(app),
                    voiceManager = NivaVoiceManager(app),
                    notificationHelper = NivaNotificationHelper(app),
                    deviceController = NivaDeviceController(app),
                    morningScheduler = MorningBriefScheduler(app)
                )
            }
        }
    )

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val creatorIdeasState by viewModel.creatorIdeasState.collectAsStateWithLifecycle()
    val isChatBusy by viewModel.isChatBusy.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val kokoroDownloadState by viewModel.kokoroDownloadState.collectAsStateWithLifecycle()
    val presence by viewModel.presence.collectAsStateWithLifecycle()
    val companionStatusText by viewModel.companionStatusText.collectAsStateWithLifecycle()
    val proactiveStatusText by viewModel.proactiveStatusText.collectAsStateWithLifecycle()
    val activeProactiveTopic by viewModel.activeProactiveTopic.collectAsStateWithLifecycle()
    val awaitingVoiceReply by viewModel.awaitingVoiceReply.collectAsStateWithLifecycle()
    val micPermissionNeededForAutoListen by viewModel.micPermissionNeededForAutoListen.collectAsStateWithLifecycle()
    val isGeneratingIdeas by viewModel.isGeneratingIdeas.collectAsStateWithLifecycle()
    val researchState by viewModel.researchState.collectAsStateWithLifecycle()
    val meetingNotesState by viewModel.meetingNotesState.collectAsStateWithLifecycle()
    val isExtractingMeetingNote by viewModel.isExtractingMeetingNote.collectAsStateWithLifecycle()
    val isGeneratingMorningBrief by viewModel.isGeneratingMorningBrief.collectAsStateWithLifecycle()
    val morningBriefText by viewModel.morningBriefText.collectAsStateWithLifecycle()
    val preMarketBriefState by viewModel.preMarketBriefState.collectAsStateWithLifecycle()
    val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
    val isAutomating by viewModel.isAutomating.collectAsStateWithLifecycle()
    val automationStatus by viewModel.automationStatus.collectAsStateWithLifecycle()
    val showAccessibilitySetupPrompt by viewModel.showAccessibilitySetupPrompt.collectAsStateWithLifecycle()

    val memories = (memoriesState as? UiState.Success)?.data ?: emptyList()
    val tasks = (tasksState as? UiState.Success)?.data ?: emptyList()
    val openTasks = remember(tasks) { tasks.filter { !it.completed } }
    val messages = (messagesState as? UiState.Success)?.data ?: emptyList()

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(launchAction) {
        if (launchAction == NivaNotificationHelper.LAUNCH_SPEAK_DAILY_PLAN) {
            viewModel.speakDailyVoicePlan(alsoLogInChat = true)
            onLaunchActionConsumed()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.triggerProactiveCheckIfDue()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .cosmicBackground()
    ) {
        val isWideScreen = maxWidth >= 700.dp

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.statusBars,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar(
                        containerColor = NivaPanel.copy(alpha = 0.96f),
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        PrimaryBottomNavItems.forEach { item ->
                            val selected = currentDestination?.hierarchy?.any { it.route == item.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = NivaViolet.copy(alpha = 0.2f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_${item.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen) {
                    NavigationRail(
                        containerColor = NivaPanel.copy(alpha = 0.92f),
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                        header = {
                            NivaMiniOrb(
                                isBusy = isChatBusy || isListening,
                                size = 40.dp,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            RailNavItems.forEach { item ->
                                val selected = currentDestination?.hierarchy?.any { it.route == item.route } == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = { Text(item.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = NivaViolet.copy(alpha = 0.2f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("rail_${item.route}")
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (isWideScreen) Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                            else Modifier
                        )
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = NivaRoutes.CHAT
                    ) {
                        composable(NivaRoutes.CHAT) {
                            ChatScreen(
                                messages = messages,
                                streamingReply = streamingReply,
                                isBusy = isChatBusy,
                                isListening = isListening,
                                isSpeaking = isSpeaking,
                                presence = presence,
                                companionStatusText = companionStatusText,
                                proactiveStatusText = proactiveStatusText,
                                activeProactiveTopic = activeProactiveTopic,
                                awaitingVoiceReply = awaitingVoiceReply,
                                autoListenAfterQuestion = settings.autoListenAfterQuestion,
                                micPermissionNeededForAutoListen = micPermissionNeededForAutoListen,
                                memoriesCount = memories.size,
                                openTasksCount = openTasks.size,
                                isAccessibilityEnabled = isAccessibilityEnabled,
                                isAutomating = isAutomating,
                                automationStatus = automationStatus,
                                showAccessibilitySetupPrompt = showAccessibilitySetupPrompt,
                                voiceEngineMode = settings.voiceEngineMode,
                                kokoroDownloadState = kokoroDownloadState,
                                onDownloadOrRetryKokoro = viewModel::downloadOrRetryKokoro,
                                onSendMessage = viewModel::sendChatMessage,
                                onToggleVoiceInput = viewModel::toggleVoiceInput,
                                onToggleAutoListenAfterQuestion = viewModel::setAutoListenAfterQuestion,
                                onTriggerProactiveNow = viewModel::triggerProactiveNow,
                                onMicPermissionGrantedForAutoListen = viewModel::onMicPermissionGrantedForAutoListen,
                                onSpeakMessage = viewModel::speakMessage,
                                onStopSpeaking = viewModel::stopSpeaking,
                                onOpenAccessibilitySettings = viewModel::openCursorAccessibilitySettings,
                                onDismissAccessibilityPrompt = viewModel::dismissAccessibilityPrompt,
                                onStopAutomation = viewModel::stopDeviceAutomation,
                                onTestLiveCursor = viewModel::testLiveCursor,
                                onOpenResearch = { navController.navigate(NivaRoutes.RESEARCH) },
                                onOpenSettings = { navController.navigate(NivaRoutes.SETTINGS) },
                                onPermissionDenied = viewModel::notifyToast
                            )
                        }
                        composable(NivaRoutes.MEMORY) {
                            MemoryScreen(
                                memoriesState = memoriesState,
                                onAddMemory = viewModel::addMemory,
                                onDeleteMemory = viewModel::deleteMemory
                            )
                        }
                        composable(NivaRoutes.TASKS) {
                            TasksScreen(
                                tasksState = tasksState,
                                onAddTask = viewModel::addTask,
                                onToggleTask = viewModel::toggleTask,
                                onDeleteTask = viewModel::deleteTask
                            )
                        }
                        composable(NivaRoutes.CREATOR) {
                            CreatorStudioScreen(
                                ideasState = creatorIdeasState,
                                creatorGoal = settings.creatorGoal,
                                isGenerating = isGeneratingIdeas,
                                onGenerateIdeas = viewModel::generateCreatorIdeas,
                                onDeleteIdea = viewModel::deleteCreatorIdea,
                                onAddIdeaToTasks = viewModel::addCreatorIdeaAsTask,
                                onUpdateCreatorGoal = viewModel::updateCreatorGoal,
                                onCopied = viewModel::notifyToast
                            )
                        }
                        composable(NivaRoutes.BRIEFING) {
                            BriefingScreen(
                                openTasks = openTasks,
                                memoriesCount = memories.size,
                                morningBriefEnabled = settings.morningBriefEnabled,
                                morningBriefHour = settings.morningBriefHour,
                                morningBriefMinute = settings.morningBriefMinute,
                                morningBriefText = morningBriefText,
                                isGeneratingMorningBrief = isGeneratingMorningBrief,
                                meetingNotesState = meetingNotesState,
                                isExtractingMeetingNote = isExtractingMeetingNote,
                                isListening = isListening,
                                preMarketBriefState = preMarketBriefState,
                                onUpdateMorningSchedule = viewModel::updateMorningSchedule,
                                onSpeakDailyPlanNow = { viewModel.speakDailyVoicePlan(alsoLogInChat = false) },
                                onDictateIntoField = viewModel::dictateIntoField,
                                onExtractAndSaveMeetingNote = viewModel::extractAndSaveMeetingNote,
                                onAddMeetingActionsToTasks = viewModel::addMeetingActionsToTasks,
                                onDeleteMeetingNote = viewModel::deleteMeetingNote,
                                onFetchPreMarketBrief = { viewModel.fetchPreMarketBrief(alsoLogInChat = false) },
                                onSpeakText = viewModel::speakMessage,
                                onNotifyToast = viewModel::notifyToast,
                                onOpenTasks = { navigateTopLevel(NivaRoutes.TASKS) },
                                onOpenResearch = { navController.navigate(NivaRoutes.RESEARCH) },
                                onOpenSettings = { navController.navigate(NivaRoutes.SETTINGS) }
                            )
                        }
                        composable(NivaRoutes.RESEARCH) {
                            ResearchScreen(
                                researchState = researchState,
                                onExploreTopic = viewModel::exploreResearch,
                                showBackButton = !isWideScreen,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(NivaRoutes.SETTINGS) {
                            SettingsScreen(
                                settings = settings,
                                kokoroDownloadState = kokoroDownloadState,
                                isAccessibilityEnabled = isAccessibilityEnabled,
                                showBackButton = !isWideScreen,
                                onBack = { navController.popBackStack() },
                                onToggleVoiceReplies = viewModel::setVoiceRepliesEnabled,
                                onSelectVoiceEngineMode = viewModel::setVoiceEngineMode,
                                onSelectKokoroVoiceId = viewModel::setKokoroVoiceId,
                                onSaveKokoroServerUrl = viewModel::setKokoroServerUrl,
                                onSelectKokoroSpeechSpeed = viewModel::setKokoroSpeechSpeed,
                                onDownloadOrRetryKokoro = viewModel::downloadOrRetryKokoro,
                                onTestKokoroVoice = viewModel::testKokoroVoice,
                                onToggleProactive = viewModel::setProactiveEnabled,
                                onToggleAutoListenAfterQuestion = viewModel::setAutoListenAfterQuestion,
                                onSaveIdleMinutes = viewModel::saveIdleMinutes,
                                onSelectAiEngine = viewModel::setAiEngineMode,
                                onSaveWebhookUrl = viewModel::setWebhookUrl,
                                onOpenAccessibilitySettings = viewModel::openCursorAccessibilitySettings,
                                onTestLiveCursor = viewModel::testLiveCursor,
                                onClearData = viewModel::clearAllUserData,
                                onToast = viewModel::notifyToast
                            )
                        }
                    }
                }
            }
        }
    }
}
