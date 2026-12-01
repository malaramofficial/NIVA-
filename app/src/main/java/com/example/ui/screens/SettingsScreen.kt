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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AiEngineMode
import com.example.data.model.CompanionSettings
import com.example.ui.components.NivaGlassCard
import com.example.ui.components.NivaSectionHeader
import com.example.ui.theme.NivaGreen
import com.example.ui.theme.NivaLine
import com.example.ui.theme.NivaPanel
import com.example.ui.theme.NivaViolet

private val IdlePresetMinutes = listOf(1, 2, 4, 15, 30, 60)

@Composable
fun SettingsScreen(
    settings: CompanionSettings,
    userEmail: String?,
    isAccessibilityEnabled: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onToggleVoiceReplies: (Boolean) -> Unit,
    onToggleProactive: (Boolean) -> Unit,
    onToggleAutoListenAfterQuestion: (Boolean) -> Unit,
    onSaveIdleMinutes: (Int) -> Unit,
    onSelectAiEngine: (AiEngineMode) -> Unit,
    onSaveWebhookUrl: (String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onTestLiveCursor: () -> Unit,
    onClearData: () -> Unit,
    onSignOut: () -> Unit,
    onToast: (String) -> Unit
) {
    var idleMinutesText by rememberSaveable(settings.idleMinutes) {
        mutableStateOf(settings.idleMinutes.toString())
    }
    var webhookUrlText by rememberSaveable(settings.webhookUrl) {
        mutableStateOf(settings.webhookUrl)
    }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(settings.idleMinutes) {
        idleMinutesText = settings.idleMinutes.toString()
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

        // Voice Replies
        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Voice replies",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "NIVA हर जवाब को स्वाभाविक महिला आवाज़ में तुरंत बोलेगी",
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
                                label = { Text("${preset}m") }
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
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.aiEngineMode == mode,
                                onClick = { onSelectAiEngine(mode) }
                            )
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
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = { onSaveWebhookUrl(webhookUrlText) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Save Webhook URL")
                        }
                    }
                }
            }
        }

        // Account & Data Management
        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (userEmail.isNullOrBlank()) "Storage & Dev Mode" else "Account & Cloud Sync",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (!userEmail.isNullOrBlank()) {
                            "Signed in as $userEmail"
                        } else {
                            "Development Mode · Google Sign-In अभी बाईपास है (डेटा लोकल सेव हो रहा है)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showClearDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .weight(1f)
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

                        if (!userEmail.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = onSignOut,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("sign_out_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Sign out")
                            }
                        }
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
                    )
                ) {
                    Text("Clear all")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
