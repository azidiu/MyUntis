package com.myuntis.app.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.notifications.NotifType
import com.myuntis.app.data.notifications.NotificationScheduler
import com.myuntis.app.data.notifications.NotificationSettings
import com.myuntis.app.data.notifications.Notifier
import com.google.gson.JsonObject
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.repository.AccountCapabilitiesRepository
import com.myuntis.app.data.repository.AppUpdateRepository
import com.myuntis.app.data.repository.AppUpdateState
import com.myuntis.app.data.repository.AuthRepository
import com.myuntis.app.data.repository.MensaRepository
import com.myuntis.app.data.repository.ProfileRepository
import com.myuntis.app.data.repository.SchoolInfoRepository
import com.myuntis.app.data.repository.WeatherRepository
import com.myuntis.app.data.repository.WeatherUiState
import com.myuntis.app.domain.model.DuckFace
import com.myuntis.app.domain.model.DuckPreset
import com.myuntis.app.domain.model.PersonalizationSettings
import com.myuntis.app.domain.model.ProfileGeneralData
import com.myuntis.app.domain.model.SavedAccount
import com.myuntis.app.domain.model.SeasonThemeResolver
import com.myuntis.app.domain.model.WeatherCondition
import com.myuntis.app.ui.screens.dashboard.DashboardOverviewHelper
import com.myuntis.app.ui.screens.dashboard.FeatureCard
import com.myuntis.app.ui.screens.dashboard.buildDashboardFeatureCards
import com.myuntis.app.ui.theme.Green40
import com.myuntis.app.ui.theme.UpdateAlert
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.*

// =============================================================
// VIEW MODEL
// =============================================================
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val dataStore: DataStoreManager,
    private val scheduler: NotificationScheduler,
    private val notifier: Notifier,
    private val appUpdateRepository: AppUpdateRepository,
    private val profileRepository: ProfileRepository,
    private val weatherRepository: WeatherRepository,
    mensaRepository: MensaRepository,
    schoolInfoRepository: SchoolInfoRepository,
    capabilitiesRepository: AccountCapabilitiesRepository
) : ViewModel() {

    val appUpdateState: StateFlow<AppUpdateState> = appUpdateRepository.state

    val accountSecuritySupported: StateFlow<Boolean> = capabilitiesRepository.capabilities
        .map { it.accountSecuritySupported }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isDarkMode: StateFlow<Boolean> = dataStore.isDarkMode
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val personalizationSettings: StateFlow<PersonalizationSettings> = dataStore.personalizationSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, PersonalizationSettings())

    val weatherState: StateFlow<WeatherUiState> = weatherRepository.weatherState

    val knownSubjects: StateFlow<List<String>> = dataStore.knownSubjects
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val subjectColors: StateFlow<Map<String, String>> = dataStore.subjectColors
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val accounts: StateFlow<List<SavedAccount>> = dataStore.accounts
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activeAccountId: StateFlow<String?> = dataStore.activeAccountId
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val notificationSettings: StateFlow<NotificationSettings> = dataStore.notificationSettings
        .stateIn(viewModelScope, SharingStarted.Eagerly, NotificationSettings())

    val notifStatus: StateFlow<String> = dataStore.notifStatus
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val isStudent: StateFlow<Boolean> = dataStore.userProfile
        .map { it.personType == 5 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    internal val availableTiles: StateFlow<List<FeatureCard>> = combine(
        mensaRepository.supportedFlow,
        schoolInfoRepository.supportedFlow,
        isStudent,
        personalizationSettings
    ) { mensaSupported, schoolInfoSupported, student, personalization ->
        buildDashboardFeatureCards(
            mensaAvailable = mensaSupported,
            schoolInfoAvailable = schoolInfoSupported,
            boardAvailable = student,
            customOrder = personalization.dashboardTileOrder
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        buildDashboardFeatureCards(
            mensaAvailable = false,
            schoolInfoAvailable = false,
            boardAvailable = false
        )
    )

    private val _loggedOut = MutableStateFlow(false)
    val loggedOut = _loggedOut.asStateFlow()

    fun toggleDarkMode() {
        viewModelScope.launch { dataStore.setDarkMode(!isDarkMode.value) }
    }

    fun setWeatherThemeEnabled(enabled: Boolean) {
        viewModelScope.launch { dataStore.setWeatherThemeEnabled(enabled) }
    }

    fun refreshWeather() {
        weatherRepository.refreshWeather()
    }

    fun setSeasonThemeEnabled(enabled: Boolean) {
        viewModelScope.launch { dataStore.setSeasonThemeEnabled(enabled) }
    }

    fun setDuckEnabled(enabled: Boolean) {
        viewModelScope.launch { dataStore.setDuckEnabled(enabled) }
    }

    fun setDuckSkinOverride(preset: DuckPreset?) {
        viewModelScope.launch { dataStore.setDuckSkinOverride(preset?.name) }
    }

    fun setDuckFaceOverride(face: DuckFace?) {
        viewModelScope.launch { dataStore.setDuckFaceOverride(face?.name) }
    }

    fun moveDashboardTile(route: String, delta: Int) {
        viewModelScope.launch {
            val current = availableTiles.value.map { it.route }
            val updated = DashboardOverviewHelper.moveTile(current, route, delta)
            if (updated != current) {
                dataStore.setDashboardTileOrder(updated)
            }
        }
    }

    fun resetDashboardTileOrder() {
        viewModelScope.launch { dataStore.setDashboardTileOrder(emptyList()) }
    }

    fun setSubjectColor(subjectShort: String, hexColor: String) {
        viewModelScope.launch { dataStore.setSubjectColor(subjectShort, hexColor) }
    }

    fun resetSubjectColor(subjectShort: String) {
        viewModelScope.launch { dataStore.setSubjectColor(subjectShort, "") }
    }

    fun openAccountPicker() {
        viewModelScope.launch {
            dataStore.setLoginIntent("switch")
            _loggedOut.value = true
        }
    }

    fun addAccount() {
        viewModelScope.launch {
            dataStore.setLoginIntent("add")
            _loggedOut.value = true
        }
    }

    fun logout() {
        viewModelScope.launch {
            authRepository.logout()
            if (dataStore.accounts.first().isNotEmpty()) dataStore.setLoginIntent("switch")
            _loggedOut.value = true
        }
    }

    fun setNotification(type: NotifType, enabled: Boolean) {
        viewModelScope.launch {
            dataStore.setNotifEnabled(type, enabled)
            scheduler.sync()
        }
    }

    fun setReminderMinutes(minutes: Int) {
        viewModelScope.launch {
            dataStore.setReminderMinutes(minutes)
            scheduler.scheduleReminder(replace = true)
        }
    }

    fun setCheckIntervalMinutes(minutes: Int) {
        viewModelScope.launch {
            dataStore.setCheckIntervalMinutes(minutes)
            scheduler.sync(replaceInterval = true)
        }
    }

    fun sendTestNotification() {
        notifier.show(
            NotifType.NEW_GRADE, 999, "Testbenachrichtigung",
            listOf("So sehen Benachrichtigungen von MyUntis aus."), route = "grades"
        )
    }

    fun checkNow() = scheduler.runNow()

    fun checkForAppUpdates() {
        viewModelScope.launch {
            appUpdateRepository.checkNow()
        }
    }

    // ── WebUntis Account & Security (Profile, Password, 2FA) ──
    private var rawProfileJson: JsonObject? = null
    private val _accountSecurity = MutableStateFlow(AccountSecurityUiState())
    val accountSecurity: StateFlow<AccountSecurityUiState> = _accountSecurity.asStateFlow()

    fun openAccountSecurity() {
        _accountSecurity.update {
            it.copy(isOpen = true, error = null, feedback = null, pendingTotpSetup = null)
        }
        reloadAccountSecurity()
    }

    fun closeAccountSecurity() {
        _accountSecurity.update {
            it.copy(isOpen = false, error = null, feedback = null, pendingTotpSetup = null)
        }
    }

    fun reloadAccountSecurity() {
        viewModelScope.launch {
            _accountSecurity.update { it.copy(isLoading = true, error = null) }
            when (val r = profileRepository.loadAccountProfileBundle()) {
                is NetworkResult.Success -> {
                    rawProfileJson = r.data.rawProfileJson
                    _accountSecurity.update {
                        it.copy(
                            isLoading = false,
                            error = null,
                            general = r.data.general,
                            access = r.data.access,
                            languages = r.data.languages
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _accountSecurity.update {
                        it.copy(isLoading = false, error = r.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun saveWebUntisProfile(general: ProfileGeneralData) {
        viewModelScope.launch {
            _accountSecurity.update { it.copy(isSavingProfile = true, error = null, feedback = null) }
            when (val r = profileRepository.saveProfileGeneral(general, rawProfileJson)) {
                is NetworkResult.Success -> {
                    _accountSecurity.update {
                        it.copy(
                            isSavingProfile = false,
                            general = general,
                            feedback = "WebUntis-Profil wurde gespeichert."
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _accountSecurity.update {
                        it.copy(isSavingProfile = false, error = r.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun changeWebUntisPassword(oldPassword: String, newPassword: String) {
        viewModelScope.launch {
            _accountSecurity.update { it.copy(isChangingPassword = true, error = null, feedback = null) }
            when (val r = profileRepository.changePassword(oldPassword, newPassword)) {
                is NetworkResult.Success -> {
                    _accountSecurity.update {
                        it.copy(
                            isChangingPassword = false,
                            feedback = "Passwort wurde geändert und lokal aktualisiert."
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _accountSecurity.update {
                        it.copy(isChangingPassword = false, error = r.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun startTotpSetup() {
        viewModelScope.launch {
            _accountSecurity.update { it.copy(isWorkingTotp = true, error = null, feedback = null) }
            when (val r = profileRepository.createTotpSecret()) {
                is NetworkResult.Success -> {
                    _accountSecurity.update {
                        it.copy(
                            isWorkingTotp = false,
                            pendingTotpSetup = r.data
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _accountSecurity.update {
                        it.copy(isWorkingTotp = false, error = r.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun cancelTotpSetup() {
        _accountSecurity.update { it.copy(pendingTotpSetup = null, error = null) }
    }

    fun enableTotp(secret: String, code: String) {
        viewModelScope.launch {
            _accountSecurity.update { it.copy(isWorkingTotp = true, error = null, feedback = null) }
            when (val r = profileRepository.enableTotp(secret, code)) {
                is NetworkResult.Success -> {
                    _accountSecurity.update {
                        it.copy(
                            isWorkingTotp = false,
                            pendingTotpSetup = null,
                            feedback = "Zwei-Faktor-Authentifizierung wurde aktiviert."
                        )
                    }
                    reloadAccountSecurity()
                }
                is NetworkResult.Error -> {
                    _accountSecurity.update {
                        it.copy(isWorkingTotp = false, error = r.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun disableTotp() {
        viewModelScope.launch {
            _accountSecurity.update { it.copy(isWorkingTotp = true, error = null, feedback = null) }
            when (val r = profileRepository.disableTotp()) {
                is NetworkResult.Success -> {
                    _accountSecurity.update {
                        it.copy(
                            isWorkingTotp = false,
                            pendingTotpSetup = null,
                            feedback = "Zwei-Faktor-Authentifizierung wurde deaktiviert."
                        )
                    }
                    reloadAccountSecurity()
                }
                is NetworkResult.Error -> {
                    _accountSecurity.update {
                        it.copy(isWorkingTotp = false, error = r.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }
}

// =============================================================
// SETTINGS SCREEN
// =============================================================
@Composable
fun SettingsScreen(
    onLogout: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val loggedOut     by viewModel.loggedOut.collectAsState()
    val isDarkMode    by viewModel.isDarkMode.collectAsState()
    val personalization by viewModel.personalizationSettings.collectAsStateWithLifecycle()
    val weatherState  by viewModel.weatherState.collectAsStateWithLifecycle()
    val availableTiles by viewModel.availableTiles.collectAsStateWithLifecycle()
    val knownSubjects by viewModel.knownSubjects.collectAsState()
    val subjectColors by viewModel.subjectColors.collectAsState()
    val accounts      by viewModel.accounts.collectAsState()
    val activeId      by viewModel.activeAccountId.collectAsState()
    val appUpdate       by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val accountSecurity by viewModel.accountSecurity.collectAsStateWithLifecycle()
    val accountSecuritySupported by viewModel.accountSecuritySupported.collectAsStateWithLifecycle()
    val activeAccount   = accounts.firstOrNull { it.id == activeId }
    val uriHandler      = LocalUriHandler.current

    LaunchedEffect(loggedOut) { if (loggedOut) onLogout() }

    var showLogoutDialog   by remember { mutableStateOf(false) }
    var colorPickerSubject by remember { mutableStateOf<String?>(null) }
    var subjectsExpanded   by rememberSaveable { mutableStateOf(false) }
    var tilesExpanded      by rememberSaveable { mutableStateOf(false) }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            icon  = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
            title = { Text("Abmelden?") },
            text  = { Text("Dieses Konto wird von diesem Gerät entfernt. Du kannst es jederzeit wieder hinzufügen.") },
            confirmButton = {
                Button(
                    onClick = { showLogoutDialog = false; viewModel.logout() },
                    colors  = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Abmelden") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showLogoutDialog = false }) { Text("Abbrechen") }
            }
        )
    }

    colorPickerSubject?.let { subject ->
        HsvColorPickerDialog(
            subjectName   = subject,
            currentHex    = subjectColors[subject],
            onColorPicked = { hex -> viewModel.setSubjectColor(subject, hex) },
            onReset       = { viewModel.resetSubjectColor(subject) },
            onDismiss     = { colorPickerSubject = null }
        )
    }

    val sortedSubjects = remember(knownSubjects) { knownSubjects.sorted() }

    Box(modifier = Modifier.fillMaxSize()) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTablet = maxWidth >= 600.dp

        if (isTablet) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column {
                    Text(
                        "Einstellungen",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                AppVersionSection(
                    state = appUpdate,
                    onDownloadClick = { runCatching { uriHandler.openUri(appUpdate.downloadUrl) } },
                    onOpenReleaseClick = { runCatching { uriHandler.openUri(appUpdate.releasePageUrl) } },
                    onCheckClick = viewModel::checkForAppUpdates
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    // Left column: Appearance + Accounts + Logout
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AppearanceSection(
                            isDarkMode = isDarkMode,
                            onToggleDarkMode = viewModel::toggleDarkMode
                        )
                        PersonalizationSection(
                            settings = personalization,
                            weatherState = weatherState,
                            tiles = availableTiles,
                            tilesExpanded = tilesExpanded,
                            onToggleWeather = viewModel::setWeatherThemeEnabled,
                            onRefreshWeather = viewModel::refreshWeather,
                            onToggleSeason = viewModel::setSeasonThemeEnabled,
                            onToggleDuck = viewModel::setDuckEnabled,
                            onSelectDuckSkin = viewModel::setDuckSkinOverride,
                            onSelectDuckFace = viewModel::setDuckFaceOverride,
                            onToggleTilesExpanded = { tilesExpanded = !tilesExpanded },
                            onMoveTile = viewModel::moveDashboardTile,
                            onResetTileOrder = viewModel::resetDashboardTileOrder
                        )
                        AccountsSection(
                            activeAccount = activeAccount,
                            accountsCount = accounts.size,
                            accountSecuritySupported = accountSecuritySupported,
                            onAccountSecurity = viewModel::openAccountSecurity,
                            onSwitchAccount = viewModel::openAccountPicker,
                            onAddAccount = viewModel::addAccount
                        )
                        LogoutSection(onLogoutClick = { showLogoutDialog = true })
                    }

                    // Right column: Subject colors + Notifications
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        SubjectColorsSection(
                            sortedSubjects = sortedSubjects,
                            subjectColors = subjectColors,
                            expanded = subjectsExpanded,
                            onToggleExpand = { subjectsExpanded = !subjectsExpanded },
                            onSubjectClick = { colorPickerSubject = it },
                            onResetColor = viewModel::resetSubjectColor
                        )
                        NotificationSection(viewModel = viewModel)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "Einstellungen",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                item {
                    AppVersionSection(
                        state = appUpdate,
                        onDownloadClick = { runCatching { uriHandler.openUri(appUpdate.downloadUrl) } },
                        onOpenReleaseClick = { runCatching { uriHandler.openUri(appUpdate.releasePageUrl) } },
                        onCheckClick = viewModel::checkForAppUpdates
                    )
                }

                item {
                    AppearanceSection(
                        isDarkMode = isDarkMode,
                        onToggleDarkMode = viewModel::toggleDarkMode
                    )
                }

                item {
                    PersonalizationSection(
                        settings = personalization,
                        weatherState = weatherState,
                        tiles = availableTiles,
                        tilesExpanded = tilesExpanded,
                        onToggleWeather = viewModel::setWeatherThemeEnabled,
                        onRefreshWeather = viewModel::refreshWeather,
                        onToggleSeason = viewModel::setSeasonThemeEnabled,
                        onToggleDuck = viewModel::setDuckEnabled,
                        onSelectDuckSkin = viewModel::setDuckSkinOverride,
                        onSelectDuckFace = viewModel::setDuckFaceOverride,
                        onToggleTilesExpanded = { tilesExpanded = !tilesExpanded },
                        onMoveTile = viewModel::moveDashboardTile,
                        onResetTileOrder = viewModel::resetDashboardTileOrder
                    )
                }

                item {
                    SubjectColorsSection(
                        sortedSubjects = sortedSubjects,
                        subjectColors = subjectColors,
                        expanded = subjectsExpanded,
                        onToggleExpand = { subjectsExpanded = !subjectsExpanded },
                        onSubjectClick = { colorPickerSubject = it },
                        onResetColor = viewModel::resetSubjectColor
                    )
                }

                item {
                    AccountsSection(
                        activeAccount = activeAccount,
                        accountsCount = accounts.size,
                        accountSecuritySupported = accountSecuritySupported,
                        onAccountSecurity = viewModel::openAccountSecurity,
                        onSwitchAccount = viewModel::openAccountPicker,
                        onAddAccount = viewModel::addAccount
                    )
                }

                item {
                    LogoutSection(onLogoutClick = { showLogoutDialog = true })
                }

                item {
                    NotificationSection(viewModel = viewModel)
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    if (accountSecurity.isOpen && accountSecuritySupported) {
        AccountSecurityOverlay(
            state = accountSecurity,
            onDismiss = viewModel::closeAccountSecurity,
            onReload = viewModel::reloadAccountSecurity,
            onSaveProfile = viewModel::saveWebUntisProfile,
            onChangePassword = viewModel::changeWebUntisPassword,
            onStartTotpSetup = viewModel::startTotpSetup,
            onEnableTotp = viewModel::enableTotp,
            onCancelTotpSetup = viewModel::cancelTotpSetup,
            onDisableTotp = viewModel::disableTotp
        )
    }
    }
}

@Composable
private fun AppVersionSection(
    state: AppUpdateState,
    onDownloadClick: () -> Unit,
    onOpenReleaseClick: () -> Unit,
    onCheckClick: () -> Unit
) {
    val containerColor = if (state.updateAvailable) {
        UpdateAlert.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (state.updateAvailable) {
        UpdateAlert.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_app_version_card"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ListItem(
                headlineContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.updateAvailable) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(UpdateAlert)
                            )
                            Text(
                                text = "Update verfügbar",
                                fontWeight = FontWeight.SemiBold,
                                color = UpdateAlert
                            )
                        } else {
                            Text(
                                text = state.versionSummaryLine,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                },
                supportingContent = {
                    val subtitle = when {
                        state.updateAvailable -> state.versionSummaryLine
                        state.isChecking -> "Suche auf GitHub nach Updates..."
                        state.error != null -> "GitHub-Abfrage derzeit nicht erreichbar"
                        else -> "GitHub Releases"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                leadingContent = {
                    Icon(
                        imageVector = if (state.updateAvailable) {
                            Icons.Outlined.SystemUpdate
                        } else {
                            Icons.Outlined.CheckCircle
                        },
                        contentDescription = null,
                        tint = if (state.updateAvailable) UpdateAlert else Green40
                    )
                },
                trailingContent = {
                    IconButton(
                        onClick = onCheckClick,
                        enabled = !state.isChecking,
                        modifier = Modifier.testTag("settings_update_check")
                    ) {
                        if (state.isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Nach Updates suchen"
                            )
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )

            if (state.updateAvailable) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    OutlinedButton(
                        onClick = onOpenReleaseClick,
                        modifier = Modifier.testTag("settings_update_release")
                    ) {
                        Text("Release")
                    }
                    Button(
                        onClick = onDownloadClick,
                        colors = ButtonDefaults.buttonColors(containerColor = UpdateAlert),
                        modifier = Modifier.testTag("settings_update_download")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Neue Version herunterladen")
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSection(
    isDarkMode: Boolean,
    onToggleDarkMode: () -> Unit
) {
    Column {
        SectionLabel("Darstellung")
        Card(
            shape  = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            ListItem(
                headlineContent = { Text("Dark Mode") },
                supportingContent = {
                    Text(
                        if (isDarkMode) "Dunkles Design aktiv" else "Helles Design aktiv",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingContent  = {
                    Icon(
                        if (isDarkMode) Icons.Outlined.DarkMode else Icons.Outlined.LightMode,
                        contentDescription = null
                    )
                },
                trailingContent = {
                    Switch(
                        checked = isDarkMode,
                        onCheckedChange = { onToggleDarkMode() },
                        modifier = Modifier.testTag("dark_mode_switch")
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        }
    }
}

@Composable
private fun PersonalizationSection(
    settings: PersonalizationSettings,
    weatherState: WeatherUiState,
    tiles: List<FeatureCard>,
    tilesExpanded: Boolean,
    onToggleWeather: (Boolean) -> Unit,
    onRefreshWeather: () -> Unit,
    onToggleSeason: (Boolean) -> Unit,
    onToggleDuck: (Boolean) -> Unit,
    onSelectDuckSkin: (DuckPreset?) -> Unit,
    onSelectDuckFace: (DuckFace?) -> Unit,
    onToggleTilesExpanded: () -> Unit,
    onMoveTile: (String, Int) -> Unit,
    onResetTileOrder: () -> Unit
) {
    val activeSeason = remember { SeasonThemeResolver.resolve() }
    val snap = weatherState.snapshot
    val weatherIcon = when {
        !settings.weatherEnabled || snap == null -> Icons.Outlined.WbSunny
        snap.condition == WeatherCondition.SNOW -> Icons.Outlined.AcUnit
        snap.condition == WeatherCondition.RAIN -> Icons.Outlined.Umbrella
        snap.condition == WeatherCondition.STORM -> Icons.Outlined.Thunderstorm
        snap.condition == WeatherCondition.CLEAR && !snap.isDay -> Icons.Outlined.NightsStay
        snap.condition == WeatherCondition.CLEAR -> Icons.Outlined.WbSunny
        else -> Icons.Outlined.Cloud
    }
    val weatherSubtitle = when {
        !settings.weatherEnabled ->
            "Aus · Passt Farben & Hintergrund ans Schulwetter an"
        weatherState.isLoading ->
            "Wetter für Schulstandort wird geladen..."
        weatherState.error != null && snap == null ->
            weatherState.error
        snap != null -> {
            val loc = weatherState.resolvedLocation.ifBlank { snap.locationName }
            "${snap.condition.label} (${snap.temperatureC.roundToInt()} °C)" +
                if (loc.isNotBlank()) " · $loc" else ""
        }
        else -> "Wird anhand der Schuladresse ermittelt..."
    }
    val seasonSubtitle = if (settings.seasonEnabled) {
        "Aktiv: ${activeSeason.displayTitle} · ${activeSeason.subtitle}"
    } else {
        "Aus · Aktuell erkannt: ${activeSeason.displayTitle}"
    }
    val hasCustomOrder = settings.dashboardTileOrder.isNotEmpty()

    Column {
        SectionLabel("Personalisierung")
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Column {
                ListItem(
                    headlineContent = { Text("Wetter-Design & Hintergrund") },
                    supportingContent = {
                        Text(
                            weatherSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(weatherIcon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (settings.weatherEnabled) {
                                IconButton(
                                    onClick = onRefreshWeather,
                                    enabled = !weatherState.isLoading,
                                    modifier = Modifier.testTag("weather_refresh_button")
                                ) {
                                    if (weatherState.isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            Icons.Outlined.Refresh,
                                            contentDescription = "Wetter aktualisieren",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Switch(
                                checked = settings.weatherEnabled,
                                onCheckedChange = onToggleWeather,
                                modifier = Modifier.testTag("weather_theme_switch")
                            )
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )

                HorizontalDivider(
                    modifier = Modifier.padding(start = 56.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                ListItem(
                    headlineContent = { Text("Jahreszeit- & Festtags-Design") },
                    supportingContent = {
                        Text(
                            seasonSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(Icons.Outlined.Celebration, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Switch(
                            checked = settings.seasonEnabled,
                            onCheckedChange = onToggleSeason,
                            modifier = Modifier.testTag("season_theme_switch")
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )

                HorizontalDivider(
                    modifier = Modifier.padding(start = 56.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                val selectedSkin = DuckPreset.fromStoredName(settings.duckSkinOverride)
                val selectedFace = DuckFace.fromStoredName(settings.duckFaceOverride)
                val duckSubtitle = when {
                    !settings.duckEnabled ->
                        "Aus · Kleiner 3D-Begleiter unten rechts (Wetter, Noten & Kurzbefehle)"
                    selectedSkin != null || selectedFace != null ->
                        buildList {
                            add("Aktiv")
                            selectedSkin?.let { add("Skin: ${it.displayLabel}") }
                            selectedFace?.let { add("Gesicht: ${it.displayLabel}") }
                        }.joinToString(" · ")
                    else ->
                        "Aktiv · Automatisch nach Wetter, Prüfungen & Noten"
                }

                ListItem(
                    headlineContent = { Text("Plüsch-Ente (3D-Begleiter)") },
                    supportingContent = {
                        Text(
                            duckSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(
                            Icons.Outlined.Pets,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = settings.duckEnabled,
                            onCheckedChange = onToggleDuck,
                            modifier = Modifier.testTag("duck_enabled_switch")
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )

                AnimatedVisibility(visible = settings.duckEnabled) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Skin / Outfit (zum Testen oder Automatisch)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                FilterChip(
                                    selected = selectedSkin == null,
                                    onClick = { onSelectDuckSkin(null) },
                                    label = { Text("Automatisch") },
                                    modifier = Modifier.testTag("duck_skin_auto")
                                )
                            }
                            items(DuckPreset.entries) { preset ->
                                FilterChip(
                                    selected = selectedSkin == preset,
                                    onClick = { onSelectDuckSkin(preset) },
                                    label = { Text(preset.displayLabel) },
                                    modifier = Modifier.testTag("duck_skin_${preset.name.lowercase()}")
                                )
                            }
                        }

                        Text(
                            text = "Gesichtsausdruck",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                FilterChip(
                                    selected = selectedFace == null,
                                    onClick = { onSelectDuckFace(null) },
                                    label = { Text("Automatisch") },
                                    modifier = Modifier.testTag("duck_face_auto")
                                )
                            }
                            items(DuckFace.entries) { face ->
                                FilterChip(
                                    selected = selectedFace == face,
                                    onClick = { onSelectDuckFace(face) },
                                    label = { Text(face.displayLabel) },
                                    modifier = Modifier.testTag("duck_face_${face.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(start = 56.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                ListItem(
                    headlineContent = { Text("Startseite-Kacheln anordnen") },
                    supportingContent = {
                        Text(
                            if (hasCustomOrder) {
                                "Eigene Reihenfolge (${tiles.size} Kacheln) · Tippen zum Anpassen"
                            } else {
                                "Standardreihenfolge (${tiles.size} Kacheln) · Tippen zum Anpassen"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    leadingContent = {
                        Icon(Icons.Outlined.ViewModule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    trailingContent = {
                        Icon(
                            if (tilesExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                            contentDescription = if (tilesExpanded) "Schließen" else "Öffnen",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier
                        .testTag("dashboard_tile_order_header")
                        .clickable(onClick = onToggleTilesExpanded)
                )
            }
        }

        AnimatedVisibility(visible = tilesExpanded && tiles.isNotEmpty()) {
            Card(
                modifier = Modifier.padding(top = 6.dp),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column {
                    tiles.forEachIndexed { index, card ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                                .testTag("tile_order_row_${card.route}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(card.color.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    card.icon,
                                    contentDescription = null,
                                    tint = card.color,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${index + 1}. ${card.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            IconButton(
                                onClick = { onMoveTile(card.route, -1) },
                                enabled = index > 0,
                                modifier = Modifier.testTag("tile_move_up_${card.route}")
                            ) {
                                Icon(
                                    Icons.Outlined.KeyboardArrowUp,
                                    contentDescription = "${card.title} nach oben"
                                )
                            }
                            IconButton(
                                onClick = { onMoveTile(card.route, 1) },
                                enabled = index < tiles.lastIndex,
                                modifier = Modifier.testTag("tile_move_down_${card.route}")
                            ) {
                                Icon(
                                    Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = "${card.title} nach unten"
                                )
                            }
                        }
                        if (index < tiles.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 58.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            )
                        }
                    }

                    if (hasCustomOrder) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = onResetTileOrder,
                                modifier = Modifier.testTag("tile_order_reset")
                            ) {
                                Icon(
                                    Icons.Outlined.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Standardreihenfolge wiederherstellen")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectColorsSection(
    sortedSubjects: List<String>,
    subjectColors: Map<String, String>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSubjectClick: (String) -> Unit,
    onResetColor: (String) -> Unit
) {
    Column {
        SectionLabel("Fächer")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("subject_colors_header")
                .clickable(onClick = onToggleExpand),
            shape  = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Palette, null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            "Fachfarben",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (sortedSubjects.isEmpty()) "Lade zuerst den Stundenplan"
                            else "${sortedSubjects.size} Fächer (aktuelles Schuljahr) · Tippen zum ${if (expanded) "Schließen" else "Bearbeiten"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "Schließen" else "Öffnen",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(visible = expanded && sortedSubjects.isNotEmpty()) {
            Card(
                modifier = Modifier.padding(top = 6.dp),
                shape  = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column {
                    sortedSubjects.forEachIndexed { index, subject ->
                        val hexColor = subjectColors[subject].takeIf { !it.isNullOrBlank() }
                        val displayColor = if (hexColor != null) {
                            try {
                                Color(android.graphics.Color.parseColor(hexColor))
                            } catch (_: Exception) {
                                hashColor(subject)
                            }
                        } else {
                            hashColor(subject)
                        }

                        ListItem(
                            headlineContent = { Text(subject, fontWeight = FontWeight.Medium) },
                            supportingContent = {
                                Text(
                                    hexColor ?: "Standard-Farbe",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            leadingContent = {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(displayColor)
                                        .border(
                                            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                            CircleShape
                                        )
                                )
                            },
                            trailingContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (hexColor != null) {
                                        IconButton(
                                            onClick = { onResetColor(subject) }
                                        ) {
                                            Icon(
                                                Icons.Outlined.RestartAlt,
                                                contentDescription = "Zurücksetzen",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.75f)
                                            )
                                        }
                                    }
                                    Icon(
                                        Icons.Outlined.ChevronRight,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier
                                .testTag("subject_color_item_$subject")
                                .clickable { onSubjectClick(subject) }
                        )
                        if (index < sortedSubjects.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 60.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountsSection(
    activeAccount: SavedAccount?,
    accountsCount: Int,
    accountSecuritySupported: Boolean,
    onAccountSecurity: () -> Unit,
    onSwitchAccount: () -> Unit,
    onAddAccount: () -> Unit
) {
    Column {
        SectionLabel("Konten")
        Card(
            shape  = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Column {
                activeAccount?.let { acc ->
                    ListItem(
                        headlineContent = { Text(acc.displayName, fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            Text(
                                listOf(acc.className, acc.schoolName)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                                    .ifBlank { acc.username },
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = { Icon(Icons.Outlined.Person, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 56.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }
                if (accountSecuritySupported) {
                    ListItem(
                        headlineContent = { Text("WebUntis-Konto & Sicherheit") },
                        supportingContent = {
                            Text("Profil, Sprache, Passwort & 2FA verwalten", style = MaterialTheme.typography.bodySmall)
                        },
                        leadingContent = { Icon(Icons.Outlined.ManageAccounts, null) },
                        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .testTag("account_security_item")
                            .clickable(onClick = onAccountSecurity)
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 56.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }
                if (accountsCount >= 2) {
                    ListItem(
                        headlineContent   = { Text("Konto wechseln") },
                        supportingContent = { Text("$accountsCount Konten gespeichert", style = MaterialTheme.typography.bodySmall) },
                        leadingContent    = { Icon(Icons.Outlined.SwitchAccount, null) },
                        trailingContent   = { Icon(Icons.Outlined.ChevronRight, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .testTag("switch_account_item")
                            .clickable(onClick = onSwitchAccount)
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 56.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }
                ListItem(
                    headlineContent = { Text("Konto hinzufügen") },
                    leadingContent  = { Icon(Icons.Outlined.PersonAdd, null) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier
                        .testTag("add_account_item")
                        .clickable(onClick = onAddAccount)
                )
            }
        }
    }
}

@Composable
private fun LogoutSection(onLogoutClick: () -> Unit) {
    Column {
        SectionLabel("Konto")
        Card(
            shape  = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f))
        ) {
            ListItem(
                headlineContent = {
                    Text("Abmelden", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                },
                supportingContent = {
                    Text(
                        "Session beenden und zum Login",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                leadingContent  = { Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = MaterialTheme.colorScheme.error) },
                trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier
                    .testTag("logout_item")
                    .clickable(onClick = onLogoutClick)
            )
        }
    }
}

// =============================================================
// NOTIFICATION SECTION
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationSection(viewModel: SettingsViewModel) {
    val settings by viewModel.notificationSettings.collectAsState()
    val isStudent by viewModel.isStudent.collectAsState()
    val status by viewModel.notifStatus.collectAsState()
    val context = LocalContext.current

    var expanded by rememberSaveable { mutableStateOf(false) }

    var tick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val blocked = remember(tick, settings) {
        !NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }

    fun ensurePermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    var showTimePicker by remember { mutableStateOf(false) }
    var showIntervalPicker by remember { mutableStateOf(false) }

    if (showTimePicker) {
        val state = rememberTimePickerState(
            initialHour = settings.reminderMinutes / 60,
            initialMinute = settings.reminderMinutes % 60,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Erinnerung um") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setReminderMinutes(state.hour * 60 + state.minute)
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text("Abbrechen") } }
        )
    }

    if (showIntervalPicker) {
        AlertDialog(
            onDismissRequest = { showIntervalPicker = false },
            title = { Text("Prüfintervall") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    NotificationSettings.CHECK_INTERVAL_OPTIONS.forEach { minutes ->
                        val isDefault = minutes == NotificationSettings.DEFAULT_CHECK_INTERVAL_MINUTES
                        val label = NotificationSettings.formatIntervalLong(minutes) +
                            if (isDefault) " (Standard)" else ""
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    viewModel.setCheckIntervalMinutes(minutes)
                                    showIntervalPicker = false
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RadioButton(
                                selected = settings.checkIntervalMinutes == minutes,
                                onClick = {
                                    viewModel.setCheckIntervalMinutes(minutes)
                                    showIntervalPicker = false
                                }
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showIntervalPicker = false }) { Text("Schließen") }
            }
        )
    }

    val types = NotifType.entries.filter { it != NotifType.HOMEWORK_BOARD || isStudent }
    val activeCount = types.count { settings.isOn(it) }
    val homeworkOn = settings.isOn(NotifType.HOMEWORK_TAB) || settings.isOn(NotifType.HOMEWORK_BOARD)

    Column {
        SectionLabel("Benachrichtigungen")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("notifications_header")
                .clickable { expanded = !expanded },
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Notifications, null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            "Benachrichtigungen",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        val subtitle = when {
                            blocked && activeCount > 0 -> "Im System ausgeschaltet"
                            activeCount == 0           -> "Alle aus"
                            else                       -> "$activeCount von ${types.size} aktiv"
                        }
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (blocked && activeCount > 0) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "Schließen" else "Öffnen",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Card(
                modifier = Modifier.padding(top = 6.dp),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column {
                    types.forEachIndexed { index, type ->
                        ListItem(
                            headlineContent = { Text(type.title) },
                            supportingContent = {
                                Text(type.description, style = MaterialTheme.typography.bodySmall)
                            },
                            trailingContent = {
                                Switch(
                                    checked = settings.isOn(type),
                                    onCheckedChange = { on ->
                                        if (on) ensurePermission()
                                        viewModel.setNotification(type, on)
                                    }
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                        if (index < types.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )
                        }
                    }

                    if (homeworkOn) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                        ListItem(
                            headlineContent = { Text("Erinnerung um") },
                            supportingContent = {
                                Text("Uhrzeit am Vortag der Abgabe", style = MaterialTheme.typography.bodySmall)
                            },
                            trailingContent = {
                                TextButton(onClick = { showTimePicker = true }) { Text(settings.reminderText) }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                    ListItem(
                        headlineContent = { Text("Prüfintervall") },
                        supportingContent = {
                            Text(
                                "Wie oft im Hintergrund auf Neues geprüft wird",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        trailingContent = {
                            TextButton(
                                onClick = { showIntervalPicker = true },
                                modifier = Modifier.testTag("notif_interval_button")
                            ) {
                                Text(
                                    settings.intervalText + if (settings.checkIntervalMinutes == NotificationSettings.DEFAULT_CHECK_INTERVAL_MINUTES) {
                                        " (Standard)"
                                    } else ""
                                )
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .testTag("notif_interval_item")
                            .clickable { showIntervalPicker = true }
                    )

                    if (blocked && settings.anyEnabled) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                        ListItem(
                            headlineContent = {
                                Text(
                                    "Benachrichtigungen sind für die App ausgeschaltet",
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            trailingContent = {
                                TextButton(onClick = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    )
                                }) { Text("Öffnen") }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = viewModel::sendTestNotification) { Text("Test senden") }
                        TextButton(onClick = viewModel::checkNow, enabled = settings.anyEnabled) { Text("Jetzt prüfen") }
                    }

                    Text(
                        if (status.isBlank()) "Noch keine Prüfung gelaufen."
                        else "Letzte Prüfung: $status",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    val intervalHint = if (settings.checkIntervalMinutes < 15) {
                        "Die App prüft etwa alle ${NotificationSettings.formatIntervalLong(settings.checkIntervalMinutes)} im Hintergrund, solange sie nicht geöffnet ist. Hinweis: Bei Intervallen unter 15 Minuten können Energiespar-Regeln von Android im Ruhezustand Verzögerungen verursachen."
                    } else {
                        "Die App prüft etwa alle ${NotificationSettings.formatIntervalLong(settings.checkIntervalMinutes)} im Hintergrund, solange sie nicht geöffnet ist. Sofort-Meldungen sind nicht möglich, weil Untis keine Push-Nachrichten anbietet."
                    }
                    Text(
                        intervalHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp)
                    )
                }
            }
        }
    }
}

// =============================================================
// HSV COLOR PICKER DIALOG
// =============================================================
@Composable
private fun HsvColorPickerDialog(
    subjectName: String,
    currentHex: String?,
    onColorPicked: (String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val initHsv = remember(currentHex) {
        if (!currentHex.isNullOrBlank()) {
            try {
                val parsed = android.graphics.Color.parseColor(currentHex)
                val hsv    = FloatArray(3)
                android.graphics.Color.colorToHSV(parsed, hsv)
                Triple(hsv[0], hsv[1], hsv[2])
            } catch (_: Exception) { Triple(210f, 0.8f, 0.9f) }
        } else { Triple(210f, 0.8f, 0.9f) }
    }

    var hue        by remember { mutableFloatStateOf(initHsv.first) }
    var saturation by remember { mutableFloatStateOf(initHsv.second) }
    var brightness by remember { mutableFloatStateOf(initHsv.third) }

    val pickedColor = Color.hsv(hue, saturation, brightness)
    val hexString = remember(hue, saturation, brightness) {
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
        "#%06X".format(argb and 0xFFFFFF)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(pickedColor))
                Text("Farbe für $subjectName")
            }
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                HueWheel(hue = hue, onHueChanged = { hue = it }, modifier = Modifier.size(200.dp))

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sättigung: ${(saturation * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GradientSlider(value = saturation, onChange = { saturation = it }, startColor = Color.hsv(hue, 0f, brightness), endColor = Color.hsv(hue, 1f, brightness))

                    Text("Helligkeit: ${(brightness * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GradientSlider(value = brightness, onChange = { brightness = it }, startColor = Color.Black, endColor = Color.hsv(hue, saturation, 1f))
                }

                Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(pickedColor).padding(12.dp), horizontalArrangement = Arrangement.Center) {
                    Text(hexString, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = if (brightness > 0.5f) Color.Black else Color.White)
                }

                if (!currentHex.isNullOrBlank()) {
                    TextButton(onClick = { onReset(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.RestartAlt, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Standard-Farbe wiederherstellen")
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onColorPicked(hexString); onDismiss() }) { Text("Übernehmen") } },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
private fun HueWheel(hue: Float, onHueChanged: (Float) -> Unit, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                event.changes.forEach { change ->
                    if (change.pressed) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = change.position.x - cx
                        val dy = change.position.y - cy
                        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        if (angle < 0) angle += 360f
                        onHueChanged(angle)
                        change.consume()
                    }
                }
            }
        }
    }) {
        drawHueWheel()
        drawHueSelector(hue)
    }
}

private fun DrawScope.drawHueWheel() {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outerR = size.minDimension / 2f
    val innerR = outerR * 0.7f
    for (i in 0 until 360) {
        drawArc(
            color      = Color.hsv(i.toFloat(), 1f, 1f),
            startAngle = i.toFloat(),
            sweepAngle = 1.5f,
            useCenter  = false,
            topLeft    = Offset(cx - outerR, cy - outerR),
            size       = androidx.compose.ui.geometry.Size(outerR * 2, outerR * 2),
            style      = androidx.compose.ui.graphics.drawscope.Stroke(width = (outerR - innerR))
        )
    }
}

private fun DrawScope.drawHueSelector(hue: Float) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outerR = size.minDimension / 2f
    val innerR = outerR * 0.7f
    val midR   = (outerR + innerR) / 2f
    val rad    = Math.toRadians(hue.toDouble())
    val sx     = cx + midR * cos(rad).toFloat()
    val sy     = cy + midR * sin(rad).toFloat()

    drawCircle(Color.White, radius = (outerR - innerR) / 2f * 0.9f, center = Offset(sx, sy), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
    drawCircle(Color.hsv(hue, 1f, 1f), radius = (outerR - innerR) / 2f * 0.65f, center = Offset(sx, sy))
}

@Composable
private fun GradientSlider(
    value: Float,
    onChange: (Float) -> Unit,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.horizontalGradient(listOf(startColor, endColor)))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { change ->
                            if (change.pressed) {
                                val v = (change.position.x / size.width).coerceIn(0f, 1f)
                                onChange(v)
                                change.consume()
                            }
                        }
                    }
                }
            }
    ) {
        val travel = (maxWidth - 28.dp).coerceAtLeast(0.dp)
        Box(
            modifier = Modifier
                .offset(x = travel * value.coerceIn(0f, 1f))
                .size(28.dp)
                .clip(CircleShape)
                .border(BorderStroke(2.dp, Color.White), CircleShape)
                .background(Color.Transparent)
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

@Composable
private fun hashColor(shortName: String): Color {
    val palette = listOf(
        MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.tertiary, Color(0xFF2E7D32), Color(0xFF6A1B9A),
        Color(0xFF00695C), Color(0xFFE65100), Color(0xFF1565C0),
        Color(0xFFAD1457), Color(0xFF4E342E), Color(0xFF0277BD)
    )
    return palette[(shortName.hashCode() and 0x7FFFFFFF) % palette.size]
}