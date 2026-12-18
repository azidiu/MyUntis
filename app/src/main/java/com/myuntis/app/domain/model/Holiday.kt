package com.myuntis.app.domain.model

import java.time.LocalDate

data class Holiday(
    val name: String,
    val longName: String,
    val startDate: LocalDate,
    val endDate: LocalDate
) {
    fun contains(date: LocalDate): Boolean =
        !date.isBefore(startDate) && !date.isAfter(endDate)
}

data class ClassDuty(
    val id: Int,
    val personId: Int,
    val fullName: String,
    val dutyLabel: String
)

enum class TimetableResourceType(val apiValue: String, val label: String) {
    MY("STUDENT", "Mein Plan"),
    CLASS("CLASS", "Klasse"),
    TEACHER("TEACHER", "Lehrer"),
    ROOM("ROOM", "Raum")
}

data class TimetableResourceOption(
    val id: Int,
    val shortName: String,
    val displayName: String,
    val headTeacherUserId: Int? = null,
    val headTeacherName: String? = null
)

data class ProfileLanguage(
    val key: String,
    val name: String
)

data class ProfileGeneralData(
    val pwChangeAllowed: Boolean,
    val email: String,
    val forwardMessageToEmail: Boolean,
    val languageCode: String,
    val userTaskNotifications: Boolean,
    val itemOnStartPage: String?,
    val showLessonsOfDay: Boolean?,
    val showNextDayPeriods: Boolean?
)

data class ProfileAccessData(
    val canUseTotp: Boolean,
    val isTotpRequired: Boolean,
    val secret: String
)

data class TotpSetupData(
    val secret: String,
    val qrText: String
)
