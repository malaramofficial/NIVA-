package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.data.model.CreatorGoal
import com.example.data.model.CreatorIdea
import com.example.data.model.UiState
import com.example.ui.components.NivaGlassCard
import com.example.ui.components.NivaSectionHeader
import com.example.ui.theme.NivaCyan
import com.example.ui.theme.NivaGreen
import com.example.ui.theme.NivaLine
import com.example.ui.theme.NivaPanel
import com.example.ui.theme.NivaViolet

private val StarterIdeas = listOf(
    CreatorIdea(
        id = "starter_1",
        title = "गाँव की छोटी अनपेक्षित घटना",
        hook = "“ये चीज़ आज पहली बार देखी…”",
        script = "घटना को कैमरे पर दिखाएं, एक छोटा reaction, फिर मजेदार punchline।",
        caption = "रोज़मर्रा की जिंदगी में भी surprise छिपे हैं 😄 #VillageLife #DailyVlog"
    ),
    CreatorIdea(
        id = "starter_2",
        title = "घर का काम vs मेरी उम्मीदें",
        hook = "“सोचा था 5 मिनट लगेंगे… लेकिन”",
        script = "काम शुरू करने का confidence दिखाओ, फिर वास्तविक मजेदार उलझन और अंत में छोटा payoff।",
        caption = "काम कभी प्लान के हिसाब से नहीं चलता 😂 #Comedy #DesiLife"
    ),
    CreatorIdea(
        id = "starter_3",
        title = "खेत में आज का छोटा प्रयोग",
        hook = "“आज खेत में एक नया तरीका try किया”",
        script = "प्रयोग की तैयारी, 2 छोटे shots, परिणाम और honest opinion।",
        caption = "नया सीखने का एक और दिन 🌱 #Farming #Experiment"
    )
)

@Composable
fun CreatorStudioScreen(
    ideasState: UiState<List<CreatorIdea>>,
    creatorGoal: CreatorGoal,
    isGenerating: Boolean,
    onGenerateIdeas: (String) -> Unit,
    onDeleteIdea: (String) -> Unit,
    onAddIdeaToTasks: (CreatorIdea) -> Unit,
    onUpdateCreatorGoal: (CreatorGoal) -> Unit,
    onCopied: (String) -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var topicHint by rememberSaveable { mutableStateOf("") }
    var editingGoal by rememberSaveable { mutableStateOf(false) }
    var nicheText by rememberSaveable(creatorGoal.channelNiche) {
        mutableStateOf(creatorGoal.channelNiche)
    }
    var focusText by rememberSaveable(creatorGoal.monetizationFocus) {
        mutableStateOf(creatorGoal.monetizationFocus)
    }
    var targetPerWeek by rememberSaveable(creatorGoal.targetVideosPerWeek) {
        mutableStateOf(creatorGoal.targetVideosPerWeek)
    }

    LaunchedEffect(creatorGoal) {
        nicheText = creatorGoal.channelNiche
        focusText = creatorGoal.monetizationFocus
        targetPerWeek = creatorGoal.targetVideosPerWeek
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NivaSectionHeader(
            eyebrow = "CREATOR MODE",
            title = "Creator Studio",
            subtitle = "YouTube / Reels ग्रोथ लक्ष्य और AI स्क्रिप्ट्स"
        )

        // Real User-Tracked Channel & Consistency Goal Card (zero fake analytics)
        NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                            contentDescription = null,
                            tint = NivaGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "साप्ताहिक वीडियो लक्ष्य",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    TextButton(
                        onClick = { editingGoal = !editingGoal },
                        modifier = Modifier.testTag("toggle_creator_goal_edit")
                    ) {
                        Text(if (editingGoal) "बंद करें" else "लक्ष्य सेट करें")
                    }
                }

                val progress = (creatorGoal.videosDoneThisWeek.toFloat() /
                    creatorGoal.targetVideosPerWeek.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    color = NivaGreen,
                    trackColor = NivaLine,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${creatorGoal.videosDoneThisWeek} / ${creatorGoal.targetVideosPerWeek} वीडियो इस सप्ताह",
                            style = MaterialTheme.typography.labelLarge,
                            color = NivaCyan
                        )
                        if (creatorGoal.channelNiche.isNotBlank() || creatorGoal.monetizationFocus.isNotBlank()) {
                            Text(
                                text = listOfNotNull(
                                    creatorGoal.channelNiche.takeIf { it.isNotBlank() },
                                    creatorGoal.monetizationFocus.takeIf { it.isNotBlank() }
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (creatorGoal.videosDoneThisWeek > 0) {
                                    onUpdateCreatorGoal(
                                        creatorGoal.copy(videosDoneThisWeek = creatorGoal.videosDoneThisWeek - 1)
                                    )
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("decrement_videos_done")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = "Decrease completed videos count"
                            )
                        }
                        IconButton(
                            onClick = {
                                onUpdateCreatorGoal(
                                    creatorGoal.copy(videosDoneThisWeek = creatorGoal.videosDoneThisWeek + 1)
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("increment_videos_done")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Increment completed videos count",
                                tint = NivaGreen
                            )
                        }
                    }
                }

                if (editingGoal) {
                    OutlinedTextField(
                        value = nicheText,
                        onValueChange = { nicheText = it },
                        label = { Text("Channel Niche (जैसे Tech / Vlogs / Finance)") },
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
                            .testTag("creator_niche_input")
                    )
                    OutlinedTextField(
                        value = focusText,
                        onValueChange = { focusText = it },
                        label = { Text("लक्ष्य / फोकस (जैसे 4000h Watch Time / Brand Deals)") },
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
                            .testTag("creator_focus_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "साप्ताहिक लक्ष्य: $targetPerWeek वीडियो",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row {
                            IconButton(
                                onClick = { if (targetPerWeek > 1) targetPerWeek-- },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease weekly target")
                            }
                            IconButton(
                                onClick = { if (targetPerWeek < 21) targetPerWeek++ },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Increase weekly target")
                            }
                        }
                    }
                    Button(
                        onClick = {
                            editingGoal = false
                            onUpdateCreatorGoal(
                                creatorGoal.copy(
                                    targetVideosPerWeek = targetPerWeek,
                                    channelNiche = nicheText,
                                    monetizationFocus = focusText
                                )
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("save_creator_goal_button")
                    ) {
                        Text("Creator लक्ष्य सेव करें")
                    }
                }
            }
        }

        NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = topicHint,
                    onValueChange = { topicHint = it },
                    placeholder = { Text("Topic या vibe (e.g. YouTube growth, सुबह का व्लॉग, tech tip)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NivaPanel,
                        unfocusedContainerColor = NivaPanel,
                        focusedBorderColor = NivaViolet,
                        unfocusedBorderColor = NivaLine
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("creator_topic_field")
                )

                Button(
                    onClick = {
                        val effectiveTopic = topicHint.ifBlank { creatorGoal.channelNiche }
                        onGenerateIdeas(effectiveTopic)
                    },
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("generate_ideas_button")
                ) {
                    if (isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Generating fresh AI ideas…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Generate ideas with NIVA AI")
                    }
                }
            }
        }

        when (ideasState) {
            UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.secondary)
                }
            }

            is UiState.Error -> {
                NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = ideasState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            is UiState.Success -> {
                val savedIdeas = ideasState.data
                val displayIdeas = savedIdeas.ifEmpty { StarterIdeas }
                val isShowingStarter = savedIdeas.isEmpty()

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(displayIdeas, key = { _, it -> it.id }) { index, idea ->
                        NivaGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isShowingStarter) "STARTER IDEA ${index + 1}" else "IDEA ${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    if (!isShowingStarter) {
                                        IconButton(
                                            onClick = { onDeleteIdea(idea.id) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("delete_idea_${idea.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Delete idea",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = idea.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Hook: ${idea.hook}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Script: ${idea.script}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Caption: ${idea.caption}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )

                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val formatted = "${idea.title}\nHook: ${idea.hook}\nScript: ${idea.script}\nCaption: ${idea.caption}"
                                            clipboardManager.setText(AnnotatedString(formatted))
                                            onCopied("Copied to clipboard")
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("copy_idea_$index")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy")
                                    }

                                    OutlinedButton(
                                        onClick = { onAddIdeaToTasks(idea) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("task_idea_$index")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AddTask,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Task बनाएं")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
