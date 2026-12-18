package com.myuntis.app.data.network.model

import com.google.gson.annotations.SerializedName

// =============================================================
// GRADES  –  /WebUntis/api/classreg/grade/gradeoverview
// =============================================================
data class GradesApiResponse(
    @SerializedName("data") val data: GradesData?
)

data class GradesData(
    @SerializedName("grades")   val grades: List<GradeItem> = emptyList(),
    @SerializedName("subjects") val subjects: List<GradeSubject> = emptyList()
)

data class GradeItem(
    @SerializedName("id")           val id: Int,
    @SerializedName("grade")        val grade: String,         // "1", "2", "Sehr gut"
    @SerializedName("subject")      val subject: GradeSubjectRef?,
    @SerializedName("date")         val date: Int?,            // YYYYMMDD
    @SerializedName("lastUpdate")   val lastUpdate: Long?,
    @SerializedName("schoolyear")   val schoolyear: Int?,
    @SerializedName("gradeType")    val gradeType: GradeType?,
    @SerializedName("teacher")      val teacher: GradeTeacher?
)

data class GradeSubjectRef(
    @SerializedName("id")        val id: Int,
    @SerializedName("name")      val name: String,
    @SerializedName("longName")  val longName: String = ""
)

data class GradeSubject(
    @SerializedName("id")       val id: Int,
    @SerializedName("name")     val name: String,
    @SerializedName("longName") val longName: String = ""
)

data class GradeType(
    @SerializedName("id")       val id: Int,
    @SerializedName("name")     val name: String = ""   // "SA", "KA", "Mitarbeit"
)

data class GradeTeacher(
    @SerializedName("id")        val id: Int,
    @SerializedName("name")      val name: String = "",
    @SerializedName("firstName") val firstName: String = "",
    @SerializedName("lastName")  val lastName: String = ""
)

// =============================================================
// ABSENCES  –  /WebUntis/api/classreg/absence/students/list
// =============================================================
data class AbsencesApiResponse(
    @SerializedName("data") val data: AbsencesData?
)

data class AbsencesData(
    @SerializedName("absences")       val absences: List<AbsenceItem> = emptyList(),
    @SerializedName("absenceReasons") val reasons: List<AbsenceReason> = emptyList()
)

data class AbsenceItem(
    @SerializedName("id")              val id: Int,
    @SerializedName("startDate")       val startDate: Int,     // YYYYMMDD
    @SerializedName("startTime")       val startTime: Int,     // HHMM
    @SerializedName("endDate")         val endDate: Int,
    @SerializedName("endTime")         val endTime: Int,
    @SerializedName("isExcused")       val isExcused: Boolean,
    @SerializedName("excuse")          val excuse: AbsenceExcuse?,
    @SerializedName("subject")         val subject: AbsenceSubjectRef?,
    @SerializedName("teachers")        val teachers: List<GradeTeacher> = emptyList(),
    @SerializedName("minutesLate")     val minutesLate: Int = 0,
    @SerializedName("absenceReason")   val absenceReason: AbsenceReason?
)

data class AbsenceExcuse(
    @SerializedName("text")         val text: String? = null,
    @SerializedName("excuseStatus") val excuseStatus: AbsenceStatusRef?
)

data class AbsenceStatusRef(
    @SerializedName("id")   val id: Int,
    @SerializedName("name") val name: String = ""
)

data class AbsenceSubjectRef(
    @SerializedName("id")   val id: Int,
    @SerializedName("name") val name: String = ""
)

data class AbsenceReason(
    @SerializedName("id")   val id: Int,
    @SerializedName("name") val name: String = ""
)



// ── Absences Students (correct endpoint) ──────────────────────
data class AbsencesStudentsResponse(
    @SerializedName("data") val data: AbsencesStudentsData?
)

data class AbsencesStudentsData(
    @SerializedName("showCreateAbsence") val showCreateAbsence: Boolean? = null,
    @SerializedName("count")             val count: Int? = null,
    @SerializedName("absences")          val absences: List<AbsenceStudentItem> = emptyList(),
    @SerializedName("absenceReasons")    val absenceReasons: List<AbsenceReason> = emptyList()
)

data class AbsenceStudentItem(
    @SerializedName("id")           val id: Int,
    @SerializedName("startDate")    val startDate: Int,
    @SerializedName("endDate")      val endDate: Int,
    @SerializedName("startTime")    val startTime: Int,
    @SerializedName("endTime")      val endTime: Int,
    @SerializedName("reason")       val reason: String = "",
    @SerializedName("reasonId")     val reasonId: Int? = null,
    @SerializedName("reasonName")   val reasonName: String? = null,
    @SerializedName("absenceType")  val absenceType: String? = null,
    @SerializedName("text")         val text: String = "",
    @SerializedName("excuseNote")   val excuseNote: String? = null,
    @SerializedName("teacherName")  val teacherName: String? = null,
    @SerializedName("subject")      val subject: String? = null,
    @SerializedName("isExcused")    val isExcused: Boolean,
    @SerializedName("excuseStatus") val excuseStatus: String = "",
    @SerializedName("studentName")  val studentName: String = "",
    @SerializedName("future")       val future: Boolean = false,
    @SerializedName("hours")        val hours: Double? = null,
    @SerializedName("lessonHours")  val lessonHours: Double? = null
)

// ── Absences Meta (/api/classreg/absences/meta) ───────────────
data class AbsencesMetaResponse(
    @SerializedName("data") val data: AbsencesMetaData? = null
)

data class AbsencesMetaData(
    @SerializedName("absenceReasons")       val absenceReasons: List<AbsenceReason> = emptyList(),
    @SerializedName("defaultAbsenceReason") val defaultAbsenceReason: AbsenceReason? = null,
    @SerializedName("defaultDate")          val defaultDate: Int? = null,
    @SerializedName("defaultStartTime")     val defaultStartTime: Int? = null,
    @SerializedName("defaultEndTime")       val defaultEndTime: Int? = null
)

// ── Single Absence Detail (/api/classreg/absences/student) ────
data class AbsenceDetailResponse(
    @SerializedName("data") val data: AbsenceDetailWrapper? = null
)

data class AbsenceDetailWrapper(
    @SerializedName("absence") val absence: AbsenceDetailItem? = null
)

data class AbsenceDetailItem(
    @SerializedName("id")        val id: Int = 0,
    @SerializedName("canEdit")   val canEdit: Boolean = false,
    @SerializedName("startDate") val startDate: Int = 0,
    @SerializedName("endDate")   val endDate: Int = 0,
    @SerializedName("startTime") val startTime: Int = 0,
    @SerializedName("endTime")   val endTime: Int = 0,
    @SerializedName("text")      val text: String? = null,
    @SerializedName("reasonId")  val reasonId: Int? = null
)

// ── Absence Times (/api/classreg/absencetimes/student) ────────
data class AbsenceTimesResponse(
    @SerializedName("data") val data: AbsenceTimesData? = null
)

data class AbsenceTimesData(
    @SerializedName("absenceTimes") val absenceTimes: List<AbsenceTimeItem> = emptyList()
)

data class AbsenceTimeItem(
    @SerializedName("absenceId")   val absenceId: Int = 0,
    @SerializedName("missedMins")  val missedMins: Int = 0,
    @SerializedName("date")        val date: Int = 0,
    @SerializedName("subjectName") val subjectName: String? = null,
    @SerializedName("excused")     val excused: Boolean = false
)

// ── Excuse Report (/reports.do) ───────────────────────────────
data class ExcuseReportResponse(
    @SerializedName("data") val data: ExcuseReportData? = null
)

data class ExcuseReportData(
    @SerializedName("finished")     val finished: Boolean = false,
    @SerializedName("messageId")    val messageId: String? = null,
    @SerializedName("reportParams") val reportParams: String? = null
)