package com.myuntis.app.ui.screens.homework

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.notifications.NotificationScheduler
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.HomeworkRepository
import com.myuntis.app.data.repository.SessionManager
import com.myuntis.app.domain.model.CustomNote
import com.myuntis.app.domain.model.Homework
import com.myuntis.app.domain.model.isDueToday
import com.myuntis.app.domain.model.isDueTomorrow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import javax.inject.Inject

enum class HomeworkTab(val label: String) {
    HOMEWORK("Hausaufgaben"),
    NOTES("Notizen")
}

// Filter options for homework list
enum class HomeworkFilter(val label: String) {
    ALL("Alle"),
    TODAY("Heute"),
    TOMORROW("Morgen"),
    WEEK("Woche"),
    DONE("Erledigt")
}

enum class NoteFilter(val label: String) {
    OPEN("Offen"),
    DONE("Erledigt"),
    ALL("Alle")
}

data class HomeworkUiState(
    val activeTab: HomeworkTab = HomeworkTab.HOMEWORK,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val allHomework: List<Homework> = emptyList(),
    val activeFilter: HomeworkFilter = HomeworkFilter.ALL,
    val subjectColors: Map<String, String> = emptyMap(),
    val customNotes: List<CustomNote> = emptyList(),
    val noteFilter: NoteFilter = NoteFilter.OPEN
) {
    /** Done = ticked off OR the due date is over (from the day after). */
    private fun isDone(hw: Homework): Boolean =
        hw.isCompleted || hw.dueDate.isBefore(LocalDate.now())

    val filteredHomework: List<Homework>
        get() {
            val today = LocalDate.now()
            val inAWeek = today.plusDays(7)
            return if (activeFilter == HomeworkFilter.DONE) {
                allHomework.filter { isDone(it) }.sortedByDescending { it.dueDate }
            } else {
                allHomework.filter { hw ->
                    !isDone(hw) && when (activeFilter) {
                        HomeworkFilter.TODAY    -> hw.isDueToday
                        HomeworkFilter.TOMORROW -> hw.isDueTomorrow
                        HomeworkFilter.WEEK     -> hw.dueDate in today..inAWeek
                        else                    -> true
                    }
                }.sortedBy { it.dueDate }
            }
        }

    val openCount: Int get() = allHomework.count { !isDone(it) }
    val doneCount: Int get() = allHomework.count { isDone(it) }

    val groupedByDate: Map<LocalDate, List<Homework>>
        get() = filteredHomework.groupBy { it.dueDate }

    val openNotesCount: Int get() = customNotes.count { !it.isCompleted }
    val doneNotesCount: Int get() = customNotes.count { it.isCompleted }

    val filteredNotes: List<CustomNote>
        get() = sortCustomNotes(
            when (noteFilter) {
                NoteFilter.OPEN -> customNotes.filter { !it.isCompleted }
                NoteFilter.DONE -> customNotes.filter { it.isCompleted }
                NoteFilter.ALL -> customNotes
            }
        )
}

internal fun sortCustomNotes(notes: List<CustomNote>): List<CustomNote> =
    notes.sortedWith(
        compareBy<CustomNote> { it.isCompleted }
            .thenBy { it.dueDate == null }
            .thenBy { it.reminderDateTime() ?: LocalDateTime.MAX }
            .thenByDescending { it.updatedAtMillis }
    )

@HiltViewModel
class HomeworkViewModel @Inject constructor(
    private val repository: HomeworkRepository,
    private val sessionManager: SessionManager,
    private val dataStore: DataStoreManager,
    private val cache: DataCache,
    private val scheduler: NotificationScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeworkUiState())
    val uiState: StateFlow<HomeworkUiState> = _uiState.asStateFlow()

    init {
        cache.get<List<Homework>>(CacheKeys.HOMEWORK)?.let { list ->
            _uiState.update { it.copy(isLoading = false, allHomework = list) }
        }
        viewModelScope.launch {
            cache.flow<List<Homework>>(CacheKeys.HOMEWORK).collect { list ->
                if (list != null) _uiState.update {
                    it.copy(isLoading = false, isRefreshing = false, allHomework = list, errorMessage = null)
                }
            }
        }
        viewModelScope.launch {
            dataStore.subjectColors.collect { colors ->
                _uiState.update { it.copy(subjectColors = colors) }
            }
        }
        viewModelScope.launch {
            dataStore.customNotes.collect { notes ->
                _uiState.update { it.copy(customNotes = notes) }
            }
        }
        loadInternal(force = false)
    }

    fun setTab(tab: HomeworkTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setNoteFilter(filter: NoteFilter) {
        _uiState.update { it.copy(noteFilter = filter) }
    }

    fun loadHomework() = loadInternal(force = true)

    private fun loadInternal(force: Boolean) {
        viewModelScope.launch {
            val hadData = cache.get<List<Homework>>(CacheKeys.HOMEWORK) != null ||
                _uiState.value.allHomework.isNotEmpty()
            if (force) {
                _uiState.update {
                    it.copy(
                        isRefreshing = true,
                        isLoading = !hadData && it.errorMessage == null,
                        errorMessage = if (hadData) null else it.errorMessage
                    )
                }
            } else if (!hadData) {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            }

            val r = cache.load(CacheKeys.HOMEWORK, CacheKeys.MAX_AGE_MS, force) {
                sessionManager.ensureFresh()
                repository.getHomework()
            }
            if (r is NetworkResult.Error) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = if (hadData) null else r.message
                    )
                }
            } else {
                _uiState.update { it.copy(isLoading = false, isRefreshing = false, errorMessage = null) }
            }
        }
    }

    fun setFilter(filter: HomeworkFilter) {
        _uiState.update { it.copy(activeFilter = filter) }
    }

    fun toggleComplete(homework: Homework) {
        val newState = !homework.isCompleted
        val updated = _uiState.value.allHomework.map {
            if (it.id == homework.id) it.copy(isCompleted = newState) else it
        }
        cache.put(CacheKeys.HOMEWORK, updated)    // the screen follows via the cache flow
        viewModelScope.launch { repository.toggleComplete(homework.id, newState) }
    }

    fun saveCustomNote(
        existingId: String?,
        title: String,
        description: String,
        dueDate: String?,
        dueTime: String?,
        notifyEnabled: Boolean
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return
        val cleanDesc = description.trim()
        val now = System.currentTimeMillis()
        val effectiveDate = dueDate?.takeIf { it.isNotBlank() }
        val effectiveTime = if (effectiveDate != null) dueTime?.takeIf { it.isNotBlank() } else null
        val effectiveNotify = notifyEnabled && effectiveDate != null

        viewModelScope.launch {
            val accId = dataStore.currentAccountId() ?: return@launch
            val current = dataStore.getCustomNotesForAccount(accId)
            val existing = existingId?.let { id -> current.firstOrNull { it.id == id } }
            val scheduleChanged = existing == null ||
                existing.dueDate != effectiveDate ||
                existing.dueTime != effectiveTime ||
                (!existing.notifyEnabled && effectiveNotify)

            val savedNote = if (existing != null) {
                existing.copy(
                    title = cleanTitle,
                    description = cleanDesc,
                    dueDate = effectiveDate,
                    dueTime = effectiveTime,
                    notifyEnabled = effectiveNotify,
                    reminderSent = if (scheduleChanged) false else existing.reminderSent,
                    updatedAtMillis = now
                )
            } else {
                CustomNote(
                    id = UUID.randomUUID().toString(),
                    title = cleanTitle,
                    description = cleanDesc,
                    dueDate = effectiveDate,
                    dueTime = effectiveTime,
                    notifyEnabled = effectiveNotify,
                    isCompleted = false,
                    reminderSent = false,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            }

            val updatedList = if (existing != null) {
                current.map { if (it.id == existing.id) savedNote else it }
            } else {
                current + savedNote
            }
            dataStore.saveCustomNotesForAccount(accId, updatedList)
            scheduler.scheduleCustomNoteReminder(accId, savedNote)
        }
    }

    fun toggleCustomNoteComplete(note: CustomNote) {
        viewModelScope.launch {
            val accId = dataStore.currentAccountId() ?: return@launch
            val current = dataStore.getCustomNotesForAccount(accId)
            val now = System.currentTimeMillis()
            var updatedNote: CustomNote? = null
            val updatedList = current.map { item ->
                if (item.id == note.id) {
                    item.copy(
                        isCompleted = !item.isCompleted,
                        updatedAtMillis = now
                    ).also { updatedNote = it }
                } else {
                    item
                }
            }
            dataStore.saveCustomNotesForAccount(accId, updatedList)
            updatedNote?.let { scheduler.scheduleCustomNoteReminder(accId, it) }
        }
    }

    fun deleteCustomNote(note: CustomNote) {
        viewModelScope.launch {
            val accId = dataStore.currentAccountId() ?: return@launch
            val current = dataStore.getCustomNotesForAccount(accId)
            val updatedList = current.filterNot { it.id == note.id }
            dataStore.saveCustomNotesForAccount(accId, updatedList)
            scheduler.cancelCustomNoteReminder(accId, note.id)
        }
    }
}