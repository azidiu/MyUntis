package com.myuntis.app

import com.myuntis.app.data.network.mapper.toLesson
import com.myuntis.app.data.network.model.RestDuration
import com.myuntis.app.data.network.model.RestGridEntry
import com.myuntis.app.data.network.model.RestPositionEntity
import com.myuntis.app.data.network.model.RestPositionItem
import com.myuntis.app.domain.model.Absence
import com.myuntis.app.domain.model.Lesson
import com.myuntis.app.domain.model.LessonCode
import com.myuntis.app.domain.model.Subject
import com.myuntis.app.domain.model.TimegridHourCalculator
import com.myuntis.app.domain.model.TimegridSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class TimegridAbsenceCalculatorTest {

    // Standard 50-minute Austrian/German Untis grid (periods 1..7 on Monday)
    private val mondayGrid = listOf(
        TimegridSlot(DayOfWeek.MONDAY.value, "1", LocalTime.of(7, 50), LocalTime.of(8, 40)),
        TimegridSlot(DayOfWeek.MONDAY.value, "2", LocalTime.of(8, 40), LocalTime.of(9, 30)),
        TimegridSlot(DayOfWeek.MONDAY.value, "3", LocalTime.of(9, 45), LocalTime.of(10, 35)),
        TimegridSlot(DayOfWeek.MONDAY.value, "4", LocalTime.of(10, 35), LocalTime.of(11, 25)),
        TimegridSlot(DayOfWeek.MONDAY.value, "5", LocalTime.of(11, 25), LocalTime.of(12, 15)),
        TimegridSlot(DayOfWeek.MONDAY.value, "6", LocalTime.of(12, 15), LocalTime.of(13, 5)),
        TimegridSlot(DayOfWeek.MONDAY.value, "7", LocalTime.of(13, 15), LocalTime.of(14, 5))
    )

    private val mondayDate = LocalDate.of(2026, 3, 2) // Monday

    @Test
    fun `block 08_40 to 13_05 counts 5 school hours with Untis timegrid`() {
        val absence = Absence(
            id = 1,
            date = mondayDate,
            startTime = LocalTime.of(8, 40),
            endTime = LocalTime.of(13, 5),
            subjectName = "M",
            isExcused = true
        )

        val hours = TimegridHourCalculator.calculateAbsenceHours(
            absence = absence,
            timegrid = mondayGrid,
            timetableLessons = emptyList()
        )
        assertEquals(5, hours)
    }

    @Test
    fun `block 08_40 to 13_05 falls back to 5 school hours at 50 min when timegrid empty`() {
        val absence = Absence(
            id = 2,
            date = mondayDate,
            startTime = LocalTime.of(8, 40),
            endTime = LocalTime.of(13, 5),
            subjectName = "M",
            isExcused = false
        )

        val hours = TimegridHourCalculator.calculateAbsenceHours(
            absence = absence,
            timegrid = emptyList(),
            timetableLessons = emptyList()
        )
        // 265 minutes / 50 = 5.3 -> rounds to 5
        assertEquals(5, hours)
    }

    @Test
    fun `cancelled lesson without replacement is excluded from absence hours`() {
        val absence = Absence(
            id = 3,
            date = mondayDate,
            startTime = LocalTime.of(8, 40),
            endTime = LocalTime.of(10, 35),
            subjectName = "M",
            isExcused = true
        )

        val lessons = listOf(
            // Period 2 (08:40-09:30): Regular Math -> counted
            Lesson(
                id = 10,
                date = mondayDate,
                startTime = LocalTime.of(8, 40),
                endTime = LocalTime.of(9, 30),
                subject = Subject(1, "M", "Mathematik"),
                code = LessonCode.NONE
            ),
            // Period 3 (09:45-10:35): Cancelled without replacement -> NOT counted
            Lesson(
                id = 11,
                date = mondayDate,
                startTime = LocalTime.of(9, 45),
                endTime = LocalTime.of(10, 35),
                subject = Subject(1, "M", "Mathematik"),
                code = LessonCode.CANCELLED
            )
        )

        val hours = TimegridHourCalculator.calculateAbsenceHours(absence, mondayGrid, lessons)
        assertEquals(1, hours)
    }

    @Test
    fun `cancelled slot with concurrent substitution or room swap is still counted`() {
        val absence = Absence(
            id = 4,
            date = mondayDate,
            startTime = LocalTime.of(9, 45),
            endTime = LocalTime.of(10, 35),
            isExcused = false
        )

        val lessons = listOf(
            // Original entry cancelled
            Lesson(
                id = 20,
                date = mondayDate,
                startTime = LocalTime.of(9, 45),
                endTime = LocalTime.of(10, 35),
                subject = Subject(2, "D", "Deutsch"),
                code = LessonCode.CANCELLED
            ),
            // Concurrent replacement (Fächertausch / Vertretung) in the same slot
            Lesson(
                id = 21,
                date = mondayDate,
                startTime = LocalTime.of(9, 45),
                endTime = LocalTime.of(10, 35),
                subject = Subject(1, "M", "Mathematik"),
                code = LessonCode.IRREGULAR
            )
        )

        val hours = TimegridHourCalculator.calculateAbsenceHours(absence, mondayGrid, lessons)
        assertEquals(1, hours)
    }

    @Test
    fun `RestGridEntry maps Mathematics cleanly and distinguishes pure cancel vs replacement`() {
        val pureCancelEntry = RestGridEntry(
            ids = listOf(100),
            duration = RestDuration("2026-03-02T08:40", "2026-03-02T09:30"),
            type = "NORMAL_TEACHING_PERIOD",
            status = "CANCELLED",
            statusDetail = null,
            name = null,
            notesAll = null,
            position1 = listOf(
                RestPositionItem(
                    current = null,
                    removed = RestPositionEntity("TEACHER", "REMOVED", "MUE", "Müller", "MUE")
                )
            ),
            position2 = listOf(
                RestPositionItem(
                    current = null,
                    removed = RestPositionEntity("SUBJECT", "REMOVED", "M", "Mathematik", "M")
                )
            ),
            position3 = null,
            position4 = null,
            lessonText = null,
            substitutionText = null
        )

        val cancelledLesson = pureCancelEntry.toLesson(mondayDate)
        assertNotNull(cancelledLesson)
        assertEquals("M", cancelledLesson!!.subject.shortName)
        assertEquals(LessonCode.CANCELLED, cancelledLesson.code)

        // Entry marked CANCELLED at top level, yet carries an ADDED replacement room/teacher
        val roomSwapEntry = pureCancelEntry.copy(
            ids = listOf(101),
            position2 = listOf(
                RestPositionItem(
                    current = RestPositionEntity("SUBJECT", "REGULAR", "M", "Mathematik", "M"),
                    removed = null
                )
            ),
            position3 = listOf(
                RestPositionItem(
                    current = RestPositionEntity("ROOM", "ADDED", "B204", "B204", "B204"),
                    removed = RestPositionEntity("ROOM", "REMOVED", "A101", "A101", "A101")
                )
            )
        )

        val swappedLesson = roomSwapEntry.toLesson(mondayDate)
        assertNotNull(swappedLesson)
        assertEquals("M", swappedLesson!!.subject.shortName)
        assertEquals(LessonCode.IRREGULAR, swappedLesson.code)
        assertFalse(swappedLesson.code == LessonCode.CANCELLED)
    }

    @Test
    fun `estimateWeeklyHours excludes cancelled lessons and events`() {
        val lessons = listOf(
            Lesson(1, mondayDate, LocalTime.of(7, 50), LocalTime.of(8, 40), Subject(1, "M", "Mathematik"), code = LessonCode.NONE),
            Lesson(2, mondayDate, LocalTime.of(8, 40), LocalTime.of(9, 30), Subject(2, "E", "Englisch"), code = LessonCode.IRREGULAR),
            Lesson(3, mondayDate, LocalTime.of(9, 45), LocalTime.of(10, 35), Subject(3, "D", "Deutsch"), code = LessonCode.CANCELLED),
            Lesson(4, mondayDate, LocalTime.of(10, 35), LocalTime.of(11, 25), Subject(0, "EVT", "Pause"), code = LessonCode.NONE)
        )

        val weekly = TimegridHourCalculator.estimateWeeklyHours(lessons, mondayGrid)
        assertEquals(2, weekly)
    }

    @Test
    fun `analyzeAbsence matches IT and ENGL timetable lessons accurately and summarizes by day and subject`() {
        val date = LocalDate.of(2026, 10, 12) // Monday
        val absence = Absence(
            id = 50,
            date = date,
            startTime = LocalTime.of(9, 30),
            endTime = LocalTime.of(13, 5),
            reason = "Krank",
            isExcused = true
        )

        val lessons = listOf(
            Lesson(
                id = 1,
                date = date,
                startTime = LocalTime.of(9, 30),
                endTime = LocalTime.of(11, 25),
                subject = Subject(10, "IT", "Italienisch"),
                code = LessonCode.NONE
            ),
            Lesson(
                id = 2,
                date = date,
                startTime = LocalTime.of(11, 25),
                endTime = LocalTime.of(13, 5),
                subject = Subject(11, "ENGL", "Englisch"),
                code = LessonCode.NONE
            )
        )

        val breakdown = TimegridHourCalculator.analyzeAbsence(
            absence = absence,
            timegrid = mondayGrid,
            timetableLessons = lessons,
            timetableLoadedForDate = true
        )

        assertEquals(4, breakdown.countedHours)
        assertEquals(2, breakdown.matchedLessons.size)
        assertEquals("IT", breakdown.matchedLessons[0].subjectShort)
        assertEquals(2, breakdown.matchedLessons[0].hours)
        assertEquals("ENGL", breakdown.matchedLessons[1].subjectShort)
        assertEquals(2, breakdown.matchedLessons[1].hours)

        val dayGroups = TimegridHourCalculator.groupBreakdownsByDay(listOf(breakdown))
        assertEquals(1, dayGroups.size)
        assertEquals(4, dayGroups[0].countedHours)

        val subjects = TimegridHourCalculator.summarizeBySubject(listOf(breakdown))
        assertEquals(2, subjects.size)
        assertEquals(2, subjects.first { it.subjectShort == "IT" }.totalHours)
        assertEquals(2, subjects.first { it.subjectShort == "ENGL" }.totalHours)
    }

    @Test
    fun `analyzeAbsence returns zero when loaded timetable shows no lesson or all cancelled`() {
        val date = mondayDate
        val absence = Absence(
            id = 51,
            date = date,
            startTime = LocalTime.of(8, 40),
            endTime = LocalTime.of(9, 30),
            isExcused = false
        )
        val cancelledLesson = Lesson(
            id = 99,
            date = date,
            startTime = LocalTime.of(8, 40),
            endTime = LocalTime.of(9, 30),
            subject = Subject(1, "M", "Mathematik"),
            code = LessonCode.CANCELLED
        )

        val breakdown = TimegridHourCalculator.analyzeAbsence(
            absence = absence,
            timegrid = mondayGrid,
            timetableLessons = listOf(cancelledLesson),
            timetableLoadedForDate = true
        )

        assertEquals(0, breakdown.countedHours)
        assertEquals(1, breakdown.matchedLessons.size)
        assertEquals(true, breakdown.matchedLessons[0].isCancelled)
        assertEquals(0, breakdown.matchedLessons[0].hours)
    }

    @Test
    fun `pre-excused Sunday or holiday counts zero hours and produces no fallback subject`() {
        val sunday = LocalDate.of(2026, 10, 11) // Sunday
        val sundayAbsence = Absence(
            id = 52,
            date = sunday,
            startTime = LocalTime.of(8, 0),
            endTime = LocalTime.of(14, 0),
            reason = "Krank",
            isExcused = true
        )

        val breakdown = TimegridHourCalculator.analyzeAbsence(
            absence = sundayAbsence,
            timegrid = mondayGrid,
            timetableLessons = emptyList(),
            timetableLoadedForDate = true
        )

        assertEquals(0, breakdown.countedHours)
        assertEquals(true, breakdown.usesTimetable)
        assertEquals(0, TimegridHourCalculator.summarizeBySubject(listOf(breakdown)).size)
    }
}
