package com.myuntis.app

import com.myuntis.app.data.network.model.BoardPost
import com.myuntis.app.domain.model.Exam
import com.myuntis.app.domain.model.Homework
import com.myuntis.app.ui.navigation.buildTabletNavItems
import com.myuntis.app.ui.screens.dashboard.DashboardOverviewHelper
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DashboardOverviewTest {

    @Test
    fun `dashboard tile order matches specification with all flags enabled`() {
        val routes = DashboardOverviewHelper.orderedTileRoutes(
            mensaAvailable = true,
            schoolInfoAvailable = true,
            boardAvailable = true
        )
        assertEquals(
            listOf(
                "timetable",
                "messages",
                "grades",
                "exams",
                "board",
                "mensa",
                "homework",
                "classreg",
                "schoolinfo",
                "settings"
            ),
            routes
        )
    }

    @Test
    fun `dashboard tile order keeps schoolinfo second to last and settings last when optional cards are hidden`() {
        val onlySchoolInfo = DashboardOverviewHelper.orderedTileRoutes(
            mensaAvailable = false,
            schoolInfoAvailable = true,
            boardAvailable = false
        )
        assertEquals(
            listOf(
                "timetable",
                "messages",
                "grades",
                "exams",
                "homework",
                "classreg",
                "schoolinfo",
                "settings"
            ),
            onlySchoolInfo
        )

        val noneOptional = DashboardOverviewHelper.orderedTileRoutes(
            mensaAvailable = false,
            schoolInfoAvailable = false,
            boardAvailable = false
        )
        assertEquals("classreg", noneOptional[noneOptional.lastIndex - 1])
        assertEquals("settings", noneOptional.last())
    }

    @Test
    fun `tablet navigation rail starts with dashboard and includes all tile routes in order`() {
        val railRoutes = buildTabletNavItems(
            mensaAvailable = true,
            schoolInfoAvailable = true,
            boardAvailable = true
        ).map { it.screen.route }

        assertEquals(
            listOf(
                "dashboard",
                "timetable",
                "messages",
                "grades",
                "exams",
                "board",
                "mensa",
                "homework",
                "classreg",
                "schoolinfo",
                "settings"
            ),
            railRoutes
        )
    }

    @Test
    fun `upcoming homework filters out past and completed and caps at 3`() {
        val today = LocalDate.of(2026, 12, 12)
        val input = listOf(
            Homework(1, "Mathe", "M", "Alt", today.minusDays(1), today.minusDays(3), isCompleted = false),
            Homework(2, "Deutsch", "D", "Erledigt", today.plusDays(1), today, isCompleted = true),
            Homework(3, "Englisch", "E", "Später", today.plusDays(5), today, isCompleted = false),
            Homework(4, "Physik", "PH", "Heute", today, today.minusDays(1), isCompleted = false),
            Homework(5, "Chemie", "CH", "Morgen", today.plusDays(1), today, isCompleted = false),
            Homework(6, "Bio", "BIO", "Übermorgen", today.plusDays(2), today, isCompleted = false)
        )

        val (top3, openTotal) = DashboardOverviewHelper.upcomingHomework(input, today = today)
        assertEquals(4, openTotal)
        assertEquals(listOf(4, 5, 6), top3.map { it.id })
    }

    @Test
    fun `upcoming board posts exclude deleted, done, and past exams and prioritize upcoming`() {
        val today = LocalDate.of(2026, 12, 12)
        val posts = listOf(
            BoardPost(id = "deleted", type = "HOMEWORK", title = "Gelöscht", deleted = true, dueDate = "2026-12-13"),
            BoardPost(id = "done", type = "HOMEWORK", title = "Erledigt", dueDate = "2026-12-13"),
            BoardPost(id = "past_exam", type = "EXAM", title = "Alte SA", dueDate = "2026-12-10"),
            BoardPost(id = "info", type = "INFO", title = "Ausflug", dueDate = "2026-12-16"),
            BoardPost(id = "exam1", type = "EXAM", title = "Mathe SA", dueDate = "2026-12-14"),
            BoardPost(id = "hw1", type = "HOMEWORK", title = "Übung", dueDate = "2026-12-13"),
            BoardPost(id = "hw2", type = "HOMEWORK", title = "Arbeitsblatt", dueDate = "2026-12-15")
        )

        val (top3, openTotal) = DashboardOverviewHelper.upcomingBoardPosts(
            posts = posts,
            doneIds = setOf("done"),
            today = today
        )
        assertEquals(4, openTotal)
        assertEquals(listOf("hw1", "exam1", "hw2"), top3.map { it.id })
    }

    @Test
    fun `upcoming exams filter past exams and sort by date and time`() {
        val today = LocalDate.of(2026, 12, 12)
        val exams = listOf(
            Exam(1, "Alte Prüfung", today.minusDays(2), LocalTime.of(8, 0), LocalTime.of(9, 0), "M", emptyList(), emptyList(), "", "", isPast = true),
            Exam(2, "Später", today.plusDays(4), LocalTime.of(8, 0), LocalTime.of(9, 0), "E", emptyList(), emptyList(), "", "", isPast = false),
            Exam(3, "Nachmittag", today.plusDays(1), LocalTime.of(13, 0), LocalTime.of(14, 0), "D", emptyList(), emptyList(), "", "", isPast = false),
            Exam(4, "Morgen früh", today.plusDays(1), LocalTime.of(8, 0), LocalTime.of(9, 0), "M", emptyList(), emptyList(), "", "", isPast = false),
            Exam(5, "Nächste Woche", today.plusDays(7), LocalTime.of(9, 0), LocalTime.of(10, 0), "INF", emptyList(), emptyList(), "", "", isPast = false)
        )

        val (top3, total) = DashboardOverviewHelper.upcomingExams(exams, today = today)
        assertEquals(4, total)
        assertEquals(listOf(4, 3, 2), top3.map { it.id })
    }
}
