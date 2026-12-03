package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.MeetingCallNote
import com.example.data.model.NivaTask
import com.example.data.model.PreMarketBrief
import com.example.data.model.UiState
import com.example.ui.components.CallMeetingNotesCard
import com.example.ui.components.MorningVoicePlanCard
import com.example.ui.components.NivaGlassCard
import com.example.ui.components.NivaSectionHeader
import com.example.ui.components.PreMarketBriefCard
import com.example.ui.theme.NivaAmber
import com.example.ui.theme.NivaCyan
import com.example.ui.theme.NivaGreen
import com.example.ui.theme.NivaLine

@Composable
fun BriefingScreen(
    openTasks: List<NivaTask>,
    memoriesCount: Int,
    morningBriefEnabled: Boolean,
    morningBriefHour: Int,
    morningBriefMinute: Int,
    morningBriefText: String?,
    isGeneratingMorningBrief: Boolean,
    meetingNotesState: UiState<List<MeetingCallNote>>,
    isExtractingMeetingNote: Boolean,
    isListening: Boolean,
    preMarketBriefState: UiState<PreMarketBrief?>?,
    onUpdateMorningSchedule: (Boolean, Int, Int) -> Unit,
    onSpeakDailyPlanNow: () -> Unit,
    onDictateIntoField: ((String) -> Unit) -> Unit,
    onExtractAndSaveMeetingNote: (String, String) -> Unit,
    onAddMeetingActionsToTasks: (MeetingCallNote) -> Unit,
    onDeleteMeetingNote: (String) -> Unit,
    onFetchPreMarketBrief: () -> Unit,
    onSpeakText: (String) -> Unit,
    onNotifyToast: (String) -> Unit,
    onOpenTasks: () -> Unit,
    onOpenResearch: () -> Unit,
    onOpenSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            NivaSectionHeader(
                eyebrow = "COMMAND CENTER",
                title = "Daily Briefing",
                subtitle = "सुबह का प्लान, कॉल नोट्स और प्री-मार्केट रिपोर्ट"
            )
        }

        item {
            NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.WbSunny,
                            contentDescription = null,
                            tint = NivaAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "लाइव स्टेटस",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "✦ आपके ${openTasks.size} खुले काम हैं · $memoriesCount सहेजे गए नोट्स",
                        style = MaterialTheme.typography.labelLarge,
                        color = NivaGreen
                    )
                }
            }
        }

        item {
            MorningVoicePlanCard(
                enabled = morningBriefEnabled,
                hour = morningBriefHour,
                minute = morningBriefMinute,
                morningBriefText = morningBriefText,
                isGenerating = isGeneratingMorningBrief,
                onUpdateSchedule = onUpdateMorningSchedule,
                onSpeakDailyPlanNow = onSpeakDailyPlanNow,
                onNotifyToast = onNotifyToast
            )
        }

        item {
            CallMeetingNotesCard(
                notesState = meetingNotesState,
                isExtracting = isExtractingMeetingNote,
                isListening = isListening,
                onDictateText = onDictateIntoField,
                onExtractAndSave = onExtractAndSaveMeetingNote,
                onAddActionsToTasks = onAddMeetingActionsToTasks,
                onSpeakSummary = onSpeakText,
                onDeleteNote = onDeleteMeetingNote,
                onNotifyToast = onNotifyToast
            )
        }

        item {
            PreMarketBriefCard(
                briefState = preMarketBriefState,
                onFetchBrief = onFetchPreMarketBrief,
                onSpeakBrief = onSpeakText
            )
        }

        item {
            NivaGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("briefing_open_tasks"),
                onClick = onOpenTasks
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Today's tasks",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "सब देखें ›",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val topTasks = openTasks.take(5)
                    if (topTasks.isEmpty()) {
                        Text(
                            text = "आज कोई pending task नहीं।",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        topTasks.forEachIndexed { idx, task ->
                            Text(
                                text = "• ${task.text}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            if (idx < topTasks.lastIndex) {
                                HorizontalDivider(color = NivaLine)
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NivaGlassCard(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("briefing_open_research"),
                    onClick = onOpenResearch
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = NivaCyan
                        )
                        Text(
                            text = "Research Desk",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "किसी विषय को गहराई से समझें",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                NivaGlassCard(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("briefing_open_settings"),
                    onClick = onOpenSettings
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Voice, Proactive & AI Engine",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
