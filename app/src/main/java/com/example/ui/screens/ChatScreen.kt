package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.CompanionPresence
import com.example.data.model.NivaMessage
import com.example.data.model.ProactiveTopic
import com.example.data.model.VoiceEngineMode
import com.example.ui.components.NivaGlassCard
import com.example.ui.components.NivaHologram
import com.example.ui.components.NivaMiniOrb
import com.example.ui.components.NivaStatusPill
import com.example.ui.theme.NivaCyan
import com.example.ui.theme.NivaGreen
import com.example.ui.theme.NivaLine
import com.example.ui.theme.NivaPanel
import com.example.ui.theme.NivaPanelElevated
import com.example.ui.theme.NivaPink
import com.example.ui.theme.NivaSurfaceCard
import com.example.ui.theme.NivaViolet
import com.example.ui.theme.NivaVioletDeep
import com.example.voice.KokoroDownloadState

private data class QuickPromptItem(
    val label: String,
    val prompt: String
)

private val QuickPrompts = listOf(
    QuickPromptItem("☀ आज का प्लान सुनें", "आज का पूरा प्लान सुनाओ"),
    QuickPromptItem("📈 Pre-Market Report", "आज की Pre-Market रिपोर्ट बताओ"),
    QuickPromptItem("🌐 Browser सर्च", "ब्राउज़र खोलकर आज का मौसम सर्च करो"),
    QuickPromptItem("⏰ 5:00 AM अलार्म", "सुबह 5:00 के लिए अलार्म लगाना है"),
    QuickPromptItem("▶ YouTube खोलो", "YouTube खोलो"),
    QuickPromptItem("✦ Idea", "आज के लिए एक क्रिएटर आइडिया बताओ"),
    QuickPromptItem("⌁ Save memory", "मेरी एक बात याद रखो: मैं NIVA बना रहा हूँ"),
    QuickPromptItem("⌕ Research", "एक रिसर्च टॉपिक समझाओ: AI एजेंट")
)

@Composable
fun ChatScreen(
    messages: List<NivaMessage>,
    streamingReply: String?,
    isBusy: Boolean,
    isListening: Boolean,
    isSpeaking: Boolean,
    presence: CompanionPresence,
    companionStatusText: String,
    proactiveStatusText: String,
    activeProactiveTopic: ProactiveTopic?,
    awaitingVoiceReply: Boolean,
    autoListenAfterQuestion: Boolean,
    micPermissionNeededForAutoListen: Boolean,
    memoriesCount: Int,
    openTasksCount: Int,
    isAccessibilityEnabled: Boolean,
    isAutomating: Boolean,
    automationStatus: String?,
    showAccessibilitySetupPrompt: Boolean,
    voiceEngineMode: VoiceEngineMode,
    kokoroDownloadState: KokoroDownloadState,
    onDownloadOrRetryKokoro: () -> Unit,
    onSendMessage: (String) -> Unit,
    onToggleVoiceInput: () -> Unit,
    onToggleAutoListenAfterQuestion: (Boolean) -> Unit,
    onTriggerProactiveNow: () -> Unit,
    onMicPermissionGrantedForAutoListen: () -> Unit,
    onSpeakMessage: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onDismissAccessibilityPrompt: () -> Unit,
    onStopAutomation: () -> Unit,
    onTestLiveCursor: () -> Unit,
    onOpenResearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onPermissionDenied: (String) -> Unit
) {
    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var showHologramStage by rememberSaveable { mutableStateOf(true) }
    var showCursorSetupDialog by rememberSaveable { mutableStateOf(false) }
    var pendingPermissionForAutoListen by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingPermissionForAutoListen) {
                pendingPermissionForAutoListen = false
                onMicPermissionGrantedForAutoListen()
            } else {
                onToggleVoiceInput()
            }
        } else {
            pendingPermissionForAutoListen = false
            onPermissionDenied("Voice input के लिए microphone अनुमति आवश्यक है।")
        }
    }

    fun requestOrToggleVoice() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            onToggleVoiceInput()
        } else {
            pendingPermissionForAutoListen = false
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(messages.size, streamingReply) {
        val itemCount = (if (messages.isEmpty()) 1 else messages.size) +
            (if (streamingReply != null) 1 else 0)
        if (itemCount > 0) {
            listState.animateScrollToItem(itemCount - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showHologramStage = !showHologramStage }
                    .padding(4.dp)
                    .testTag("toggle_orb_panel")
            ) {
                NivaMiniOrb(isBusy = isBusy || isListening || awaitingVoiceReply)
                Spacer(Modifier.width(10.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "NIVA",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showHologramStage) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "Toggle hologram stage",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = when {
                            isListening -> "सुन रही हूँ…"
                            isBusy -> "NIVA सोच रही है…"
                            isSpeaking -> "बोल रही हूँ…"
                            awaitingVoiceReply -> "जवाब सुनने को तैयार"
                            else -> "HUD ONLINE · $openTasksCount Tasks Active"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (awaitingVoiceReply || isListening) NivaCyan else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (isSpeaking) {
                    IconButton(
                        onClick = onStopSpeaking,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("stop_speaking_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = "Stop speaking",
                            tint = NivaPink
                        )
                    }
                }
                IconButton(
                    onClick = onOpenResearch,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("open_research_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Open Research Desk",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("open_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Open Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Always-Visible Living Hologram Personal Assistant Stage
        AnimatedVisibility(visible = showHologramStage) {
            NivaGlassCard(
                borderColor = when {
                    isListening -> NivaPink.copy(alpha = 0.7f)
                    awaitingVoiceReply -> NivaCyan.copy(alpha = 0.65f)
                    isSpeaking -> NivaGreen.copy(alpha = 0.6f)
                    else -> NivaLine
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("living_hologram_stage")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable {
                                    if (isSpeaking) {
                                        onStopSpeaking()
                                    } else {
                                        requestOrToggleVoice()
                                    }
                                }
                                .testTag("hologram_avatar_tap")
                        ) {
                            NivaHologram(
                                presence = presence,
                                awaitingReply = awaitingVoiceReply,
                                size = 118.dp
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val (pillText, pillColor) = when {
                                    isListening -> "सुन रही हूँ" to NivaPink
                                    isSpeaking -> "बोल रही हूँ" to NivaGreen
                                    isBusy -> "सोच रही हूँ" to NivaCyan
                                    awaitingVoiceReply -> "जवाब सुनने को तैयार" to NivaCyan
                                    presence == CompanionPresence.PROACTIVE -> "खुद बात शुरू की" to NivaCyan
                                    else -> "HUD · ONLINE" to NivaGreen
                                }
                                NivaStatusPill(
                                    text = pillText,
                                    dotColor = pillColor
                                )
                            }

                            Text(
                                text = when {
                                    isAutomating && !automationStatus.isNullOrBlank() -> "✦ $automationStatus"
                                    else -> "✦ $companionStatusText"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isAutomating) NivaCyan else MaterialTheme.colorScheme.onSurface
                            )

                            Text(
                                text = if (activeProactiveTopic != null) {
                                    "✦ टॉपिक: ${activeProactiveTopic.hindiLabel}"
                                } else {
                                    "✦ $proactiveStatusText"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                MiniStatChip(label = "Notes", value = memoriesCount)
                                MiniStatChip(label = "Tasks", value = openTasksCount)
                            }
                        }
                    }

                    // Interactive Hands-Free Reply & Multi-Topic Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (micPermissionNeededForAutoListen) {
                            Surface(
                                onClick = {
                                    pendingPermissionForAutoListen = true
                                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                shape = CircleShape,
                                color = NivaPink.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, NivaPink),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("grant_mic_auto_listen_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Mic,
                                        contentDescription = "Allow microphone for voice reply",
                                        tint = NivaPink,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "जवाब सुनने को माइक चालू करें",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        } else {
                            Surface(
                                onClick = { requestOrToggleVoice() },
                                shape = CircleShape,
                                color = if (isListening || awaitingVoiceReply) {
                                    NivaCyan.copy(alpha = 0.18f)
                                } else {
                                    NivaPanel
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isListening || awaitingVoiceReply) NivaCyan else NivaLine
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("hologram_reply_listen_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                        contentDescription = "Reply to NIVA by voice",
                                        tint = if (isListening) NivaPink else NivaCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = when {
                                            isListening -> "सुनना रोकें"
                                            awaitingVoiceReply -> "जवाब बोलें"
                                            else -> "बोलकर बात करें"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = { onToggleAutoListenAfterQuestion(!autoListenAfterQuestion) },
                            shape = CircleShape,
                            color = if (autoListenAfterQuestion) NivaGreen.copy(alpha = 0.16f) else NivaPanel,
                            border = BorderStroke(
                                1.dp,
                                if (autoListenAfterQuestion) NivaGreen.copy(alpha = 0.65f) else NivaLine
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("auto_listen_option_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Hearing,
                                    contentDescription = "Toggle always-ready listening after NIVA asks a question",
                                    tint = if (autoListenAfterQuestion) NivaGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (autoListenAfterQuestion) {
                                        "सवाल के बाद सुनें: चालू"
                                    } else {
                                        "सवाल के बाद सुनें: बंद"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (autoListenAfterQuestion) NivaGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            onClick = onTriggerProactiveNow,
                            enabled = !isBusy && !isListening && !isSpeaking,
                            shape = CircleShape,
                            color = NivaPanel,
                            border = BorderStroke(1.dp, NivaViolet.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("proactive_topic_now_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Forum,
                                    contentDescription = "Ask NIVA to start a topic",
                                    tint = NivaViolet,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "नया टॉपिक पूछें",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                if (isAutomating) {
                                    onStopAutomation()
                                } else {
                                    showCursorSetupDialog = true
                                }
                            },
                            shape = CircleShape,
                            color = when {
                                isAutomating -> NivaPink.copy(alpha = 0.20f)
                                isAccessibilityEnabled -> NivaGreen.copy(alpha = 0.16f)
                                else -> NivaCyan.copy(alpha = 0.14f)
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isAutomating -> NivaPink
                                    isAccessibilityEnabled -> NivaGreen.copy(alpha = 0.65f)
                                    else -> NivaCyan.copy(alpha = 0.65f)
                                }
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cursor_control_status_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isAutomating) Icons.Rounded.Stop else Icons.Rounded.Mouse,
                                    contentDescription = "AI Cursor and phone control status",
                                    tint = when {
                                        isAutomating -> NivaPink
                                        isAccessibilityEnabled -> NivaGreen
                                        else -> NivaCyan
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = when {
                                        isAutomating -> "कर्सर रोकें"
                                        isAccessibilityEnabled -> "कर्सर: सक्रिय"
                                        else -> "कर्सर चालू करें"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when {
                                        isAutomating -> NivaPink
                                        isAccessibilityEnabled -> NivaGreen
                                        else -> NivaCyan
                                    }
                                )
                            }
                        }

                        if (voiceEngineMode == VoiceEngineMode.KOKORO_ON_DEVICE) {
                            Surface(
                                onClick = {
                                    when (kokoroDownloadState) {
                                        is KokoroDownloadState.Ready -> onOpenSettings()
                                        is KokoroDownloadState.Downloading -> onOpenSettings()
                                        is KokoroDownloadState.NotDownloaded,
                                        is KokoroDownloadState.Error -> onDownloadOrRetryKokoro()
                                    }
                                },
                                shape = CircleShape,
                                color = when (kokoroDownloadState) {
                                    is KokoroDownloadState.Ready -> NivaGreen.copy(alpha = 0.16f)
                                    is KokoroDownloadState.Downloading -> NivaCyan.copy(alpha = 0.16f)
                                    is KokoroDownloadState.Error -> NivaPink.copy(alpha = 0.18f)
                                    is KokoroDownloadState.NotDownloaded -> NivaPanel
                                },
                                border = BorderStroke(
                                    1.dp,
                                    when (kokoroDownloadState) {
                                        is KokoroDownloadState.Ready -> NivaGreen.copy(alpha = 0.65f)
                                        is KokoroDownloadState.Downloading -> NivaCyan.copy(alpha = 0.65f)
                                        is KokoroDownloadState.Error -> NivaPink
                                        is KokoroDownloadState.NotDownloaded -> NivaLine
                                    }
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("kokoro_status_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Kokoro-82M voice status",
                                        tint = when (kokoroDownloadState) {
                                            is KokoroDownloadState.Ready -> NivaGreen
                                            is KokoroDownloadState.Downloading -> NivaCyan
                                            is KokoroDownloadState.Error -> NivaPink
                                            is KokoroDownloadState.NotDownloaded -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = when (kokoroDownloadState) {
                                            is KokoroDownloadState.Ready -> "Kokoro-82M: सक्रिय"
                                            is KokoroDownloadState.Downloading -> "Kokoro: ${kokoroDownloadState.progressPercent}%"
                                            is KokoroDownloadState.Error -> "Kokoro: फिर कोशिश करें"
                                            is KokoroDownloadState.NotDownloaded -> "Kokoro डाउनलोड करें"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Messages List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Welcome greeting when history is empty
            if (messages.isEmpty()) {
                item(key = "welcome_header") {
                    AiBubble(
                        text = "नमस्ते! मैं NIVA हूँ। आप मुझसे बात कर सकते हैं। मैं आपकी पिछली बातचीत और सहेजी गई बातों के आधार पर आगे के सवाल भी पूछ सकती हूँ।",
                        note = "Your personal AI companion"
                    )
                }
            }

            items(messages, key = { it.id }) { msg ->
                if (msg.sender == "user") {
                    UserBubble(text = msg.text)
                } else {
                    AiBubble(
                        text = msg.text,
                        note = msg.note,
                        onSpeakClick = { onSpeakMessage(msg.text) }
                    )
                }
            }

            if (streamingReply != null) {
                item(key = "streaming_bubble") {
                    if (streamingReply.isBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(NivaSurfaceCard)
                                .border(1.dp, NivaLine, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = NivaCyan,
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "NIVA सोच रही है…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        AiBubble(text = streamingReply, note = "NIVA · Streaming")
                    }
                }
            }
        }

        // Quick Prompt Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickPrompts.forEachIndexed { idx, item ->
                Surface(
                    onClick = { onSendMessage(item.prompt) },
                    enabled = !isBusy,
                    shape = CircleShape,
                    color = NivaPanelElevated,
                    border = BorderStroke(1.dp, NivaLine),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("quick_prompt_$idx")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Input Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = { requestOrToggleVoice() },
                shape = RoundedCornerShape(14.dp),
                color = if (isListening) NivaPink.copy(alpha = 0.25f) else NivaSurfaceCard,
                border = BorderStroke(
                    1.dp,
                    if (isListening) NivaPink else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("voice_mic_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isListening) "Stop listening" else "Speak to NIVA",
                        tint = if (isListening) NivaPink else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = {
                    Text(
                        text = "NIVA से कुछ भी कहो…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                singleLine = false,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (inputText.isNotBlank() && !isBusy) {
                            onSendMessage(inputText)
                            inputText = ""
                        }
                    }
                ),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NivaPanel,
                    unfocusedContainerColor = NivaPanel,
                    focusedBorderColor = NivaViolet,
                    unfocusedBorderColor = NivaLine,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_input_field")
            )

            Surface(
                onClick = {
                    if (inputText.isNotBlank() && !isBusy) {
                        onSendMessage(inputText)
                        inputText = ""
                    }
                },
                enabled = inputText.isNotBlank() && !isBusy,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("chat_send_button")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.linearGradient(
                                if (inputText.isNotBlank() && !isBusy) {
                                    listOf(NivaViolet, NivaCyan)
                                } else {
                                    listOf(NivaSurfaceCard, NivaSurfaceCard)
                                }
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isBusy) Icons.Rounded.GraphicEq else Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send message",
                        tint = if (inputText.isNotBlank() && !isBusy) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }

    if (showCursorSetupDialog || showAccessibilitySetupPrompt) {
        AlertDialog(
            onDismissRequest = {
                showCursorSetupDialog = false
                onDismissAccessibilityPrompt()
            },
            title = {
                Text(
                    text = if (isAccessibilityEnabled) {
                        "NIVA AI Cursor सक्रिय है"
                    } else {
                        "NIVA AI Cursor Control चालू करें"
                    }
                )
            },
            text = {
                Text(
                    text = if (isAccessibilityEnabled) {
                        "कर्सर कंट्रोल चालू है! अब आप कह सकते हैं:\n• \"सुबह 5:00 के लिए अलार्म लगाओ\"\n• \"YouTube खोलो और लो-फाई म्यूजिक सर्च करो\"\n• \"Settings पर क्लिक करो\" या \"नीचे स्क्रॉल करो\""
                    } else {
                        "मोबाइल स्क्रीन पर लाइव कर्सर दिखाने, दूसरे ऐप्स में खुद क्लिक करने और अलार्म/सर्च जैसे काम पूरे करने के लिए Accessibility Settings में \"NIVA AI Cursor & Control\" को चालू करें।"
                    }
                )
            },
            confirmButton = {
                if (isAccessibilityEnabled) {
                    Button(
                        onClick = {
                            showCursorSetupDialog = false
                            onTestLiveCursor()
                        },
                        modifier = Modifier.testTag("dialog_test_cursor_button")
                    ) {
                        Text("कर्सर टेस्ट करें")
                    }
                } else {
                    Button(
                        onClick = {
                            showCursorSetupDialog = false
                            onOpenAccessibilitySettings()
                        },
                        modifier = Modifier.testTag("dialog_open_accessibility_button")
                    ) {
                        Text("Accessibility Settings खोलें")
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isAccessibilityEnabled) {
                        TextButton(
                            onClick = {
                                showCursorSetupDialog = false
                                onOpenAccessibilitySettings()
                            },
                            modifier = Modifier.testTag("dialog_open_accessibility_button")
                        ) {
                            Text("Settings")
                        }
                    }
                    TextButton(
                        onClick = {
                            showCursorSetupDialog = false
                            onDismissAccessibilityPrompt()
                        },
                        modifier = Modifier.testTag("dialog_dismiss_accessibility_button")
                    ) {
                        Text("बंद करें")
                    }
                }
            }
        )
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp))
                .background(
                    brush = Brush.linearGradient(
                        listOf(NivaVioletDeep, NivaViolet.copy(alpha = 0.85f))
                    )
                )
                .padding(horizontal = 15.dp, vertical = 12.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@Composable
private fun AiBubble(
    text: String,
    note: String,
    onSpeakClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp))
                .background(NivaSurfaceCard)
                .border(
                    1.dp,
                    NivaLine,
                    RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
                )
                .padding(horizontal = 15.dp, vertical = 12.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (note.isNotBlank() || onSpeakClick != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (note.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    if (onSpeakClick != null) {
                        IconButton(
                            onClick = onSpeakClick,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("listen_ai_message_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Listen in NIVA female voice",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStatChip(label: String, value: Int) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(NivaPanel)
            .border(1.dp, NivaLine, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleSmall,
            color = NivaGreen
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
