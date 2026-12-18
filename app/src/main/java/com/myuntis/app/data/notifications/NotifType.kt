package com.myuntis.app.data.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class NotifType(
    val key: String,
    val channelId: String,
    val title: String,
    val description: String,
    val route: String                 // where a tap on the notification leads
) {
    HOMEWORK_TAB("hw_tab", "hw_tab", "Hausaufgaben (Aufgaben-Tab)",
        "Am Vortag erinnern, wenn eine Hausaufgabe noch nicht erledigt ist", "homework"),
    HOMEWORK_BOARD("hw_board", "hw_board", "Hausaufgaben (Schwarzes Brett)",
        "Am Vortag erinnern bei Einträgen deiner Klasse, die du nicht abgehakt hast", "board"),
    NEW_GRADE("grade", "new_grade", "Neue Note",
        "Sobald eine neue Note eingetragen wird", "grades"),
    NEW_CLASSREG("classreg", "new_classreg", "Neuer Klassenbucheintrag",
        "Sobald ein neuer Eintrag im Klassenbuch steht", "classreg"),
    NEW_EXAM("exam", "new_exam", "Neue Prüfung",
        "Sobald ein neuer Prüfungstermin eingetragen wird", "exams"),
    NEW_MESSAGE("message", "new_message", "Neue Nachricht",
        "Sobald eine neue Mitteilung von Schule oder Direktion eintrifft", "messages"),
    CUSTOM_NOTES("custom_notes", "custom_notes", "Eigene Notizen",
        "Erinnerungen für deine Notizen zu Datum und Uhrzeit", "homework_notes");

    val isRemotePollType: Boolean get() = this != CUSTOM_NOTES
}

data class NotificationSettings(
    val enabled: Set<NotifType> = emptySet(),
    val reminderMinutes: Int = 17 * 60,            // minutes after midnight
    val checkIntervalMinutes: Int = DEFAULT_CHECK_INTERVAL_MINUTES
) {
    val anyEnabled: Boolean get() = enabled.isNotEmpty()
    val anyRemoteEnabled: Boolean get() = enabled.any { it.isRemotePollType }
    fun isOn(type: NotifType) = type in enabled
    val reminderText: String get() = "%02d:%02d".format(reminderMinutes / 60, reminderMinutes % 60)
    val intervalText: String get() = formatInterval(checkIntervalMinutes)

    companion object {
        const val DEFAULT_CHECK_INTERVAL_MINUTES = 30
        val CHECK_INTERVAL_OPTIONS = listOf(5, 10, 15, 30, 60, 120, 240)

        fun formatInterval(minutes: Int): String = when {
            minutes < 60 -> "$minutes Min."
            minutes == 60 -> "1 Std."
            else -> "${minutes / 60} Std."
        }

        fun formatIntervalLong(minutes: Int): String = when {
            minutes < 60 -> "$minutes Minuten"
            minutes == 60 -> "1 Stunde"
            else -> "${minutes / 60} Stunden"
        }
    }
}

/** true while the app is on screen → the background job stays quiet. */
object AppForeground {
    @Volatile var isForeground = false
}

/** Route requested by a tapped notification or Dashboard quick action; screens consume it. */
object NavRequests {
    const val EXTRA_ROUTE = "open_route"
    private val _route = MutableStateFlow<String?>(null)
    val route: StateFlow<String?> = _route

    private val _openNotesTab = MutableStateFlow(false)
    val openNotesTab: StateFlow<Boolean> = _openNotesTab

    private val _openAbsencesTab = MutableStateFlow(false)
    val openAbsencesTab: StateFlow<Boolean> = _openAbsencesTab

    private val _openClassDutiesTab = MutableStateFlow(false)
    val openClassDutiesTab: StateFlow<Boolean> = _openClassDutiesTab

    private val _openComposeMessage = MutableStateFlow(false)
    val openComposeMessage: StateFlow<Boolean> = _openComposeMessage

    fun request(route: String?) { _route.value = route }
    fun consume() { _route.value = null }

    fun requestNotesTab() { _openNotesTab.value = true }
    fun consumeNotesTab() { _openNotesTab.value = false }

    fun requestAbsencesTab() { _openAbsencesTab.value = true }
    fun consumeAbsencesTab() { _openAbsencesTab.value = false }

    fun requestClassDutiesTab() { _openClassDutiesTab.value = true }
    fun consumeClassDutiesTab() { _openClassDutiesTab.value = false }

    fun requestComposeMessage() { _openComposeMessage.value = true }
    fun consumeComposeMessage() { _openComposeMessage.value = false }
}

/** Tracks layout context across MainScreen and standalone screens for duck overlay clearance. */
object DuckOverlayLayoutState {
    private val _useNavigationRail = MutableStateFlow(false)
    val useNavigationRail: StateFlow<Boolean> = _useNavigationRail

    private val _innerRoute = MutableStateFlow<String?>(null)
    val innerRoute: StateFlow<String?> = _innerRoute

    private val _homeworkNotesTabActive = MutableStateFlow(false)
    val homeworkNotesTabActive: StateFlow<Boolean> = _homeworkNotesTabActive

    private val _boardFabVisible = MutableStateFlow(false)
    val boardFabVisible: StateFlow<Boolean> = _boardFabVisible

    private val _messagesFabVisible = MutableStateFlow(false)
    val messagesFabVisible: StateFlow<Boolean> = _messagesFabVisible

    fun setMainLayout(useRail: Boolean, innerRoute: String?) {
        _useNavigationRail.value = useRail
        _innerRoute.value = innerRoute
    }

    fun setHomeworkNotesTabActive(active: Boolean) {
        _homeworkNotesTabActive.value = active
    }

    fun setBoardFabVisible(visible: Boolean) {
        _boardFabVisible.value = visible
    }

    fun setMessagesFabVisible(visible: Boolean) {
        _messagesFabVisible.value = visible
    }
}