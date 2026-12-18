package com.myuntis.app

import com.google.gson.JsonParser
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.data.repository.AccountCapabilitiesRepository
import com.myuntis.app.data.repository.TimetableRepository
import com.myuntis.app.domain.model.TimetableResourceOption
import com.myuntis.app.domain.model.TimetableResourceType
import com.myuntis.app.ui.screens.timetable.weekNowIndicatorMinutesFromStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class CapabilitiesAndTimetableHelperTest {

    @Test
    fun `parseTimetableResourceOptions prefers classes array and ignores nested teachers and departments`() {
        val json = """
            {
              "classes": [
                {
                  "id": 101,
                  "shortName": "10A",
                  "displayName": "Klasse 10A",
                  "headTeacher": {"id": 901, "userId": 801, "displayName": "Fr. Müller"},
                  "department": {"id": 50, "name": "Sekundarstufe"}
                },
                {
                  "id": 102,
                  "shortName": "10B",
                  "displayName": "Klasse 10B",
                  "headTeacher": {"id": 902, "userId": 802, "displayName": "Hr. Becker"}
                }
              ],
              "departments": [
                {"id": 50, "name": "Sekundarstufe"}
              ]
            }
        """.trimIndent()
        val root = JsonParser.parseString(json).asJsonObject
        val options = TimetableRepository.parseTimetableResourceOptions(root, TimetableResourceType.CLASS)

        assertEquals(2, options.size)
        assertEquals(listOf(101, 102), options.map { it.id })
        assertEquals("Fr. Müller", options[0].headTeacherName)
        assertEquals(801, options[0].headTeacherUserId)
    }

    @Test
    fun `parseTimetableResourceOptions generic fallback stops recursion inside matched resource`() {
        val json = """
            {
              "wrapper": [
                {
                  "id": 300,
                  "shortName": "R204",
                  "displayName": "Raum 204",
                  "department": {"id": 77, "name": "Mathe-Trakt"}
                }
              ]
            }
        """.trimIndent()
        val root = JsonParser.parseString(json).asJsonObject
        val options = TimetableRepository.parseTimetableResourceOptions(root, TimetableResourceType.ROOM)

        assertEquals(1, options.size)
        assertEquals(300, options[0].id)
        assertEquals("Raum 204", options[0].displayName)
    }

    @Test
    fun `selectProbeOption picks foreign class distinct from own class`() {
        val options = listOf(
            TimetableResourceOption(id = 10, shortName = "9A", displayName = "Klasse 9A"),
            TimetableResourceOption(id = 20, shortName = "9B", displayName = "Klasse 9B")
        )

        val pickedById = AccountCapabilitiesRepository.selectProbeOption(
            type = TimetableResourceType.CLASS,
            options = options,
            ownClassName = "9A",
            ownKlasseId = 10
        )
        assertEquals(20, pickedById?.id)

        val pickedSingle = AccountCapabilitiesRepository.selectProbeOption(
            type = TimetableResourceType.CLASS,
            options = listOf(options[0]),
            ownClassName = "9A",
            ownKlasseId = 10
        )
        assertEquals(10, pickedSingle?.id)
    }

    @Test
    fun `weekNowIndicatorMinutesFromStart returns offset inside grid and null outside`() {
        val gridStart = 7 * 60 + 45 // 07:45 = 465
        val gridEnd = 16 * 60 + 0   // 16:00 = 960

        assertNull(weekNowIndicatorMinutesFromStart(LocalTime.of(7, 44), gridStart, gridEnd))
        assertEquals(0, weekNowIndicatorMinutesFromStart(LocalTime.of(7, 45), gridStart, gridEnd))
        assertEquals(90, weekNowIndicatorMinutesFromStart(LocalTime.of(9, 15), gridStart, gridEnd))
        assertEquals(gridEnd - gridStart, weekNowIndicatorMinutesFromStart(LocalTime.of(16, 0), gridStart, gridEnd))
        assertNull(weekNowIndicatorMinutesFromStart(LocalTime.of(16, 1), gridStart, gridEnd))
    }

    @Test
    fun `NavRequests emits and resets deep link flags for quick actions`() {
        NavRequests.consumeAbsencesTab()
        NavRequests.consumeClassDutiesTab()
        NavRequests.consumeComposeMessage()

        assertFalse(NavRequests.openAbsencesTab.value)
        assertFalse(NavRequests.openClassDutiesTab.value)
        assertFalse(NavRequests.openComposeMessage.value)

        NavRequests.requestAbsencesTab()
        assertTrue(NavRequests.openAbsencesTab.value)
        NavRequests.consumeAbsencesTab()
        assertFalse(NavRequests.openAbsencesTab.value)

        NavRequests.requestClassDutiesTab()
        assertTrue(NavRequests.openClassDutiesTab.value)
        NavRequests.consumeClassDutiesTab()
        assertFalse(NavRequests.openClassDutiesTab.value)

        NavRequests.requestComposeMessage()
        assertTrue(NavRequests.openComposeMessage.value)
        NavRequests.consumeComposeMessage()
        assertFalse(NavRequests.openComposeMessage.value)
    }
}
