package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ParsedReminderDraft
import com.example.model.RelationshipRole
import com.example.model.Reminder
import com.example.model.ReminderStatus
import com.example.model.TargetType
import com.example.ui.ParseUiState
import com.example.ui.ReminderFilter
import com.example.ui.UiState
import com.example.ui.components.DatePickerModal
import com.example.ui.components.TimePickerModal
import com.example.util.DateTimeUtils
import com.example.util.PhoneUtils
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemindersTab(
    quickNote: String,
    parseState: ParseUiState,
    remindersState: UiState<List<Reminder>>,
    selectedFilter: ReminderFilter,
    pendingSendConfirmation: Reminder?,
    defaultCountryCode: String,
    isSaving: Boolean,
    onQuickNoteChange: (String) -> Unit,
    onParseClick: () -> Unit,
    onUpdatePreview: ((ParsedReminderDraft) -> ParsedReminderDraft) -> Unit,
    onDiscardPreview: () -> Unit,
    onConfirmSchedulePreview: () -> Unit,
    onSelectFilter: (ReminderFilter) -> Unit,
    onOpenReadyToSend: (Reminder) -> Unit,
    onTestNotificationNow: (Reminder) -> Unit,
    onDeleteReminder: (Reminder) -> Unit,
    onConfirmTaskDone: () -> Unit,
    onDismissTaskDone: () -> Unit,
    onPostMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty()) {
                val combined = if (quickNote.isBlank()) spoken else "${quickNote.trim()} $spoken"
                onQuickNoteChange(combined)
            }
        }
    }

    val allReminders = (remindersState as? UiState.Success)?.data ?: emptyList()
    val nowMillis = System.currentTimeMillis()
    val dueReminders = remember(allReminders, nowMillis) {
        allReminders.filter { it.effectiveStatus(nowMillis) == ReminderStatus.DUE }
    }
    val upcomingReminders = remember(allReminders, nowMillis) {
        allReminders.filter { it.effectiveStatus(nowMillis) == ReminderStatus.SCHEDULED }
    }
    val completedReminders = remember(allReminders) {
        allReminders
            .filter { ReminderStatus.fromRaw(it.status) == ReminderStatus.COMPLETED }
            .sortedByDescending { it.sentAtMillis ?: it.scheduledAtMillis }
    }

    val visibleReminders = when (selectedFilter) {
        ReminderFilter.DUE_NOW -> dueReminders
        ReminderFilter.UPCOMING -> upcomingReminders
        ReminderFilter.COMPLETED -> completedReminders
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Completion Counter
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PingReady",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Schedule once, send on WhatsApp in one tap",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.testTag("completed_summary_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Completed count",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${completedReminders.size} Done",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // "Did you send the message to {Name}?" Confirmation Loop Card
        item {
            AnimatedVisibility(
                visible = pendingSendConfirmation != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                pendingSendConfirmation?.let { pending ->
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("task_done_confirmation_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Did you send the message to ${pending.recipientName}?",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Confirming moves this reminder to Completed and logs your Task Done summary.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onConfirmTaskDone,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("mark_as_sent_button")
                                ) {
                                    Text("Mark as Sent")
                                }
                                OutlinedButton(
                                    onClick = onDismissTaskDone,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("not_yet_sent_button")
                                ) {
                                    Text("Not Yet")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick-Capture AI Bar
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    OutlinedTextField(
                        value = quickNote,
                        onValueChange = onQuickNoteChange,
                        label = { Text("Quick-capture a message reminder") },
                        placeholder = {
                            Text("e.g., Remind Dr. Verma about the recommendation letter tomorrow at 9 AM")
                        },
                        minLines = 2,
                        maxLines = 4,
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(
                                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                        )
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder note")
                                    }
                                    try {
                                        speechLauncher.launch(intent)
                                    } catch (_: Exception) {
                                        onPostMessage("Voice input unavailable on this device; type your note instead.")
                                    }
                                },
                                modifier = Modifier.testTag("voice_input_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Mic,
                                    contentDescription = "Voice input",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("quick_capture_input")
                    )

                    if (quickNote.isBlank() && parseState is ParseUiState.Idle) {
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(
                                "Remind Dr. Verma about the recommendation letter tomorrow at 9 AM",
                                "Wish Rahul happy birthday on 15th Dec morning",
                                "Follow up with Priya on the Q3 report Friday 4 PM",
                                "Remind Research Lab group about tomorrow's 10 AM sync"
                            ).forEachIndexed { idx, sample ->
                                AssistChip(
                                    onClick = { onQuickNoteChange(sample) },
                                    label = {
                                        Text(
                                            text = sample,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("sample_prompt_chip_$idx")
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = onParseClick,
                        enabled = parseState !is ParseUiState.Loading && quickNote.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("parse_with_ai_button")
                    ) {
                        if (parseState is ParseUiState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Drafting with AI...")
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Parse & Draft with AI")
                        }
                    }

                    if (parseState is ParseUiState.Error) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = parseState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // AI Parsed Preview Card
        item {
            AnimatedVisibility(
                visible = parseState is ParseUiState.Preview,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                val draft = (parseState as? ParseUiState.Preview)?.draft
                if (draft != null) {
                    ParsedPreviewCard(
                        draft = draft,
                        defaultCountryCode = defaultCountryCode,
                        isSaving = isSaving,
                        onUpdatePreview = onUpdatePreview,
                        onDiscard = onDiscardPreview,
                        onSchedule = onConfirmSchedulePreview
                    )
                }
            }
        }

        // Filter Chips: Due Now / Upcoming / Completed
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReminderFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        ReminderFilter.DUE_NOW -> dueReminders.size
                        ReminderFilter.UPCOMING -> upcomingReminders.size
                        ReminderFilter.COMPLETED -> completedReminders.size
                    }
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        label = { Text("${filter.label} ($count)") },
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                    )
                }
            }
        }

        // Content List / Loading / Error / Empty State
        when (remindersState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            is UiState.Error -> {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = remindersState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
            is UiState.Success -> {
                if (visibleReminders.isEmpty()) {
                    item {
                        EmptyRemindersCard(selectedFilter = selectedFilter)
                    }
                } else {
                    items(visibleReminders, key = { it.id }) { reminder ->
                        ReminderCard(
                            reminder = reminder,
                            effectiveStatus = reminder.effectiveStatus(nowMillis),
                            onOpenReadyToSend = { onOpenReadyToSend(reminder) },
                            onTestNotificationNow = { onTestNotificationNow(reminder) },
                            onDelete = { onDeleteReminder(reminder) }
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun ParsedPreviewCard(
    draft: ParsedReminderDraft,
    defaultCountryCode: String,
    isSaving: Boolean,
    onUpdatePreview: ((ParsedReminderDraft) -> ParsedReminderDraft) -> Unit,
    onDiscard: () -> Unit,
    onSchedule: () -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_preview_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Review AI Draft",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDiscard) {
                    Icon(Icons.Filled.Close, contentDescription = "Discard draft")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = draft.category.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = if (draft.matchedContactId != null) {
                            "Matched • ${draft.relationshipRole.label}"
                        } else {
                            draft.relationshipRole.label
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = draft.targetType == TargetType.INDIVIDUAL,
                    onClick = {
                        onUpdatePreview {
                            it.copy(
                                targetType = TargetType.INDIVIDUAL,
                                relationshipRole = if (it.relationshipRole == RelationshipRole.WHATSAPP_GROUP) {
                                    RelationshipRole.FRIEND
                                } else {
                                    it.relationshipRole
                                }
                            )
                        }
                    },
                    label = { Text("Individual") },
                    modifier = Modifier.testTag("preview_type_individual")
                )
                FilterChip(
                    selected = draft.targetType == TargetType.GROUP,
                    onClick = {
                        onUpdatePreview {
                            it.copy(
                                targetType = TargetType.GROUP,
                                matchedPhone = "",
                                relationshipRole = RelationshipRole.WHATSAPP_GROUP
                            )
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Groups,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("WhatsApp Group") },
                    modifier = Modifier.testTag("preview_type_group")
                )
            }

            OutlinedTextField(
                value = draft.recipientName,
                onValueChange = { newName ->
                    onUpdatePreview { it.copy(recipientName = newName) }
                },
                label = {
                    Text(if (draft.targetType == TargetType.GROUP) "WhatsApp Group Name" else "Recipient")
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preview_recipient_input")
            )

            if (draft.targetType == TargetType.GROUP) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Group reminder • Opens WhatsApp group picker with your message pre-filled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else {
                OutlinedTextField(
                    value = draft.matchedPhone,
                    onValueChange = { newPhone ->
                        onUpdatePreview { it.copy(matchedPhone = newPhone) }
                    },
                    label = { Text("WhatsApp Phone (optional now; defaults +$defaultCountryCode)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preview_phone_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("preview_date_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.CalendarToday,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = DateTimeUtils.formatDateOnly(draft.scheduledAtMillis),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { showTimePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.8f)
                        .height(48.dp)
                        .testTag("preview_time_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccessTime,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    val cal = Calendar.getInstance().apply { timeInMillis = draft.scheduledAtMillis }
                    Text(
                        DateTimeUtils.formatTimeOnly(
                            cal.get(Calendar.HOUR_OF_DAY),
                            cal.get(Calendar.MINUTE)
                        )
                    )
                }
            }

            OutlinedTextField(
                value = draft.draftMessage,
                onValueChange = { newMsg ->
                    onUpdatePreview { it.copy(draftMessage = newMsg) }
                },
                label = { Text("Draft WhatsApp Message") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preview_draft_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDiscard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("discard_preview_button")
                ) {
                    Text("Discard")
                }
                Button(
                    onClick = onSchedule,
                    enabled = !isSaving && draft.recipientName.isNotBlank() && draft.draftMessage.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                        .testTag("confirm_schedule_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isSaving) "Scheduling..." else "Schedule")
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerModal(
            initialMillis = draft.scheduledAtMillis,
            onDateSelected = { year, monthOneBased, dayOfMonth ->
                onUpdatePreview { current ->
                    val cal = Calendar.getInstance().apply {
                        timeInMillis = current.scheduledAtMillis
                        set(Calendar.YEAR, year)
                        set(Calendar.MONTH, monthOneBased - 1)
                        set(Calendar.DAY_OF_MONTH, dayOfMonth)
                    }
                    current.copy(scheduledAtMillis = cal.timeInMillis)
                }
            },
            onDismiss = { showDatePicker = false }
        )
    }

    if (showTimePicker) {
        val cal = Calendar.getInstance().apply { timeInMillis = draft.scheduledAtMillis }
        TimePickerModal(
            initialHour = cal.get(Calendar.HOUR_OF_DAY),
            initialMinute = cal.get(Calendar.MINUTE),
            title = "Adjust Reminder Time",
            onTimeSelected = { hour, minute ->
                onUpdatePreview { current ->
                    val updated = Calendar.getInstance().apply {
                        timeInMillis = current.scheduledAtMillis
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    current.copy(scheduledAtMillis = updated.timeInMillis)
                }
            },
            onDismiss = { showTimePicker = false }
        )
    }
}

@Composable
private fun ReminderCard(
    reminder: Reminder,
    effectiveStatus: ReminderStatus,
    onOpenReadyToSend: () -> Unit,
    onTestNotificationNow: () -> Unit,
    onDelete: () -> Unit
) {
    val badgeColor = when (effectiveStatus) {
        ReminderStatus.DUE -> MaterialTheme.colorScheme.tertiaryContainer
        ReminderStatus.SCHEDULED -> MaterialTheme.colorScheme.primaryContainer
        ReminderStatus.COMPLETED -> MaterialTheme.colorScheme.secondaryContainer
    }
    val badgeTextColor = when (effectiveStatus) {
        ReminderStatus.DUE -> MaterialTheme.colorScheme.onTertiaryContainer
        ReminderStatus.SCHEDULED -> MaterialTheme.colorScheme.onPrimaryContainer
        ReminderStatus.COMPLETED -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val badgeLabel = when (effectiveStatus) {
        ReminderStatus.DUE -> "Due"
        ReminderStatus.SCHEDULED -> "Scheduled"
        ReminderStatus.COMPLETED -> "Task Done"
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reminder_card_${reminder.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = badgeColor
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeTextColor,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = reminder.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_reminder_${reminder.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete reminder",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = reminder.recipientName,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            val isGroup = reminder.resolvedTargetType() == TargetType.GROUP
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isGroup) {
                    Icon(
                        imageVector = Icons.Filled.Groups,
                        contentDescription = "WhatsApp Group",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = reminder.relationshipRole,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isGroup) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                )
                Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = when {
                        isGroup -> "Opens group picker"
                        reminder.recipientPhone.isNotBlank() -> PhoneUtils.formatForDisplay(reminder.recipientPhone)
                        else -> "Number needed"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        isGroup -> MaterialTheme.colorScheme.secondary
                        reminder.recipientPhone.isNotBlank() -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.tertiary
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AccessTime,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                val timeText = if (effectiveStatus == ReminderStatus.COMPLETED && reminder.sentAtMillis != null) {
                    "Sent ${DateTimeUtils.formatScheduledDateTime(reminder.sentAtMillis)}"
                } else {
                    "${DateTimeUtils.formatScheduledDateTime(reminder.scheduledAtMillis)} • ${
                        DateTimeUtils.formatRelativeLabel(reminder.scheduledAtMillis)
                    }"
                }
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = reminder.draftMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(12.dp)
                )
            }

            if (effectiveStatus != ReminderStatus.COMPLETED) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = onTestNotificationNow,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("test_notification_button_${reminder.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test Notification Now", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    Button(
                        onClick = onOpenReadyToSend,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_ready_to_send_${reminder.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isGroup) "Share to Group" else "Open & Send")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyRemindersCard(selectedFilter: ReminderFilter) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_reminders),
                contentDescription = "No reminders illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = when (selectedFilter) {
                    ReminderFilter.DUE_NOW -> "Nothing due right now"
                    ReminderFilter.UPCOMING -> "No upcoming reminders yet"
                    ReminderFilter.COMPLETED -> "No sent messages logged yet"
                },
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = when (selectedFilter) {
                    ReminderFilter.DUE_NOW -> "Any scheduled ping that reaches its trigger time appears here ready for WhatsApp."
                    ReminderFilter.UPCOMING -> "Type or tap a sample note above and let PingReady draft and schedule it."
                    ReminderFilter.COMPLETED -> "After sending via WhatsApp, tap Mark as Sent to record your Task Done history."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
