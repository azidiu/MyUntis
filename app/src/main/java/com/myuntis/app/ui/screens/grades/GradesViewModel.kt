package com.myuntis.app.ui.screens.grades

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.repository.BoardFileHelper
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.GradesRepository
import com.myuntis.app.data.repository.SchoolYearOption
import com.myuntis.app.data.repository.SessionManager
import com.myuntis.app.data.repository.TimetableRepository
import com.myuntis.app.data.repository.availableYearsResult
import com.myuntis.app.domain.model.Absence
import com.myuntis.app.domain.model.AbsenceBreakdown
import com.myuntis.app.domain.model.AbsenceDayGroup
import com.myuntis.app.domain.model.AbsenceMeta
import com.myuntis.app.domain.model.AbsencePageResult
import com.myuntis.app.domain.model.AbsenceReasonOption
import com.myuntis.app.domain.model.AbsenceStatistics
import com.myuntis.app.domain.model.AbsenceSubjectSummary
import com.myuntis.app.domain.model.GradeSubjectSort
import com.myuntis.app.domain.model.Lesson
import com.myuntis.app.domain.model.MessageRecipientPerson
import com.myuntis.app.domain.model.SubjectWithGrades
import com.myuntis.app.domain.model.TimegridHourCalculator
import com.myuntis.app.domain.model.TimegridSlot
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import kotlin.math.ceil
import kotlin.math.roundToInt

// ── Absence rules (dynamic WebUntis timegrid with 50-min fallback) ─────
object AbsenceRules {
    const val SCHOOL_WEEKS = 33       // teaching weeks per school year
    const val LESSON_MIN = 50         // fallback minutes per lesson
    const val LIMIT_PERCENT = 25f     // visual warning threshold (25 %)

    fun hoursOf(
        a: Absence,
        timegrid: List<TimegridSlot> = emptyList(),
        timetableLessons: List<Lesson> = emptyList(),
        timetableLoadedForDate: Boolean = false
    ): Int = TimegridHourCalculator.calculateAbsenceHours(a, timegrid, timetableLessons, timetableLoadedForDate)
}

/** Typical lessons per week, taken from the timetable + timegrid (median of loaded weeks). */
fun estimateWeeklyHours(
    lessons: List<Lesson>,
    timegrid: List<TimegridSlot> = emptyList()
): Int = TimegridHourCalculator.estimateWeeklyHours(lessons, timegrid)

// ── Simulation helpers ────────────────────────────────────────
data class SimGrade(val label: String, val value: Float)

sealed interface GoalResult {
    data object Reached : GoalResult                                  // even the worst grade is enough
    data class Impossible(val needed: Float) : GoalResult
    data class Needed(val needed: Float, val label: String) : GoalResult
}

private const val MIN_GRADE = 4f

/** "8" → 8, "8+" → 8.25, "8-" → 7.75, "7/8" → 7.5, "7,5" → 7.5. null = invalid. */
fun parseGrade(text: String): Float? {
    val s = text.trim().replace(',', '.')
    if (s.isEmpty()) return null
    val v: Float? = when {
        '/' in s -> {
            val p = s.split('/')
            val a = p.getOrNull(0)?.toFloatOrNull()
            val b = p.getOrNull(1)?.toFloatOrNull()
            if (p.size == 2 && a != null && b != null) (a + b) / 2f else null
        }
        s.endsWith("+") -> s.dropLast(1).toFloatOrNull()?.plus(0.25f)
        s.endsWith("-") -> s.dropLast(1).toFloatOrNull()?.minus(0.25f)
        else -> s.toFloatOrNull()
    }
    return v?.takeIf { it in 1f..10f }
}

/** 8.25 → "8+", 8.5 → "8/9", 8.75 → "9-" */
fun gradeLabel(v: Float): String {
    val q = (v * 4f).roundToInt()
    val whole = q / 4
    return when (q % 4) {
        0 -> "$whole"
        1 -> "$whole+"
        2 -> "$whole/${whole + 1}"
        else -> "${whole + 1}-"
    }
}

private fun ceilToQuarter(x: Float): Float = (ceil(x * 4f - 0.0001f) / 4f).coerceAtMost(10f)

/** What the next [count] grades must average so that the subject average reaches [target]. */
fun goalFor(current: List<Float>, target: Float, count: Int): GoalResult {
    val needed = (target * (current.size + count) - current.sum()) / count
    return when {
        needed > 10.001f -> GoalResult.Impossible(needed)
        needed <= MIN_GRADE -> GoalResult.Reached
        else -> GoalResult.Needed(needed, gradeLabel(ceilToQuarter(needed)))
    }
}

enum class GradesTab(val label: String) { GRADES("Register"), ABSENCES("Fehlstunden") }
enum class StatsTab(val label: String) { REGISTER("Register"), ANALYSE("Analyse") }
enum class AbsenceViewMode(val label: String) { DAYS("Nach Tagen"), SUBJECTS("Nach Fächern") }
enum class AbsenceFilter(val label: String) { ALL("Alle"), UNEXCUSED("Offen"), EXCUSED("Entschuldigt") }

sealed interface GradesScreenEvent {
    data class OpenPdfPreview(val file: File) : GradesScreenEvent
    data class OpenExternalPdf(val file: File) : GradesScreenEvent
}

data class AbsenceEditorState(
    val editAbsenceId: Int? = null,
    val startDate: LocalDate = LocalDate.now(),
    val startTime: LocalTime = LocalTime.of(8, 0),
    val endDate: LocalDate = LocalDate.now(),
    val endTime: LocalTime = LocalTime.of(13, 0),
    val reasonId: Int? = null,
    val text: String = "",
    val isSaving: Boolean = false,
    val error: String? = null
)

data class ExcuseMessageState(
    val absence: Absence,
    val recipients: List<MessageRecipientPerson>,
    val selectedRecipientId: Int?,
    val reasonText: String = "",
    val note: String = "",
    val isSending: Boolean = false,
    val error: String? = null
)

data class GradesUiState(
    val activeTab: GradesTab = GradesTab.GRADES,
    val activeStatsTab: StatsTab = StatsTab.REGISTER,
    val isLoadingGrades: Boolean = true,
    val isRefreshingGrades: Boolean = false,
    val subjects: List<SubjectWithGrades> = emptyList(),
    val gradesError: String? = null,
    val isLoadingAbsences: Boolean = true,
    val isRefreshingAbsences: Boolean = false,
    val isResolvingAbsenceTimetable: Boolean = false,
    val absences: List<Absence> = emptyList(),
    val absenceBreakdowns: List<AbsenceBreakdown> = emptyList(),
    val absenceDayGroups: List<AbsenceDayGroup> = emptyList(),
    val absenceSubjectSummaries: List<AbsenceSubjectSummary> = emptyList(),
    val absenceHoursById: Map<Int, Int> = emptyMap(),
    val absenceStats: AbsenceStatistics = AbsenceStatistics(0, 0, 0),
    val absencesError: String? = null,
    val absenceViewMode: AbsenceViewMode = AbsenceViewMode.DAYS,
    val absenceFilter: AbsenceFilter = AbsenceFilter.ALL,
    val usesTimegrid: Boolean = false,
    val schoolYears: List<SchoolYearOption> = emptyList(),
    val selectedYearId: Int? = null,      // null = current school year
    val sim: Map<Int, List<SimGrade>> = emptyMap(),     // lessonId → test grades
    val detailLessonId: Int? = null,
    val expanded: Set<Int> = emptySet(),          // open panels (lessonIds)
    val weeklyHours: Int = 0,                    // estimate from the timetable + timegrid
    val subjectSort: GradeSubjectSort = GradeSubjectSort.ALPHABETICAL,
    val showCreateAbsence: Boolean = false,
    val absenceReasons: List<AbsenceReasonOption> = emptyList(),
    val sentExcuseSubjects: List<String> = emptyList(),
    val absenceActionBusy: Boolean = false,
    val absenceActionMessage: String? = null,
    val editorState: AbsenceEditorState? = null,
    val excuseState: ExcuseMessageState? = null,
    val deleteConfirmTarget: Absence? = null
) {
    val hasSim: Boolean get() = sim.values.any { it.isNotEmpty() }
    val simCount: Int get() = sim.values.sumOf { it.size }

    fun isExcuseSentFor(absence: Absence): Boolean {
        if (absence.isExcused || sentExcuseSubjects.isEmpty()) return false
        val dateStr = absence.date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN))
        return sentExcuseSubjects.any { subj ->
            subj.contains("Entschuldigung", ignoreCase = true) && subj.contains(dateStr)
        }
    }

    val filteredBreakdowns: List<AbsenceBreakdown>
        get() = when (absenceFilter) {
            AbsenceFilter.ALL -> absenceBreakdowns
            AbsenceFilter.UNEXCUSED -> absenceBreakdowns.filter { !it.absence.isExcused }
            AbsenceFilter.EXCUSED -> absenceBreakdowns.filter { it.absence.isExcused }
        }

    val filteredDayGroups: List<AbsenceDayGroup>
        get() = TimegridHourCalculator.groupBreakdownsByDay(filteredBreakdowns)

    val filteredSubjectSummaries: List<AbsenceSubjectSummary>
        get() = TimegridHourCalculator.summarizeBySubject(filteredBreakdowns)

    /** real grades + test grades of one subject */
    fun gradesOf(subject: SubjectWithGrades): List<Float> =
        subject.entries.map { it.markValue } + sim[subject.lessonId].orEmpty().map { it.value }

    fun averageOf(subject: SubjectWithGrades): Float =
        gradesOf(subject).let { if (it.isEmpty()) 0f else it.average().toFloat() }

    // Average of ALL single grades (Realwert)
    val realwert: Float
        get() {
            val all = subjects.flatMap { gradesOf(it) }
            return if (all.isEmpty()) 0f else all.average().toFloat()
        }

    // Average of subject averages (Zeugnis)
    val zeugnisAvg: Float
        get() {
            val avgs = subjects.map { gradesOf(it) }.filter { it.isNotEmpty() }.map { it.average() }
            return if (avgs.isEmpty()) 0f else avgs.average().toFloat()
        }

    // Grade distribution for donut chart (buckets for each integer 4-10)
    val gradeCounts: List<Pair<String, Int>>
        get() {
            val all = subjects.flatMap { gradesOf(it) }
            return (4..10).map { bucket ->
                bucket.toString() to all.count { Math.round(it) == bucket }
            }
        }

    fun hoursFor(absence: Absence): Int =
        absenceHoursById[absence.id] ?: AbsenceRules.hoursOf(absence)

    val sortedSubjectsForOverview: List<SubjectWithGrades>
        get() {
            val active = subjects.filter { it.entries.isNotEmpty() || sim[it.lessonId].orEmpty().isNotEmpty() }
            return when (subjectSort) {
                GradeSubjectSort.ALPHABETICAL -> active.sortedBy { it.subjectShort.lowercase() }
                GradeSubjectSort.BEST_FIRST -> active.sortedWith(
                    compareByDescending<SubjectWithGrades> { averageOf(it) }
                        .thenBy { it.subjectShort.lowercase() }
                )
                GradeSubjectSort.WORST_FIRST -> active.sortedWith(
                    compareBy<SubjectWithGrades> { averageOf(it) }
                        .thenBy { it.subjectShort.lowercase() }
                )
            }
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class GradesViewModel @Inject constructor(
    private val repository: GradesRepository,
    private val timetableRepository: TimetableRepository,
    private val sessionManager: SessionManager,
    private val dataStore: DataStoreManager,
    private val cache: DataCache,
    private val fileHelper: BoardFileHelper
) : ViewModel() {

    private val _uiState = MutableStateFlow(GradesUiState())
    val uiState: StateFlow<GradesUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<GradesScreenEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<GradesScreenEvent> = _events.asSharedFlow()

    @Volatile private var currentTimegrid: List<TimegridSlot> = emptyList()
    @Volatile private var cachedMeta: AbsenceMeta? = null
    private val lessonsByDate = mutableMapOf<LocalDate, List<Lesson>>()
    private val loadedTimetableDates = mutableSetOf<LocalDate>()
    private val attemptedAbsenceDates = mutableSetOf<LocalDate>()
    private val absenceTimetableMutex = Mutex()
    @Volatile private var rawAbsences: List<Absence>? = null

    private val absencePageMetaKey = "absences_page_meta"

    init {
        // Immediate cached data (no spinner, no flicker)
        cache.get<List<SubjectWithGrades>>(CacheKeys.grades(null))?.let { list ->
            _uiState.update { it.copy(isLoadingGrades = false, subjects = list) }
        }
        cache.get<List<SchoolYearOption>>(CacheKeys.YEARS)?.let { years ->
            _uiState.update { it.copy(schoolYears = years) }
        }
        cache.get<List<Lesson>>(CacheKeys.TIMETABLE)?.let { lessons ->
            mergeLessons(lessons, markWeekCoverage = true)
        }
        cache.get<Pair<Boolean, List<AbsenceReasonOption>>>(absencePageMetaKey)?.let { (canCreate, reasons) ->
            _uiState.update { it.copy(showCreateAbsence = canCreate, absenceReasons = reasons) }
        }
        cache.get<List<Absence>>(CacheKeys.ABSENCES)?.let { list ->
            rawAbsences = list
            recomputeAbsenceMetrics()
            ensureTimetableForAbsences(list)
        }

        // Load persisted timetable & timegrid cache immediately, and ensure timegrid is fetched
        viewModelScope.launch {
            val cachedGrid = timetableRepository.getCachedTimegridSlots()
            if (cachedGrid.isNotEmpty()) {
                currentTimegrid = cachedGrid
                recomputeTimetableAndAbsenceMetrics()
            }
            if (lessonsByDate.isEmpty()) {
                val cachedLessons = timetableRepository.getCachedLessons().values.flatten()
                if (cachedLessons.isNotEmpty()) {
                    mergeLessons(cachedLessons, markWeekCoverage = false)
                    recomputeTimetableAndAbsenceMetrics()
                }
            }
            if (cachedGrid.isEmpty()) {
                runCatching { timetableRepository.fetchTimegridSlots() }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { grid ->
                        currentTimegrid = grid
                        recomputeTimetableAndAbsenceMetrics()
                    }
            }
        }

        // Observe live timegrid updates
        viewModelScope.launch {
            timetableRepository.timegridFlow.collect { grid ->
                if (grid.isNotEmpty()) {
                    currentTimegrid = grid
                    recomputeTimetableAndAbsenceMetrics()
                }
            }
        }

        // Observe live timetable updates
        viewModelScope.launch {
            cache.flow<List<Lesson>>(CacheKeys.TIMETABLE).collect { lessons ->
                if (lessons != null) {
                    mergeLessons(lessons, markWeekCoverage = true)
                    recomputeTimetableAndAbsenceMetrics()
                }
            }
        }

        // Follow the grades cache
        viewModelScope.launch {
            _uiState.map { it.selectedYearId }.distinctUntilChanged()
                .flatMapLatest { id -> cache.flow<List<SubjectWithGrades>>(CacheKeys.grades(id)) }
                .collect { list ->
                    if (list != null) _uiState.update {
                        it.copy(
                            isLoadingGrades = false,
                            isRefreshingGrades = false,
                            subjects = list,
                            gradesError = null
                        )
                    }
                }
        }
        viewModelScope.launch {
            cache.flow<List<Absence>>(CacheKeys.ABSENCES).collect { list ->
                if (list != null) {
                    rawAbsences = list
                    recomputeAbsenceMetrics()
                    ensureTimetableForAbsences(list)
                }
            }
        }
        viewModelScope.launch {
            cache.flow<List<SchoolYearOption>>(CacheKeys.YEARS).collect { years ->
                if (years != null) _uiState.update { it.copy(schoolYears = years) }
            }
        }

        // If session renewed after returning from background, retry any errored section once
        viewModelScope.launch {
            sessionManager.sessionRenewed.collect {
                if (!_uiState.value.isLoadingGrades && _uiState.value.gradesError != null) {
                    loadGradesInternal(force = true)
                }
                if (!_uiState.value.isLoadingAbsences && _uiState.value.absencesError != null) {
                    loadAbsencesInternal(force = true)
                }
            }
        }

        viewModelScope.launch {
            dataStore.gradeSubjectSort.collect { sort ->
                _uiState.update { it.copy(subjectSort = sort) }
            }
        }

        loadGradesInternal(force = false)
        loadAbsencesInternal(force = false)
        if (lessonsByDate.isEmpty()) {
            viewModelScope.launch {
                cache.load(CacheKeys.TIMETABLE, CacheKeys.TIMETABLE_MAX_AGE_MS, false) {
                    timetableRepository.prefetchMultipleWeeks()
                }
            }
        }
    }

    fun setTab(tab: GradesTab) = _uiState.update { it.copy(activeTab = tab) }
    fun setStatsTab(tab: StatsTab) = _uiState.update { it.copy(activeStatsTab = tab) }
    fun setAbsenceViewMode(mode: AbsenceViewMode) = _uiState.update { it.copy(absenceViewMode = mode) }
    fun setAbsenceFilter(filter: AbsenceFilter) = _uiState.update { it.copy(absenceFilter = filter) }

    fun setSubjectSort(sort: GradeSubjectSort) {
        _uiState.update { it.copy(subjectSort = sort) }
        viewModelScope.launch {
            dataStore.setGradeSubjectSort(sort)
        }
    }

    fun selectYear(yearId: Int?) {
        val cached = cache.get<List<SubjectWithGrades>>(CacheKeys.grades(yearId))
        _uiState.update {
            it.copy(
                selectedYearId = yearId,
                subjects = cached ?: emptyList(),
                isLoadingGrades = cached == null,
                gradesError = null,
                sim = emptyMap(),
                detailLessonId = null,
                expanded = emptySet()
            )
        }
        loadGradesInternal(force = false)
    }

    fun loadGrades() = loadGradesInternal(force = true)
    fun loadAbsences() {
        attemptedAbsenceDates.clear()
        loadAbsencesInternal(force = true)
    }

    private fun loadGradesInternal(force: Boolean) {
        viewModelScope.launch {
            val yearId = _uiState.value.selectedYearId
            val key = CacheKeys.grades(yearId)
            val hadData = cache.get<List<SubjectWithGrades>>(key) != null ||
                _uiState.value.subjects.isNotEmpty()
            if (force) {
                _uiState.update {
                    it.copy(
                        isRefreshingGrades = true,
                        isLoadingGrades = !hadData && it.gradesError == null,
                        gradesError = if (hadData) null else it.gradesError
                    )
                }
            } else if (!hadData) {
                _uiState.update { it.copy(isLoadingGrades = true, gradesError = null) }
            }

            val r = cache.load(key, CacheKeys.MAX_AGE_MS, force) {
                repository.getSubjectGrades(yearId)
            }
            if (r is NetworkResult.Error) {
                _uiState.update {
                    it.copy(
                        isLoadingGrades = false,
                        isRefreshingGrades = false,
                        gradesError = if (hadData) null else r.message
                    )
                }
            } else {
                _uiState.update {
                    it.copy(isLoadingGrades = false, isRefreshingGrades = false, gradesError = null)
                }
            }

            if (cache.get<List<SchoolYearOption>>(CacheKeys.YEARS) == null) {
                cache.load(CacheKeys.YEARS, CacheKeys.MAX_AGE_MS, false) { repository.availableYearsResult() }
            }
        }
    }

    private fun loadAbsencesInternal(force: Boolean) {
        viewModelScope.launch {
            val hadData = cache.get<List<Absence>>(CacheKeys.ABSENCES) != null ||
                rawAbsences != null
            if (force) {
                _uiState.update {
                    it.copy(
                        isRefreshingAbsences = true,
                        isLoadingAbsences = !hadData && it.absencesError == null,
                        absencesError = if (hadData) null else it.absencesError
                    )
                }
            } else if (!hadData) {
                _uiState.update { it.copy(isLoadingAbsences = true, absencesError = null) }
            }

            if (currentTimegrid.isEmpty() || force) {
                runCatching { timetableRepository.fetchTimegridSlots(forceRefresh = force) }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { currentTimegrid = it }
            }

            val needMeta = cache.get<Pair<Boolean, List<AbsenceReasonOption>>>(absencePageMetaKey) == null
            val r: NetworkResult<List<Absence>> = if (force || needMeta || !hadData) {
                val pageRes = repository.getAbsencesPage()
                when (pageRes) {
                    is NetworkResult.Success -> {
                        val page = pageRes.data
                        cache.put(absencePageMetaKey, page.showCreateAbsence to page.reasons)
                        cache.put(CacheKeys.ABSENCES, page.absences)
                        _uiState.update { state ->
                            state.copy(
                                showCreateAbsence = page.showCreateAbsence,
                                absenceReasons = if (page.reasons.isNotEmpty()) page.reasons else state.absenceReasons
                            )
                        }
                        NetworkResult.Success(page.absences)
                    }
                    is NetworkResult.Error -> pageRes
                    is NetworkResult.Loading -> NetworkResult.Loading
                }
            } else {
                cache.load(CacheKeys.ABSENCES, CacheKeys.MAX_AGE_MS, false) {
                    repository.getAbsences()
                }
            }

            if (r is NetworkResult.Error) {
                _uiState.update {
                    it.copy(
                        isLoadingAbsences = false,
                        isRefreshingAbsences = false,
                        absencesError = if (hadData) null else r.message
                    )
                }
            } else {
                val list = (r as? NetworkResult.Success)?.data
                if (list != null) {
                    rawAbsences = list
                    recomputeAbsenceMetrics()
                    ensureTimetableForAbsences(list, forceRefetch = force)
                    launch {
                        val subjects = repository.getSentExcuseSubjects()
                        if (subjects.isNotEmpty()) {
                            _uiState.update { it.copy(sentExcuseSubjects = subjects) }
                        }
                    }
                } else {
                    _uiState.update { it.copy(isLoadingAbsences = false, isRefreshingAbsences = false) }
                }
            }
        }
    }

    private fun mergeLessons(lessons: List<Lesson>, markWeekCoverage: Boolean) {
        synchronized(lessonsByDate) {
            lessons.groupBy { it.date }.forEach { (date, dayLessons) ->
                lessonsByDate[date] = dayLessons
                loadedTimetableDates.add(date)
            }
            if (markWeekCoverage && lessons.isNotEmpty()) {
                lessons.map { it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
                    .distinct()
                    .forEach { monday ->
                        for (offset in 0L..6L) {
                            loadedTimetableDates.add(monday.plusDays(offset))
                        }
                    }
            }
        }
    }

    private fun snapshotAllLessons(): Pair<List<Lesson>, Set<LocalDate>> = synchronized(lessonsByDate) {
        lessonsByDate.values.flatten() to loadedTimetableDates.toSet()
    }

    private fun ensureTimetableForAbsences(absences: List<Absence>, forceRefetch: Boolean = false) {
        if (absences.isEmpty()) return
        viewModelScope.launch {
            absenceTimetableMutex.withLock {
                val missingDates = synchronized(lessonsByDate) {
                    absences.map { it.date }
                        .distinct()
                        .filter { date ->
                            if (forceRefetch) date !in attemptedAbsenceDates
                            else date !in loadedTimetableDates && date !in attemptedAbsenceDates
                        }
                }
                if (missingDates.isEmpty()) return@withLock

                attemptedAbsenceDates.addAll(missingDates)
                _uiState.update { it.copy(isResolvingAbsenceTimetable = true) }
                try {
                    val res = timetableRepository.getLessonsForDates(missingDates)
                    if (res is NetworkResult.Success) {
                        synchronized(lessonsByDate) {
                            res.data.forEach { (date, list) ->
                                lessonsByDate[date] = list
                                loadedTimetableDates.add(date)
                            }
                        }
                        recomputeTimetableAndAbsenceMetrics()
                    }
                } finally {
                    _uiState.update { it.copy(isResolvingAbsenceTimetable = false) }
                }
            }
        }
    }

    private fun recomputeTimetableAndAbsenceMetrics() {
        val (allLessons, _) = snapshotAllLessons()
        val weekly = estimateWeeklyHours(allLessons, currentTimegrid)
        _uiState.update {
            it.copy(
                weeklyHours = if (weekly > 0) weekly else it.weeklyHours,
                usesTimegrid = currentTimegrid.isNotEmpty()
            )
        }
        if (rawAbsences != null) {
            recomputeAbsenceMetrics()
        }
    }

    private fun recomputeAbsenceMetrics() {
        val list = rawAbsences ?: return
        val grid = currentTimegrid
        val (lessons, loadedDates) = snapshotAllLessons()

        val breakdowns = list.map { absence ->
            TimegridHourCalculator.analyzeAbsence(
                absence = absence,
                timegrid = grid,
                timetableLessons = lessons,
                timetableLoadedForDate = absence.date in loadedDates
            )
        }
        val hoursMap = breakdowns.associate { it.absence.id to it.countedHours }
        val dayGroups = TimegridHourCalculator.groupBreakdownsByDay(breakdowns)
        val subjectSummaries = TimegridHourCalculator.summarizeBySubject(breakdowns)

        val stats = AbsenceStatistics(
            totalHours = breakdowns.sumOf { it.countedHours },
            excusedHours = breakdowns.filter { it.absence.isExcused }.sumOf { it.countedHours },
            unexcusedHours = breakdowns.filter { !it.absence.isExcused }.sumOf { it.countedHours },
            absencesBySubject = subjectSummaries.associate { it.subjectShort to it.totalHours }
        )
        val weekly = estimateWeeklyHours(lessons, grid)
        _uiState.update {
            it.copy(
                isLoadingAbsences = false,
                isRefreshingAbsences = false,
                absences = list,
                absenceBreakdowns = breakdowns,
                absenceDayGroups = dayGroups,
                absenceSubjectSummaries = subjectSummaries,
                absenceHoursById = hoursMap,
                absenceStats = stats,
                absencesError = null,
                usesTimegrid = grid.isNotEmpty(),
                weeklyHours = if (weekly > 0) weekly else it.weeklyHours
            )
        }
    }

    // ── Accordion + detail page ───────────────────────────────────
    fun toggleExpanded(id: Int) = _uiState.update {
        it.copy(expanded = if (id in it.expanded) it.expanded - id else it.expanded + id)
    }

    fun setAllExpanded(open: Boolean) = _uiState.update { s ->
        s.copy(expanded = if (open) s.subjects.map { it.lessonId }.toSet() else emptySet())
    }

    fun openDetail(id: Int) = _uiState.update { it.copy(detailLessonId = id) }
    fun closeDetail() = _uiState.update { it.copy(detailLessonId = null) }

    // ── Simulation ────────────────────────────────────────────────
    fun addSimGrade(lessonId: Int, text: String): Boolean {
        val value = parseGrade(text) ?: return false
        val grade = SimGrade(label = text.trim().replace(',', '.'), value = value)
        _uiState.update { it.copy(sim = it.sim + (lessonId to (it.sim[lessonId].orEmpty() + grade))) }
        return true
    }

    fun removeSimGrade(lessonId: Int, index: Int) {
        _uiState.update { s ->
            val list = s.sim[lessonId].orEmpty().filterIndexed { i, _ -> i != index }
            s.copy(sim = if (list.isEmpty()) s.sim - lessonId else s.sim + (lessonId to list))
        }
    }

    fun resetSim() = _uiState.update { it.copy(sim = emptyMap()) }

    // ── Absence Management (Create / Edit / Delete / Excuse / PDF) ──

    fun clearActionMessage() = _uiState.update { it.copy(absenceActionMessage = null) }

    fun openCreateAbsence() {
        viewModelScope.launch {
            _uiState.update { it.copy(absenceActionBusy = true) }
            val meta = cachedMeta ?: when (val res = repository.getAbsencesMeta()) {
                is NetworkResult.Success -> res.data.also { cachedMeta = it }
                else -> null
            }
            val mergedReasons = (meta?.reasons.orEmpty() + _uiState.value.absenceReasons)
                .distinctBy { it.id }
            if (mergedReasons.isNotEmpty()) {
                _uiState.update { it.copy(absenceReasons = mergedReasons) }
            }
            val defaultDate = meta?.defaultDate ?: LocalDate.now()
            val defaultStart = meta?.defaultStartTime ?: LocalTime.of(8, 0)
            val defaultEnd = meta?.defaultEndTime?.takeIf { it.isAfter(defaultStart) }
                ?: defaultStart.plusHours(5).let { if (it.isBefore(defaultStart)) LocalTime.of(23, 59) else it }
            val defaultReasonId = meta?.defaultReasonId ?: mergedReasons.firstOrNull()?.id

            _uiState.update {
                it.copy(
                    absenceActionBusy = false,
                    editorState = AbsenceEditorState(
                        editAbsenceId = null,
                        startDate = defaultDate,
                        startTime = defaultStart,
                        endDate = defaultDate,
                        endTime = defaultEnd,
                        reasonId = defaultReasonId,
                        text = ""
                    )
                )
            }
        }
    }

    fun openEditAbsence(absence: Absence) {
        viewModelScope.launch {
            _uiState.update { it.copy(absenceActionBusy = true) }
            when (val res = repository.getAbsenceDetail(absence.id)) {
                is NetworkResult.Success -> {
                    val d = res.data
                    if (!d.canEdit) {
                        _uiState.update {
                            it.copy(
                                absenceActionBusy = false,
                                absenceActionMessage = "Diese Abwesenheit kann nicht mehr direkt bearbeitet werden."
                            )
                        }
                        return@launch
                    }
                    if (_uiState.value.absenceReasons.isEmpty()) {
                        (repository.getAbsencesMeta() as? NetworkResult.Success)?.data?.let { meta ->
                            cachedMeta = meta
                            _uiState.update { it.copy(absenceReasons = meta.reasons) }
                        }
                    }
                    _uiState.update {
                        it.copy(
                            absenceActionBusy = false,
                            editorState = AbsenceEditorState(
                                editAbsenceId = d.id,
                                startDate = d.startDate,
                                startTime = d.startTime,
                                endDate = d.endDate,
                                endTime = d.endTime,
                                reasonId = d.reasonId ?: absence.reasonId.takeIf { id -> id > 0 },
                                text = d.text
                            )
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(absenceActionBusy = false, absenceActionMessage = res.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun updateEditor(transform: (AbsenceEditorState) -> AbsenceEditorState) {
        _uiState.update { state ->
            val current = state.editorState ?: return@update state
            state.copy(editorState = transform(current).copy(error = null))
        }
    }

    fun dismissEditor() {
        _uiState.update { it.copy(editorState = null) }
    }

    fun saveEditor() {
        val form = _uiState.value.editorState ?: return
        if (form.isSaving) return
        if (form.endDate.isBefore(form.startDate) ||
            (form.endDate == form.startDate && !form.endTime.isAfter(form.startTime))
        ) {
            _uiState.update {
                it.copy(editorState = form.copy(error = "Das Ende muss nach dem Beginn liegen."))
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(editorState = form.copy(isSaving = true, error = null)) }
            val result = if (form.editAbsenceId == null) {
                repository.createSelfAbsence(
                    startDate = form.startDate,
                    startTime = form.startTime,
                    endDate = form.endDate,
                    endTime = form.endTime,
                    text = form.text,
                    reasonId = form.reasonId
                )
            } else {
                repository.editAbsence(
                    absenceId = form.editAbsenceId,
                    text = form.text,
                    reasonId = form.reasonId
                )
            }
            when (result) {
                is NetworkResult.Success -> {
                    val msg = if (form.editAbsenceId == null) "Abwesenheit gemeldet." else "Abwesenheit aktualisiert."
                    _uiState.update { it.copy(editorState = null, absenceActionMessage = msg) }
                    loadAbsences()
                }
                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(editorState = form.copy(isSaving = false, error = result.message))
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun requestDeleteAbsence(absence: Absence) {
        _uiState.update { it.copy(deleteConfirmTarget = absence) }
    }

    fun dismissDeleteConfirm() {
        _uiState.update { it.copy(deleteConfirmTarget = null) }
    }

    fun confirmDeleteAbsence() {
        val target = _uiState.value.deleteConfirmTarget ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(deleteConfirmTarget = null, absenceActionBusy = true) }
            when (val res = repository.deleteAbsences(listOf(target.id))) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(absenceActionBusy = false, absenceActionMessage = "Abwesenheit gelöscht.")
                    }
                    loadAbsences()
                }
                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(absenceActionBusy = false, absenceActionMessage = res.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun openExcuseDialog(absence: Absence) {
        viewModelScope.launch {
            _uiState.update { it.copy(absenceActionBusy = true) }
            when (val recRes = repository.loadExcuseRecipientSuggestions()) {
                is NetworkResult.Success -> {
                    val (persons, suggestedId) = recRes.data
                    if (persons.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                absenceActionBusy = false,
                                absenceActionMessage = "Keine Empfänger verfügbar. Bitte ggf. direkt bearbeiten."
                            )
                        }
                        return@launch
                    }
                    _uiState.update {
                        it.copy(
                            absenceActionBusy = false,
                            excuseState = ExcuseMessageState(
                                absence = absence,
                                recipients = persons,
                                selectedRecipientId = suggestedId ?: persons.firstOrNull()?.userId,
                                reasonText = absence.reason.ifBlank { "Krankheit" },
                                note = ""
                            )
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _uiState.update { it.copy(absenceActionBusy = false) }
                    if (recRes.code == 403) {
                        // Fallback: check if direct edit is permitted on this server
                        val detail = repository.getAbsenceDetail(absence.id)
                        if (detail is NetworkResult.Success && detail.data.canEdit) {
                            openEditAbsence(absence)
                        } else {
                            _uiState.update {
                                it.copy(absenceActionMessage = recRes.message)
                            }
                        }
                    } else {
                        _uiState.update { it.copy(absenceActionMessage = recRes.message) }
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun updateExcuse(transform: (ExcuseMessageState) -> ExcuseMessageState) {
        _uiState.update { state ->
            val current = state.excuseState ?: return@update state
            state.copy(excuseState = transform(current).copy(error = null))
        }
    }

    fun dismissExcuse() {
        _uiState.update { it.copy(excuseState = null) }
    }

    fun sendExcuseMessage() {
        val form = _uiState.value.excuseState ?: return
        if (form.isSending) return
        val recipientId = form.selectedRecipientId
        if (recipientId == null) {
            _uiState.update {
                it.copy(excuseState = form.copy(error = "Bitte eine Lehrkraft als Empfänger wählen."))
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(excuseState = form.copy(isSending = true, error = null)) }
            when (
                val res = repository.sendExcuseMessage(
                    absence = form.absence,
                    recipientPersonId = recipientId,
                    reasonText = form.reasonText,
                    note = form.note
                )
            ) {
                is NetworkResult.Success -> {
                    val dateStr = form.absence.date.format(
                        DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)
                    )
                    _uiState.update {
                        it.copy(
                            excuseState = null,
                            absenceActionMessage = "Entschuldigung per Nachricht gesendet.",
                            sentExcuseSubjects = (it.sentExcuseSubjects + "Entschuldigung ($dateStr)").distinct()
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(excuseState = form.copy(isSending = false, error = res.message))
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun downloadExcusePdf() {
        val absences = _uiState.value.filteredBreakdowns.map { it.absence }
            .ifEmpty { _uiState.value.absences }
        if (absences.isEmpty()) {
            _uiState.update { it.copy(absenceActionMessage = "Keine Fehlstunden für PDF vorhanden.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(absenceActionBusy = true) }
            when (val res = repository.downloadExcusePdf(absences)) {
                is NetworkResult.Success -> {
                    _uiState.update { it.copy(absenceActionBusy = false) }
                    _events.emit(GradesScreenEvent.OpenPdfPreview(res.data))
                }
                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(absenceActionBusy = false, absenceActionMessage = res.message)
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    fun openPdfExternally(file: File) {
        _events.tryEmit(GradesScreenEvent.OpenExternalPdf(file))
    }

    fun savePdfToDownloads(file: File) {
        val err = fileHelper.saveToDownloads(file, file.name, "application/pdf")
        _uiState.update {
            it.copy(absenceActionMessage = err ?: "PDF in Downloads/MyUntis gespeichert.")
        }
    }
}