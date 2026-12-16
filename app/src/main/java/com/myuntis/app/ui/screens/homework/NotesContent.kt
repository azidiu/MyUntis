package com.myuntis.app.ui.screens.homework

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.myuntis.app.domain.model.CustomNote
import com.myuntis.app.ui.components.LinkifiedText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun NotesTabContent(
    uiState: HomeworkUiState,
    onSelectFilter: (NoteFilter) -> Unit,
    onToggleComplete: (CustomNote) -> Unit,
    onEditNote: (CustomNote) -> Unit,
    onDeleteNote: (CustomNote) -> Unit,
    onAddNote: () -> Unit
) {
    var noteToDelete by remember { mutableStateOf<CustomNote?>(null) }

    noteToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { noteToDelete = null },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Notiz löschen?") },
            text = { Text("„${target.title}“ wird dauerhaft von diesem Gerät entfernt.") },
            confirmButton = {
                Button(
                    onClick = {
                        noteToDelete = null
                        onDeleteNote(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_note_button")
                ) {
                    Text("Löschen")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { noteToDelete = null }) {
                    Text("Abbrechen")
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NoteFilter.entries.forEach { filter ->
                FilterChip(
                    selected = uiState.noteFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    modifier = Modifier.testTag("notes_filter_${filter.name.lowercase()}"),
                    label = {
                        val suffix = when (filter) {
                            NoteFilter.OPEN -> if (uiState.openNotesCount > 0) " (${uiState.openNotesCount})" else ""
                            NoteFilter.DONE -> if (uiState.doneNotesCount > 0) " (${uiState.doneNotesCount})" else ""
                            NoteFilter.ALL -> ""
                        }
                        Text("${filter.label}$suffix", style = MaterialTheme.typography.labelMedium)
                    },
                    leadingIcon = if (uiState.noteFilter == filter) {
                        {
                            Icon(
                                Icons.Outlined.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    } else null
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        val notes = uiState.filteredNotes
        if (notes.isEmpty()) {
            NotesEmptyState(
                filter = uiState.noteFilter,
                onAddNote = onAddNote
            )
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isTablet = maxWidth >= 600.dp
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isTablet) {
                        val rows = notes.chunked(2)
                        items(
                            items = rows,
                            key = { row -> "note_row_${row.joinToString("_") { it.id }}" }
                        ) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                row.forEach { note ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        CustomNoteCard(
                                            note = note,
                                            onToggleComplete = { onToggleComplete(note) },
                                            onEdit = { onEditNote(note) },
                                            onDelete = { noteToDelete = note }
                                        )
                                    }
                                }
                                if (row.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        items(items = notes, key = { it.id }) { note ->
                            CustomNoteCard(
                                note = note,
                                onToggleComplete = { onToggleComplete(note) },
                                onEdit = { onEditNote(note) },
                                onDelete = { noteToDelete = note }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomNoteCard(
    note: CustomNote,
    onToggleComplete: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isOverdue = note.isOverdue()
    val formattedDue = remember(note.dueDate, note.dueTime) { note.formattedDateTime() }
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("note_card_${note.id}")
            .clickable(onClick = onEdit),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                note.isCompleted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                isOverdue -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            1.dp,
            if (isOverdue && !note.isCompleted) MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (note.isCompleted) 0.dp else 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Checkbox(
                checked = note.isCompleted,
                onCheckedChange = { onToggleComplete() },
                modifier = Modifier.testTag("note_checkbox_${note.id}"),
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = if (isOverdue) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = note.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (note.isCompleted) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textDecoration = if (note.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (note.description.isNotBlank()) {
                    LinkifiedText(
                        text = note.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (note.isCompleted) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (formattedDue != null || note.notifyEnabled) {
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (formattedDue != null) {
                            val badgeColor = when {
                                note.isCompleted -> MaterialTheme.colorScheme.onSurfaceVariant
                                isOverdue -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50.dp))
                                    .background(badgeColor.copy(alpha = 0.1f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Event,
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp),
                                    tint = badgeColor
                                )
                                Text(
                                    text = formattedDue,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (note.notifyEnabled && !note.isCompleted) {
                            val notifTint = if (note.reminderSent) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    if (note.reminderSent) {
                                        Icons.Outlined.NotificationsNone
                                    } else {
                                        Icons.Outlined.NotificationsActive
                                    },
                                    contentDescription = if (note.reminderSent) {
                                        "Erinnerung gesendet"
                                    } else {
                                        "Erinnerung aktiv"
                                    },
                                    modifier = Modifier.size(14.dp),
                                    tint = notifTint
                                )
                                Text(
                                    text = if (note.reminderSent) "Erinnert" else "Erinnerung an",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = notifTint
                                )
                            }
                        }
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("note_menu_${note.id}")
                ) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Optionen für Notiz")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Bearbeiten") },
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (note.isCompleted) "Als offen markieren" else "Als erledigt markieren") },
                        leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onToggleComplete()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Löschen", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun NotesEmptyState(
    filter: NoteFilter,
    onAddNote: () -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = when (filter) {
                    NoteFilter.OPEN -> "Keine offenen Notizen"
                    NoteFilter.DONE -> "Keine erledigten Notizen"
                    NoteFilter.ALL -> "Noch keine eigenen Notizen"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (filter == NoteFilter.DONE) {
                    "Abgehakte Notizen erscheinen hier."
                } else {
                    "Speichere eigene Aufgaben wie „Informatik Projekt abgeben“ mit Datum, Uhrzeit und Erinnerung."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (filter != NoteFilter.DONE) {
                Spacer(Modifier.height(20.dp))
                FilledTonalButton(
                    onClick = onAddNote,
                    modifier = Modifier.testTag("empty_add_note_button")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Notiz erstellen")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorDialog(
    editing: CustomNote?,
    onDismiss: () -> Unit,
    onSave: (title: String, description: String, dueDate: String?, dueTime: String?, notifyEnabled: Boolean) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    var title by remember(editing) { mutableStateOf(editing?.title.orEmpty()) }
    var description by remember(editing) { mutableStateOf(editing?.description.orEmpty()) }
    var dueDate by remember(editing) { mutableStateOf(editing?.dueDate) }
    var dueTime by remember(editing) { mutableStateOf(editing?.dueTime) }
    var notifyEnabled by remember(editing) { mutableStateOf(editing?.notifyEnabled ?: false) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionDeniedNote = !granted
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val dateLabel = remember(dueDate) {
        dueDate?.let {
            runCatching {
                LocalDate.parse(it).format(DateTimeFormatter.ofPattern("EEE, dd.MM.yyyy", Locale.GERMAN))
            }.getOrNull()
        }
    }

    BackHandler {
        dismissKeyboard()
        when {
            showDatePicker -> showDatePicker = false
            showTimePicker -> showTimePicker = false
            else -> onDismiss()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                contentWindowInsets = WindowInsets(0),
                topBar = {
                    TopAppBar(
                        windowInsets = WindowInsets(0),
                        title = {
                            Text(
                                text = if (editing == null) "Neue Notiz" else "Notiz bearbeiten",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    dismissKeyboard()
                                    onDismiss()
                                }
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Abbrechen")
                            }
                        },
                        actions = {
                            FilledTonalButton(
                                enabled = title.trim().isNotEmpty(),
                                onClick = {
                                    dismissKeyboard()
                                    onSave(title, description, dueDate, dueTime, notifyEnabled)
                                },
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .testTag("note_save_button")
                            ) {
                                Text("Speichern")
                            }
                        }
                    )
                }
            ) { padding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { if (it.length <= 120) title = it },
                        label = { Text("Titel") },
                        placeholder = { Text("z. B. Informatik Projekt abgeben") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("note_title_input")
                    )

                    OutlinedTextField(
                        value = description,
                        onValueChange = { if (it.length <= 2000) description = it },
                        label = { Text("Beschreibung (optional)") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("note_description_input")
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                dismissKeyboard()
                                showDatePicker = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("note_date_button")
                        ) {
                            Icon(Icons.Outlined.Event, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(dateLabel ?: "Datum wählen", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (dueDate != null) {
                            IconButton(onClick = {
                                dismissKeyboard()
                                dueDate = null
                                dueTime = null
                                notifyEnabled = false
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Datum entfernen")
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                dismissKeyboard()
                                showTimePicker = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("note_time_button")
                        ) {
                            Icon(Icons.Outlined.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(dueTime?.let { "$it Uhr" } ?: "Uhrzeit wählen")
                        }
                        if (dueTime != null) {
                            IconButton(onClick = {
                                dismissKeyboard()
                                dueTime = null
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Uhrzeit entfernen")
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Benachrichtigung", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            val infoText = when {
                                dueDate == null -> "Wähle zuerst ein Datum"
                                notifyEnabled -> {
                                    val timePart = dueTime ?: "09:00"
                                    "Erinnert am ${dateLabel ?: dueDate} um $timePart Uhr"
                                }
                                else -> "Keine Erinnerung geplant"
                            }
                            Text(
                                text = infoText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = notifyEnabled && dueDate != null,
                            onCheckedChange = { on ->
                                dismissKeyboard()
                                if (on && dueDate == null) {
                                    dueDate = LocalDate.now().toString()
                                }
                                notifyEnabled = on
                                if (on) requestNotificationPermissionIfNeeded()
                            },
                            modifier = Modifier.testTag("note_notify_switch")
                        )
                    }

                    if (permissionDeniedNote) {
                        Text(
                            text = "Hinweis: Benachrichtigungen sind im System noch nicht erlaubt.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (showDatePicker) {
                val state = rememberDatePickerState(
                    initialSelectedDateMillis = dueDate?.let {
                        runCatching { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
                    } ?: LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                )
                InWindowModalScrim(
                    onDismiss = {
                        dismissKeyboard()
                        showDatePicker = false
                    }
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 6.dp,
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .widthIn(max = 400.dp)
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 12.dp)
                        ) {
                            DatePicker(
                                state = state,
                                showModeToggle = false
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = {
                                    dismissKeyboard()
                                    showDatePicker = false
                                }) { Text("Abbrechen") }
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = {
                                    dismissKeyboard()
                                    state.selectedDateMillis?.let { ms ->
                                        dueDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                                    }
                                    showDatePicker = false
                                }) { Text("OK") }
                            }
                        }
                    }
                }
            }

            if (showTimePicker) {
                val parsedTime = dueTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                val state = rememberTimePickerState(
                    initialHour = parsedTime?.hour ?: 16,
                    initialMinute = parsedTime?.minute ?: 0,
                    is24Hour = true
                )
                InWindowModalScrim(
                    onDismiss = {
                        dismissKeyboard()
                        showTimePicker = false
                    }
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 6.dp,
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Uhrzeit wählen",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                contentAlignment = Alignment.Center
                            ) {
                                TimePicker(state = state)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = {
                                    dismissKeyboard()
                                    showTimePicker = false
                                }) { Text("Abbrechen") }
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = {
                                    dismissKeyboard()
                                    dueTime = "%02d:%02d".format(state.hour, state.minute)
                                    if (dueDate == null) {
                                        dueDate = LocalDate.now().toString()
                                    }
                                    showTimePicker = false
                                }) { Text("OK") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InWindowModalScrim(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(horizontal = 12.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
