package com.myuntis.app.data.network.mapper

import com.myuntis.app.data.network.model.*
import com.myuntis.app.data.network.untisToLocalDate
import com.myuntis.app.data.network.untisToLocalTime
import com.myuntis.app.domain.model.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

// ── null/blank guard ──────────────────────────────────────────
private fun String?.clean(): String? =
    this?.trim()?.takeIf { it.isNotBlank() && it.lowercase() != "null" }

// =============================================================
// REST TIMETABLE  (modern WebUntis API)
// =============================================================

fun List<ApiTimegridDay>.toTimegridSlots(): List<TimegridSlot> =
    flatMap { dayEntry ->
        val dayOfWeek = when (dayEntry.day) {
            2 -> 1 // Monday
            3 -> 2 // Tuesday
            4 -> 3 // Wednesday
            5 -> 4 // Thursday
            6 -> 5 // Friday
            7 -> 6 // Saturday
            1 -> 7 // Sunday
            else -> null
        } ?: return@flatMap emptyList()

        dayEntry.timeUnits.mapNotNull { unit ->
            runCatching {
                val start = unit.startTime.untisToLocalTime()
                val end = unit.endTime.untisToLocalTime()
                if (end <= start) null
                else TimegridSlot(
                    dayOfWeek = dayOfWeek,
                    name = unit.name.clean() ?: "",
                    startTime = start,
                    endTime = end
                )
            }.getOrNull()
        }.sortedBy { it.startTime }
    }

fun RestTimetableResponse.toLessons(): List<Lesson> =
    days.flatMap { day ->
        val date = try {
            LocalDate.parse(day.date)
        } catch (e: Exception) { return@flatMap emptyList() }

        day.gridEntries.mapNotNull { entry ->
            entry.toLesson(date)
        }
    }

fun RestGridEntry.toLesson(date: LocalDate): Lesson? {
    // Parse ISO time strings ("2026-06-03T07:50" → "07:50")
    val startTime = try {
        LocalTime.parse(duration.start.substringAfter("T"))
    } catch (e: Exception) { return null }

    val endTime = try {
        LocalTime.parse(duration.end.substringAfter("T"))
    } catch (e: Exception) { return null }

    if (endTime <= startTime) return null

    // Teachers are always in position1 (fall back to removed if current is absent)
    val teachers = position1
        ?.mapNotNull { item -> item.current?.shortName.clean() }
        ?.distinct()
        ?.ifEmpty {
            position1.mapNotNull { item -> item.removed?.shortName.clean() }.distinct()
        }
        ?: emptyList()

    val hasSubjectEntity = position2?.any {
        it.current?.type.equals("SUBJECT", ignoreCase = true) ||
            it.removed?.type.equals("SUBJECT", ignoreCase = true)
    } == true

    val isNormal = type.uppercase() in setOf(
        "NORMAL_TEACHING_PERIOD", "EXAM", "ADDITIONAL_PERIOD", "SUBSTITUTION"
    ) || (!type.equals("EVENT", ignoreCase = true) && hasSubjectEntity)

    val subject: Subject
    val rooms: List<String>

    if (isNormal) {
        // position2 = Subject (check current first, then removed for cancelled/swapped lessons)
        val subjectEntity = position2
            ?.firstOrNull { it.current?.type.equals("SUBJECT", ignoreCase = true) }?.current
            ?: position2?.firstOrNull { it.removed?.type.equals("SUBJECT", ignoreCase = true) }?.removed
            ?: position2?.firstOrNull { it.current != null }?.current
            ?: position2?.firstOrNull { it.removed != null }?.removed

        val short = subjectEntity?.shortName.clean()
            ?: name.clean()?.takeIf { it.length <= 20 }
            ?: "-"
        val long = subjectEntity?.longName.clean() ?: short

        subject = Subject(id = ids.firstOrNull() ?: 0, shortName = short, longName = long)
        rooms = position3
            ?.mapNotNull { it.current?.shortName.clean() }
            ?.distinct()
            ?.ifEmpty {
                position3.mapNotNull { it.removed?.shortName.clean() }.distinct()
            }
            ?: emptyList()
    } else {
        // EVENT / unknown type:
        // Use a single fixed subject so ALL events share one color in Settings.
        // The actual event name goes into longName for display in Day view.
        val eventName = (position2?.firstOrNull()?.current?.shortName.clean()
            ?: position2?.firstOrNull()?.removed?.shortName.clean()
            ?: name.clean())
            ?.takeIf { it.length < 40 }  // reject suspiciously long strings
            ?: "Veranstaltung"

        subject = Subject(
            id        = 0,
            shortName = "EVT",          // fixed key → one entry in Settings
            longName  = eventName       // real name shown in Day view
        )
        rooms = emptyList()
    }

    // Check if an entry marked CANCELLED actually carries a replacement (teacher/subject/room swap)
    val allPositions = listOfNotNull(position1, position2, position3).flatten()
    val hasReplacementInEntry = allPositions.any { item ->
        val cur = item.current
        val rem = item.removed
        val curStatus = cur?.status?.uppercase().orEmpty()
        curStatus == "ADDED" || (
            cur != null && rem != null &&
                curStatus != "REMOVED" && curStatus != "CANCELLED" &&
                cur.shortName != rem.shortName
            )
    }
    val hasPositionChange = allPositions.any { item ->
        item.removed != null || item.current?.status.equals("ADDED", ignoreCase = true)
    }

    return Lesson(
        id         = ids.firstOrNull() ?: 0,
        date       = date,
        startTime  = startTime,
        endTime    = endTime,
        subject    = subject,
        teachers   = teachers,
        rooms      = rooms,
        lessonType = when (type.uppercase()) {
            "EXAM" -> LessonType.EXAM   // Prüfung → gelbe Rahmenlinie
            else   -> LessonType.REGULAR
        },
        code = when {
            status.equals("CANCELLED", ignoreCase = true) && hasReplacementInEntry ->
                LessonCode.IRREGULAR   // Ersatz / Raumwechsel / Fächertausch → Unterricht findet statt
            status.equals("CANCELLED", ignoreCase = true) ->
                LessonCode.CANCELLED   // Entfällt → rot
            type.equals("ADDITIONAL_PERIOD", ignoreCase = true) ->
                LessonCode.ADDITIONAL  // hinzugef. Stunde → grün
            status.equals("CHANGED", ignoreCase = true) || hasPositionChange ->
                LessonCode.IRREGULAR   // Vertretung → grün
            else ->
                LessonCode.NONE
        }
    )
}

// =============================================================
// OLD JSON-RPC MAPPERS  (kept for homework/grades/absences)
// =============================================================

fun ApiHomework.toHomework(): Homework {
    val subjectRef = subjects.firstOrNull()
    return Homework(
        id               = id,
        subjectName      = subjectRef?.longName.clean() ?: subjectRef?.name.clean() ?: "-",
        subjectShortName = subjectRef?.name.clean() ?: "-",
        text             = text,
        dueDate          = dueDate.untisToLocalDate(),
        assignedDate     = date.untisToLocalDate(),
        teacherName      = teachers.firstOrNull()?.name.clean() ?: "",
        isCompleted      = completed
    )
}

fun ApiGrade.toGrade(): Grade {
    val gradeFloat = grade.name.toFloatOrNull() ?: 0f
    return Grade(
        id               = id,
        subjectName      = subject.longName.clean() ?: subject.name.clean() ?: "-",
        subjectShortName = subject.name.clean() ?: "-",
        grade            = gradeFloat,
        gradeText        = grade.name,
        examType         = examType?.name.clean() ?: "",
        date             = date.untisToLocalDate(),
        teacherName      = teachers.firstOrNull()?.name.clean() ?: ""
    )
}

fun ApiAbsence.toAbsence(): Absence {
    return Absence(
        id          = id,
        date        = startDate.untisToLocalDate(),
        startTime   = startTime.untisToLocalTime(),
        endTime     = endTime.untisToLocalTime(),
        subjectName = subject?.name.clean() ?: "",
        reason      = excuse?.text.clean() ?: excuse?.excuseStatus?.name.clean() ?: "",
        isExcused   = isExcused,
        teacherName = teachers.firstOrNull()?.name.clean() ?: ""
    )
}

fun ApiMessagesResponse.toMessages(
    folder: MessageFolder = MessageFolder.INBOX
): List<Message> {
    val confirmationList = readConfirmationMessages.orEmpty().map {
        it.toMessage(requiresConfirmation = true, isDetailLoaded = false, folder = folder)
    }
    val primaryList = when (folder) {
        MessageFolder.INBOX -> (incomingMessages.orEmpty() + messages.orEmpty())
        MessageFolder.SENT -> (sentMessages.orEmpty() + messages.orEmpty() + incomingMessages.orEmpty())
        MessageFolder.DRAFTS -> (draftMessages.orEmpty() + messages.orEmpty() + incomingMessages.orEmpty())
    }.map {
        it.toMessage(requiresConfirmation = false, isDetailLoaded = false, folder = folder)
    }
    return (confirmationList + primaryList)
        .distinctBy { it.id }
        .sortedByDescending { it.sentDateTime }
}

fun ApiMessageItem.toMessage(
    requiresConfirmation: Boolean = false,
    isDetailLoaded: Boolean = false,
    folder: MessageFolder = MessageFolder.INBOX
): Message {
    val dateTime = runCatching {
        sentDateTime.clean()?.let { LocalDateTime.parse(it, DateTimeFormatter.ISO_DATE_TIME) }
    }.getOrNull() ?: LocalDateTime.now()

    val mappedAttachments = buildList {
        fun mapAttachment(
            att: ApiMessageAttachment,
            kind: MessageAttachmentKind
        ): MessageAttachment? {
            val resolvedId = att.id.clean()
                ?: att.attachmentId.clean()
                ?: att.fileId.clean()
                ?: ""
            val resolvedStorageId = att.storageId.clean()
                ?: att.storageKey.clean()
                ?: att.key.clean()
                ?: ""
            val resolvedUrl = att.downloadUrl.clean()
                ?: att.url.clean()
                ?: att.href.clean()
                ?: att.link.clean()
            val resolvedMime = att.mimeType.clean() ?: att.contentType.clean()
            val resolvedName = att.name.clean()
                ?: att.fileName.clean()
                ?: att.title.clean()
                ?: resolvedUrl?.substringAfterLast('/')?.substringBefore('?')?.takeIf { it.isNotBlank() }
                ?: "Anhang"

            if (resolvedId.isBlank() && resolvedStorageId.isBlank() && resolvedUrl.isNullOrBlank()) {
                return null
            }

            val resolvedKind = if (
                att.link.clean() != null || att.href.clean() != null
            ) MessageAttachmentKind.LINK else kind

            return MessageAttachment(
                id = resolvedId,
                storageId = resolvedStorageId,
                name = resolvedName,
                downloadUrl = resolvedUrl,
                mimeType = resolvedMime,
                size = att.size ?: 0L,
                kind = resolvedKind,
                messageId = id
            )
        }

        attachments.orEmpty().mapNotNull { mapAttachment(it, MessageAttachmentKind.FILE) }.forEach(::add)
        storageAttachments.orEmpty().mapNotNull { mapAttachment(it, MessageAttachmentKind.STORAGE) }.forEach(::add)
        blobAttachment?.let { mapAttachment(it, MessageAttachmentKind.BLOB) }?.let(::add)
    }.distinctBy { "${it.id}|${it.storageId}|${it.downloadUrl}|${it.name}" }

    val mappedReplies = replyHistory.orEmpty().map { reply ->
        val replyTime = runCatching {
            reply.sentDateTime.clean()?.let { LocalDateTime.parse(it, DateTimeFormatter.ISO_DATE_TIME) }
        }.getOrNull() ?: dateTime
        MessageReply(
            id = reply.id,
            sender = reply.sender?.displayName.clean() ?: "Unbekannt",
            sentDateTime = replyTime,
            body = reply.content.clean() ?: ""
        )
    }

    val fullBody = content?.trim()?.takeIf { it.lowercase() != "null" }
        ?: body?.trim()?.takeIf { it.lowercase() != "null" }
        ?: bodyContent?.trim()?.takeIf { it.lowercase() != "null" }
        ?: ""

    val previewText = contentPreview?.trim()?.takeIf { it.lowercase() != "null" }
        ?: fullBody.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(140)

    val personNames = recipientPersons.orEmpty().mapNotNull { it.displayName.clean() }
    val groupNames = recipientGroups.orEmpty().mapNotNull { it.displayName.clean() ?: it.name.clean() }
    val recipientsText = (personNames + groupNames).distinct().joinToString(", ")
    val recipientIds = recipientPersons.orEmpty().mapNotNull { it.userId ?: it.id }

    val confirmDate = requestConfirmation?.confirmationDate.clean()
        ?: requestConfirmation?.confirmedDateTime.clean()
    val needsConfirm = requiresConfirmation || (
        requestConfirmation != null &&
            (requestConfirmation.allowSendRequestConfirmation == true ||
                (requestConfirmation.isConfirmationRequested == true && confirmDate == null))
        )

    return Message(
        id = id,
        subject = subject.clean() ?: "Ohne Betreff",
        preview = previewText,
        body = fullBody,
        sender = sender?.displayName.clean() ?: if (folder == MessageFolder.SENT) "Ich" else "Schule",
        senderClass = sender?.className.clean() ?: "",
        sentDateTime = dateTime,
        isRead = if (folder != MessageFolder.INBOX) true else (isMessageRead ?: isRead ?: isDetailLoaded),
        hasAttachments = hasAttachments || mappedAttachments.isNotEmpty(),
        isReply = isReply,
        requiresConfirmation = needsConfirm,
        isDetailLoaded = isDetailLoaded || fullBody.isNotBlank(),
        attachments = mappedAttachments,
        replyHistory = mappedReplies,
        allowDeletion = allowMessageDeletion,
        isReplyAllowed = isReplyAllowed,
        isRevoked = isRevoked == true,
        recipientsSummary = recipientsText,
        recipientPersonIds = recipientIds,
        confirmationConfirmedCount = requestConfirmationStatus?.confirmedRequestCount,
        confirmationTotalCount = requestConfirmationStatus?.totalRequestCount,
        confirmationDate = confirmDate,
        allowSendRequestConfirmation = requestConfirmation?.allowSendRequestConfirmation == true,
        folder = folder
    )
}
// =============================================================
// HOMEWORK REST MAPPER
// =============================================================
// Converts the new homework API response to domain Homework objects.
// The subject is stored as "SHORT (Long Name)" in the lesson object.
// We need to cross-reference homework.lessonId → lesson.subject
// =============================================================

fun HomeworkData.toDomainHomework(completedIds: Set<Int>): List<Homework> {
    // Build lookup map: lessonId → HomeworkLesson
    val lessonMap = lessons.associateBy { it.id }

    return homeworks.map { hw ->
        val lesson = lessonMap[hw.lessonId]

        // Parse "ENGL (Englisch)" → shortName="ENGL", longName="Englisch"
        val (shortName, longName) = parseSubjectString(lesson?.subject)

        Homework(
            id               = hw.id,
            subjectName      = longName,
            subjectShortName = shortName,
            text             = hw.text.trim().ifBlank { hw.remark?.trim() ?: "Keine Details" },
            dueDate          = hw.dueDate.untisToLocalDate(),
            assignedDate     = hw.date.untisToLocalDate(),
            teacherName      = "",   // Not in this API endpoint
            isCompleted      = completedIds.contains(hw.id) || hw.completed
        )
    }
}

// Parse "ENGL (Englisch)" → Pair("ENGL", "Englisch")
// Parse "M (Mathematik)"  → Pair("M", "Mathematik")
// Parse "M4 (M4)"         → Pair("M4", "M4")
// Parse ""                → Pair("-", "-")
private fun parseSubjectString(raw: String?): Pair<String, String> {
    if (raw.isNullOrBlank()) return Pair("-", "-")

    val parenStart = raw.lastIndexOf('(')
    val parenEnd   = raw.lastIndexOf(')')

    return if (parenStart > 0 && parenEnd > parenStart) {
        val short = raw.substring(0, parenStart).trim()
        val long  = raw.substring(parenStart + 1, parenEnd).trim()
        Pair(
            short.ifBlank { long },
            long.ifBlank { short }
        )
    } else {
        Pair(raw.trim(), raw.trim())
    }
}
// =============================================================
// GRADES MAPPER
// =============================================================
fun GradesData.toDomainGrades(): List<Grade> {
    val subjectMap = subjects.associateBy { it.id }

    return grades.mapNotNull { item ->
        val gradeFloat = item.grade.toFloatOrNull() ?: return@mapNotNull null
        if (gradeFloat <= 0f || gradeFloat > 5f) return@mapNotNull null

        val subj = item.subject
        val subjectName = when {
            subj?.longName?.isNotBlank() == true -> subj.longName
            subj?.name?.isNotBlank()     == true -> subj.name
            else -> subjectMap[subj?.id]?.longName ?: "-"
        }
        val subjectShort = subj?.name.clean() ?: "-"

        Grade(
            id               = item.id,
            subjectName      = subjectName,
            subjectShortName = subjectShort,
            grade            = gradeFloat,
            gradeText        = gradeFloatToText(gradeFloat),
            examType         = item.gradeType?.name.clean() ?: "",
            date             = item.date?.untisToLocalDate() ?: java.time.LocalDate.now(),
            teacherName      = item.teacher?.let {
                "${it.firstName} ${it.lastName}".trim()
                    .ifBlank { it.name }
            } ?: ""
        )
    }
}

private fun gradeFloatToText(grade: Float): String = when {
    grade <= 1.5f -> "Sehr gut"
    grade <= 2.5f -> "Gut"
    grade <= 3.5f -> "Befriedigend"
    grade <= 4.5f -> "Genügend"
    else          -> "Nicht genügend"
}

// =============================================================
// ABSENCES MAPPER
// =============================================================
fun AbsencesData.toDomainAbsences(): List<Absence> {
    return absences.map { item ->
        Absence(
            id          = item.id,
            date        = item.startDate.untisToLocalDate(),
            endDate     = item.endDate.untisToLocalDate(),
            startTime   = item.startTime.untisToLocalTime(),
            endTime     = item.endTime.untisToLocalTime(),
            subjectName = item.subject?.name.clean() ?: "",
            reason      = item.excuse?.text.clean()
                ?: item.absenceReason?.name.clean()
                ?: "",
            reasonId    = item.absenceReason?.id ?: 0,
            isExcused   = item.isExcused,
            teacherName = item.teachers.firstOrNull()?.name.clean() ?: ""
        )
    }
}

// =============================================================
// ABSENCES STUDENTS MAPPER  (new correct endpoint)
// =============================================================
fun com.myuntis.app.data.network.model.AbsencesStudentsData.toDomainAbsences(): List<Absence> {
    return absences.map { item ->
        val start = runCatching { item.startDate.untisToLocalDate() }.getOrElse { LocalDate.now() }
        val end = runCatching { item.endDate.untisToLocalDate() }.getOrElse { start }
        Absence(
            id          = item.id,
            date        = start,
            endDate     = end,
            startTime   = runCatching { item.startTime.untisToLocalTime() }.getOrElse { LocalTime.of(8, 0) },
            endTime     = runCatching { item.endTime.untisToLocalTime() }.getOrElse { LocalTime.of(9, 0) },
            subjectName = item.subject.clean() ?: "",
            reason      = item.reasonName.clean() ?: item.reason.trim(),
            detail      = item.text.trim(),
            isExcused   = item.isExcused,
            teacherName = item.teacherName.clean() ?: "",
            reasonId    = item.reasonId ?: 0,
            future      = item.future,
            excuseNote  = item.excuseNote.clean() ?: "",
            absenceType = item.absenceType.clean() ?: "",
            lessonHours = item.hours ?: item.lessonHours
        )
    }
}

fun List<ApiHoliday>.toHolidays(): List<Holiday> =
    mapNotNull { h ->
        val name = h.longName.clean() ?: h.name.clean() ?: return@mapNotNull null
        val start = runCatching { h.startDate.untisToLocalDate() }.getOrNull() ?: return@mapNotNull null
        val end = runCatching { h.endDate.untisToLocalDate() }.getOrNull() ?: start
        Holiday(
            name = h.name.clean() ?: name,
            longName = name,
            startDate = start,
            endDate = if (end.isBefore(start)) start else end
        )
    }.sortedBy { it.startDate }