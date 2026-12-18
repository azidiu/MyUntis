package com.myuntis.app.domain.model

import java.time.LocalDate
import java.time.LocalTime

data class Absence(
    val id: Int,
    val date: LocalDate,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val subjectName: String = "",
    val reason: String = "",
    val detail: String = "",       // extra text / Bemerkung
    val isExcused: Boolean,
    val teacherName: String = "",
    val endDate: LocalDate = date,
    val reasonId: Int = 0,
    val future: Boolean = false,
    val excuseNote: String = "",
    val absenceType: String = "",
    val lessonHours: Double? = null
)

data class AbsenceReasonOption(
    val id: Int,
    val name: String
)

data class AbsenceMeta(
    val reasons: List<AbsenceReasonOption>,
    val defaultReasonId: Int?,
    val defaultDate: LocalDate?,
    val defaultStartTime: LocalTime?,
    val defaultEndTime: LocalTime?
)

data class AbsenceDetail(
    val id: Int,
    val canEdit: Boolean,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val text: String,
    val reasonId: Int?
)

data class AbsencePageResult(
    val absences: List<Absence>,
    val reasons: List<AbsenceReasonOption>,
    val showCreateAbsence: Boolean
)

data class AbsenceStatistics(
    val totalHours: Int,
    val excusedHours: Int,
    val unexcusedHours: Int,
    val absencesBySubject: Map<String, Int> = emptyMap()
)

data class AbsenceLessonBreakdown(
    val startTime: LocalTime,
    val endTime: LocalTime,
    val subjectShort: String,
    val subjectLong: String,
    val hours: Int,
    val isCancelled: Boolean,
    val isSubstituted: Boolean
)

data class AbsenceBreakdown(
    val absence: Absence,
    val countedHours: Int,
    val matchedLessons: List<AbsenceLessonBreakdown>,
    val usesTimetable: Boolean,
    val usesTimegrid: Boolean
)

data class AbsenceDayGroup(
    val date: LocalDate,
    val countedHours: Int,
    val excusedHours: Int,
    val unexcusedHours: Int,
    val entries: List<AbsenceBreakdown>
)

data class AbsenceSubjectOccurrence(
    val date: LocalDate,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val hours: Int,
    val isExcused: Boolean,
    val reason: String,
    val isSubstituted: Boolean
)

data class AbsenceSubjectSummary(
    val subjectShort: String,
    val subjectLong: String,
    val totalHours: Int,
    val excusedHours: Int,
    val unexcusedHours: Int,
    val occurrences: List<AbsenceSubjectOccurrence>
)