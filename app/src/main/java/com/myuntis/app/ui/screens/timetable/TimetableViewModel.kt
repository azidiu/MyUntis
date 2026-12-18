package com.myuntis.app.ui.screens.timetable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.model.CalendarEntryDetail
import com.myuntis.app.data.repository.AccountCapabilitiesRepository
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.SessionManager
import com.myuntis.app.data.repository.TimetableRepository
import com.myuntis.app.domain.model.Holiday
import com.myuntis.app.domain.model.Lesson
import com.myuntis.app.domain.model.TimetableResourceOption
import com.myuntis.app.domain.model.TimetableResourceType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

sealed interface LessonDetailState {
    data object Loading : LessonDetailState
    data object Failed : LessonDetailState
    data class Ready(val entry: CalendarEntryDetail) : LessonDetailState
}

enum class TimetableViewMode(val label: String) {
    DAY("Tag"), WEEK("Woche"), MONTH("Monat")
}

data class TimetableUiState(
    val viewMode: TimetableViewMode     = TimetableViewMode.WEEK,
    val selectedDate: LocalDate         = LocalDate.now(),
    val displayedMonth: YearMonth       = YearMonth.now(),
    val lessonsByDate: Map<LocalDate, List<Lesson>> = emptyMap(),
    val isLoading: Boolean              = true,
    val isRefreshing: Boolean           = false,
    val errorMessage: String?           = null,
    val subjectColors: Map<String, String> = emptyMap(),
    val loadedWeeks: Set<LocalDate> = emptySet(),
    val selectedLesson: Lesson? = null,
    val detail: LessonDetailState = LessonDetailState.Loading,
    // Holidays
    val holidays: List<Holiday> = emptyList(),
    // Foreign timetable viewing
    val availableResourceTypes: List<TimetableResourceType> = listOf(TimetableResourceType.MY),
    val resourceType: TimetableResourceType = TimetableResourceType.MY,
    val selectedResource: TimetableResourceOption? = null,
    val resourceOptions: Map<TimetableResourceType, List<TimetableResourceOption>> = emptyMap(),
    val isLoadingResources: Boolean = false,
    val resourceError: String? = null,
    val showResourcePicker: Boolean = false,
    val foreignLessonsByDate: Map<LocalDate, List<Lesson>> = emptyMap(),
    val foreignLoadedWeeks: Set<LocalDate> = emptySet(),
    val isForeignLoading: Boolean = false
) {
    val isViewingForeign: Boolean
        get() = resourceType != TimetableResourceType.MY && selectedResource != null

    val activeLessonsByDate: Map<LocalDate, List<Lesson>>
        get() = if (isViewingForeign) foreignLessonsByDate else lessonsByDate

    val activeLoadedWeeks: Set<LocalDate>
        get() = if (isViewingForeign) foreignLoadedWeeks else loadedWeeks

    val weekDates: List<LocalDate>
        get() {
            val monday = selectedDate
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            return (0L..5L).map { monday.plusDays(it) }
        }

    val selectedDayLessons: List<Lesson>
        get() = activeLessonsByDate[selectedDate] ?: emptyList()

    val holidayForVisiblePeriod: Holiday?
        get() = when (viewMode) {
            TimetableViewMode.DAY -> holidays.firstOrNull { it.contains(selectedDate) }
            TimetableViewMode.WEEK -> {
                val mon = weekDates.first()
                val sat = weekDates.last()
                holidays.firstOrNull { !it.endDate.isBefore(mon) && !it.startDate.isAfter(sat) }
            }
            TimetableViewMode.MONTH -> {
                val mStart = displayedMonth.atDay(1)
                val mEnd = displayedMonth.atEndOfMonth()
                holidays.firstOrNull { !it.endDate.isBefore(mStart) && !it.startDate.isAfter(mEnd) }
            }
        }
}

@HiltViewModel
class TimetableViewModel @Inject constructor(
    private val repository: TimetableRepository,
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager,
    private val cache: DataCache,
    private val capabilitiesRepository: AccountCapabilitiesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TimetableUiState())
    val uiState: StateFlow<TimetableUiState> = _uiState.asStateFlow()

    private fun mondayOf(d: LocalDate): LocalDate =
        d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    init {
        viewModelScope.launch {
            dataStore.subjectColors.collect { colors ->
                _uiState.update { it.copy(subjectColors = colors) }
            }
        }

        viewModelScope.launch {
            capabilitiesRepository.capabilities.collect { caps ->
                _uiState.update { st ->
                    val allowed = TimetableResourceType.entries.filter { caps.isTimetableResourceSupported(it) }
                    val keepCurrent = st.resourceType in allowed
                    st.copy(
                        availableResourceTypes = allowed,
                        resourceType = if (keepCurrent) st.resourceType else TimetableResourceType.MY,
                        selectedResource = if (keepCurrent) st.selectedResource else null,
                        showResourcePicker = if (keepCurrent) st.showResourcePicker else false,
                        resourceError = if (keepCurrent) st.resourceError else null
                    )
                }
            }
        }

        viewModelScope.launch {
            cache.flow<List<Lesson>>(CacheKeys.TIMETABLE).collect { lessons ->
                if (lessons != null) {
                    val todayMonday = mondayOf(LocalDate.now())
                    val window = (-3L..5L).map { todayMonday.plusWeeks(it) }
                    _uiState.update { st ->
                        st.copy(
                            isLoading = false, isRefreshing = false, errorMessage = null,
                            lessonsByDate = st.lessonsByDate + lessons.groupBy { it.date },
                            loadedWeeks = st.loadedWeeks + window + lessons.map { mondayOf(it.date) }
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            cache.flow<List<Holiday>>(CacheKeys.HOLIDAYS).collect { holidays ->
                if (holidays != null) {
                    _uiState.update { it.copy(holidays = holidays) }
                }
            }
        }

        viewModelScope.launch {
            loadCacheInstant()
            prefetchInBackground()
            loadHolidays()
        }
    }

    private suspend fun loadCacheInstant() {
        val cached = repository.getCachedLessons()
        if (cached.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    lessonsByDate = cached, isLoading = false,
                    loadedWeeks = it.loadedWeeks + cached.keys.map { d -> mondayOf(d) }
                )
            }
        }
    }

    private fun loadHolidays() {
        viewModelScope.launch {
            val r = cache.load(CacheKeys.HOLIDAYS, CacheKeys.OLD_YEAR_MAX_AGE_MS, false) {
                sessionManager.ensureFresh()
                repository.getHolidays()
            }
            if (r is NetworkResult.Success) {
                _uiState.update { it.copy(holidays = r.data) }
            }
        }
    }

    private fun prefetchInBackground(force: Boolean = false) {
        viewModelScope.launch {
            val r = cache.load(CacheKeys.TIMETABLE, CacheKeys.TIMETABLE_MAX_AGE_MS, force) {
                sessionManager.ensureFresh()
                repository.prefetchMultipleWeeks()
            }
            if (r is NetworkResult.Error) {
                _uiState.update {
                    it.copy(
                        isLoading = false, isRefreshing = false,
                        errorMessage = if (it.lessonsByDate.isEmpty()) r.message else null
                    )
                }
            } else {
                _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    // ── Resource switcher (Mein Plan / Klasse / Lehrer / Raum) ─
    fun selectResourceType(type: TimetableResourceType) {
        if (type == TimetableResourceType.MY) {
            _uiState.update {
                it.copy(
                    resourceType = TimetableResourceType.MY,
                    selectedResource = null,
                    resourceError = null,
                    showResourcePicker = false,
                    errorMessage = null
                )
            }
            return
        }
        if (type !in _uiState.value.availableResourceTypes) return

        val cachedOpts = _uiState.value.resourceOptions[type]
            ?: cache.get<List<TimetableResourceOption>>(CacheKeys.timetableOptions(type.name))
        _uiState.update {
            it.copy(
                resourceType = type,
                selectedResource = null,
                foreignLessonsByDate = emptyMap(),
                foreignLoadedWeeks = emptySet(),
                resourceOptions = if (cachedOpts != null) {
                    it.resourceOptions + (type to cachedOpts)
                } else it.resourceOptions,
                resourceError = null,
                showResourcePicker = true,
                isLoadingResources = cachedOpts == null
            )
        }

        if (cachedOpts == null) {
            viewModelScope.launch {
                sessionManager.ensureFresh()
                when (val r = repository.getTimetableFilterOptions(type, _uiState.value.selectedDate)) {
                    is NetworkResult.Success -> {
                        cache.put(CacheKeys.timetableOptions(type.name), r.data)
                        _uiState.update { st ->
                            st.copy(
                                isLoadingResources = false,
                                resourceOptions = st.resourceOptions + (type to r.data),
                                resourceError = if (r.data.isEmpty()) "Keine Einträge gefunden." else null
                            )
                        }
                    }
                    is NetworkResult.Error -> _uiState.update {
                        it.copy(isLoadingResources = false, resourceError = r.message)
                    }
                    else -> _uiState.update { it.copy(isLoadingResources = false) }
                }
            }
        }
    }

    fun openResourcePicker() {
        val type = _uiState.value.resourceType
        if (type == TimetableResourceType.MY) return
        _uiState.update { it.copy(showResourcePicker = true) }
    }

    fun closeResourcePicker() {
        _uiState.update { st ->
            // If user closes picker before picking any resource, revert cleanly to MY
            if (st.selectedResource == null) {
                st.copy(showResourcePicker = false, resourceType = TimetableResourceType.MY, resourceError = null)
            } else {
                st.copy(showResourcePicker = false)
            }
        }
    }

    fun selectResourceOption(option: TimetableResourceOption) {
        _uiState.update {
            it.copy(
                selectedResource = option,
                showResourcePicker = false,
                foreignLessonsByDate = emptyMap(),
                foreignLoadedWeeks = emptySet(),
                errorMessage = null,
                isForeignLoading = true
            )
        }
        val state = _uiState.value
        if (state.viewMode == TimetableViewMode.MONTH) {
            ensureMonthLoaded(state.displayedMonth)
        } else {
            ensureWeekLoaded(state.selectedDate)
        }
    }

    // ── Public actions ────────────────────────────────────────

    fun setViewMode(mode: TimetableViewMode) {
        _uiState.update { it.copy(viewMode = mode) }
        if (mode == TimetableViewMode.MONTH) {
            ensureMonthLoaded(_uiState.value.displayedMonth)
        }
    }

    fun selectDate(date: LocalDate) {
        _uiState.update { it.copy(selectedDate = date) }
        ensureWeekLoaded(date)
    }

    fun navigatePrevious() {
        val s = _uiState.value
        when (s.viewMode) {
            TimetableViewMode.DAY -> {
                val d = s.selectedDate.minusDays(1)
                _uiState.update { it.copy(selectedDate = d) }
                ensureWeekLoaded(d)
            }
            TimetableViewMode.WEEK -> {
                val d = s.selectedDate.minusWeeks(1)
                _uiState.update { it.copy(selectedDate = d) }
                ensureWeekLoaded(d)
            }
            TimetableViewMode.MONTH -> {
                val m = s.displayedMonth.minusMonths(1)
                _uiState.update { it.copy(displayedMonth = m) }
                ensureMonthLoaded(m)
            }
        }
    }

    fun navigateNext() {
        val s = _uiState.value
        when (s.viewMode) {
            TimetableViewMode.DAY -> {
                val d = s.selectedDate.plusDays(1)
                _uiState.update { it.copy(selectedDate = d) }
                ensureWeekLoaded(d)
            }
            TimetableViewMode.WEEK -> {
                val d = s.selectedDate.plusWeeks(1)
                _uiState.update { it.copy(selectedDate = d) }
                ensureWeekLoaded(d)
            }
            TimetableViewMode.MONTH -> {
                val m = s.displayedMonth.plusMonths(1)
                _uiState.update { it.copy(displayedMonth = m) }
                ensureMonthLoaded(m)
            }
        }
    }

    fun goToToday() {
        val today = LocalDate.now()
        _uiState.update {
            it.copy(selectedDate = today, displayedMonth = YearMonth.now())
        }
        ensureWeekLoaded(today)
    }

    fun refresh() {
        val st = _uiState.value
        if (st.isViewingForeign) {
            val monday = mondayOf(st.selectedDate)
            _uiState.update {
                it.copy(
                    isRefreshing = true,
                    errorMessage = null,
                    foreignLoadedWeeks = it.foreignLoadedWeeks - monday
                )
            }
            ensureWeekLoaded(monday)
        } else {
            _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }
            prefetchInBackground(force = true)
            loadHolidays()
            val monday = mondayOf(st.selectedDate)
            _uiState.update { it.copy(loadedWeeks = it.loadedWeeks - monday) }
            ensureWeekLoaded(monday)
        }
    }

    fun onDayPageSelected(date: LocalDate) {
        if (date == _uiState.value.selectedDate) return
        _uiState.update { it.copy(selectedDate = date) }
        ensureWeekLoaded(date)
    }

    fun onWeekPageSelected(monday: LocalDate) {
        val current = _uiState.value.selectedDate
        if (mondayOf(current) == monday) return
        val newDate = monday.plusDays((current.dayOfWeek.value - 1).toLong())
        _uiState.update { it.copy(selectedDate = newDate) }
        ensureWeekLoaded(newDate)
    }

    fun onMonthPageSelected(month: YearMonth) {
        if (month == _uiState.value.displayedMonth) return
        _uiState.update { it.copy(displayedMonth = month) }
        ensureMonthLoaded(month)
    }

    // ── Lesson popup ──────────────────────────────────────────
    fun openLesson(lesson: Lesson) {
        _uiState.update { it.copy(selectedLesson = lesson, detail = LessonDetailState.Loading) }
        if (_uiState.value.isViewingForeign) {
            // Foreign entries don't correspond to own studentId in calendar-entry/detail
            _uiState.update { it.copy(detail = LessonDetailState.Failed) }
            return
        }
        viewModelScope.launch {
            val key = "lesson:${lesson.date}|${lesson.startTime}|${lesson.endTime}|${lesson.subject.shortName}"
            val r = cache.load(key, CacheKeys.MAX_AGE_MS, false) {
                sessionManager.ensureFresh()
                repository.getLessonDetail(lesson)
            }
            if (_uiState.value.selectedLesson != lesson) return@launch
            _uiState.update {
                it.copy(detail = if (r is NetworkResult.Success) LessonDetailState.Ready(r.data)
                else LessonDetailState.Failed)
            }
        }
    }

    fun closeLesson() = _uiState.update { it.copy(selectedLesson = null) }

    // ── Stale-while-revalidate helpers ────────────────────────

    private fun ensureWeekLoaded(date: LocalDate) {
        val st = _uiState.value
        val monday = mondayOf(date)
        if (st.isViewingForeign) {
            val res = st.selectedResource ?: return
            val resType = st.resourceType
            if (monday in st.foreignLoadedWeeks) return
            viewModelScope.launch {
                when (val r = repository.getForeignLessonsForRange(resType, res.id, monday, monday.plusDays(5))) {
                    is NetworkResult.Success -> _uiState.update { cur ->
                        if (cur.resourceType != resType || cur.selectedResource?.id != res.id) return@update cur
                        cur.copy(
                            isForeignLoading = false,
                            isRefreshing = false,
                            foreignLessonsByDate = cur.foreignLessonsByDate + r.data.groupBy { it.date },
                            foreignLoadedWeeks = cur.foreignLoadedWeeks + monday
                        )
                    }
                    is NetworkResult.Error -> _uiState.update { cur ->
                        if (cur.resourceType != resType || cur.selectedResource?.id != res.id) return@update cur
                        cur.copy(
                            isForeignLoading = false,
                            isRefreshing = false,
                            errorMessage = r.message,
                            foreignLoadedWeeks = cur.foreignLoadedWeeks + monday
                        )
                    }
                    else -> _uiState.update { it.copy(isForeignLoading = false, isRefreshing = false) }
                }
            }
            return
        }

        if (monday in st.loadedWeeks) return
        viewModelScope.launch {
            when (val r = repository.getLessonsForRange(monday, monday.plusDays(5))) {
                is NetworkResult.Success -> _uiState.update { cur ->
                    cur.copy(
                        isLoading = false, isRefreshing = false,
                        lessonsByDate = cur.lessonsByDate + r.data.groupBy { it.date },
                        loadedWeeks = cur.loadedWeeks + monday
                    )
                }
                is NetworkResult.Error -> _uiState.update {
                    it.copy(isLoading = false, isRefreshing = false,
                        errorMessage = r.message, loadedWeeks = it.loadedWeeks + monday)
                }
                else -> _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    private fun ensureMonthLoaded(month: YearMonth) {
        val st = _uiState.value
        val mondays = generateSequence(mondayOf(month.atDay(1))) { it.plusWeeks(1) }
            .takeWhile { !it.isAfter(month.atEndOfMonth()) }.toList()

        if (st.isViewingForeign) {
            val res = st.selectedResource ?: return
            val resType = st.resourceType
            if (mondays.all { it in st.foreignLoadedWeeks }) return
            viewModelScope.launch {
                when (val r = repository.getForeignLessonsForRange(resType, res.id, month.atDay(1), month.atEndOfMonth())) {
                    is NetworkResult.Success -> _uiState.update { cur ->
                        if (cur.resourceType != resType || cur.selectedResource?.id != res.id) return@update cur
                        cur.copy(
                            isForeignLoading = false,
                            isRefreshing = false,
                            foreignLessonsByDate = cur.foreignLessonsByDate + r.data.groupBy { it.date },
                            foreignLoadedWeeks = cur.foreignLoadedWeeks + mondays
                        )
                    }
                    is NetworkResult.Error -> _uiState.update { cur ->
                        if (cur.resourceType != resType || cur.selectedResource?.id != res.id) return@update cur
                        cur.copy(
                            isForeignLoading = false,
                            isRefreshing = false,
                            errorMessage = r.message,
                            foreignLoadedWeeks = cur.foreignLoadedWeeks + mondays
                        )
                    }
                    else -> _uiState.update { it.copy(isForeignLoading = false, isRefreshing = false) }
                }
            }
            return
        }

        if (mondays.all { it in st.loadedWeeks }) return
        viewModelScope.launch {
            when (val r = repository.getLessonsForRange(month.atDay(1), month.atEndOfMonth())) {
                is NetworkResult.Success -> _uiState.update { cur ->
                    cur.copy(
                        isLoading = false, isRefreshing = false,
                        lessonsByDate = cur.lessonsByDate + r.data.groupBy { it.date },
                        loadedWeeks = cur.loadedWeeks + mondays
                    )
                }
                is NetworkResult.Error -> _uiState.update {
                    it.copy(isLoading = false, isRefreshing = false,
                        errorMessage = r.message, loadedWeeks = it.loadedWeeks + mondays)
                }
                else -> _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }
}