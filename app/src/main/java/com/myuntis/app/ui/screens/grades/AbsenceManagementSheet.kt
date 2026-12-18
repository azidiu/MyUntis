package com.myuntis.app.ui.screens.grades

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myuntis.app.domain.model.AbsenceReasonOption
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class ActiveAbsencePicker {
    NONE, START_DATE, START_TIME, END_DATE, END_TIME
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AbsenceEditorOverlay(
    state: AbsenceEditorState,
    reasons: List<AbsenceReasonOption>,
    onUpdate: ((AbsenceEditorState) -> AbsenceEditorState) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val isEditing = state.editAbsenceId != null
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEE, dd.MM.yyyy", Locale.GERMAN) }
    var activePicker by remember { mutableStateOf(ActiveAbsencePicker.NONE) }

    val closeSafely = {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        onDismiss()
    }

    BackHandler(enabled = true) { closeSafely() }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = if (isEditing) "Abwesenheit bearbeiten" else "Abwesenheit melden",
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = closeSafely) {
                            Icon(Icons.Outlined.Close, contentDescription = "Schließen")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                focusManager.clearFocus(force = true)
                                keyboard?.hide()
                                onSave()
                            },
                            enabled = !state.isSaving,
                            modifier = Modifier.testTag("absence_editor_save")
                        ) {
                            if (state.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Speichern", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (state.error != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = state.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // Date & Time Section
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isEditing) "Zeitraum (festgelegt)" else "Zeitraum",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Quick presets for creating
                            if (!isEditing) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item {
                                        AssistChip(
                                            onClick = {
                                                val today = LocalDate.now()
                                                onUpdate {
                                                    it.copy(
                                                        startDate = today,
                                                        endDate = today,
                                                        startTime = LocalTime.of(7, 45),
                                                        endTime = LocalTime.of(17, 0)
                                                    )
                                                }
                                            },
                                            label = { Text("Heute ganztägig") }
                                        )
                                    }
                                    item {
                                        AssistChip(
                                            onClick = {
                                                val tomorrow = LocalDate.now().plusDays(1)
                                                onUpdate {
                                                    it.copy(
                                                        startDate = tomorrow,
                                                        endDate = tomorrow,
                                                        startTime = LocalTime.of(7, 45),
                                                        endTime = LocalTime.of(17, 0)
                                                    )
                                                }
                                            },
                                            label = { Text("Morgen ganztägig") }
                                        )
                                    }
                                }
                            }

                            // Start Date + Time row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PickerTriggerField(
                                    label = "Von Datum",
                                    value = state.startDate.format(dateFmt),
                                    enabled = !isEditing,
                                    selected = activePicker == ActiveAbsencePicker.START_DATE,
                                    onClick = {
                                        focusManager.clearFocus(true)
                                        keyboard?.hide()
                                        activePicker = if (activePicker == ActiveAbsencePicker.START_DATE) {
                                            ActiveAbsencePicker.NONE
                                        } else ActiveAbsencePicker.START_DATE
                                    },
                                    modifier = Modifier.weight(1.35f)
                                )
                                PickerTriggerField(
                                    label = "Ab Uhrzeit",
                                    value = state.startTime.toString().take(5),
                                    enabled = !isEditing,
                                    selected = activePicker == ActiveAbsencePicker.START_TIME,
                                    onClick = {
                                        focusManager.clearFocus(true)
                                        keyboard?.hide()
                                        activePicker = if (activePicker == ActiveAbsencePicker.START_TIME) {
                                            ActiveAbsencePicker.NONE
                                        } else ActiveAbsencePicker.START_TIME
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // End Date + Time row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PickerTriggerField(
                                    label = "Bis Datum",
                                    value = state.endDate.format(dateFmt),
                                    enabled = !isEditing,
                                    selected = activePicker == ActiveAbsencePicker.END_DATE,
                                    onClick = {
                                        focusManager.clearFocus(true)
                                        keyboard?.hide()
                                        activePicker = if (activePicker == ActiveAbsencePicker.END_DATE) {
                                            ActiveAbsencePicker.NONE
                                        } else ActiveAbsencePicker.END_DATE
                                    },
                                    modifier = Modifier.weight(1.35f)
                                )
                                PickerTriggerField(
                                    label = "Bis Uhrzeit",
                                    value = state.endTime.toString().take(5),
                                    enabled = !isEditing,
                                    selected = activePicker == ActiveAbsencePicker.END_TIME,
                                    onClick = {
                                        focusManager.clearFocus(true)
                                        keyboard?.hide()
                                        activePicker = if (activePicker == ActiveAbsencePicker.END_TIME) {
                                            ActiveAbsencePicker.NONE
                                        } else ActiveAbsencePicker.END_TIME
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Inline M3 Date/Time pickers (zero extra windows -> zero showInsets crashes)
                            AnimatedVisibility(visible = !isEditing && activePicker != ActiveAbsencePicker.NONE) {
                                when (activePicker) {
                                    ActiveAbsencePicker.START_DATE -> {
                                        InlineLocalDatePicker(
                                            initial = state.startDate,
                                            onSelect = { chosen ->
                                                onUpdate { cur ->
                                                    val nextEnd = if (cur.endDate.isBefore(chosen)) chosen else cur.endDate
                                                    cur.copy(startDate = chosen, endDate = nextEnd)
                                                }
                                                activePicker = ActiveAbsencePicker.NONE
                                            }
                                        )
                                    }
                                    ActiveAbsencePicker.END_DATE -> {
                                        InlineLocalDatePicker(
                                            initial = state.endDate,
                                            onSelect = { chosen ->
                                                onUpdate { it.copy(endDate = chosen) }
                                                activePicker = ActiveAbsencePicker.NONE
                                            }
                                        )
                                    }
                                    ActiveAbsencePicker.START_TIME -> {
                                        InlineLocalTimePicker(
                                            initial = state.startTime,
                                            onApply = { chosen ->
                                                onUpdate { it.copy(startTime = chosen) }
                                                activePicker = ActiveAbsencePicker.NONE
                                            }
                                        )
                                    }
                                    ActiveAbsencePicker.END_TIME -> {
                                        InlineLocalTimePicker(
                                            initial = state.endTime,
                                            onApply = { chosen ->
                                                onUpdate { it.copy(endTime = chosen) }
                                                activePicker = ActiveAbsencePicker.NONE
                                            }
                                        )
                                    }
                                    ActiveAbsencePicker.NONE -> Unit
                                }
                            }
                        }
                    }

                    // Reason Chips
                    if (reasons.isNotEmpty()) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Abwesenheitsgrund",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    reasons.forEach { reason ->
                                        FilterChip(
                                            selected = state.reasonId == reason.id,
                                            onClick = { onUpdate { it.copy(reasonId = reason.id) } },
                                            label = { Text(reason.name) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Notes Field
                    OutlinedTextField(
                        value = state.text,
                        onValueChange = { raw ->
                            onUpdate { it.copy(text = raw.take(1000)) }
                        },
                        label = { Text("Begründung / Bemerkung") },
                        placeholder = { Text("z. B. Arzttermin oder Erkrankung...") },
                        minLines = 3,
                        maxLines = 6,
                        supportingText = {
                            Text("${state.text.length}/1000 Zeichen")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("absence_editor_text"),
                        shape = RoundedCornerShape(14.dp)
                    )

                    Button(
                        onClick = {
                            focusManager.clearFocus(true)
                            keyboard?.hide()
                            onSave()
                        },
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = if (isEditing) "Änderungen speichern" else "Abwesenheit melden",
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExcuseMessageOverlay(
    state: ExcuseMessageState,
    onUpdate: ((ExcuseMessageState) -> ExcuseMessageState) -> Unit,
    onSend: () -> Unit,
    onDismiss: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEEE, dd.MM.yyyy", Locale.GERMAN) }
    var recipientExpanded by remember { mutableStateOf(false) }

    val closeSafely = {
        focusManager.clearFocus(true)
        keyboard?.hide()
        onDismiss()
    }

    BackHandler(enabled = true) { closeSafely() }

    val selectedRecipient = state.recipients.firstOrNull { it.userId == state.selectedRecipientId }
    val presets = remember { listOf("Krankheit", "Arzttermin", "Familiäre Gründe", "Behördlicher Termin") }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Entschuldigung senden", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = closeSafely) {
                            Icon(Icons.Outlined.Close, contentDescription = "Schließen")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                focusManager.clearFocus(true)
                                keyboard?.hide()
                                onSend()
                            },
                            enabled = !state.isSending,
                            modifier = Modifier.testTag("absence_excuse_send")
                        ) {
                            if (state.isSending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Senden", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Absence info banner
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = state.absence.date.format(dateFmt)
                                    .replaceFirstChar { it.uppercaseChar() },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${state.absence.startTime.toString().take(5)} – ${state.absence.endTime.toString().take(5)} Uhr",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (state.error != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = state.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // Recipient selector
                    ExposedDropdownMenuBox(
                        expanded = recipientExpanded,
                        onExpandedChange = { recipientExpanded = !recipientExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedRecipient?.displayName ?: "Lehrkraft wählen",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Empfänger (Klassenlehrkraft)") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = recipientExpanded)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                            shape = RoundedCornerShape(14.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = recipientExpanded,
                            onDismissRequest = { recipientExpanded = false }
                        ) {
                            state.recipients.forEach { person ->
                                val tagInfo = if (person.sectionType.contains("CLASS_TEACHER")) {
                                    "Klassenlehrkraft"
                                } else null
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(person.displayName, fontWeight = FontWeight.Medium)
                                            if (tagInfo != null) {
                                                Text(
                                                    tagInfo,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        onUpdate { it.copy(selectedRecipientId = person.userId) }
                                        recipientExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    // Quick reason chips + text field
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Grund",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { preset ->
                                FilterChip(
                                    selected = state.reasonText.equals(preset, ignoreCase = true),
                                    onClick = { onUpdate { it.copy(reasonText = preset) } },
                                    label = { Text(preset) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = state.reasonText,
                            onValueChange = { raw -> onUpdate { it.copy(reasonText = raw) } },
                            label = { Text("Grund der Abwesenheit") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        )
                    }

                    OutlinedTextField(
                        value = state.note,
                        onValueChange = { raw -> onUpdate { it.copy(note = raw) } },
                        label = { Text("Zusätzliche Nachricht (optional)") },
                        placeholder = { Text("z. B. Ärztliches Attest wird nachgereicht.") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    Button(
                        onClick = {
                            focusManager.clearFocus(true)
                            keyboard?.hide()
                            onSend()
                        },
                        enabled = !state.isSending,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (state.isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                        } else {
                            Icon(
                                Icons.Outlined.Send,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Entschuldigung senden", fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun PickerTriggerField(
    label: String,
    value: String,
    enabled: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = when {
            !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InlineLocalDatePicker(
    initial: LocalDate,
    onSelect: (LocalDate) -> Unit
) {
    val initialMillis = remember(initial) {
        initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalAlignment = Alignment.End
        ) {
            DatePicker(
                state = datePickerState,
                showModeToggle = false,
                title = null,
                headline = null
            )
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        val ms = datePickerState.selectedDateMillis ?: initialMillis
                        val date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        onSelect(date)
                    }
                ) {
                    Text("Datum übernehmen")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InlineLocalTimePicker(
    initial: LocalTime,
    onApply: (LocalTime) -> Unit
) {
    val timeState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TimePicker(state = timeState)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                FilledTonalButton(
                    onClick = {
                        onApply(LocalTime.of(timeState.hour, timeState.minute))
                    }
                ) {
                    Text("Uhrzeit übernehmen")
                }
            }
        }
    }
}
