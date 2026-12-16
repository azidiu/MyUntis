package com.myuntis.app

import com.myuntis.app.domain.model.CustomNote
import com.myuntis.app.domain.model.GradeEntry
import com.myuntis.app.domain.model.GradeSubjectSort
import com.myuntis.app.domain.model.SubjectWithGrades
import com.myuntis.app.ui.components.extractLinkRanges
import com.myuntis.app.ui.screens.grades.GradesUiState
import com.myuntis.app.ui.screens.homework.sortCustomNotes
import com.myuntis.app.ui.screens.mensa.computeMensaScrollIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class FeaturesV103Test {

    @Test
    fun `extractLinkRanges extracts http https and www links without trailing punctuation`() {
        val text = "Siehe https://example.com/info.pdf, www.schule.it/plan?a=1 und (http://test.org/abc)."
        val links = extractLinkRanges(text)

        assertEquals(3, links.size)
        assertEquals("https://example.com/info.pdf", links[0].normalizedUrl)
        assertEquals("https://www.schule.it/plan?a=1", links[1].normalizedUrl)
        assertEquals("http://test.org/abc", links[2].normalizedUrl)
    }

    @Test
    fun `computeMensaScrollIndex scrolls to today on phone and tablet`() {
        val monday = LocalDate.of(2026, 12, 14)
        val dates = (0L..4L).map { monday.plusDays(it) } + listOf<LocalDate?>(null)

        // Monday -> stays at top
        assertNull(computeMensaScrollIndex(dates, monday, isTablet = false))
        // Thursday (index 3) -> phone index 2 + 3 = 5, tablet row 3/2 = 1 -> 2 + 1 = 3
        val thursday = monday.plusDays(3)
        assertEquals(5, computeMensaScrollIndex(dates, thursday, isTablet = false))
        assertEquals(3, computeMensaScrollIndex(dates, thursday, isTablet = true))
        // Next week seen from past Sunday -> stays at top of next week (index 0 -> null)
        assertNull(computeMensaScrollIndex(dates, monday.minusDays(1), isTablet = false))
        // Past week -> stays at top
        assertNull(computeMensaScrollIndex(dates, monday.plusDays(10), isTablet = false))
    }

    @Test
    fun `GradesUiState sorts Fach-Uebersicht alphabetically, best-first, and worst-first`() {
        val subjects = listOf(
            SubjectWithGrades(1, "MAT", "Mathe", "A", entries = listOf(grade(6.0f))),
            SubjectWithGrades(2, "DEU", "Deutsch", "B", entries = listOf(grade(9.0f))),
            SubjectWithGrades(3, "INF", "Informatik", "C", entries = listOf(grade(7.5f))),
            SubjectWithGrades(4, "LER", "Leer", "D", entries = emptyList())
        )

        val alpha = GradesUiState(subjects = subjects, subjectSort = GradeSubjectSort.ALPHABETICAL)
            .sortedSubjectsForOverview.map { it.subjectShort }
        assertEquals(listOf("DEU", "INF", "MAT"), alpha)

        val bestFirst = GradesUiState(subjects = subjects, subjectSort = GradeSubjectSort.BEST_FIRST)
            .sortedSubjectsForOverview.map { it.subjectShort }
        assertEquals(listOf("DEU", "INF", "MAT"), bestFirst)

        val worstFirst = GradesUiState(subjects = subjects, subjectSort = GradeSubjectSort.WORST_FIRST)
            .sortedSubjectsForOverview.map { it.subjectShort }
        assertEquals(listOf("MAT", "INF", "DEU"), worstFirst)
    }

    @Test
    fun `CustomNote sorting and overdue detection work as expected`() {
        val now = LocalDateTime.of(2026, 12, 16, 12, 0)
        val overdue = CustomNote(
            id = "1",
            title = "Informatik Projekt abgeben",
            dueDate = "2026-12-16",
            dueTime = "10:00",
            notifyEnabled = true
        )
        val upcoming = CustomNote(
            id = "2",
            title = "Mathe lernen",
            dueDate = "2026-12-17",
            dueTime = "15:00"
        )
        val noDate = CustomNote(id = "3", title = "Notiz ohne Datum")
        val done = CustomNote(id = "4", title = "Erledigt", dueDate = "2026-12-15", isCompleted = true)

        assertTrue(overdue.isOverdue(now))
        assertFalse(upcoming.isOverdue(now))
        assertFalse(done.isOverdue(now))
        assertEquals(LocalDateTime.of(2026, 12, 16, 10, 0), overdue.reminderDateTime())

        val sorted = sortCustomNotes(listOf(done, noDate, upcoming, overdue)).map { it.id }
        assertEquals(listOf("1", "2", "3", "4"), sorted)
    }

    private fun grade(value: Float) = GradeEntry(
        id = value.toInt(),
        markName = value.toString(),
        markValue = value,
        description = "",
        examType = "Schriftlich",
        date = LocalDate.of(2026, 12, 1)
    )
}
