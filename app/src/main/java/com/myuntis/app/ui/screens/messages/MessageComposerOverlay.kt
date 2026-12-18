package com.myuntis.app.ui.screens.messages

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myuntis.app.data.repository.BoardFileHelper
import com.myuntis.app.domain.model.MessagePermissions
import com.myuntis.app.domain.model.MessageRecipientSection

enum class ComposerMode { NEW, EDIT_DRAFT, REPLY }

data class MessageComposerState(
    val mode: ComposerMode = ComposerMode.NEW,
    val replyToMessageId: Int? = null,
    val draftId: Int? = null,
    val replyRecipientDisplayName: String = "",
    val recipientSections: List<MessageRecipientSection> = emptyList(),
    val selectedRecipientIds: List<Int> = emptyList(),
    val recipientOption: String = "PERSON_INDIVIDUAL",
    val permissions: MessagePermissions = MessagePermissions(),
    val subject: String = "",
    val body: String = "",
    val attachments: List<BoardFileHelper.Prepared> = emptyList(),
    val isBusy: Boolean = false,
    val error: String? = null
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MessageComposerOverlay(
    state: MessageComposerState,
    onUpdate: ((MessageComposerState) -> MessageComposerState) -> Unit,
    onAddAttachments: (List<Uri>) -> Unit,
    onRemoveAttachment: (Int) -> Unit,
    onSend: () -> Unit,
    onSaveDraft: () -> Unit,
    onDismiss: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var recipientFilter by remember { mutableStateOf("") }
    var showRecipientPicker by remember(state.mode) {
        mutableStateOf(state.mode != ComposerMode.REPLY && state.selectedRecipientIds.isEmpty())
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onAddAttachments(uris)
    }

    val closeSafely = {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        onDismiss()
    }

    BackHandler(enabled = true) { closeSafely() }

    val allPersons = remember(state.recipientSections) {
        state.recipientSections.flatMap { it.persons }.distinctBy { it.userId }
    }
    val selectedPersons = remember(allPersons, state.selectedRecipientIds) {
        val idSet = state.selectedRecipientIds.toSet()
        allPersons.filter { it.userId in idSet }
    }

    val titleText = when (state.mode) {
        ComposerMode.NEW -> "Neue Nachricht"
        ComposerMode.EDIT_DRAFT -> "Entwurf bearbeiten"
        ComposerMode.REPLY -> "Antworten"
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(titleText, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = closeSafely) {
                            Icon(Icons.Outlined.Close, contentDescription = "Schließen")
                        }
                    },
                    actions = {
                        if (state.mode != ComposerMode.REPLY) {
                            TextButton(
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboard?.hide()
                                    onSaveDraft()
                                },
                                enabled = !state.isBusy,
                                modifier = Modifier.testTag("message_save_draft")
                            ) {
                                Text("Entwurf")
                            }
                        }
                        TextButton(
                            onClick = {
                                focusManager.clearFocus(force = true)
                                keyboard?.hide()
                                onSend()
                            },
                            enabled = !state.isBusy,
                            modifier = Modifier.testTag("message_send_button")
                        ) {
                            if (state.isBusy) {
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
                        .widthIn(max = 640.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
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

                    // Recipient section
                    if (state.mode == ComposerMode.REPLY) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "Antwort an",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = state.replyRecipientDisplayName.ifBlank { "Absender" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    } else {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Empfänger (${state.selectedRecipientIds.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(
                                        onClick = { showRecipientPicker = !showRecipientPicker }
                                    ) {
                                        Text(if (showRecipientPicker) "Liste ausblenden" else "Auswählen")
                                    }
                                }

                                if (selectedPersons.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        selectedPersons.forEach { person ->
                                            InputChip(
                                                selected = true,
                                                onClick = {
                                                    onUpdate { s ->
                                                        s.copy(selectedRecipientIds = s.selectedRecipientIds - person.userId)
                                                    }
                                                },
                                                label = { Text(person.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                trailingIcon = {
                                                    Icon(
                                                        Icons.Outlined.Close,
                                                        contentDescription = "Entfernen",
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }

                                if (showRecipientPicker) {
                                    OutlinedTextField(
                                        value = recipientFilter,
                                        onValueChange = { recipientFilter = it },
                                        placeholder = { Text("Lehrkraft oder Person suchen...") },
                                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    val q = recipientFilter.trim().lowercase()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        state.recipientSections.forEach { section ->
                                            val matching = section.persons.filter {
                                                q.isEmpty() || it.displayName.lowercase().contains(q)
                                            }
                                            if (matching.isNotEmpty()) {
                                                Text(
                                                    text = section.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                                )
                                                matching.forEach { person ->
                                                    val checked = person.userId in state.selectedRecipientIds
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable {
                                                                onUpdate { s ->
                                                                    val next = if (checked) {
                                                                        s.selectedRecipientIds - person.userId
                                                                    } else {
                                                                        s.selectedRecipientIds + person.userId
                                                                    }
                                                                    s.copy(selectedRecipientIds = next)
                                                                }
                                                            }
                                                            .padding(vertical = 6.dp, horizontal = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        Checkbox(
                                                            checked = checked,
                                                            onCheckedChange = null
                                                        )
                                                        Text(
                                                            text = person.displayName,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Subject
                    OutlinedTextField(
                        value = state.subject,
                        onValueChange = { raw -> onUpdate { it.copy(subject = raw) } },
                        label = { Text("Betreff") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("message_composer_subject")
                    )

                    // Body
                    OutlinedTextField(
                        value = state.body,
                        onValueChange = { raw -> onUpdate { it.copy(body = raw) } },
                        label = { Text("Nachrichtentext") },
                        minLines = 6,
                        maxLines = 14,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("message_composer_body")
                    )

                    // Attachments
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Anhänge (${state.attachments.size}/${state.permissions.maxFileCount})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedButton(
                                onClick = {
                                    filePicker.launch(
                                        arrayOf(
                                            "application/pdf",
                                            "image/*",
                                            "application/msword",
                                            "application/vnd.openxmlformats-officedocument.*"
                                        )
                                    )
                                },
                                enabled = state.attachments.size < state.permissions.maxFileCount && !state.isBusy
                            ) {
                                Icon(
                                    Icons.Outlined.AttachFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Datei anhängen")
                            }
                        }

                        if (state.attachments.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(state.attachments.size) { idx ->
                                    val att = state.attachments[idx]
                                    val kb = (att.bytes.size / 1024).coerceAtLeast(1)
                                    InputChip(
                                        selected = false,
                                        onClick = { onRemoveAttachment(idx) },
                                        label = { Text("${att.name} ($kb KB)", maxLines = 1) },
                                        trailingIcon = {
                                            Icon(
                                                Icons.Outlined.Close,
                                                contentDescription = "Anhang entfernen",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (state.mode != ComposerMode.REPLY) {
                            OutlinedButton(
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboard?.hide()
                                    onSaveDraft()
                                },
                                enabled = !state.isBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Entwurf speichern")
                            }
                        }
                        Button(
                            onClick = {
                                focusManager.clearFocus(force = true)
                                keyboard?.hide()
                                onSend()
                            },
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (state.mode == ComposerMode.REPLY) "Antworten" else "Senden")
                        }
                    }

                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}
