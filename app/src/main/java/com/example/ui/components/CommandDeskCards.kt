package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.data.model.MeetingCallNote
import com.example.data.model.PreMarketBrief
import com.example.data.model.UiState
import com.example.ui.theme.NivaAmber
import com.example.ui.theme.NivaCyan
import com.example.ui.theme.NivaGreen
import com.example.ui.theme.NivaLine
import com.example.ui.theme.NivaPanel
import com.example.ui.theme.NivaPink
import com.example.ui.theme.NivaViolet
import java.util.Locale

private val MorningTimePresets = listOf(
    7 to 30,
    8 to 30,
    9 to 0,
    10 to 0
)

@Composable
fun MorningVoicePlanCard(
    enabled: Boolean,
    hour: Int,
    minute: Int,
    morningBriefText: String?,
    isGenerating: Boolean,
    onUpdateSchedule: (Boolean, Int, Int) -> Unit,
    onSpeakDailyPlanNow: () -> Unit,
    onNotifyToast: (String) -> Unit
) {
    val context = LocalContext.current
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onUpdateSchedule(true, hour, minute)
        } else {
            onNotifyToast("सुबह के अलर्ट के लिए Notification अनुमति आवश्यक है")
        }
    }

    NivaGlassCard(
        borderColor = if (enabled) NivaCyan.copy(alpha = 0.5f) else NivaLine,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = NivaCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "डेली मॉर्निंग वॉइस प्लान",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val timeText = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
                        Text(
                            text = if (enabled) "सुबह $timeText बजे रोज़ याद दिलाएगी" else "शेड्यूल बंद है — सुबह का समय चुनें",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (enabled) NivaGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { wantEnable ->
                        if (wantEnable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onUpdateSchedule(wantEnable, hour, minute)
                        }
                    },
                    modifier = Modifier.testTag("morning_brief_switch")
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MorningTimePresets.forEach { (h, m) ->
                    val label = String.format(Locale.getDefault(), "%02d:%02d AM", h, m)
                    FilterChip(
                        selected = hour == h && minute == m,
                        onClick = { onUpdateSchedule(true, h, m) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("morning_preset_${h}_$m")
                    )
                }
            }

            Button(
                onClick = onSpeakDailyPlanNow,
                enabled = !isGenerating,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("speak_daily_plan_button")
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("आज का प्लान तैयार हो रहा है…")
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("अभी पूरा प्लान सुनें")
                }
            }

            if (!morningBriefText.isNullOrBlank()) {
                HorizontalDivider(color = NivaLine)
                Text(
                    text = morningBriefText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun CallMeetingNotesCard(
    notesState: UiState<List<MeetingCallNote>>,
    isExtracting: Boolean,
    isListening: Boolean,
    onDictateText: ((String) -> Unit) -> Unit,
    onExtractAndSave: (rawText: String, categoryHint: String) -> Unit,
    onAddActionsToTasks: (MeetingCallNote) -> Unit,
    onSpeakSummary: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onNotifyToast: (String) -> Unit
) {
    val context = LocalContext.current
    var rawNotes by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf("Brand Deal / Call") }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onDictateText { captured ->
                rawNotes = if (rawNotes.isBlank()) captured else "$rawNotes $captured"
            }
        } else {
            onNotifyToast("बोलकर नोट्स लिखने के लिए Mic अनुमति दें")
        }
    }

    NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = null,
                    tint = NivaPink,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        text = "AI कॉल व मीटिंग नोट्स डेस्क",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "बोलें या टेक्स्ट पेस्ट करें — बजट, डेडलाइन और ज़रूरी काम अपने आप निकलेंगे",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Brand Deal / Call", "Meeting Notes").forEach { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = { Text(category) },
                        modifier = Modifier.testTag("meeting_category_${category.take(5)}")
                    )
                }
            }

            OutlinedTextField(
                value = rawNotes,
                onValueChange = { rawNotes = it },
                placeholder = {
                    Text("उदाहरण: ब्रांड ने 25000 रुपये का बजट और शुक्रवार तक 1 Reel + Story मांगी है…")
                },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NivaPanel,
                    unfocusedContainerColor = NivaPanel,
                    focusedBorderColor = NivaViolet,
                    unfocusedBorderColor = NivaLine
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("meeting_notes_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            onDictateText { captured ->
                                rawNotes = if (rawNotes.isBlank()) captured else "$rawNotes $captured"
                            }
                        } else {
                            micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("meeting_dictate_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Dictate call or meeting notes",
                        tint = if (isListening) NivaPink else NivaCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isListening) "रोकें" else "बोलें")
                }

                Button(
                    onClick = {
                        onExtractAndSave(rawNotes, selectedCategory)
                        rawNotes = ""
                    },
                    enabled = rawNotes.isNotBlank() && !isExtracting,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("extract_meeting_notes_button")
                ) {
                    if (isExtracting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("निकाल रही हूँ…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Notes निकालें")
                    }
                }
            }

            if (notesState is UiState.Success && notesState.data.isNotEmpty()) {
                HorizontalDivider(color = NivaLine)
                notesState.data.take(3).forEach { note ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${note.title} · ${note.category}",
                                style = MaterialTheme.typography.titleSmall,
                                color = NivaCyan,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onSpeakSummary("${note.title}. ${note.summary}") },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("speak_meeting_note_${note.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = "Speak meeting summary",
                                    tint = NivaGreen
                                )
                            }
                            IconButton(
                                onClick = { onDeleteNote(note.id) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("delete_meeting_note_${note.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete meeting note"
                                )
                            }
                        }
                        Text(
                            text = note.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "बजट: ${note.budget}  |  डेडलाइन: ${note.deadline}",
                            style = MaterialTheme.typography.labelMedium,
                            color = NivaAmber
                        )
                        if (note.deliverables.isNotBlank() && note.deliverables != "उल्लेख नहीं") {
                            Text(
                                text = "Deliverables: ${note.deliverables}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (note.actionItems.isNotEmpty()) {
                            note.actionItems.forEach { item ->
                                Text(
                                    text = "• $item",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = { onAddActionsToTasks(note) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(top = 4.dp)
                                    .testTag("add_meeting_tasks_${note.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddTask,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("सभी Action Items Tasks में जोड़ें")
                            }
                        }
                        HorizontalDivider(color = NivaLine)
                    }
                }
            }
        }
    }
}

@Composable
fun PreMarketBriefCard(
    briefState: UiState<PreMarketBrief?>?,
    onFetchBrief: () -> Unit,
    onSpeakBrief: (String) -> Unit
) {
    val context = LocalContext.current
    val isLoading = briefState is UiState.Loading

    NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                        contentDescription = null,
                        tint = NivaGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "लाइव Pre-Market व बिज़नेस ब्रीफ़",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "ताज़ा बिज़नेस सुर्खियों पर आधारित AI सारांश",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Button(
                onClick = onFetchBrief,
                enabled = !isLoading,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("fetch_premarket_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("ताज़ा मार्केट रिपोर्ट ला रही हूँ…")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Live Pre-Market Report लाएं")
                }
            }

            when (briefState) {
                is UiState.Error -> {
                    Text(
                        text = briefState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                is UiState.Success -> {
                    val brief = briefState.data
                    if (brief != null) {
                        HorizontalDivider(color = NivaLine)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "अपडेट: ${brief.fetchedAtLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NivaCyan
                            )
                            IconButton(
                                onClick = { onSpeakBrief(brief.aiSummary) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("speak_premarket_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = "Speak Pre-Market summary",
                                    tint = NivaGreen
                                )
                            }
                        }

                        Text(
                            text = brief.aiSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        if (brief.themes.isNotEmpty()) {
                            Text(
                                text = "मुख्य थीम्स",
                                style = MaterialTheme.typography.labelLarge,
                                color = NivaAmber
                            )
                            brief.themes.forEach { theme ->
                                Text(
                                    text = "• $theme",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (brief.watchpoints.isNotEmpty()) {
                            Text(
                                text = "Watchpoints",
                                style = MaterialTheme.typography.labelLarge,
                                color = NivaCyan
                            )
                            brief.watchpoints.forEach { wp ->
                                Text(
                                    text = "▸ $wp",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (brief.headlines.isNotEmpty()) {
                            Text(
                                text = "लाइव सुर्खियाँ (${brief.headlines.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            brief.headlines.take(5).forEach { headline ->
                                Text(
                                    text = "• ${headline.title} — ${headline.source}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = headline.link.startsWith("http")) {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, headline.link.toUri())
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                )
                                            }
                                        }
                                        .padding(vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = brief.disclaimer,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> Unit
            }
        }
    }
}
