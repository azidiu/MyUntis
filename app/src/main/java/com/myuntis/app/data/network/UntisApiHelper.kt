package com.myuntis.app.data.network

import com.myuntis.app.data.network.model.*
import com.myuntis.app.domain.model.MessageAttachment
import com.myuntis.app.domain.model.MessageAttachmentKind
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Base64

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

/**
 * Converts WebUntis meta time values that may arrive as HHMM (e.g. 750 = 07:50)
 * OR minutes since midnight (e.g. 470 = 07:50).
 */
fun Int.untisMetaTimeToHhmm(): Int {
    if (this < 0) return 0
    val hh = this / 100
    val mm = this % 100
    // If invalid minutes (>= 60) or <= 1440 when unambiguous?
    // WebUntis minutes since midnight e.g. 470 -> 4*100+70 (mm=70 >= 60!) or 480 -> 08:00 vs 04:80.
    // Note: HHMM between 0000 and 2359 always has mm < 60, whereas school start/end in HHMM is >= 600.
    // If mm >= 60 OR (this in 1..559 && this % 100 >= 0 && this < 600 && mm < 60 && this / 60 >= 1):
    return if (mm >= 60 || (this in 60..599 && this / 60 <= 23)) {
        val h = (this / 60).coerceIn(0, 23)
        val m = (this % 60).coerceIn(0, 59)
        h * 100 + m
    } else {
        val clampedH = hh.coerceIn(0, 23)
        val clampedM = mm.coerceIn(0, 59)
        clampedH * 100 + clampedM
    }
}

fun LocalTime.toUntisHhmm(): Int = hour * 100 + minute

fun LocalDate.toUntisDate(): Int =
    format(DateTimeFormatter.ofPattern("yyyyMMdd")).toInt()

fun String.toSessionCookie(): String = "JSESSIONID=$this"

// =============================================================
// UNTIS API HELPER
// =============================================================
object UntisApiHelper {

    private var requestCounter = 1
    private fun nextId() = (requestCounter++).toString()

    fun webUntisBaseUrl(server: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis"
    }

    fun buildSchoolAndSessionCookie(sessionId: String, school: String): String {
        val encodedSchool = Base64.getEncoder()
            .encodeToString(school.trim().toByteArray(Charsets.UTF_8))
        return "JSESSIONID=${sessionId.trim()}; schoolname=\"_$encodedSchool\""
    }

    // ── Login / Form-Login / Password Reset / App-Data ────────
    fun buildWebUntisEntryUrl(server: String, school: String): String {
        val encSchool = URLEncoder.encode(school.trim(), "UTF-8").replace("+", "%20")
        return "${webUntisBaseUrl(server)}/?school=$encSchool"
    }

    fun buildFormLoginUrl(server: String): String =
        "${webUntisBaseUrl(server)}/j_spring_security_check"

    fun buildPasswordResetUrl(server: String): String =
        "${webUntisBaseUrl(server)}/passwordReset/resetPassword.do"

    fun buildAppDataCandidateUrls(server: String): List<String> {
        val base = webUntisBaseUrl(server)
        return listOf(
            "$base/api/rest/view/v1/app/data",
            "$base/api/app/data",
            "$base/api/rest/view/v1/users/me/data",
            "$base/api/rest/view/v2/app/data"
        )
    }

    // ── JSON-RPC URL ──────────────────────────────────────────
    fun buildJsonRpcUrl(server: String, school: String): String {
        val encSchool = URLEncoder.encode(school.trim(), "UTF-8").replace("+", "%20")
        return "${webUntisBaseUrl(server)}/jsonrpc.do?school=$encSchool"
    }

    // ── REST Timetable URL ────────────────────────────────────
    fun buildRestTimetableUrl(
        server: String,
        studentId: Int,
        startDate: LocalDate,
        endDate: LocalDate
    ): String = buildTimetableEntriesUrl(
        server = server,
        resourceType = "STUDENT",
        resourceId = studentId,
        timetableType = "MY_TIMETABLE",
        startDate = startDate,
        endDate = endDate
    )

    fun buildTimetableEntriesUrl(
        server: String,
        resourceType: String,
        resourceId: Int,
        timetableType: String,
        startDate: LocalDate,
        endDate: LocalDate
    ): String {
        val start = startDate.toString()
        val end = endDate.toString()
        return "${webUntisBaseUrl(server)}/api/rest/view/v1/timetable/entries" +
            "?start=$start&end=$end&format=1&resourceType=$resourceType" +
            "&resources=$resourceId&periodTypes=&timetableType=$timetableType&layout=START_TIME"
    }

    // ── Token URL ─────────────────────────────────────────────
    fun buildTokenUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/token/new"

    // ── Messages URLs ─────────────────────────────────────────
    fun buildMessagesUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages"

    fun buildMessagesFolderUrl(
        server: String,
        folder: com.myuntis.app.domain.model.MessageFolder,
        start: Int = 0,
        pageSize: Int = 100,
        searchText: String? = null
    ): String {
        val base = webUntisBaseUrl(server)
        val path = when (folder) {
            com.myuntis.app.domain.model.MessageFolder.INBOX -> "$base/api/rest/view/v1/messages"
            com.myuntis.app.domain.model.MessageFolder.SENT -> "$base/api/rest/view/v1/messages/sent"
            com.myuntis.app.domain.model.MessageFolder.DRAFTS -> "$base/api/rest/view/v1/messages/drafts"
        }
        val query = buildString {
            append("?pageSize=$pageSize&start=$start")
            if (!searchText.isNullOrBlank()) {
                append("&searchText=${URLEncoder.encode(searchText.trim(), "UTF-8")}")
            }
        }
        return "$path$query"
    }

    fun buildMessageDetailUrl(server: String, messageId: Int): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/$messageId"

    fun buildMessageDetailForFolderUrl(
        server: String,
        folder: com.myuntis.app.domain.model.MessageFolder,
        messageId: Int
    ): String {
        val base = webUntisBaseUrl(server)
        return when (folder) {
            com.myuntis.app.domain.model.MessageFolder.INBOX -> "$base/api/rest/view/v1/messages/$messageId"
            com.myuntis.app.domain.model.MessageFolder.SENT -> "$base/api/rest/view/v1/messages/sent/$messageId"
            com.myuntis.app.domain.model.MessageFolder.DRAFTS -> "$base/api/rest/view/v1/messages/drafts/$messageId"
        }
    }

    fun buildSentMessageConfirmationStatusUrl(server: String, messageId: Int): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/sent/$messageId/request-confirmation-status"

    fun buildMessageRecipientsUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/recipients/static/persons"

    fun buildMessagePermissionsUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/permissions"

    fun buildMarkAsReadUrl(server: String, messageId: Int): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/$messageId/markasread"

    fun buildReadConfirmationUrl(server: String, messageId: Int): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/$messageId/read-confirmation"

    fun buildRevokeMessageUrl(server: String, messageId: Int): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/$messageId/revoke"

    fun buildDeleteMessagesUrl(server: String, ids: List<Int>): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages?ids=${ids.joinToString(",")}"

    fun buildDeleteSingleMessageUrl(server: String, messageId: Int): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/$messageId"

    fun buildSendMessageUrl(server: String, useV2: Boolean = true): String {
        val ver = if (useV2) "v2" else "v1"
        return "${webUntisBaseUrl(server)}/api/rest/view/$ver/messages"
    }

    fun buildSaveDraftUrl(server: String, draftId: Int? = null, useV2: Boolean = true): String {
        val ver = if (useV2) "v2" else "v1"
        val base = "${webUntisBaseUrl(server)}/api/rest/view/$ver/messages/drafts"
        return if (draftId != null && draftId > 0) "$base/$draftId" else base
    }

    fun buildReplyFormUrl(server: String, messageId: Int): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/$messageId/reply-form?contentAsHtml=false"

    fun buildSendReplyUrl(server: String, messageId: Int, useV2: Boolean = true): String {
        val ver = if (useV2) "v2" else "v1"
        return "${webUntisBaseUrl(server)}/api/rest/view/$ver/messages/$messageId/reply"
    }

    fun buildWebUntisMessagesPageUrl(server: String): String {
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        return "https://$host.webuntis.com/WebUntis/#/basic/messages"
    }

    fun buildAttachmentStorageUrl(server: String, attachmentId: String): String {
        val encId = URLEncoder.encode(attachmentId.trim(), "UTF-8")
        return "${webUntisBaseUrl(server)}/api/rest/view/v1/messages/$encId/attachmentstorageurl"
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
                urls.add("$base/WebUntis/api/rest/view/v1/messages/$effectiveMsgId/storage/$effectiveStorage")
            }
            urls.add("$base/WebUntis/api/rest/view/v1/messages/$effectiveStorage/content")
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

    fun buildGetHolidaysRequest() = JsonRpcRequest(
        id = nextId(), method = "getHolidays",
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
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "${webUntisBaseUrl(server)}/api/homeworks/lessons?startDate=$start&endDate=$end"
    }

    // Grades overview
    fun buildGradesRestUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/classreg/grade/gradeoverview"

    // Absences list (with optional pagination)
    fun buildAbsencesRestUrl(
        server: String,
        studentId: Int,
        startDate: LocalDate,
        endDate: LocalDate,
        page: Int = 0
    ): String {
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "${webUntisBaseUrl(server)}/api/classreg/absences/students" +
            "?startDate=$start&endDate=$end&studentId=$studentId&excuseStatusId=-1" +
            "&limit=100&pageSize=100&page=$page"
    }

    fun buildAbsencesMetaUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/classreg/absences/meta"

    fun buildAbsenceDetailUrl(server: String, absenceId: Int): String =
        "${webUntisBaseUrl(server)}/api/classreg/absences/student?absenceId=$absenceId"

    fun buildAbsenceTimesUrl(
        server: String,
        studentId: Int,
        startDate: LocalDate,
        endDate: LocalDate
    ): String {
        val start = startDate.toUntisDate()
        val end = endDate.toUntisDate()
        return "${webUntisBaseUrl(server)}/api/classreg/absencetimes/student" +
            "?startDate=$start&endDate=$end&studentId=$studentId&excuseStatusId=-1" +
            "&excludeAbsences=false&excludeLateness=false"
    }

    fun buildCreateSelfAbsenceUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/classreg/absences/students/self"

    fun buildEditAbsenceUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/classreg/absences/students/edit"

    fun buildDeleteAbsencesUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/classreg/absences/students"

    fun buildExcuseReportUrl(
        server: String,
        startDate: LocalDate,
        endDate: LocalDate,
        absenceIds: List<Int>
    ): String {
        val sd = startDate.toUntisDate()
        val ed = endDate.toUntisDate()
        val idsQuery = absenceIds.take(100).joinToString("") { "&id=$it" }
        return "${webUntisBaseUrl(server)}/reports.do" +
            "?name=Excuse&format=pdf&rpt_sd=$sd&rpt_ed=$ed" +
            "&excuseStatusId=1&withLateness=true&withAbsences=true&excuseGroup=1$idsQuery"
    }

    fun buildExcuseReportDownloadUrl(
        server: String,
        messageId: String,
        reportParams: String
    ): String {
        val encMsgId = URLEncoder.encode(messageId, "UTF-8")
        val cleanParams = reportParams.trimStart('?', '&')
        return "${webUntisBaseUrl(server)}/reports.do?msgId=$encMsgId&$cleanParams"
    }

    // Grading List
    fun buildGradingListUrl(
        server: String,
        studentId: Int,
        schoolyearId: Int = 0
    ): String {
        val yearParam = if (schoolyearId > 0) "&schoolyearId=$schoolyearId" else ""
        return "${webUntisBaseUrl(server)}/api/classreg/grade/grading/list?studentId=$studentId$yearParam"
    }

    // Grading lesson: all grades for one subject
    fun buildGradingLessonUrl(server: String, studentId: Int, lessonId: Int): String =
        "${webUntisBaseUrl(server)}/api/classreg/grade/grading/lesson?studentId=$studentId&lessonId=$lessonId"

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
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "${webUntisBaseUrl(server)}/api/classreg/classregevents?startDate=$start&endDate=$end&studentId=$studentId"
    }

    fun buildClassServicesUrl(
        server: String,
        startDate: LocalDate,
        endDate: LocalDate
    ): String =
        "${webUntisBaseUrl(server)}/api/classreg/classservices" +
            "?startDate=${startDate.toUntisDate()}&endDate=${endDate.toUntisDate()}"

    fun buildExamsUrl(
        server: String, studentId: Int,
        startDate: LocalDate, endDate: LocalDate
    ): String {
        val start = startDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        val end   = endDate.format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        return "${webUntisBaseUrl(server)}/api/exams?startDate=$start&endDate=$end&studentId=$studentId&withGrades=true&klasseId=-1"
    }

    fun buildSchoolSearchUrl() = "https://mobile.webuntis.com/ms/schoolquery2"

    fun buildSchoolSearchRequest(term: String) = SchoolSearchRequest(
        params = listOf(SchoolSearchParam(search = term))
    )

    fun buildTimetableFilterUrl(server: String): String =
        buildTimetableFilterForTypeUrl(
            server = server,
            resourceType = "STUDENT",
            timetableType = "MY_TIMETABLE"
        )

    fun buildTimetableFilterForTypeUrl(
        server: String,
        resourceType: String,
        timetableType: String = "STANDARD",
        startDate: LocalDate = LocalDate.now(),
        endDate: LocalDate = startDate.plusDays(5)
    ): String =
        "${webUntisBaseUrl(server)}/api/rest/view/v1/timetable/filter" +
            "?resourceType=$resourceType&timetableType=$timetableType&start=$startDate&end=$endDate"

    fun buildCalendarEntryDetailUrl(
        server: String, studentId: Int, start: LocalDateTime, end: LocalDateTime
    ): String {
        val fmt  = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
        fun enc(d: LocalDateTime) = URLEncoder.encode(d.format(fmt), "UTF-8")
        return "${webUntisBaseUrl(server)}/api/rest/view/v2/calendar-entry/detail" +
            "?elementId=$studentId&elementType=5&endDateTime=${enc(end)}" +
            "&homeworkOption=DUE&startDateTime=${enc(start)}"
    }

    // ── Account / Profile / 2FA URLs ──────────────────────────
    fun buildProfileGeneralUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/profile/general"

    fun buildProfileAccessUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/profile/access"

    fun buildProfileLanguagesUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/profile/languages"

    fun buildProfilePasswordUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/profile/access/password"

    fun buildProfileTotpCreateUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/profile/access/totp/create"

    fun buildProfileTotpUrl(server: String): String =
        "${webUntisBaseUrl(server)}/api/profile/access/totp"
}