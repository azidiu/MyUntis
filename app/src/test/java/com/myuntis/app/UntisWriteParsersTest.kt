package com.myuntis.app

import com.google.gson.Gson
import com.myuntis.app.data.network.ClassicWriteClient
import com.myuntis.app.data.network.mapper.toDomainAbsences
import com.myuntis.app.data.network.mapper.toHolidays
import com.myuntis.app.data.network.mapper.toMessages
import com.myuntis.app.data.network.model.AbsencesStudentsData
import com.myuntis.app.data.network.model.ApiHoliday
import com.myuntis.app.data.network.model.ApiMessagesResponse
import com.myuntis.app.data.network.untisMetaTimeToHhmm
import com.myuntis.app.domain.model.Holiday
import com.myuntis.app.domain.model.Lesson
import com.myuntis.app.domain.model.LessonCode
import com.myuntis.app.domain.model.MessageFolder
import com.myuntis.app.domain.model.Subject
import com.myuntis.app.ui.screens.dashboard.DashboardOverviewHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.Base64

class UntisWriteParsersTest {

    private val gson = Gson()

    @Test
    fun `extractCsrfAndTenant parses tokens from HTML entry page`() {
        val html = """
            <html><script>
            window.config = {"csrfToken":"abc-csrf-123","tenantId":"tenant_42"};
            </script></html>
        """.trimIndent()

        val (csrf, tenant) = ClassicWriteClient.extractCsrfAndTenant(html)
        assertEquals("abc-csrf-123", csrf)
        assertEquals("tenant_42", tenant)
    }

    @Test
    fun `decodeJwtTenantId extracts tenant_id claim from JWT payload`() {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"student","tenant_id":"987654"}""".toByteArray())
        val jwt = "$header.$payload.sig"

        assertEquals("987654", ClassicWriteClient.decodeJwtTenantId(jwt))
        assertNull(ClassicWriteClient.decodeJwtTenantId("invalid"))
    }

    @Test
    fun `classic write error detection handles errors arrays and conflicts`() {
        assertTrue(ClassicWriteClient.isClassicWriteSuccess(200, "{}"))
        assertTrue(ClassicWriteClient.isClassicWriteSuccess(204, ""))
        assertFalse(ClassicWriteClient.isClassicWriteSuccess(200, "<html>Login</html>"))

        val errBody = """{"errors":[{"title":"Konflikt","detail":"Zeitraum überschneidet sich"}]}"""
        assertFalse(ClassicWriteClient.isClassicWriteSuccess(200, errBody))
        assertEquals("Konflikt", ClassicWriteClient.extractClassicWriteError(errBody))

        val conflictBody = """{"data":{"conflicts":[{"message":"Bereits erfasst"}]}}"""
        assertFalse(ClassicWriteClient.isClassicWriteSuccess(200, conflictBody))
        assertEquals("Bereits erfasst", ClassicWriteClient.extractClassicWriteError(conflictBody))
    }

    @Test
    fun `untisMetaTimeToHhmm converts HHMM and minutes since midnight`() {
        assertEquals(750, 750.untisMetaTimeToHhmm())
        assertEquals(1255, 1255.untisMetaTimeToHhmm())
        assertEquals(750, 470.untisMetaTimeToHhmm()) // 470 min = 07:50 -> 750
        assertEquals(1255, 775.untisMetaTimeToHhmm()) // 775 min = 12:55 -> 1255
        assertEquals(720, 720.untisMetaTimeToHhmm()) // 07:20 in HHMM -> 720
    }

    @Test
    fun `holiday mapping and lookup detects active and upcoming holidays`() {
        val apiHolidays = listOf(
            ApiHoliday(name = "Herbst", longName = "Herbstferien", startDate = 20261101, endDate = 20261105),
            ApiHoliday(name = "Winter", longName = "Weihnachtsferien", startDate = 20261224, endDate = 20270106)
        )
        val holidays = apiHolidays.toHolidays()
        assertEquals(2, holidays.size)

        val (activeNov, upNov) = DashboardOverviewHelper.activeOrUpcomingHoliday(
            holidays = holidays,
            today = LocalDate.of(2026, 11, 3)
        )
        assertEquals("Herbst", activeNov?.name)
        assertNull(upNov)

        val (activeDec, upDec) = DashboardOverviewHelper.activeOrUpcomingHoliday(
            holidays = holidays,
            today = LocalDate.of(2026, 12, 16)
        )
        assertNull(activeDec)
        assertEquals("Winter", upDec?.name)
    }

    @Test
    fun `sent and draft messages parse correctly with confirmation status and recipients`() {
        val sentJson = """
            {
              "sentMessages": [
                {
                  "id": 9001,
                  "subject": "Entschuldigung 10.12.",
                  "contentPreview": "Sehr geehrte Frau Huber...",
                  "sender": {"displayName": "Max Mustermann"},
                  "sentDateTime": "2026-12-11T08:00:00",
                  "recipientPersons": [{"userId": 77, "displayName": "Frau Huber"}],
                  "requestConfirmationStatus": {"confirmedRequestCount": 1, "totalRequestCount": 1},
                  "allowMessageDeletion": true
                }
              ]
            }
        """.trimIndent()
        val sentResp = gson.fromJson(sentJson, ApiMessagesResponse::class.java)
        val sentList = sentResp.toMessages(folder = MessageFolder.SENT)
        assertEquals(1, sentList.size)
        assertEquals(MessageFolder.SENT, sentList[0].folder)
        assertEquals("Frau Huber", sentList[0].recipientsSummary)
        assertEquals(listOf(77), sentList[0].recipientPersonIds)
        assertEquals(1, sentList[0].confirmationConfirmedCount)
        assertEquals(1, sentList[0].confirmationTotalCount)

        val draftJson = """
            {
              "draftMessages": [
                {
                  "id": 9002,
                  "subject": "Entwurf Rückfrage",
                  "contentPreview": "Hallo...",
                  "sentDateTime": "2026-12-12T10:15:00"
                }
              ]
            }
        """.trimIndent()
        val draftList = gson.fromJson(draftJson, ApiMessagesResponse::class.java)
            .toMessages(folder = MessageFolder.DRAFTS)
        assertEquals(1, draftList.size)
        assertEquals(MessageFolder.DRAFTS, draftList[0].folder)
        assertEquals("Entwurf Rückfrage", draftList[0].subject)
    }

    @Test
    fun `absences students response parses showCreateAbsence and extended fields`() {
        val json = """
            {
              "showCreateAbsence": true,
              "count": 1,
              "absenceReasons": [{"id": 3, "name": "Krankheit"}],
              "absences": [
                {
                  "id": 555,
                  "startDate": 20261218,
                  "endDate": 20261218,
                  "startTime": 750,
                  "endTime": 1255,
                  "isExcused": false,
                  "reasonId": 3,
                  "reasonName": "Krankheit",
                  "text": "Arzttermin",
                  "future": true,
                  "lessonHours": 5.0
                }
              ]
            }
        """.trimIndent()
        val data = gson.fromJson(json, AbsencesStudentsData::class.java)
        assertEquals(true, data.showCreateAbsence)
        val domain = data.toDomainAbsences()
        assertEquals(1, domain.size)
        assertEquals(555, domain[0].id)
        assertEquals(LocalDate.of(2026, 12, 18), domain[0].date)
        assertEquals(LocalTime.of(7, 50), domain[0].startTime)
        assertEquals(LocalTime.of(12, 55), domain[0].endTime)
        assertTrue(domain[0].future)
        assertEquals(3, domain[0].reasonId)
        assertEquals("Arzttermin", domain[0].detail)
    }

    @Test
    fun `nextLessonToday detects ongoing and upcoming non-cancelled lessons`() {
        val today = LocalDate.of(2026, 12, 16)
        val lessons = listOf(
            Lesson(
                id = 1,
                date = today,
                startTime = LocalTime.of(7, 50),
                endTime = LocalTime.of(8, 40),
                subject = Subject(1, "M", "Mathematik"),
                rooms = listOf("A12"),
                code = LessonCode.CANCELLED
            ),
            Lesson(
                id = 2,
                date = today,
                startTime = LocalTime.of(8, 40),
                endTime = LocalTime.of(9, 30),
                subject = Subject(2, "D", "Deutsch"),
                rooms = listOf("B04"),
                code = LessonCode.IRREGULAR
            ),
            Lesson(
                id = 3,
                date = today,
                startTime = LocalTime.of(9, 45),
                endTime = LocalTime.of(10, 35),
                subject = Subject(3, "E", "Englisch"),
                rooms = listOf("C02"),
                code = LessonCode.NONE
            )
        )

        val (ongoing, hadToday1) = DashboardOverviewHelper.nextLessonToday(
            lessons = lessons,
            today = today,
            now = LocalTime.of(9, 0)
        )
        assertTrue(hadToday1)
        assertNotNull(ongoing)
        assertEquals("Deutsch", ongoing?.subjectName)
        assertTrue(ongoing?.isOngoing == true)
        assertTrue(ongoing?.isSubstituted == true)

        val (afterSchool, hadToday2) = DashboardOverviewHelper.nextLessonToday(
            lessons = lessons,
            today = today,
            now = LocalTime.of(11, 0)
        )
        assertTrue(hadToday2)
        assertNull(afterSchool)
    }
}
