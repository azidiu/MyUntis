package com.myuntis.app

import com.myuntis.app.data.network.model.BoardAuthor
import com.myuntis.app.data.network.model.BoardPost
import com.myuntis.app.data.repository.BoardReplyHelper
import com.myuntis.app.data.repository.SchoolLocationParser
import com.myuntis.app.data.repository.WeatherCodeMapper
import com.myuntis.app.domain.model.PersonalizationSettings
import com.myuntis.app.domain.model.SeasonTheme
import com.myuntis.app.domain.model.SeasonThemeResolver
import com.myuntis.app.domain.model.WeatherCondition
import com.myuntis.app.ui.screens.dashboard.DashboardOverviewHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PersonalizationAndBoardReplyTest {

    @Test
    fun personalizationSettingsDefaultsAreDisabled() {
        val defaults = PersonalizationSettings()
        assertFalse(defaults.weatherEnabled)
        assertFalse(defaults.seasonEnabled)
        assertTrue(defaults.dashboardTileOrder.isEmpty())
    }

    @Test
    fun seasonResolverMatchesChristmasEasterSummerAutumnSpringWinter() {
        assertEquals(SeasonTheme.CHRISTMAS, SeasonThemeResolver.resolve(LocalDate.of(2026, 12, 1)))
        assertEquals(SeasonTheme.CHRISTMAS, SeasonThemeResolver.resolve(LocalDate.of(2026, 12, 24)))
        assertEquals(SeasonTheme.CHRISTMAS, SeasonThemeResolver.resolve(LocalDate.of(2027, 1, 5)))

        // 2026 Easter Sunday is April 5
        assertEquals(LocalDate.of(2026, 4, 5), SeasonThemeResolver.gregorianEasterSunday(2026))
        assertEquals(SeasonTheme.EASTER, SeasonThemeResolver.resolve(LocalDate.of(2026, 3, 28)))
        assertEquals(SeasonTheme.EASTER, SeasonThemeResolver.resolve(LocalDate.of(2026, 4, 5)))
        assertEquals(SeasonTheme.EASTER, SeasonThemeResolver.resolve(LocalDate.of(2026, 4, 10)))

        assertEquals(SeasonTheme.SUMMER_CHILL, SeasonThemeResolver.resolve(LocalDate.of(2026, 6, 20)))
        assertEquals(SeasonTheme.SUMMER_CHILL, SeasonThemeResolver.resolve(LocalDate.of(2026, 8, 12)))
        assertEquals(SeasonTheme.AUTUMN, SeasonThemeResolver.resolve(LocalDate.of(2026, 10, 18)))
        assertEquals(SeasonTheme.SPRING, SeasonThemeResolver.resolve(LocalDate.of(2026, 5, 14)))
        assertEquals(SeasonTheme.WINTER, SeasonThemeResolver.resolve(LocalDate.of(2026, 2, 10)))
    }

    @Test
    fun schoolLocationParserExtractsCityAndPostalCodeQueries() {
        val queries = SchoolLocationParser.extractQueries(
            address = "Fischzuchtweg 18, 39042 Brixen, Italien",
            schoolName = "BBZ Ch. J. Tschuggmall Brixen",
            schoolLogin = "bbz-brixen"
        )
        assertTrue(queries.contains("Brixen"))
        assertTrue(queries.contains("39042"))

        val slugOnly = SchoolLocationParser.extractQueries(
            address = "",
            schoolName = "",
            schoolLogin = "lbs-bozen"
        )
        assertTrue(slugOnly.any { it.equals("bozen", ignoreCase = true) })
    }

    @Test
    fun weatherCodeMapperCategorizesWmoCodes() {
        assertEquals(WeatherCondition.CLEAR, WeatherCodeMapper.fromWmoCode(0))
        assertEquals(WeatherCondition.CLOUDY, WeatherCodeMapper.fromWmoCode(2))
        assertEquals(WeatherCondition.FOG, WeatherCodeMapper.fromWmoCode(45))
        assertEquals(WeatherCondition.RAIN, WeatherCodeMapper.fromWmoCode(61))
        assertEquals(WeatherCondition.SNOW, WeatherCodeMapper.fromWmoCode(73))
        assertEquals(WeatherCondition.STORM, WeatherCodeMapper.fromWmoCode(95))
    }

    @Test
    fun moveTileAndCustomOrderPreserveAndReorderTilesSafely() {
        val initial = DashboardOverviewHelper.orderedTileRoutes(
            mensaAvailable = true,
            schoolInfoAvailable = false,
            boardAvailable = true
        )
        val movedUp = DashboardOverviewHelper.moveTile(initial, "settings", -1)
        assertEquals("settings", movedUp[movedUp.lastIndex - 1])

        // Moving first item up or last item down is a no-op
        assertEquals(initial, DashboardOverviewHelper.moveTile(initial, initial.first(), -1))
        assertEquals(initial, DashboardOverviewHelper.moveTile(initial, initial.last(), 1))

        val custom = DashboardOverviewHelper.orderedTileRoutes(
            mensaAvailable = true,
            schoolInfoAvailable = true,
            boardAvailable = true,
            customOrder = listOf("grades", "timetable")
        )
        assertEquals(listOf("grades", "timetable"), custom.take(2))
        assertTrue(custom.contains("schoolinfo"))
        assertEquals(10, custom.size)
    }

    @Test
    fun boardReplyHelperEncodesDecodesGroupsAndFiltersReplies() {
        val parent = BoardPost(
            id = "p-1",
            type = "HOMEWORK",
            subject = "M",
            title = "Mathe auf morgen",
            body = "Welche Aufgaben?",
            dueDate = "2026-04-20",
            createdAt = "2026-04-19T10:00:00Z"
        )
        val replyBody = BoardReplyHelper.buildReplyBody(parent.id, "Buch Seite 42 Nr. 3a und 4")
        val reply = BoardPost(
            id = "r-2",
            type = "INFO",
            subject = "M",
            title = BoardReplyHelper.buildReplyTitle(parent.title),
            body = replyBody,
            createdAt = "2026-04-19T12:00:00Z",
            author = BoardAuthor(nickname = "Max", mine = true)
        )
        val earlierReply = BoardPost(
            id = "r-1",
            type = "INFO",
            title = "Re: Mathe auf morgen",
            body = BoardReplyHelper.buildReplyBody(parent.id, ""),
            createdAt = "2026-04-19T11:00:00Z"
        )
        val deletedReply = BoardPost(
            id = "r-3",
            type = "INFO",
            body = BoardReplyHelper.buildReplyBody(parent.id, "Alt"),
            deleted = true,
            createdAt = "2026-04-19T13:00:00Z"
        )

        assertFalse(BoardReplyHelper.isReply(parent))
        assertNull(BoardReplyHelper.extractParentId(parent))
        assertTrue(BoardReplyHelper.isReply(reply))
        assertEquals("p-1", BoardReplyHelper.extractParentId(reply))
        assertEquals("Buch Seite 42 Nr. 3a und 4", BoardReplyHelper.cleanReplyBody(reply))
        assertEquals("", BoardReplyHelper.cleanReplyBody(earlierReply))
        assertEquals("Re: Mathe auf morgen", reply.title)

        val grouped = BoardReplyHelper.groupRepliesByParent(listOf(parent, reply, earlierReply, deletedReply))
        assertEquals(listOf("r-1", "r-2"), grouped["p-1"]?.map { it.id })

        val (overviewPosts, openCount) = DashboardOverviewHelper.upcomingBoardPosts(
            posts = listOf(parent, reply, earlierReply),
            doneIds = emptySet(),
            today = LocalDate.of(2026, 4, 19)
        )
        assertEquals(1, openCount)
        assertEquals(listOf("p-1"), overviewPosts.map { it.id })
    }
}
