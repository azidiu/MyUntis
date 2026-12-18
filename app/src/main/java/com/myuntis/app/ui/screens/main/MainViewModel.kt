package com.myuntis.app.ui.screens.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.notifications.NotificationChecker
import com.myuntis.app.data.notifications.NotificationScheduler
import com.myuntis.app.data.repository.AppUpdateRepository
import com.myuntis.app.data.repository.AppUpdateState
import com.myuntis.app.data.repository.MensaRepository
import com.myuntis.app.data.repository.Preloader
import com.myuntis.app.data.repository.SchoolInfoRepository
import com.myuntis.app.data.repository.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TabletNavFlags(
    val mensaAvailable: Boolean = false,
    val schoolInfoAvailable: Boolean = false,
    val boardAvailable: Boolean = false,
    val customTileOrder: List<String> = emptyList()
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val preloader: Preloader,
    private val scheduler: NotificationScheduler,
    private val checker: NotificationChecker,
    appUpdateRepository: AppUpdateRepository,
    dataStore: DataStoreManager,
    mensaRepository: MensaRepository,
    schoolInfoRepository: SchoolInfoRepository
) : ViewModel() {

    val appUpdateState: StateFlow<AppUpdateState> = appUpdateRepository.state

    val tabletNavFlags: StateFlow<TabletNavFlags> = combine(
        mensaRepository.supportedFlow,
        schoolInfoRepository.supportedFlow,
        dataStore.userProfile,
        dataStore.personalizationSettings
    ) { mensa, schoolInfo, profile, personalization ->
        TabletNavFlags(
            mensaAvailable = mensa,
            schoolInfoAvailable = schoolInfo,
            boardAvailable = profile.personType == 5,
            customTileOrder = personalization.dashboardTileOrder
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, TabletNavFlags())

    init {
        viewModelScope.launch { scheduler.sync() }

        viewModelScope.launch {
            preloader.preload(force = false)
            checker.markSeenFromApp()
        }

        viewModelScope.launch {
            sessionManager.sessionRenewed.collect {
                preloader.preload(force = true)
                checker.markSeenFromApp()
            }
        }
    }

    fun onAppResumed() {
        viewModelScope.launch { sessionManager.onAppResumed() }
    }

    fun onAppStopped() {
        viewModelScope.launch { checker.markSeenFromApp() }
    }
}