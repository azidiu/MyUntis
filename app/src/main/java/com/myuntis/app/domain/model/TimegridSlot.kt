package com.myuntis.app.domain.model

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * One period slot in the school's WebUntis timegrid.
 * [dayOfWeek] follows java.time.DayOfWeek.value (1 = Monday .. 7 = Sunday).
 */
data class TimegridSlot(
    val dayOfWeek: Int,
    val name: String,
    val startTime: LocalTime,
    val endTime: LocalTime
)

object TimegridHourCalculator {

    const val FALLBACK_LESSON_MINUTES = 50L
    private const val MIN_OVERLAP_MINUTES = 5L

    fun slotsForDay(dayOfWeek: DayOfWeek, timegrid: List<TimegridSlot>): List<TimegridSlot> {
        if (timegrid.isEmpty()) return emptyList()
        val exact = timegrid.filter { it.dayOfWeek == dayOfWeek.value }.sortedBy { it.startTime }
        if (exact.isNotEmpty()) return exact

        // Fallback to the primary weekday grid (Monday first, or whichever day has the most units)
        val monday = timegrid.filter { it.dayOfWeek == DayOfWeek.MONDAY.value }.sortedBy { it.startTime }
        if (monday.isNotEmpty()) return monday

        return timegrid.groupBy { it.dayOfWeek }
            .maxByOrNull { it.value.size }
            ?.value
            ?.sortedBy { it.startTime }
            .orEmpty()
    }

    fun overlapMinutes(
        start1: LocalTime,
        end1: LocalTime,
        start2: LocalTime,
        end2: LocalTime
    ): Long {
        if (end1 <= start1 || end2 <= start2) return 0L
        val start = if (start1 > start2) start1 else start2
        val end = if (end1 < end2) end1 else end2
        return maxOf(0L, Duration.between(start, end).toMinutes())
    }

    /**
     * Analyzes [absence] against the real [timetableLessons] on [absence.date] and the
     * school's WebUntis [timegrid] (with 50-min fallback), skipping cancelled ("Entfällt")
     * lessons while counting substitutions, room changes, and subject swaps.
     */
    fun analyzeAbsence(
        absence: Absence,
        timegrid: List<TimegridSlot>,
        timetableLessons: List<Lesson>,
        timetableLoadedForDate: Boolean = false
    ): AbsenceBreakdown {
        val daySlots = slotsForDay(absence.date.dayOfWeek, timegrid)
        val usesTimegrid = daySlots.isNotEmpty()

        if (absence.endTime <= absence.startTime) {
            return AbsenceBreakdown(absence, 0, emptyList(), usesTimetable = false, usesTimegrid = usesTimegrid)
        }

        fun slotIndicesForInterval(start: LocalTime, end: LocalTime): Set<Int> {
            if (daySlots.isEmpty() || end <= start) return emptySet()
            val primary = daySlots.indices.filter { idx ->
                val s = daySlots[idx]
                overlapMinutes(start, end, s.startTime, s.endTime) >= MIN_OVERLAP_MINUTES
            }.toSet()
            if (primary.isNotEmpty()) return primary
            return daySlots.indices.filter { idx ->
                val s = daySlots[idx]
                overlapMinutes(start, end, s.startTime, s.endTime) > 0L
            }.toSet()
        }

        fun hoursForInterval(start: LocalTime, end: LocalTime): Int {
            if (end <= start) return 0
            val slots = slotIndicesForInterval(start, end)
            if (slots.isNotEmpty()) return slots.size
            val minutes = Duration.between(start, end).toMinutes()
            return if (minutes <= 0L) 0 else maxOf(1, Math.round(minutes / FALLBACK_LESSON_MINUTES.toFloat()))
        }

        val lessonsOnDate = timetableLessons
            .filter {
                it.date == absence.date &&
                    it.lessonType != LessonType.BREAK_SUPERVISION &&
                    it.lessonType != LessonType.OFFICE_HOUR
            }
            .sortedBy { it.startTime }

        val overlappingRaw = lessonsOnDate.filter {
            overlapMinutes(absence.startTime, absence.endTime, it.startTime, it.endTime) >= MIN_OVERLAP_MINUTES
        }.ifEmpty {
            lessonsOnDate.filter {
                overlapMinutes(absence.startTime, absence.endTime, it.startTime, it.endTime) > 0L
            }
        }

        // Prefer teaching subjects over EVT placeholders if both exist in the same slot
        val overlappingLessons = overlappingRaw.filter { lesson ->
            if (lesson.subject.shortName != "EVT") true
            else overlappingRaw.none { other ->
                other.subject.shortName != "EVT" &&
                    overlapMinutes(lesson.startTime, lesson.endTime, other.startTime, other.endTime) >= MIN_OVERLAP_MINUTES
            }
        }

        if (overlappingLessons.isNotEmpty()) {
            val activeLessons = overlappingLessons.filter { !it.isCancelled }
            // Hide a cancelled stub if an active replacement lesson covers the same time
            val displayLessons = overlappingLessons.filter { lesson ->
                if (!lesson.isCancelled) true
                else activeLessons.none { repl ->
                    overlapMinutes(lesson.startTime, lesson.endTime, repl.startTime, repl.endTime) >= MIN_OVERLAP_MINUTES
                }
            }

            val usedSlots = mutableSetOf<Int>()
            val matchedLessons = mutableListOf<AbsenceLessonBreakdown>()
            val activeIntervals = mutableListOf<Pair<LocalTime, LocalTime>>()

            for (lesson in displayLessons) {
                val short = lesson.subject.shortName.ifBlank { "-" }
                val long = lesson.subject.longName.ifBlank { short }

                if (lesson.isCancelled) {
                    matchedLessons += AbsenceLessonBreakdown(
                        startTime = lesson.startTime,
                        endTime = lesson.endTime,
                        subjectShort = short,
                        subjectLong = long,
                        hours = 0,
                        isCancelled = true,
                        isSubstituted = false
                    )
                } else {
                    val effStart = maxOf(absence.startTime, lesson.startTime)
                    val effEnd = minOf(absence.endTime, lesson.endTime)
                    if (effEnd > effStart) {
                        activeIntervals += (effStart to effEnd)
                        val lessonHours = if (daySlots.isNotEmpty()) {
                            val slots = slotIndicesForInterval(effStart, effEnd)
                            if (slots.isNotEmpty()) {
                                val fresh = slots - usedSlots
                                usedSlots.addAll(slots)
                                fresh.size
                            } else {
                                hoursForInterval(effStart, effEnd)
                            }
                        } else {
                            hoursForInterval(effStart, effEnd)
                        }

                        if (lessonHours > 0 || matchedLessons.none { !it.isCancelled && overlapMinutes(it.startTime, it.endTime, lesson.startTime, lesson.endTime) >= MIN_OVERLAP_MINUTES }) {
                            matchedLessons += AbsenceLessonBreakdown(
                                startTime = lesson.startTime,
                                endTime = lesson.endTime,
                                subjectShort = short,
                                subjectLong = long,
                                hours = lessonHours,
                                isCancelled = false,
                                isSubstituted = lesson.code == LessonCode.IRREGULAR || lesson.code == LessonCode.ADDITIONAL
                            )
                        }
                    }
                }
            }

            val countedHours = when {
                activeIntervals.isEmpty() -> 0
                daySlots.isNotEmpty() && usedSlots.isNotEmpty() -> usedSlots.size
                else -> {
                    val sumLessons = matchedLessons.filter { !it.isCancelled }.sumOf { it.hours }
                    if (sumLessons > 0) sumLessons
                    else maxOf(1, Math.round(mergeIntervalsMinutes(activeIntervals) / FALLBACK_LESSON_MINUTES.toFloat()))
                }
            }

            return AbsenceBreakdown(
                absence = absence,
                countedHours = countedHours,
                matchedLessons = matchedLessons,
                usesTimetable = true,
                usesTimegrid = usesTimegrid
            )
        }

        // No overlapping lessons found
        if (timetableLoadedForDate) {
            // Timetable for this date was loaded (e.g. Sunday, holiday, or free period)
            // → no scheduled lesson was missed, so count 0 hours
            return AbsenceBreakdown(
                absence = absence,
                countedHours = 0,
                matchedLessons = emptyList(),
                usesTimetable = true,
                usesTimegrid = usesTimegrid
            )
        }

        // Sunday without Sunday timegrid slots is never a school day even before timetable loads
        if (absence.date.dayOfWeek == DayOfWeek.SUNDAY &&
            timegrid.none { it.dayOfWeek == DayOfWeek.SUNDAY.value }
        ) {
            return AbsenceBreakdown(
                absence = absence,
                countedHours = 0,
                matchedLessons = emptyList(),
                usesTimetable = true,
                usesTimegrid = usesTimegrid
            )
        }

        // Timetable not loaded for this date → timegrid / 50-min fallback
        return AbsenceBreakdown(
            absence = absence,
            countedHours = hoursForInterval(absence.startTime, absence.endTime),
            matchedLessons = emptyList(),
            usesTimetable = false,
            usesTimegrid = usesTimegrid
        )
    }

    /**
     * Calculates the number of missed school periods for [absence] using:
     * 1. The school's WebUntis [timegrid] when available, otherwise 50-min blocks.
     * 2. Loaded [timetableLessons] on [absence.date] to skip truly cancelled ("Entfällt")
     *    periods while still counting substituted / room-changed / subject-swapped slots.
     */
    fun calculateAbsenceHours(
        absence: Absence,
        timegrid: List<TimegridSlot>,
        timetableLessons: List<Lesson>,
        timetableLoadedForDate: Boolean = false
    ): Int = analyzeAbsence(absence, timegrid, timetableLessons, timetableLoadedForDate).countedHours

    fun groupBreakdownsByDay(breakdowns: List<AbsenceBreakdown>): List<AbsenceDayGroup> {
        return breakdowns
            .groupBy { it.absence.date }
            .entries
            .sortedByDescending { it.key }
            .map { (date, entries) ->
                val sorted = entries.sortedBy { it.absence.startTime }
                AbsenceDayGroup(
                    date = date,
                    countedHours = sorted.sumOf { it.countedHours },
                    excusedHours = sorted.filter { it.absence.isExcused }.sumOf { it.countedHours },
                    unexcusedHours = sorted.filter { !it.absence.isExcused }.sumOf { it.countedHours },
                    entries = sorted
                )
            }
    }

    fun summarizeBySubject(breakdowns: List<AbsenceBreakdown>): List<AbsenceSubjectSummary> {
        data class Acc(
            var longName: String,
            var total: Int = 0,
            var excused: Int = 0,
            var unexcused: Int = 0,
            val occurrences: MutableList<AbsenceSubjectOccurrence> = mutableListOf()
        )

        val map = mutableMapOf<String, Acc>()

        for (b in breakdowns) {
            val activeLessons = b.matchedLessons.filter { !it.isCancelled && it.hours > 0 }
            if (activeLessons.isNotEmpty()) {
                for (lesson in activeLessons) {
                    val acc = map.getOrPut(lesson.subjectShort) { Acc(lesson.subjectLong) }
                    if (lesson.subjectLong.length > acc.longName.length) {
                        acc.longName = lesson.subjectLong
                    }
                    acc.total += lesson.hours
                    if (b.absence.isExcused) acc.excused += lesson.hours else acc.unexcused += lesson.hours
                    acc.occurrences += AbsenceSubjectOccurrence(
                        date = b.absence.date,
                        startTime = lesson.startTime,
                        endTime = lesson.endTime,
                        hours = lesson.hours,
                        isExcused = b.absence.isExcused,
                        reason = b.absence.reason,
                        isSubstituted = lesson.isSubstituted
                    )
                }
            } else if (b.countedHours > 0) {
                val fallbackName = b.absence.subjectName.ifBlank { "Ohne Fachzuordnung" }
                val acc = map.getOrPut(fallbackName) { Acc(fallbackName) }
                acc.total += b.countedHours
                if (b.absence.isExcused) acc.excused += b.countedHours else acc.unexcused += b.countedHours
                acc.occurrences += AbsenceSubjectOccurrence(
                    date = b.absence.date,
                    startTime = b.absence.startTime,
                    endTime = b.absence.endTime,
                    hours = b.countedHours,
                    isExcused = b.absence.isExcused,
                    reason = b.absence.reason,
                    isSubstituted = false
                )
            }
        }

        return map.entries
            .map { (short, acc) ->
                AbsenceSubjectSummary(
                    subjectShort = short,
                    subjectLong = acc.longName,
                    totalHours = acc.total,
                    excusedHours = acc.excused,
                    unexcusedHours = acc.unexcused,
                    occurrences = acc.occurrences.sortedWith(compareByDescending<AbsenceSubjectOccurrence> { it.date }.thenBy { it.startTime })
                )
            }
            .sortedWith(compareByDescending<AbsenceSubjectSummary> { it.totalHours }.thenBy { it.subjectShort })
    }

    /**
     * Estimates typical weekly teaching hours from loaded [lessons] using [timegrid]
     * (with 50-min fallback), skipping cancelled ("Entfällt") lessons and events.
     */
    fun estimateWeeklyHours(
        lessons: List<Lesson>,
        timegrid: List<TimegridSlot>
    ): Int {
        val activeLessons = lessons.filter { !it.isCancelled && it.subject.shortName != "EVT" }
        if (activeLessons.isEmpty()) return 0

        val weeklyTotals = activeLessons
            .groupBy { it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
            .map { (_, weekLessons) ->
                weekLessons.groupBy { it.date }.entries.sumOf { (date, dayLessons) ->
                    val daySlots = slotsForDay(date.dayOfWeek, timegrid)
                    if (daySlots.isNotEmpty()) {
                        val coveredSlots = daySlots.count { slot ->
                            dayLessons.any {
                                overlapMinutes(slot.startTime, slot.endTime, it.startTime, it.endTime) >= MIN_OVERLAP_MINUTES
                            }
                        }
                        if (coveredSlots > 0) coveredSlots
                        else fallbackHoursForDay(dayLessons)
                    } else {
                        fallbackHoursForDay(dayLessons)
                    }
                }
            }
            .filter { it > 0 }
            .sorted()

        return if (weeklyTotals.isEmpty()) 0 else weeklyTotals[weeklyTotals.size / 2]
    }

    private fun fallbackHoursForDay(dayLessons: List<Lesson>): Int {
        val totalMinutes = mergeIntervalsMinutes(dayLessons.map { it.startTime to it.endTime })
        return if (totalMinutes <= 0L) 0 else maxOf(1, Math.round(totalMinutes / FALLBACK_LESSON_MINUTES.toFloat()))
    }

    private fun mergeIntervalsMinutes(intervals: List<Pair<LocalTime, LocalTime>>): Long {
        if (intervals.isEmpty()) return 0L
        val sorted = intervals.filter { it.second > it.first }.sortedBy { it.first }
        if (sorted.isEmpty()) return 0L

        var total = 0L
        var curStart = sorted[0].first
        var curEnd = sorted[0].second

        for (i in 1 until sorted.size) {
            val (nextStart, nextEnd) = sorted[i]
            if (nextStart <= curEnd) {
                if (nextEnd > curEnd) curEnd = nextEnd
            } else {
                total += Duration.between(curStart, curEnd).toMinutes()
                curStart = nextStart
                curEnd = nextEnd
            }
        }
        total += Duration.between(curStart, curEnd).toMinutes()
        return total
    }

    fun currentSchoolYearStartYear(today: LocalDate = LocalDate.now()): Int =
        if (today.monthValue >= 9) today.year else today.year - 1
}
