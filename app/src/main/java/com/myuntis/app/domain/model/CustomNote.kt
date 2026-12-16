package com.myuntis.app.domain.model

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CustomNote(
    val id: String,
    val title: String,
    val description: String = "",
    val dueDate: String? = null, // ISO yyyy-MM-dd
    val dueTime: String? = null, // HH:mm
    val notifyEnabled: Boolean = false,
    val isCompleted: Boolean = false,
    val reminderSent: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun dueLocalDate(): LocalDate? = dueDate?.takeIf { it.isNotBlank() }?.let {
        runCatching { LocalDate.parse(it) }.getOrNull()
    }

    fun dueLocalTime(): LocalTime? = dueTime?.takeIf { it.isNotBlank() }?.let {
        runCatching { LocalTime.parse(it) }.getOrNull()
    }

    fun reminderDateTime(): LocalDateTime? {
        val date = dueLocalDate() ?: return null
        val time = dueLocalTime() ?: LocalTime.of(9, 0)
        return date.atTime(time)
    }

    fun isOverdue(now: LocalDateTime = LocalDateTime.now()): Boolean {
        if (isCompleted) return false
        val date = dueLocalDate() ?: return false
        val time = dueLocalTime()
        return if (time != null) date.atTime(time).isBefore(now) else date.isBefore(now.toLocalDate())
    }

    fun formattedDateTime(now: LocalDate = LocalDate.now()): String? {
        val date = dueLocalDate() ?: return dueLocalTime()?.format(TIME_FMT)
        val dateLabel = when (date) {
            now -> "Heute"
            now.plusDays(1) -> "Morgen"
            now.minusDays(1) -> "Gestern"
            else -> if (date.year == now.year) {
                date.format(DATE_SHORT_FMT)
            } else {
                date.format(DATE_LONG_FMT)
            }
        }
        val time = dueLocalTime()
        return if (time != null) "$dateLabel · ${time.format(TIME_FMT)}" else dateLabel
    }

    companion object {
        private val DATE_SHORT_FMT = DateTimeFormatter.ofPattern("EEE, dd.MM.", Locale.GERMAN)
        private val DATE_LONG_FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)
    }
}
