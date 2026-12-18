package com.myuntis.app.ui.screens.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.model.SchoolResult
import com.myuntis.app.data.repository.AuthRepository
import com.myuntis.app.data.repository.InteractiveLoginResult
import com.myuntis.app.domain.model.SavedAccount
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    // School search
    val schoolSearchQuery: String         = "",
    val schoolResults: List<SchoolResult> = emptyList(),
    val isSearching: Boolean              = false,
    val selectedSchool: SchoolResult?     = null,
    // Credentials
    val username: String                  = "",
    val password: String                  = "",
    val showPassword: Boolean             = false,
    // 2FA OTP
    val requiresTwoFactor: Boolean        = false,
    val otpCode: String                   = "",
    val twoFactorAccount: SavedAccount?   = null,
    // Password Reset overlay
    val showPasswordReset: Boolean        = false,
    val resetUsername: String             = "",
    val resetEmail: String                = "",
    val resetBusy: Boolean                = false,
    val resetMessage: String?             = null,
    val resetSuccess: Boolean             = false,
    // Accounts
    val accounts: List<SavedAccount>      = emptyList(),
    val showAccountPicker: Boolean        = false,
    val canGoBack: Boolean                = false,   // form → back to picker
    val canResumeActiveAccount: Boolean   = false,
    val activeAccountName: String         = "",
    // Status (true at start = splash until we know what to show)
    val isLoading: Boolean                = true,
    val errorMessage: String?             = null,
    val isLoginSuccessful: Boolean        = false
)

internal enum class StartupDestination {
    OPEN_MAIN_DIRECTLY,
    AUTO_LOGIN_ACTIVE_ACCOUNT,
    AUTO_LOGIN_SINGLE_ACCOUNT,
    SHOW_ACCOUNT_PICKER,
    SHOW_ADD_ACCOUNT_FORM,
    LEGACY_MIGRATION
}

internal fun resolveStartupAction(
    intent: String,
    accounts: List<SavedAccount>,
    activeAccountId: String?,
    isLoggedIn: Boolean,
    hasSessionId: Boolean
): StartupDestination {
    val activeAccount = activeAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
    return when {
        intent == "add" -> StartupDestination.SHOW_ADD_ACCOUNT_FORM
        intent == "switch" && accounts.isNotEmpty() -> StartupDestination.SHOW_ACCOUNT_PICKER
        isLoggedIn && activeAccount != null -> {
            if (hasSessionId) StartupDestination.OPEN_MAIN_DIRECTLY
            else StartupDestination.AUTO_LOGIN_ACTIVE_ACCOUNT
        }
        accounts.size == 1 -> StartupDestination.AUTO_LOGIN_SINGLE_ACCOUNT
        accounts.size >= 2 -> StartupDestination.SHOW_ACCOUNT_PICKER
        else -> StartupDestination.LEGACY_MIGRATION
    }
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init { decideStartScreen() }

    // ── What to show at start ────────────────────────────────
    private fun decideStartScreen() {
        viewModelScope.launch {
            val intent          = dataStore.consumeLoginIntent()   // "", "switch" or "add"
            val accounts        = dataStore.accounts.first()
            val activeAccountId = dataStore.activeAccountId.first()
            val isLoggedIn      = dataStore.isLoggedIn.first()
            val sessionId       = dataStore.sessionId.first()
            val activeAccount   = activeAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
            val canResumeActive = (intent == "switch" || intent == "add") && isLoggedIn && activeAccount != null

            _uiState.update {
                it.copy(
                    accounts = accounts,
                    canResumeActiveAccount = canResumeActive,
                    activeAccountName = activeAccount?.displayName.orEmpty()
                )
            }

            when (resolveStartupAction(
                intent = intent,
                accounts = accounts,
                activeAccountId = activeAccountId,
                isLoggedIn = isLoggedIn,
                hasSessionId = !sessionId.isNullOrBlank()
            )) {
                StartupDestination.SHOW_ADD_ACCOUNT_FORM ->
                    _uiState.update {
                        it.copy(isLoading = false, showAccountPicker = false,
                            canGoBack = accounts.isNotEmpty())
                    }

                StartupDestination.SHOW_ACCOUNT_PICKER ->
                    _uiState.update { it.copy(isLoading = false, showAccountPicker = true) }

                StartupDestination.OPEN_MAIN_DIRECTLY -> {
                    val acc = activeAccount!!
                    val creds = dataStore.loginCredentials.first()
                    if (creds.username != acc.username ||
                        creds.password != acc.password ||
                        creds.school != acc.school ||
                        creds.server != acc.server
                    ) {
                        dataStore.saveLoginCredentials(acc.username, acc.password, acc.school, acc.server)
                    }
                    _uiState.update { it.copy(isLoading = false, isLoginSuccessful = true) }
                }

                StartupDestination.AUTO_LOGIN_ACTIVE_ACCOUNT ->
                    doLogin(activeAccount!!)

                StartupDestination.AUTO_LOGIN_SINGLE_ACCOUNT ->
                    doLogin(accounts.first())

                StartupDestination.LEGACY_MIGRATION -> {
                    // Old install (before multi-account): migrate saved credentials
                    val saved = if (!dataStore.isAccountsInitialized())
                        authRepository.getSavedCredentials() else null

                    if (saved != null && saved.password.isNotBlank()) {
                        when (authRepository.loginInteractive(
                            saved.username, saved.password, saved.school, saved.server
                        )) {
                            is InteractiveLoginResult.Success ->
                                _uiState.update { it.copy(isLoading = false, isLoginSuccessful = true) }
                            else ->
                                _uiState.update { it.copy(isLoading = false) }
                        }
                    } else {
                        _uiState.update { it.copy(isLoading = false) }
                    }
                }
            }
        }
    }

    private suspend fun doLogin(account: SavedAccount, otp: String? = null) {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        when (val r = authRepository.loginInteractive(
            username          = account.username,
            password          = account.password,
            school            = account.school,
            server            = account.server,
            schoolDisplayName = account.schoolName,
            schoolAddress     = account.safeSchoolAddress,
            otpCode           = otp
        )) {
            is InteractiveLoginResult.Success ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoginSuccessful = true,
                        requiresTwoFactor = false,
                        twoFactorAccount = null,
                        otpCode = ""
                    )
                }
            is InteractiveLoginResult.RequiresTwoFactor ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        requiresTwoFactor = true,
                        twoFactorAccount = account,
                        showAccountPicker = false,
                        errorMessage = if (r.invalidToken) "Ungültiger 6-stelliger Code. Bitte erneut eingeben." else null
                    )
                }
            is InteractiveLoginResult.Error ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        showAccountPicker = !it.requiresTwoFactor,
                        errorMessage = r.message
                    )
                }
        }
    }

    // ── Account picker actions ───────────────────────────────
    fun onAccountSelected(account: SavedAccount) {
        viewModelScope.launch { doLogin(account) }
    }

    fun onAddAccount() = _uiState.update {
        it.copy(
            showAccountPicker = false, canGoBack = true, errorMessage = null,
            selectedSchool = null, schoolSearchQuery = "", schoolResults = emptyList(),
            username = "", password = "", requiresTwoFactor = false, otpCode = "", twoFactorAccount = null
        )
    }

    fun onBackToPicker() =
        _uiState.update {
            it.copy(
                showAccountPicker = true,
                errorMessage = null,
                requiresTwoFactor = false,
                otpCode = "",
                twoFactorAccount = null
            )
        }

    fun onResumeActiveAccount() {
        if (_uiState.value.canResumeActiveAccount) {
            _uiState.update { it.copy(isLoading = false, isLoginSuccessful = true, errorMessage = null) }
        }
    }

    fun onRemoveAccount(account: SavedAccount) {
        viewModelScope.launch {
            authRepository.removeAccount(account.id)
            val left = dataStore.accounts.first()
            val stillLoggedIn = dataStore.isLoggedIn.first()
            val activeId = dataStore.activeAccountId.first()
            val activeAcc = activeId?.let { id -> left.firstOrNull { it.id == id } }
            _uiState.update {
                it.copy(
                    accounts = left,
                    showAccountPicker = left.isNotEmpty(),
                    canGoBack = false,
                    canResumeActiveAccount = stillLoggedIn && activeAcc != null,
                    activeAccountName = activeAcc?.displayName.orEmpty(),
                    errorMessage = null
                )
            }
        }
    }

    // ── School search with 400ms debounce ────────────────────
    fun onSchoolSearchChanged(query: String) {
        _uiState.update {
            it.copy(schoolSearchQuery = query, selectedSchool = null, errorMessage = null)
        }
        searchJob?.cancel()
        if (query.length < 2) {
            _uiState.update { it.copy(schoolResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(400)
            _uiState.update { it.copy(isSearching = true) }
            try {
                val url = UntisApiHelper.buildSchoolSearchUrl()
                val req = UntisApiHelper.buildSchoolSearchRequest(query)
                val schools = apiService.searchSchools(url, req)
                    .body()?.result?.schools ?: emptyList()
                _uiState.update { it.copy(isSearching = false, schoolResults = schools) }
            } catch (_: Exception) {
                _uiState.update { it.copy(isSearching = false, schoolResults = emptyList()) }
            }
        }
    }

    fun onSchoolSelected(school: SchoolResult) {
        _uiState.update {
            it.copy(selectedSchool = school, schoolSearchQuery = school.displayName,
                schoolResults = emptyList(), isSearching = false)
        }
    }

    fun clearSchoolSelection() = _uiState.update {
        it.copy(
            selectedSchool = null,
            schoolSearchQuery = "",
            schoolResults = emptyList(),
            requiresTwoFactor = false,
            otpCode = ""
        )
    }

    fun onUsernameChanged(value: String) =
        _uiState.update { it.copy(username = value, errorMessage = null) }

    fun onPasswordChanged(value: String) =
        _uiState.update { it.copy(password = value, errorMessage = null) }

    fun onOtpChanged(value: String) {
        val digits = value.filter { it.isDigit() }.take(8)
        _uiState.update { it.copy(otpCode = digits, errorMessage = null) }
    }

    fun cancelTwoFactor() {
        _uiState.update { st ->
            st.copy(
                requiresTwoFactor = false,
                otpCode = "",
                errorMessage = null,
                showAccountPicker = st.twoFactorAccount != null,
                twoFactorAccount = null
            )
        }
    }

    fun togglePasswordVisibility() =
        _uiState.update { it.copy(showPassword = !it.showPassword) }

    fun clearError() = _uiState.update { it.copy(errorMessage = null) }

    // ── Password Reset ───────────────────────────────────────
    fun openPasswordReset() {
        _uiState.update { st ->
            st.copy(
                showPasswordReset = true,
                resetUsername = st.username.trim(),
                resetEmail = "",
                resetMessage = null,
                resetSuccess = false
            )
        }
    }

    fun closePasswordReset() {
        _uiState.update {
            it.copy(showPasswordReset = false, resetBusy = false, resetMessage = null)
        }
    }

    fun onResetUsernameChanged(value: String) =
        _uiState.update { it.copy(resetUsername = value, resetMessage = null) }

    fun onResetEmailChanged(value: String) =
        _uiState.update { it.copy(resetEmail = value, resetMessage = null) }

    fun submitPasswordReset() {
        val s = _uiState.value
        val school = s.selectedSchool ?: return
        if (s.resetUsername.isBlank()) {
            _uiState.update { it.copy(resetMessage = "Bitte Benutzername eingeben", resetSuccess = false) }
            return
        }
        if (s.resetEmail.isBlank()) {
            _uiState.update { it.copy(resetMessage = "Bitte E-Mail-Adresse eingeben", resetSuccess = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(resetBusy = true, resetMessage = null) }
            when (val r = authRepository.resetPassword(
                server = school.server,
                school = school.loginName,
                username = s.resetUsername.trim(),
                email = s.resetEmail.trim()
            )) {
                is NetworkResult.Success -> _uiState.update {
                    it.copy(resetBusy = false, resetMessage = r.data, resetSuccess = true)
                }
                is NetworkResult.Error -> _uiState.update {
                    it.copy(resetBusy = false, resetMessage = r.message, resetSuccess = false)
                }
                else -> _uiState.update { it.copy(resetBusy = false) }
            }
        }
    }

    // ── Login with the form ──────────────────────────────────
    fun performLogin() {
        val s = _uiState.value
        val twoFactorAcc = s.twoFactorAccount
        if (s.requiresTwoFactor && twoFactorAcc != null) {
            if (s.otpCode.length < 6) {
                _uiState.update { it.copy(errorMessage = "Bitte 6-stelligen 2FA-Code eingeben") }
                return
            }
            viewModelScope.launch { doLogin(twoFactorAcc, s.otpCode) }
            return
        }

        val school = s.selectedSchool ?: run {
            _uiState.update { it.copy(errorMessage = "Bitte wähle zuerst eine Schule aus") }
            return
        }
        if (s.username.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Bitte Benutzername eingeben") }
            return
        }
        if (s.password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Bitte Passwort eingeben") }
            return
        }
        if (s.requiresTwoFactor && s.otpCode.length < 6) {
            _uiState.update { it.copy(errorMessage = "Bitte 6-stelligen 2FA-Code eingeben") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val r = authRepository.loginInteractive(
                username          = s.username.trim(),
                password          = s.password,
                school            = school.loginName,
                server            = school.server,
                schoolDisplayName = school.displayName,
                schoolAddress     = school.address,
                otpCode           = s.otpCode.takeIf { s.requiresTwoFactor && it.isNotBlank() }
            )) {
                is InteractiveLoginResult.Success ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoginSuccessful = true,
                            requiresTwoFactor = false,
                            otpCode = ""
                        )
                    }
                is InteractiveLoginResult.RequiresTwoFactor ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            requiresTwoFactor = true,
                            errorMessage = if (r.invalidToken) "Ungültiger Code. Bitte erneut eingeben." else null
                        )
                    }
                is InteractiveLoginResult.Error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = r.message) }
            }
        }
    }
}