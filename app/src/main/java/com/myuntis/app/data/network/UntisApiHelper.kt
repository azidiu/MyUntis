package com.myuntis.app.data.network

import com.myuntis.app.data.network.model.*
import com.myuntis.app.domain.model.MessageAttachment
import com.myuntis.app.domain.model.MessageAttachmentKind
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.net.URLEncoder
import java.time.LocalDateTime

// =============================================================
// TOP-LEVEL EXTENSION FUNCTIONS
// =============================================================

fun Int.untisToLocalDate(): LocalDate {
    val str = this.toString().padStart(8, '0')
    return LocalDate.parse(str, DateTimeFormatter.ofPattern("yyyyMMdd"))
}

fun Int.untisToLocalTime(): LocalTime {
    val str = this.toString().padStart(4, '0')
    return LocalTime.of(str.substring(0, 2).toInt(), str.substring(2, 4).toInt())
}

fun LocalDate.toUntisDate(): Int =
    format(DateTimeFormatter.ofPattern("yyyyMMdd")).toInt()

fun String.toSessionCookie(): String = "JSESSIONID=$this"

// =============================================================
// UNTIS API HELPER
// =============================================================
object UntisApiHelper {

    private var requestCounter = 1
    private fun nextId() = (requestCounter++).toString()

    // ── JSON-RPC URL ──────────────────────────────────────────
    fun buildJsonRpcUrl(server: String, school: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/jsonrpc.do?school=${school.trim()}"
    }

    // ── REST Timetable URL ────────────────────────────────────
    fun buildRestTimetableUrl(
        server: String,
        studentId: Int,
        startDate: LocalDate,
        endDate: LocalDate
    ): String {
        val host  = server.trim().lowercase().removeSuffix(".webuntis.com")
        val start = startDate.toString()   // ISO: "2026-06-01"
        val end   = endDate.toString()     // ISO: "2026-06-06"
        return "https://$host.webuntis.com/WebUntis/api/rest/view/v1/timetable/entries" +
                "?start=$start&end=$end&format=1&resourceType=STUDENT" +
                "&resources=$studentId&periodTypes=&timetableType=MY_TIMETABLE&layout=START_TIME"
    }

    // ── Token URL ─────────────────────────────────────────────
    fun buildTokenUrl(server: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/api/token/new"
    }

    // ── Messages URLs ─────────────────────────────────────────
    fun buildMessagesUrl(server: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/api/rest/view/v1/messages"
    }

    fun buildMessageDetailUrl(server: String, messageId: Int): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/api/rest/view/v1/messages/$messageId"
    }

    fun buildWebUntisMessagesPageUrl(server: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/#/basic/messages"
    }

    fun buildAttachmentStorageUrl(server: String, attachmentId: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        val encId = URLEncoder.encode(attachmentId.trim(), "UTF-8")
        return "https://$host.webuntis.com/WebUntis/api/rest/view/v1/messages/$encId/attachmentstorageurl"
    }

    fun buildMessageAttachmentUrls(
        server: String,
        messageId: Int,
        att: MessageAttachment
    ): List<String> {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        val base = "https://$host.webuntis.com"
        val effectiveMsgId = if (att.messageId > 0) att.messageId else messageId
        val urls = LinkedHashSet<String>()

        att.downloadUrl?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            val resolved = when {
                raw.startsWith("http://", ignoreCase = true) ||
                    raw.startsWith("https://", ignoreCase = true) -> raw
                raw.startsWith("/") -> "$base$raw"
                else -> "$base/WebUntis/${raw.trimStart('/')}"
            }
            urls.add(resolved)
        }

        val attId = att.id.trim()
        val storageId = att.storageId.trim()
        val encId = attId.takeIf { it.isNotBlank() }?.let { URLEncoder.encode(it, "UTF-8") }
        val encStorageId = storageId.takeIf { it.isNotBlank() }?.let { URLEncoder.encode(it, "UTF-8") }

        if (effectiveMsgId > 0 && encId != null) {
            urls.add("$base/WebUntis/api/rest/view/v1/messages/$effectiveMsgId/attachments/$encId")
            urls.add("$base/WebUntis/api/rest/view/v1/messages/$effectiveMsgId/attachments/$encId/download")
        }

        val effectiveStorage = encStorageId ?: if (att.kind == MessageAttachmentKind.STORAGE) encId else null
        if (effectiveStorage != null) {
            if (effectiveMsgId > 0) {
                urls.add("$base/WebUntis/api/rest/view/v1/messages/$effectiveMsgId/storage/attachments/$effectiveStorage")
            }
            urls.add("$base/WebUntis/api/rest/view/v1/storage/attachments/$effectiveStorage")
            urls.add("$base/WebUntis/api/rest/view/v1/files/$effectiveStorage")
        }

        if (att.kind == MessageAttachmentKind.BLOB && encId != null && effectiveMsgId > 0) {
            urls.add("$base/WebUntis/api/rest/view/v1/messages/$effectiveMsgId/blob/$encId")
        }

        return urls.toList()
    }

    // ── JSON-RPC Request Builders ─────────────────────────────

    fun buildLoginRequest(username: String, password: String) = JsonRpcRequest(
        id = nextId(), method = "authenticate",
        params = LoginParams(user = username, password = password)
    )

    fun buildLogoutRequest() = JsonRpcRequest(
        id = nextId(), method = "logout",
        params = emptyMap<String, String>()
    )

    fun buildGetStudentRequest() = JsonRpcRequest(
        id = nextId(), method = "getStudents",
        params = emptyMap<String, String>()
    )

    fun buildGetKlassenRequest() = JsonRpcRequest(
        id = nextId(), method = "getKlassen",
        params = emptyMap<String, String>()
    )

    fun buildHomeworkRequest(startDate: LocalDate, endDate: LocalDate) = JsonRpcRequest(
        id = nextId(), method = "getHomeWork",
        params = HomeworkParams(
            startDate = startDate.toUntisDate(),
            endDate   = endDate.toUntisDate()
        )
    )

    fun buildGradesRequest() = JsonRpcRequest(
        id = nextId(), method = "getStudentGrades",
        params = emptyMap<String, String>()
    )

    fun buildAbsencesRequest(startDate: LocalDate, endDate: LocalDate) = JsonRpcRequest(
        id = nextId(), method = "getAbsences",
        params = mapOf(
            "startDate" to startDate.toUntisDate(),
            "endDate"   to endDate.toUntisDate()
        )
    )

    // Homework API URL
    fun buildHomeworkRestUrl(
        server: String,
        startDate: LocalDate,
        endDate: LocalDate
    ): String {
        val host  = server.trim().lowercase().removeSuffix(".webuntis.com")
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "https://$host.webuntis.com/WebUntis/api/homeworks/lessons" +
                "?startDate=$start&endDate=$end"
    }

    // Grades overview
    fun buildGradesRestUrl(server: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/api/classreg/grade/gradeoverview"
    }

    // Absences list
    fun buildAbsencesRestUrl(
        server: String,
        studentId: Int,
        startDate: LocalDate,
        endDate: LocalDate
    ): String {
        val host  = server.trim().lowercase().removeSuffix(".webuntis.com")
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "https://$host.webuntis.com/WebUntis/api/classreg/absences/students" +
                "?startDate=$start&endDate=$end&studentId=$studentId&excuseStatusId=-1"
    }

    // Grading List
    fun buildGradingListUrl(
        server: String,
        studentId: Int,
        schoolyearId: Int = 0
    ): String {
        val host      = server.trim().lowercase().removeSuffix(".webuntis.com")
        val yearParam = if (schoolyearId > 0) "&schoolyearId=$schoolyearId" else ""
        return "https://$host.webuntis.com/WebUntis/api/classreg/grade/grading/list" +
                "?studentId=$studentId$yearParam"
    }

    // Grading lesson: all grades for one subject
    fun buildGradingLessonUrl(server: String, studentId: Int, lessonId: Int): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/api/classreg/grade/grading/lesson" +
                "?studentId=$studentId&lessonId=$lessonId"
    }

    // JSON-RPC: getCurrentSchoolYear
    fun buildGetCurrentSchoolYearRequest() = JsonRpcRequest(
        id = nextId(), method = "getCurrentSchoolYear",
        params = emptyMap<String, String>()
    )

    // JSON-RPC: getTimegridUnits
    fun buildTimegridRequest() = JsonRpcRequest(
        id = nextId(), method = "getTimegridUnits",
        params = emptyMap<String, String>()
    )

    fun buildClassRegUrl(
        server: String, studentId: Int,
        startDate: LocalDate, endDate: LocalDate
    ): String {
        val host  = server.trim().lowercase().removeSuffix(".webuntis.com")
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "https://$host.webuntis.com/WebUntis/api/classreg/classregevents" +
                "?startDate=$start&endDate=$end&studentId=$studentId"
    }

    fun buildExamsUrl(
        server: String, studentId: Int,
        startDate: LocalDate, endDate: LocalDate
    ): String {
        val host  = server.trim().lowercase().removeSuffix(".webuntis.com")
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "https://$host.webuntis.com/WebUntis/api/exams" +
                "?startDate=$start&endDate=$end&studentId=$studentId&withGrades=true&klasseId=-1"
    }

    fun buildSchoolSearchUrl() = "https://mobile.webuntis.com/ms/schoolquery2"

    fun buildSchoolSearchRequest(term: String) = SchoolSearchRequest(
        params = listOf(SchoolSearchParam(search = term))
    )

    fun buildTimetableFilterUrl(server: String): String {
        val host  = server.trim().lowercase().removeSuffix(".webuntis.com")
        val start = LocalDate.now().toString()
        val end   = LocalDate.now().plusWeeks(1).toString()
        return "https://$host.webuntis.com/WebUntis/api/rest/view/v1/timetable/filter" +
                "?resourceType=STUDENT&timetableType=MY_TIMETABLE&start=$start&end=$end"
    }

    // ── NEU: Calendar Entry Detail URL ────────────────────────
    fun buildCalendarEntryDetailUrl(
        server: String, studentId: Int, start: LocalDateTime, end: LocalDateTime
    ): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        val fmt  = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
        fun enc(d: LocalDateTime) = URLEncoder.encode(d.format(fmt), "UTF-8")
        return "https://$host.webuntis.com/WebUntis/api/rest/view/v2/calendar-entry/detail" +
                "?elementId=$studentId&elementType=5&endDateTime=${enc(end)}" +
                "&homeworkOption=DUE&startDateTime=${enc(start)}"
    }
}