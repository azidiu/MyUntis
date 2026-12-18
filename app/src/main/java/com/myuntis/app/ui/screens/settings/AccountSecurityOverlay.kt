package com.myuntis.app.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.myuntis.app.domain.model.ProfileAccessData
import com.myuntis.app.domain.model.ProfileGeneralData
import com.myuntis.app.domain.model.ProfileLanguage
import com.myuntis.app.domain.model.TotpSetupData

data class AccountSecurityUiState(
    val isOpen: Boolean = false,
    val isLoading: Boolean = false,
    val isSavingProfile: Boolean = false,
    val isChangingPassword: Boolean = false,
    val isWorkingTotp: Boolean = false,
    val error: String? = null,
    val feedback: String? = null,
    val general: ProfileGeneralData? = null,
    val access: ProfileAccessData? = null,
    val languages: List<ProfileLanguage> = emptyList(),
    val pendingTotpSetup: TotpSetupData? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSecurityOverlay(
    state: AccountSecurityUiState,
    onDismiss: () -> Unit,
    onReload: () -> Unit,
    onSaveProfile: (ProfileGeneralData) -> Unit,
    onChangePassword: (oldPassword: String, newPassword: String) -> Unit,
    onStartTotpSetup: () -> Unit,
    onEnableTotp: (secret: String, code: String) -> Unit,
    onCancelTotpSetup: () -> Unit,
    onDisableTotp: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun closeOverlay() {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        onDismiss()
    }

    BackHandler(onBack = ::closeOverlay)

    var showDisableTotpDialog by remember { mutableStateOf(false) }

    if (showDisableTotpDialog) {
        AlertDialog(
            onDismissRequest = { showDisableTotpDialog = false },
            icon = { Icon(Icons.Outlined.Security, null) },
            title = { Text("2FA deaktivieren?") },
            text = {
                Text("Die Zwei-Faktor-Authentifizierung über deine Authenticator-App wird für dieses WebUntis-Konto ausgeschaltet.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDisableTotpDialog = false
                        onDisableTotp()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Deaktivieren")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showDisableTotpDialog = false }) {
                    Text("Abbrechen")
                }
            }
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("account_security_overlay"),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("WebUntis-Konto & Sicherheit", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(
                            onClick = ::closeOverlay,
                            modifier = Modifier.testTag("account_security_close")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onReload,
                            enabled = !state.isLoading,
                            modifier = Modifier.testTag("account_security_refresh")
                        ) {
                            Icon(Icons.Outlined.Refresh, "Neu laden")
                        }
                    }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                when {
                    state.isLoading && state.general == null -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    state.general == null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Outlined.LockPerson,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = state.error ?: "Kontodaten konnten nicht geladen werden.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = onReload) {
                                Text("Erneut versuchen")
                            }
                        }
                    }
                    else -> {
                        val gen = state.general
                        var email by remember(gen) { mutableStateOf(gen.email) }
                        var languageCode by remember(gen) { mutableStateOf(gen.languageCode) }
                        var forwardToEmail by remember(gen) { mutableStateOf(gen.forwardMessageToEmail) }
                        var taskNotifications by remember(gen) { mutableStateOf(gen.userTaskNotifications) }
                        var showLessonsOfDay by remember(gen) { mutableStateOf(gen.showLessonsOfDay) }
                        var showNextDayPeriods by remember(gen) { mutableStateOf(gen.showNextDayPeriods) }
                        var langMenuExpanded by remember { mutableStateOf(false) }

                        var oldPw by remember { mutableStateOf("") }
                        var newPw by remember { mutableStateOf("") }
                        var confirmPw by remember { mutableStateOf("") }
                        var showOldPw by remember { mutableStateOf(false) }
                        var showNewPw by remember { mutableStateOf(false) }
                        var localPwError by remember { mutableStateOf<String?>(null) }

                        var totpCode by remember(state.pendingTotpSetup) { mutableStateOf("") }
                        var copiedFeedback by remember { mutableStateOf(false) }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 680.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            state.error?.let { err ->
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer
                                    ),
                                    shape = RoundedCornerShape(12.dp)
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
                                            text = err,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }

                            state.feedback?.let { msg ->
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = msg,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }

                            // ── 1. Profil & Sprache ──────────────────────────
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.ManageAccounts,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            "Profil & E-Mail",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }

                                    OutlinedTextField(
                                        value = email,
                                        onValueChange = { email = it },
                                        label = { Text("E-Mail-Adresse") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("profile_email_input")
                                    )

                                    if (state.languages.isNotEmpty()) {
                                        val selectedLangName = state.languages
                                            .firstOrNull { it.key.equals(languageCode, ignoreCase = true) }
                                            ?.name ?: languageCode
                                        ExposedDropdownMenuBox(
                                            expanded = langMenuExpanded,
                                            onExpandedChange = { langMenuExpanded = !langMenuExpanded }
                                        ) {
                                            OutlinedTextField(
                                                value = selectedLangName,
                                                onValueChange = {},
                                                readOnly = true,
                                                label = { Text("WebUntis-Sprache") },
                                                trailingIcon = {
                                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = langMenuExpanded)
                                                },
                                                modifier = Modifier
                                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                                    .fillMaxWidth()
                                                    .testTag("profile_language_dropdown")
                                            )
                                            ExposedDropdownMenu(
                                                expanded = langMenuExpanded,
                                                onDismissRequest = { langMenuExpanded = false }
                                            ) {
                                                state.languages.forEach { lang ->
                                                    DropdownMenuItem(
                                                        text = { Text("${lang.name} (${lang.key})") },
                                                        onClick = {
                                                            languageCode = lang.key
                                                            langMenuExpanded = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    ProfileToggleRow(
                                        title = "Nachrichten weiterleiten",
                                        subtitle = "WebUntis-Nachrichten an deine E-Mail-Adresse senden",
                                        checked = forwardToEmail,
                                        onCheckedChange = { forwardToEmail = it }
                                    )

                                    ProfileToggleRow(
                                        title = "Aufgaben-Hinweise",
                                        subtitle = "WebUntis-Erinnerungen zu Aufgaben aktivieren",
                                        checked = taskNotifications,
                                        onCheckedChange = { taskNotifications = it }
                                    )

                                    showLessonsOfDay?.let { current ->
                                        ProfileToggleRow(
                                            title = "Tageslektionen auf Startseite",
                                            subtitle = "Aktuellen Unterricht im Webportal hervorheben",
                                            checked = current,
                                            onCheckedChange = { showLessonsOfDay = it }
                                        )
                                    }

                                    showNextDayPeriods?.let { current ->
                                        ProfileToggleRow(
                                            title = "Stunden des Folgetags",
                                            subtitle = "Vorschau auf den nächsten Schultag im Webportal",
                                            checked = current,
                                            onCheckedChange = { showNextDayPeriods = it }
                                        )
                                    }

                                    Button(
                                        onClick = {
                                            focusManager.clearFocus(true)
                                            keyboard?.hide()
                                            onSaveProfile(
                                                gen.copy(
                                                    email = email.trim(),
                                                    languageCode = languageCode.trim(),
                                                    forwardMessageToEmail = forwardToEmail,
                                                    userTaskNotifications = taskNotifications,
                                                    showLessonsOfDay = showLessonsOfDay,
                                                    showNextDayPeriods = showNextDayPeriods
                                                )
                                            )
                                        },
                                        enabled = !state.isSavingProfile,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("profile_save_button")
                                    ) {
                                        if (state.isSavingProfile) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text("Profil speichern")
                                    }
                                }
                            }

                            // ── 2. Passwort ändern ───────────────────────────
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Password,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            "Passwort ändern",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }

                                    if (!gen.pwChangeAllowed) {
                                        Text(
                                            "Deine Schule erlaubt keine Passwortänderung direkt über WebUntis (z. B. zentrale Schulanmeldung).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        OutlinedTextField(
                                            value = oldPw,
                                            onValueChange = { oldPw = it; localPwError = null },
                                            label = { Text("Aktuelles Passwort") },
                                            singleLine = true,
                                            visualTransformation = if (showOldPw) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = {
                                                IconButton(onClick = { showOldPw = !showOldPw }) {
                                                    Icon(
                                                        if (showOldPw) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                        contentDescription = "Passwort anzeigen"
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("password_old_input")
                                        )

                                        OutlinedTextField(
                                            value = newPw,
                                            onValueChange = { newPw = it; localPwError = null },
                                            label = { Text("Neues Passwort") },
                                            singleLine = true,
                                            visualTransformation = if (showNewPw) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = {
                                                IconButton(onClick = { showNewPw = !showNewPw }) {
                                                    Icon(
                                                        if (showNewPw) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                        contentDescription = "Passwort anzeigen"
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("password_new_input")
                                        )

                                        OutlinedTextField(
                                            value = confirmPw,
                                            onValueChange = { confirmPw = it; localPwError = null },
                                            label = { Text("Neues Passwort bestätigen") },
                                            singleLine = true,
                                            visualTransformation = if (showNewPw) VisualTransformation.None else PasswordVisualTransformation(),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("password_confirm_input")
                                        )

                                        localPwError?.let { msg ->
                                            Text(
                                                text = msg,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }

                                        Button(
                                            onClick = {
                                                when {
                                                    oldPw.isBlank() || newPw.isBlank() -> {
                                                        localPwError = "Bitte altes und neues Passwort eingeben."
                                                    }
                                                    newPw != confirmPw -> {
                                                        localPwError = "Die neuen Passwörter stimmen nicht überein."
                                                    }
                                                    else -> {
                                                        focusManager.clearFocus(true)
                                                        keyboard?.hide()
                                                        onChangePassword(oldPw, newPw)
                                                    }
                                                }
                                            },
                                            enabled = !state.isChangingPassword,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("password_save_button")
                                        ) {
                                            if (state.isChangingPassword) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Spacer(Modifier.width(8.dp))
                                            }
                                            Text("Passwort aktualisieren")
                                        }
                                    }
                                }
                            }

                            // ── 3. Zwei-Faktor-Authentifizierung (TOTP) ──────
                            val access = state.access
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Security,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            "Zwei-Faktor-Authentifizierung (2FA)",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }

                                    when {
                                        access == null || !access.canUseTotp -> {
                                            Text(
                                                "2FA über eine Authenticator-App ist für dieses Schulkonto derzeit nicht freigegeben.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        state.pendingTotpSetup != null -> {
                                            val setup = state.pendingTotpSetup
                                            Text(
                                                "Füge den Einrichtungs-Schlüssel in deine Authenticator-App (z. B. Google Authenticator) ein und bestätige mit dem angezeigten 6-stelligen Code.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )

                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Text(
                                                        "Schlüssel:",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    Text(
                                                        text = setup.secret,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.SemiBold,
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        OutlinedButton(
                                                            onClick = {
                                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                                cm.setPrimaryClip(ClipData.newPlainText("2FA Schlüssel", setup.secret))
                                                                copiedFeedback = true
                                                            }
                                                        ) {
                                                            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                                                            Spacer(Modifier.width(6.dp))
                                                            Text(if (copiedFeedback) "Kopiert" else "Kopieren")
                                                        }
                                                        if (setup.qrText.startsWith("otpauth://", ignoreCase = true)) {
                                                            OutlinedButton(
                                                                onClick = {
                                                                    runCatching {
                                                                        context.startActivity(
                                                                            Intent(Intent.ACTION_VIEW, Uri.parse(setup.qrText))
                                                                        )
                                                                    }
                                                                }
                                                            ) {
                                                                Icon(Icons.Outlined.OpenInNew, null, Modifier.size(16.dp))
                                                                Spacer(Modifier.width(6.dp))
                                                                Text("App öffnen")
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            OutlinedTextField(
                                                value = totpCode,
                                                onValueChange = { next ->
                                                    totpCode = next.filter { it.isDigit() }.take(6)
                                                },
                                                label = { Text("6-stelliger Authenticator-Code") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("totp_verify_input")
                                            )

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = onCancelTotpSetup,
                                                    enabled = !state.isWorkingTotp,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                ) {
                                                    Text("Abbrechen")
                                                }
                                                Button(
                                                    onClick = {
                                                        focusManager.clearFocus(true)
                                                        keyboard?.hide()
                                                        onEnableTotp(setup.secret, totpCode)
                                                    },
                                                    enabled = totpCode.length == 6 && !state.isWorkingTotp,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .testTag("totp_enable_button")
                                                ) {
                                                    if (state.isWorkingTotp) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(18.dp),
                                                            strokeWidth = 2.dp,
                                                            color = MaterialTheme.colorScheme.onPrimary
                                                        )
                                                    } else {
                                                        Text("2FA aktivieren")
                                                    }
                                                }
                                            }
                                        }
                                        access.isTotpRequired || access.secret.isNotBlank() -> {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Outlined.VerifiedUser,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                    Column {
                                                        Text(
                                                            "2FA ist aktiv",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        Text(
                                                            "Dein Konto ist mit einem Authenticator-Code geschützt.",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }

                                            OutlinedButton(
                                                onClick = { showDisableTotpDialog = true },
                                                enabled = !state.isWorkingTotp,
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = MaterialTheme.colorScheme.error
                                                ),
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("totp_disable_button")
                                            ) {
                                                Text("2FA deaktivieren")
                                            }
                                        }
                                        else -> {
                                            Text(
                                                "Schütze dein WebUntis-Konto zusätzlich mit einem zeitbasierten Einmalcode aus einer Authenticator-App.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Button(
                                                onClick = onStartTotpSetup,
                                                enabled = !state.isWorkingTotp,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("totp_setup_button")
                                            ) {
                                                if (state.isWorkingTotp) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(18.dp),
                                                        strokeWidth = 2.dp,
                                                        color = MaterialTheme.colorScheme.onPrimary
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                }
                                                Text("2FA einrichten")
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
