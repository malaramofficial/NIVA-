package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AiEngineMode
import com.example.data.model.CompanionSettings
import com.example.data.model.KokoroVoicePreset
import com.example.data.model.VoiceEngineMode
import com.example.ui.components.NivaGlassCard
import com.example.ui.components.NivaSectionHeader
import com.example.ui.theme.NivaCyan
import com.example.ui.theme.NivaGreen
import com.example.ui.theme.NivaLine
import com.example.ui.theme.NivaPanel
import com.example.ui.theme.NivaViolet
import com.example.voice.KokoroDownloadState
import kotlin.math.abs

private val IdlePresetMinutes = listOf(1, 2, 4, 15, 30, 60)
private val KokoroSpeedPresets = listOf(0.85f, 0.95f, 1.0f, 1.1f)

@Composable
fun SettingsScreen(
    settings: CompanionSettings,
    kokoroDownloadState: KokoroDownloadState,
    isAccessibilityEnabled: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onToggleVoiceReplies: (Boolean) -> Unit,
    onSelectVoiceEngineMode: (VoiceEngineMode) -> Unit,
    onSelectKokoroVoiceId: (String) -> Unit,
    onSaveKokoroServerUrl: (String) -> Unit,
    onSelectKokoroSpeechSpeed: (Float) -> Unit,
    onDownloadOrRetryKokoro: () -> Unit,
    onTestKokoroVoice: () -> Unit,
    onToggleProactive: (Boolean) -> Unit,
    onToggleAutoListenAfterQuestion: (Boolean) -> Unit,
    onSaveIdleMinutes: (Int) -> Unit,
    onSelectAiEngine: (AiEngineMode) -> Unit,
    onSaveWebhookUrl: (String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onTestLiveCursor: () -> Unit,
    onClearData: () -> Unit,
    onToast: (String) -> Unit
) {
    var idleMinutesText by rememberSaveable(settings.idleMinutes) {
        mutableStateOf(settings.idleMinutes.toString())
    }
    var webhookUrlText by rememberSaveable(settings.webhookUrl) {
        mutableStateOf(settings.webhookUrl)
    }
    var kokoroServerUrlText by rememberSaveable(settings.kokoroServerUrl) {
        mutableStateOf(settings.kokoroServerUrl)
    }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(settings.idleMinutes) {
        idleMinutesText = settings.idleMinutes.toString()
    }
    LaunchedEffect(settings.webhookUrl) {
        webhookUrlText = settings.webhookUrl
    }
    LaunchedEffect(settings.kokoroServerUrl) {
        kokoroServerUrlText = settings.kokoroServerUrl
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onToast(
            if (granted) "Notifications चालू हो गए"
            else "Notifications की अनुमति नहीं मिली"
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showBackButton) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                NivaSectionHeader(
                    eyebrow = "COMPANION",
                    title = "Settings",
                    subtitle = "अपने companion को सेट करें"
                )
            }
        }

        // Voice Replies & Kokoro-82M Neural TTS
        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kokoro-82M & Voice Replies",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "NIVA हर जवाब को फ्री Kokoro-82M महिला आवाज़ में तुरंत बोलेगी (कोई कोटा नहीं)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.voiceRepliesEnabled,
                            onCheckedChange = onToggleVoiceReplies,
                            modifier = Modifier.testTag("voice_replies_switch")
                        )
                    }

                    HorizontalDivider(color = NivaLine)

                    Text(
                        text = "वॉइस इंजन चुनें",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    VoiceEngineMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = settings.voiceEngineMode == mode,
                                    onClick = { onSelectVoiceEngineMode(mode) },
                                    role = Role.RadioButton
                                )
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .testTag("voice_engine_${mode.name}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.voiceEngineMode == mode,
                                onClick = null
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (settings.voiceEngineMode != VoiceEngineMode.SYSTEM_TTS) {
                        HorizontalDivider(color = NivaLine)

                        Text(
                            text = "Kokoro-82M आवाज़ चुनें",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KokoroVoicePreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = settings.kokoroVoiceId == preset.id,
                                    onClick = { onSelectKokoroVoiceId(preset.id) },
                                    label = { Text(preset.label) },
                                    modifier = Modifier.testTag("kokoro_voice_${preset.id}")
                                )
                            }
                        }

                        val selectedVoicePreset = KokoroVoicePreset.entries.firstOrNull {
                            it.id == settings.kokoroVoiceId
                        } ?: KokoroVoicePreset.HF_ALPHA
                        Text(
                            text = "✦ ${selectedVoicePreset.hintHindi}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NivaCyan
                        )

                        Text(
                            text = "बोलने की गति (Speed)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KokoroSpeedPresets.forEach { speed ->
                                FilterChip(
                                    selected = abs(settings.kokoroSpeechSpeed - speed) < 0.03f,
                                    onClick = { onSelectKokoroSpeechSpeed(speed) },
                                    label = { Text("${speed}x") },
                                    modifier = Modifier.testTag("kokoro_speed_$speed")
                                )
                            }
                        }
                    }

                    if (settings.voiceEngineMode == VoiceEngineMode.KOKORO_ON_DEVICE) {
                        HorizontalDivider(color = NivaLine)
                        when (kokoroDownloadState) {
                            is KokoroDownloadState.Ready -> {
                                Text(
                                    text = "✓ Kokoro-82M मॉडल तैयार है (100% ऑफलाइन · बिना इंटरनेट चलता है)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NivaGreen
                                )
                            }

                            is KokoroDownloadState.Downloading -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Kokoro-82M डाउनलोड हो रहा है: ${kokoroDownloadState.label} (${kokoroDownloadState.progressPercent}%)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NivaCyan
                                    )
                                    LinearProgressIndicator(
                                        progress = { (kokoroDownloadState.progressPercent / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            is KokoroDownloadState.NotDownloaded -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "पहली बार के लिए Kokoro-82M (~93 MB) ऑफलाइन मॉडल डाउनलोड करना होगा (तब तक लोकल वॉइस चलेगी)।",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = onDownloadOrRetryKokoro,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("download_kokoro_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = "Download Kokoro-82M model"
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Kokoro-82M डाउनलोड करें (~93 MB)")
                                    }
                                }
                            }

                            is KokoroDownloadState.Error -> {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = kokoroDownloadState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Button(
                                        onClick = onDownloadOrRetryKokoro,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("retry_kokoro_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = "Retry Kokoro-82M download"
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Kokoro-82M फिर डाउनलोड करें")
                                    }
                                }
                            }
                        }
                    } else if (settings.voiceEngineMode == VoiceEngineMode.KOKORO_SERVER) {
                        HorizontalDivider(color = NivaLine)
                        OutlinedTextField(
                            value = kokoroServerUrlText,
                            onValueChange = { kokoroServerUrlText = it },
                            label = { Text("Kokoro-FastAPI Server URL") },
                            placeholder = { Text("http://192.168.1.10:8880") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = NivaPanel,
                                unfocusedContainerColor = NivaPanel,
                                focusedBorderColor = NivaViolet,
                                unfocusedBorderColor = NivaLine
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("kokoro_server_url_input")
                        )
                        OutlinedButton(
                            onClick = { onSaveKokoroServerUrl(kokoroServerUrlText) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("save_kokoro_server_url_button")
                        ) {
                            Text("Kokoro Server URL सेव करें")
                        }
                    }

                    OutlinedButton(
                        onClick = onTestKokoroVoice,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("test_kokoro_voice_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Test Kokoro-82M voice"
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Kokoro आवाज़ टेस्ट करें")
                    }
                }
            }
        }

        // Cursor & Device Control (Accessibility)
        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "AI Cursor & Phone Control",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isAccessibilityEnabled) {
                            "स्थिति: सक्रिय — NIVA स्क्रीन पर कर्सर से क्लिक कर सकती है"
                        } else {
                            "स्थिति: बंद — कर्सर कंट्रोल के लिए चालू करें"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isAccessibilityEnabled) NivaGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "उदाहरण: \"सुबह 5:00 के लिए अलार्म लगाओ\", \"YouTube खोलो और लो-फाई संगीत सर्च करो\", \"नीचे स्क्रॉल करो\", \"बैक जाओ\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onOpenAccessibilitySettings,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("open_accessibility_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mouse,
                            contentDescription = "Open Accessibility Settings for AI Cursor"
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (isAccessibilityEnabled) "Accessibility Settings देखें" else "Accessibility Settings खोलें")
                    }
                    if (isAccessibilityEnabled) {
                        OutlinedButton(
                            onClick = onTestLiveCursor,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_test_cursor_button")
                        ) {
                            Text("लाइव कर्सर टेस्ट करें")
                        }
                    }
                }
            }
        }

        // Proactive Companion + Custom Idle Time
        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Proactive Companion",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "NIVA समय-समय पर आपकी बातचीत और काम देखकर खुद सवाल पूछेगी।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.proactiveEnabled,
                            onCheckedChange = onToggleProactive,
                            modifier = Modifier.testTag("proactive_switch")
                        )
                    }

                    Text(
                        text = if (settings.proactiveEnabled) {
                            "स्थिति: चालू · ${settings.idleMinutes} मिनट की बातचीत-विराम के बाद जाँच"
                        } else {
                            "स्थिति: बंद"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (settings.proactiveEnabled) NivaGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider(color = NivaLine)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "सवाल के बाद जवाब सुनने को तैयार रहे",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "जब NIVA खुद कोई सवाल पूछे तो जवाब सुनने के लिए माइक अपने आप तैयार हो जाएगा।",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.autoListenAfterQuestion,
                            onCheckedChange = onToggleAutoListenAfterQuestion,
                            modifier = Modifier.testTag("auto_listen_after_question_switch")
                        )
                    }

                    HorizontalDivider(color = NivaLine)

                    Text(
                        text = "कितनी देर बात न होने पर NIVA खुद बोले? (1 से 1440 मिनट)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IdlePresetMinutes.forEach { preset ->
                            FilterChip(
                                selected = settings.idleMinutes == preset,
                                onClick = {
                                    idleMinutesText = preset.toString()
                                    onSaveIdleMinutes(preset)
                                },
                                label = { Text("${preset}m") },
                                modifier = Modifier.testTag("idle_preset_$preset")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = idleMinutesText,
                            onValueChange = { value ->
                                if (value.all { it.isDigit() } && value.length <= 4) {
                                    idleMinutesText = value
                                }
                            },
                            label = { Text("मिनट (1–1440)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = NivaPanel,
                                unfocusedContainerColor = NivaPanel,
                                focusedBorderColor = NivaViolet,
                                unfocusedBorderColor = NivaLine
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("idle_minutes_input")
                        )
                        Button(
                            onClick = {
                                val parsed = idleMinutesText.toIntOrNull()
                                if (parsed == null || parsed !in 1..1440) {
                                    onToast("1 से 1440 मिनट के बीच समय डालें")
                                } else {
                                    onSaveIdleMinutes(parsed)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 52.dp)
                                .testTag("save_idle_time_button")
                        ) {
                            Text("समय सेव करें")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onToast("Notifications इस Android संस्करण पर सक्रिय हैं")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("notifications_permission_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Notifications अनुमति")
                    }
                }
            }
        }

        // AI Engine & n8n Webhook Configuration
        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "AI Engine",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AiEngineMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(
                                    selected = settings.aiEngineMode == mode,
                                    onClick = { onSelectAiEngine(mode) },
                                    role = Role.RadioButton
                                )
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                                .testTag("ai_engine_${mode.name}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.aiEngineMode == mode,
                                onClick = null
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (settings.aiEngineMode != AiEngineMode.GEMINI) {
                        OutlinedTextField(
                            value = webhookUrlText,
                            onValueChange = { webhookUrlText = it },
                            label = { Text("n8n Webhook URL") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = NivaPanel,
                                unfocusedContainerColor = NivaPanel,
                                focusedBorderColor = NivaViolet,
                                unfocusedBorderColor = NivaLine
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("webhook_url_input")
                        )
                        OutlinedButton(
                            onClick = { onSaveWebhookUrl(webhookUrlText) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("save_webhook_url_button")
                        ) {
                            Text("Save Webhook URL")
                        }
                    }
                }
            }
        }

        // Local Storage & Data Management
        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "लोकल स्टोरेज और डेटा",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "आपकी सभी यादें, टास्क, क्रिएटर आइडिया और चैट इतिहास सुरक्षित रूप से आपके फ़ोन में सेव हैं (100% Firebase-मुक्त)।",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedButton(
                        onClick = { showClearDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("clear_data_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteForever,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Clear data")
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Reset NIVA Data?") },
            text = { Text("क्या आप अपने सभी सहेजे गए नोट्स, टास्क, क्रिएटर आइडिया और चैट इतिहास को हटाना चाहते हैं?") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDialog = false
                        onClearData()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_clear_data_button")
                ) {
                    Text("Clear all")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDialog = false },
                    modifier = Modifier.testTag("cancel_clear_data_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
