package com.myuntis.app.ui.screens.grades

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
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
import com.myuntis.app.domain.model.AbsenceStatistics
import com.myuntis.app.domain.model.AbsenceSubjectSummary
import com.myuntis.app.domain.model.GradeSubjectSort
import com.myuntis.app.domain.model.Lesson
import com.myuntis.app.domain.model.SubjectWithGrades
import com.myuntis.app.domain.model.TimegridHourCalculator
import com.myuntis.app.domain.model.TimegridSlot
import dagger.hilt.android.lifecycle.HiltViewModel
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
    val subjectSort: GradeSubjectSort = GradeSubjectSort.ALPHABETICAL
) {
    val hasSim: Boolean get() = sim.values.any { it.isNotEmpty() }
    val simCount: Int get() = sim.values.sumOf { it.size }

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
    private val cache: DataCache
) : ViewModel() {

    private val _uiState = MutableStateFlow(GradesUiState())
    val uiState: StateFlow<GradesUiState> = _uiState.asStateFlow()

    @Volatile private var currentTimegrid: List<TimegridSlot> = emptyList()
    private val lessonsByDate = mutableMapOf<LocalDate, List<Lesson>>()
    private val loadedTimetableDates = mutableSetOf<LocalDate>()
    private val attemptedAbsenceDates = mutableSetOf<LocalDate>()
    private val absenceTimetableMutex = Mutex()
    @Volatile private var rawAbsences: List<Absence>? = null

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

            val r = cache.load(CacheKeys.ABSENCES, CacheKeys.MAX_AGE_MS, force) {
                repository.getAbsences()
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
}