package com.myuntis.app.data.repository

import android.content.Context
import com.google.gson.Gson
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.ClassicWriteClient
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.mapper.toDomainAbsences
import com.myuntis.app.data.network.model.GradingLesson
import com.myuntis.app.data.network.model.GradingListResponse
import com.myuntis.app.data.network.toSessionCookie
import com.myuntis.app.data.network.toUntisDate
import com.myuntis.app.data.network.toUntisHhmm
import com.myuntis.app.data.network.untisMetaTimeToHhmm
import com.myuntis.app.data.network.untisToLocalDate
import com.myuntis.app.data.network.untisToLocalTime
import com.myuntis.app.domain.model.Absence
import com.myuntis.app.domain.model.AbsenceDetail
import com.myuntis.app.domain.model.AbsenceMeta
import com.myuntis.app.domain.model.AbsencePageResult
import com.myuntis.app.domain.model.AbsenceReasonOption
import com.myuntis.app.domain.model.GradeEntry
import com.myuntis.app.domain.model.MessageRecipientPerson
import com.myuntis.app.domain.model.SubjectWithGrades
import com.myuntis.app.domain.model.TimetableResourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class SchoolYearOption(val id: Int, val name: String)

@Singleton
class GradesRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager,
    private val classicWriteClient: ClassicWriteClient,
    private val timetableRepository: TimetableRepository,
    @ApplicationContext private val context: Context
) {
    private val gson = Gson()

    // ── PUBLIC: Grades ─────────────────────────────────────────
    suspend fun getSubjectGrades(yearId: Int? = null): NetworkResult<List<SubjectWithGrades>> {
        return try {
            sessionManager.withRetry {
                fetchSubjectGradesOnce(yearId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            NetworkResult.Error("Server nicht erreichbar.")
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Fehler beim Laden der Noten")
        }
    }

    private suspend fun fetchSubjectGradesOnce(yearId: Int?): NetworkResult<List<SubjectWithGrades>> {
        val credentials = dataStore.loginCredentials.first()
        val profile = dataStore.userProfile.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val cookie = sessionId.toSessionCookie()
        val server = credentials.server
        val school = credentials.school
        val studentId = profile.personId

        // Get Bearer token FIRST – some servers (e.g. lbshi) require it
        val bearer = fetchFreshBearer(server, cookie)

        // A past school year was picked → no searching needed
        if (yearId != null) {
            val url = UntisApiHelper.buildGradingListUrl(server, studentId, yearId)
            val data = fetchGradingList(url, cookie, bearer)?.data
                ?: return NetworkResult.Error("Dieses Schuljahr konnte nicht geladen werden.")
            return loadSubjects(
                server, studentId, cookie, bearer,
                lessons = data.lessons,
                finalMarks = data.finalMarkByLessonId.mapValues { it.value.assignedMark?.name ?: "" },
                yearStart = data.finalMarkByLessonId.values.firstOrNull()?.schoolyear?.startDate
            )
        }

        // ── Always ask the server for the CURRENT school year ──
        val rpcYearId = fetchCurrentSchoolYearId(server, school, cookie)

        val today = LocalDate.now()
        val cachedId = dataStore.schoolyearId.first()

        // Year IDs to probe: RPC answer first, then last known ID and the next few
        val yearIds = buildList {
            if (rpcYearId > 0) add(rpcYearId)
            if (cachedId > 0) for (i in 0..6) add(cachedId + i)
        }.distinct()

        // 1) Known IDs first (RPC answer, cached ID and the next few)
        val knownIds = yearIds
        var found = probeYears(server, studentId, cookie, bearer, knownIds, today)

        // 2) If RPC returned the current schoolyearId but finalMarkByLessonId has no schoolyear dates yet
        if (found == null && rpcYearId > 0) {
            val rpcUrl = UntisApiHelper.buildGradingListUrl(server, studentId, rpcYearId)
            val rpcResp = fetchGradingList(rpcUrl, cookie, bearer)
            if (rpcResp?.data != null && rpcResp.data.lessons.isNotEmpty()) {
                found = rpcYearId to rpcResp
            }
        }

        // 3) Try server default (no schoolyearId query param)
        if (found == null) {
            val defaultUrl = UntisApiHelper.buildGradingListUrl(server, studentId, 0)
            val defaultResp = fetchGradingList(defaultUrl, cookie, bearer)
            if (defaultResp?.data != null && defaultResp.data.lessons.isNotEmpty()) {
                val resolvedId = defaultResp.data.finalMarkByLessonId.values
                    .firstOrNull()?.schoolyear?.resolvedId?.takeIf { it > 0 }
                    ?: rpcYearId.takeIf { it > 0 }
                    ?: cachedId
                found = resolvedId to defaultResp
            }
        }

        // 4) Nothing known / nothing matched → scan a wide range once
        if (found == null) {
            val scanIds = (20..150).filter { it !in knownIds }
            found = probeYears(server, studentId, cookie, bearer, scanIds, today)
        }

        if (found == null) {
            return NetworkResult.Error(
                "Das aktuelle Schuljahr konnte nicht ermittelt werden.\nBitte Refresh versuchen."
            )
        }

        val foundYearId = found.first
        val listData = found.second.data
            ?: return NetworkResult.Error("Noten konnten nicht geladen werden.")

        // Remember the correct ID for this account
        if (foundYearId > 0) {
            dataStore.saveSchoolYearId(foundYearId)
        }

        val finalMap = listData.finalMarkByLessonId
        return loadSubjects(
            server, studentId, cookie, bearer,
            lessons = listData.lessons,
            finalMarks = finalMap.mapValues { it.value.assignedMark?.name ?: "" },
            yearStart = finalMap.values.firstOrNull()?.schoolyear?.startDate
        )
    }

    // ── PUBLIC: Absences (read + paginate + management) ────────

    suspend fun getAbsences(): NetworkResult<List<Absence>> {
        return when (val r = getAbsencesPage()) {
            is NetworkResult.Success -> NetworkResult.Success(r.data.absences)
            is NetworkResult.Error -> r
            is NetworkResult.Loading -> NetworkResult.Loading
        }
    }

    suspend fun getAbsencesPage(): NetworkResult<AbsencePageResult> {
        return try {
            sessionManager.withRetry {
                fetchAbsencesPageOnce()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            NetworkResult.Error("Server nicht erreichbar.")
        } catch (_: Exception) {
            NetworkResult.Error("Fehlstunden konnten nicht geladen werden")
        }
    }

    private suspend fun fetchAbsencesPageOnce(): NetworkResult<AbsencePageResult> {
        val credentials = dataStore.loginCredentials.first()
        val profile = dataStore.userProfile.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val cookie = sessionId.toSessionCookie()
        val server = credentials.server
        val studentId = profile.personId

        val now = LocalDate.now()
        val startDate = if (now.monthValue >= 9) {
            LocalDate.of(now.year, 9, 1)
        } else {
            LocalDate.of(now.year - 1, 9, 1)
        }
        val endDate = startDate.plusYears(1).minusDays(1)
        val bearer = fetchFreshBearer(server, cookie)

        val collected = mutableListOf<Absence>()
        var showCreate = false
        val reasonsMap = LinkedHashMap<Int, AbsenceReasonOption>()
        var expectedCount: Int? = null

        for (page in 0 until 50) {
            val url = UntisApiHelper.buildAbsencesRestUrl(server, studentId, startDate, endDate, page)
            val rBearer = bearer?.let {
                try { apiService.getAbsencesStudentsBearer(url, "Bearer $it") } catch (_: Exception) { null }
            }
            val data = if (rBearer?.isSuccessful == true && rBearer.body()?.data != null) {
                rBearer.body()?.data
            } else {
                val rCookie = try { apiService.getAbsencesStudents(url, cookie) } catch (_: Exception) { null }
                if (rCookie?.isSuccessful == true && rCookie.body()?.data != null) {
                    rCookie.body()?.data
                } else {
                    if (page == 0) {
                        val code = rBearer?.code() ?: rCookie?.code() ?: 0
                        if (code == 401 || code == 403 || (rBearer == null && rCookie == null)) {
                            throw SessionExpiredException("Session abgelaufen ($code)")
                        }
                        return NetworkResult.Error("Fehlstunden konnten nicht geladen werden (HTTP $code)")
                    }
                    break
                }
            }

            if (data == null) break
            if (page == 0) {
                showCreate = data.showCreateAbsence == true
                expectedCount = data.count
            }
            data.absenceReasons
                .filter { it.name.trim().isNotEmpty() && it.name.trim() != "---" }
                .forEach { reason ->
                    reasonsMap.putIfAbsent(reason.id, AbsenceReasonOption(reason.id, reason.name.trim()))
                }

            val pageItems = data.toDomainAbsences()
            collected.addAll(pageItems)

            if (pageItems.isEmpty() || pageItems.size < 100) break
            val targetCount = expectedCount
            if (targetCount != null && collected.size >= targetCount) break
        }

        val sorted = collected
            .distinctBy { it.id }
            .sortedWith(compareByDescending<Absence> { it.date }.thenByDescending { it.startTime })

        return NetworkResult.Success(
            AbsencePageResult(
                absences = sorted,
                reasons = reasonsMap.values.toList(),
                showCreateAbsence = showCreate
            )
        )
    }

    suspend fun getAbsencesMeta(): NetworkResult<AbsenceMeta> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildAbsencesMetaUrl(credentials.server)

                val rBearer = bearer?.let {
                    runCatching { apiService.getAbsencesMetaBearer(url, "Bearer $it") }.getOrNull()
                }
                val resp = rBearer?.takeIf { it.isSuccessful && it.body()?.data != null }
                    ?: runCatching { apiService.getAbsencesMeta(url, cookie) }.getOrNull()

                if (resp?.code() == 401 || resp?.code() == 403) {
                    throw SessionExpiredException("Session abgelaufen (${resp.code()})")
                }
                val data = resp?.takeIf { it.isSuccessful }?.body()?.data
                    ?: return@withRetry NetworkResult.Error("Abwesenheits-Metadaten nicht verfügbar.")

                val reasons = data.absenceReasons
                    .filter { it.name.trim().isNotEmpty() && it.name.trim() != "---" }
                    .map { AbsenceReasonOption(it.id, it.name.trim()) }
                val defaultDate = data.defaultDate?.takeIf { it > 0 }?.let {
                    runCatching { it.untisToLocalDate() }.getOrNull()
                }
                val defaultStart = data.defaultStartTime?.takeIf { it >= 0 }?.let { raw ->
                    runCatching { raw.untisMetaTimeToHhmm().untisToLocalTime() }.getOrNull()
                }
                val defaultEnd = data.defaultEndTime?.takeIf { it >= 0 }?.let { raw ->
                    runCatching { raw.untisMetaTimeToHhmm().untisToLocalTime() }.getOrNull()
                }

                NetworkResult.Success(
                    AbsenceMeta(
                        reasons = reasons,
                        defaultReasonId = data.defaultAbsenceReason?.id?.takeIf { id -> reasons.any { it.id == id } },
                        defaultDate = defaultDate,
                        defaultStartTime = defaultStart,
                        defaultEndTime = defaultEnd
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Metadaten konnten nicht geladen werden")
        }
    }

    suspend fun getAbsenceDetail(absenceId: Int): NetworkResult<AbsenceDetail> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildAbsenceDetailUrl(credentials.server, absenceId)

                val rBearer = bearer?.let {
                    runCatching { apiService.getAbsenceDetailBearer(url, "Bearer $it") }.getOrNull()
                }
                val resp = rBearer?.takeIf { it.isSuccessful && it.body()?.data?.absence != null }
                    ?: runCatching { apiService.getAbsenceDetail(url, cookie) }.getOrNull()

                if (resp?.code() == 401 || resp?.code() == 403) {
                    throw SessionExpiredException("Session abgelaufen (${resp.code()})")
                }
                val item = resp?.takeIf { it.isSuccessful }?.body()?.data?.absence
                    ?: return@withRetry NetworkResult.Error("Details zum Eintrag konnten nicht geladen werden.")

                val startDate = runCatching { item.startDate.untisToLocalDate() }.getOrElse { LocalDate.now() }
                val endDate = runCatching { item.endDate.untisToLocalDate() }.getOrElse { startDate }
                NetworkResult.Success(
                    AbsenceDetail(
                        id = item.id,
                        canEdit = item.canEdit,
                        startDate = startDate,
                        endDate = endDate,
                        startTime = runCatching { item.startTime.untisToLocalTime() }.getOrElse { LocalTime.of(8, 0) },
                        endTime = runCatching { item.endTime.untisToLocalTime() }.getOrElse { LocalTime.of(9, 0) },
                        text = item.text?.trim().orEmpty(),
                        reasonId = item.reasonId
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Details konnten nicht geladen werden")
        }
    }

    suspend fun createSelfAbsence(
        startDate: LocalDate,
        startTime: LocalTime,
        endDate: LocalDate,
        endTime: LocalTime,
        text: String,
        reasonId: Int?
    ): NetworkResult<Unit> {
        if (endDate.isBefore(startDate) || (endDate == startDate && !endTime.isAfter(startTime))) {
            return NetworkResult.Error("Das Ende muss nach dem Beginn liegen.")
        }
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val profile = dataStore.userProfile.first()
                val url = UntisApiHelper.buildCreateSelfAbsenceUrl(credentials.server)
                val bodyMap = linkedMapOf<String, Any>(
                    "studentId" to profile.personId,
                    "startDate" to startDate.toUntisDate(),
                    "startTime" to startTime.toUntisHhmm(),
                    "endDate" to endDate.toUntisDate(),
                    "endTime" to endTime.toUntisHhmm(),
                    "text" to text.trim().take(1000)
                )
                if (reasonId != null && reasonId > 0) {
                    bodyMap["reasonId"] = reasonId
                }

                when (val res = classicWriteClient.postClassicWrite(url, gson.toJson(bodyMap))) {
                    is NetworkResult.Success -> NetworkResult.Success(Unit)
                    is NetworkResult.Error -> {
                        if (res.isSessionExpired) throw SessionExpiredException(res.message)
                        res
                    }
                    is NetworkResult.Loading -> NetworkResult.Loading
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Abwesenheit konnte nicht gemeldet werden")
        }
    }

    suspend fun editAbsence(
        absenceId: Int,
        text: String,
        reasonId: Int?
    ): NetworkResult<Unit> {
        val detailRes = getAbsenceDetail(absenceId)
        val detail = when (detailRes) {
            is NetworkResult.Success -> detailRes.data
            is NetworkResult.Error -> return detailRes
            is NetworkResult.Loading -> return NetworkResult.Loading
        }
        if (!detail.canEdit) {
            return NetworkResult.Error("Diese Abwesenheit kann nicht mehr direkt bearbeitet werden.")
        }
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val url = UntisApiHelper.buildEditAbsenceUrl(credentials.server)
                val bodyMap = linkedMapOf<String, Any>(
                    "absenceId" to detail.id,
                    "startDate" to detail.startDate.toUntisDate(),
                    "startTime" to detail.startTime.toUntisHhmm(),
                    "endDate" to detail.endDate.toUntisDate(),
                    "endTime" to detail.endTime.toUntisHhmm(),
                    "text" to text.trim().take(1000)
                )
                val effectiveReason = reasonId ?: detail.reasonId
                if (effectiveReason != null && effectiveReason > 0) {
                    bodyMap["reasonId"] = effectiveReason
                }
                when (val res = classicWriteClient.postClassicWrite(url, gson.toJson(bodyMap))) {
                    is NetworkResult.Success -> NetworkResult.Success(Unit)
                    is NetworkResult.Error -> {
                        if (res.isSessionExpired) throw SessionExpiredException(res.message)
                        res
                    }
                    is NetworkResult.Loading -> NetworkResult.Loading
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Abwesenheit konnte nicht geändert werden")
        }
    }

    suspend fun deleteAbsences(absenceIds: List<Int>): NetworkResult<Unit> {
        val uniqueIds = absenceIds.distinct()
        if (uniqueIds.isEmpty()) return NetworkResult.Success(Unit)
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val url = UntisApiHelper.buildDeleteAbsencesUrl(credentials.server)
                for (chunk in uniqueIds.chunked(50)) {
                    val json = gson.toJson(mapOf("absenceIds" to chunk))
                    when (val res = classicWriteClient.deleteClassicWrite(url, json)) {
                        is NetworkResult.Success -> Unit
                        is NetworkResult.Error -> {
                            if (res.isSessionExpired) throw SessionExpiredException(res.message)
                            return@withRetry res
                        }
                        is NetworkResult.Loading -> Unit
                    }
                }
                NetworkResult.Success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Abwesenheit konnte nicht gelöscht werden")
        }
    }

    suspend fun loadExcuseRecipientSuggestions(): NetworkResult<Pair<List<MessageRecipientPerson>, Int?>> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val profile = dataStore.userProfile.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildMessageRecipientsUrl(credentials.server)

                val rBearer = bearer?.let {
                    runCatching { apiService.getMessageRecipientsBearer(url, "Bearer $it") }.getOrNull()
                }
                val resp = rBearer?.takeIf { it.isSuccessful && it.body() != null }
                    ?: runCatching { apiService.getMessageRecipients(url, cookie) }.getOrNull()

                if (resp?.code() == 401) throw SessionExpiredException("Session abgelaufen (401)")
                if (resp?.code() == 403) {
                    return@withRetry NetworkResult.Error(
                        "Nachrichtenfunktion für Entschuldigungen nicht freigeschaltet.",
                        code = 403
                    )
                }
                val sections = resp?.takeIf { it.isSuccessful }?.body().orEmpty()
                val classTeachers = mutableListOf<MessageRecipientPerson>()
                val allTeachers = mutableListOf<MessageRecipientPerson>()

                sections.forEach { sec ->
                    val type = sec.type?.uppercase().orEmpty()
                    val mapped = sec.persons.orEmpty().mapNotNull { p ->
                        val id = p.userId ?: p.id ?: return@mapNotNull null
                        val name = p.displayName?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        MessageRecipientPerson(
                            userId = id,
                            displayName = name,
                            tags = p.tags.orEmpty(),
                            sectionType = type
                        )
                    }
                    if (type.contains("CLASS_TEACHER")) {
                        classTeachers.addAll(mapped)
                    }
                    allTeachers.addAll(mapped)
                }

                val uniquePersons = (classTeachers + allTeachers).distinctBy { it.userId }
                val primaryClassTeachers = classTeachers.filter { p ->
                    p.tags.none { t ->
                        t.contains("DEPUTY", ignoreCase = true) ||
                            t.contains("STELLVERTRETER", ignoreCase = true)
                    }
                }

                // Match against student's own class headTeacher if available
                var suggestedId: Int? = primaryClassTeachers.firstOrNull()?.userId
                    ?: classTeachers.firstOrNull()?.userId
                val classOptionsRes = runCatching {
                    timetableRepository.getTimetableFilterOptions(TimetableResourceType.CLASS)
                }.getOrNull()
                if (classOptionsRes is NetworkResult.Success && profile.className.isNotBlank()) {
                    val classMatch = classOptionsRes.data.firstOrNull {
                        it.shortName.equals(profile.className, ignoreCase = true) ||
                            it.displayName.equals(profile.className, ignoreCase = true)
                    }
                    val headId = classMatch?.headTeacherUserId
                    val headName = classMatch?.headTeacherName
                    val matched = uniquePersons.firstOrNull { p ->
                        (headId != null && p.userId == headId) ||
                            (!headName.isNullOrBlank() && p.displayName.contains(headName, ignoreCase = true))
                    }
                    if (matched != null) {
                        suggestedId = matched.userId
                    }
                }

                NetworkResult.Success(uniquePersons to suggestedId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Empfänger konnten nicht geladen werden")
        }
    }

    suspend fun sendExcuseMessage(
        absence: Absence,
        recipientPersonId: Int,
        reasonText: String,
        note: String
    ): NetworkResult<Unit> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val profile = dataStore.userProfile.first()
                val studentLabel = profile.fullName.ifBlank { credentials.username }
                val dateFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)
                val dateText = absence.date.format(dateFmt)
                val timeText = "${absence.startTime.toString().take(5)} – ${absence.endTime.toString().take(5)} Uhr"
                val subject = "Entschuldigung: $studentLabel ($dateText)"

                val htmlContent = buildString {
                    append("<p>Sehr geehrte Lehrkraft,</p>")
                    append("<p>hiermit entschuldige ich die Abwesenheit von <strong>${escapeHtml(studentLabel)}</strong> am <strong>$dateText</strong> ($timeText).</p>")
                    if (reasonText.isNotBlank()) {
                        append("<p><strong>Grund:</strong> ${escapeHtml(reasonText.trim())}</p>")
                    }
                    if (note.isNotBlank()) {
                        append("<p>${escapeHtml(note.trim()).replace("\n", "<br/>")}</p>")
                    }
                    append("<p>Mit freundlichen Grüßen<br/>${escapeHtml(studentLabel)}</p>")
                }

                val payload = mapOf(
                    "subject" to subject,
                    "content" to htmlContent,
                    "recipientOption" to "PERSON_INDIVIDUAL",
                    "recipientPersonIds" to listOf(recipientPersonId),
                    "draftMessageId" to null
                )
                val json = gson.toJson(payload)
                val urlV2 = UntisApiHelper.buildSendMessageUrl(credentials.server, useV2 = true)
                var res = classicWriteClient.executeMultipartMessageWrite("POST", urlV2, json, emptyList())
                if (res is NetworkResult.Error && res.code == 404) {
                    val urlV1 = UntisApiHelper.buildSendMessageUrl(credentials.server, useV2 = false)
                    res = classicWriteClient.executeMultipartMessageWrite("POST", urlV1, json, emptyList())
                }

                when (res) {
                    is NetworkResult.Success -> NetworkResult.Success(Unit)
                    is NetworkResult.Error -> {
                        if (res.isSessionExpired) throw SessionExpiredException(res.message)
                        res
                    }
                    is NetworkResult.Loading -> NetworkResult.Loading
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Entschuldigung konnte nicht gesendet werden")
        }
    }

    suspend fun getSentExcuseSubjects(): List<String> = withContext(Dispatchers.IO) {
        try {
            val credentials = dataStore.loginCredentials.first()
            val sessionId = dataStore.sessionId.first() ?: return@withContext emptyList()
            val cookie = sessionId.toSessionCookie()
            val bearer = fetchFreshBearer(credentials.server, cookie)
            val url = UntisApiHelper.buildMessagesFolderUrl(
                server = credentials.server,
                folder = com.myuntis.app.domain.model.MessageFolder.SENT,
                start = 0,
                pageSize = 100
            )
            val rBearer = bearer?.let {
                runCatching { apiService.getMessagesBearer(url, "Bearer $it") }.getOrNull()
            }
            val body = rBearer?.takeIf { it.isSuccessful }?.body()
                ?: runCatching { apiService.getMessages(url, cookie) }.getOrNull()
                    ?.takeIf { it.isSuccessful }?.body()
                ?: return@withContext emptyList()

            (body.sentMessages.orEmpty() + body.messages.orEmpty() + body.incomingMessages.orEmpty())
                .mapNotNull { it.subject?.trim() }
                .filter { it.contains("Entschuldigung", ignoreCase = true) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun downloadExcusePdf(absences: List<Absence>): NetworkResult<File> {
        if (absences.isEmpty()) {
            return NetworkResult.Error("Keine Fehlstunden für den PDF-Export vorhanden.")
        }
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val fullCookie = UntisApiHelper.buildSchoolAndSessionCookie(sessionId, credentials.school)
                val simpleCookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, simpleCookie)

                val startDate = absences.minOf { it.date }
                val endDate = absences.maxOf { it.date }
                val ids = absences.map { it.id }.take(100)
                val statusUrl = UntisApiHelper.buildExcuseReportUrl(credentials.server, startDate, endDate, ids)

                var reportData: com.myuntis.app.data.network.model.ExcuseReportData? = null
                for (attempt in 0 until 4) {
                    val resp = if (!bearer.isNullOrBlank()) {
                        runCatching {
                            apiService.getExcuseReportStatusBearer(statusUrl, "Bearer $bearer", fullCookie)
                        }.getOrNull()
                    } else null
                    val finalResp = resp?.takeIf { it.isSuccessful && it.body()?.data != null }
                        ?: runCatching { apiService.getExcuseReportStatus(statusUrl, fullCookie) }.getOrNull()

                    if (finalResp?.code() == 401 || finalResp?.code() == 403) {
                        throw SessionExpiredException("Session abgelaufen (${finalResp.code()})")
                    }
                    reportData = finalResp?.takeIf { it.isSuccessful }?.body()?.data
                    if (reportData?.finished == true &&
                        !reportData.messageId.isNullOrBlank() &&
                        !reportData.reportParams.isNullOrBlank()
                    ) {
                        break
                    }
                    if (attempt < 3) delay(600)
                }

                val msgId = reportData?.messageId?.takeIf { it.isNotBlank() }
                val params = reportData?.reportParams?.takeIf { it.isNotBlank() }
                if (reportData?.finished != true || msgId == null || params == null) {
                    return@withRetry NetworkResult.Error("Entschuldigungs-PDF konnte nicht erstellt werden.")
                }

                val downloadUrl = UntisApiHelper.buildExcuseReportDownloadUrl(credentials.server, msgId, params)
                val bytes = classicWriteClient.downloadReportPdf(downloadUrl, fullCookie, bearer)
                    ?: return@withRetry NetworkResult.Error("PDF-Download fehlgeschlagen.")

                val outFile = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "excuses").apply { mkdirs() }
                    val file = File(dir, "Entschuldigung_${LocalDate.now()}.pdf")
                    file.writeBytes(bytes)
                    file
                }
                NetworkResult.Success(outFile)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "PDF-Export fehlgeschlagen")
        }
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    // ─────────────────────────────────────────────────────────────
    // PRIVATE HELPERS
    // ─────────────────────────────────────────────────────────────

    private suspend fun loadSubjects(
        server: String,
        studentId: Int,
        cookie: String,
        bearer: String?,
        lessons: List<GradingLesson>,
        finalMarks: Map<String, String>,
        yearStart: String?
    ): NetworkResult<List<SubjectWithGrades>> {
        if (lessons.isEmpty()) return NetworkResult.Success(emptyList())

        val diag = GradeDiag()

        // Safety net: ignore grades older than (start of this school year - 1 month)
        val minDate = yearStart?.let { runCatching { LocalDate.parse(it).minusMonths(1) }.getOrNull() }
            ?: LocalDate.now().let { t ->
                (if (t.monthValue >= 9) LocalDate.of(t.year, 9, 1)
                else LocalDate.of(t.year - 1, 9, 1)).minusMonths(1)
            }

        val subjects = coroutineScope {
            lessons.map { lesson ->
                async {
                    loadLessonGrades(
                        server = server,
                        studentId = studentId,
                        cookie = cookie,
                        bearer = bearer,
                        diag = diag,
                        lesson = lesson,
                        finalMark = finalMarks[lesson.id.toString()] ?: "",
                        minDate = minDate
                    )
                }
            }.awaitAll()
        }

        val nonNullSubjects = subjects.filterNotNull()
        if (nonNullSubjects.isEmpty() && diag.authExpired.get() > 0) {
            throw SessionExpiredException("Session während des Ladens der Noten abgelaufen.")
        }

        val result = nonNullSubjects
            .filter { it.entries.isNotEmpty() }
            .sortedBy { it.subjectShort }

        // Every single request failed → real error. Otherwise "no grades" is a valid answer.
        if (result.isEmpty() && diag.failed.get() == lessons.size) {
            return NetworkResult.Error("Noten der Fächer konnten nicht geladen werden.\nBitte Refresh versuchen.")
        }
        return NetworkResult.Success(result)
    }

    /** School years the student has data for: current one first, then older ones. */
    suspend fun getAvailableSchoolYears(): List<SchoolYearOption> {
        val result = try {
            sessionManager.withRetry {
                val list = fetchAvailableSchoolYearsOnce()
                if (list.isEmpty()) NetworkResult.Error("Keine Schuljahre gefunden")
                else NetworkResult.Success(list)
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return (result as? NetworkResult.Success)?.data ?: emptyList()
    }

    private suspend fun fetchAvailableSchoolYearsOnce(): List<SchoolYearOption> {
        val credentials = dataStore.loginCredentials.first()
        val profile = dataStore.userProfile.first()
        val sessionId = dataStore.sessionId.first() ?: throw SessionExpiredException()
        val currentId = dataStore.schoolyearId.first()
        if (currentId <= 0) return emptyList()

        val cookie = sessionId.toSessionCookie()
        val bearer = fetchFreshBearer(credentials.server, cookie)
        val ids = (currentId downTo (currentId - 8).coerceAtLeast(1)).toList()

        return coroutineScope {
            ids.map { id ->
                async {
                    val url = UntisApiHelper.buildGradingListUrl(credentials.server, profile.personId, id)
                    val data = fetchGradingList(url, cookie, bearer)?.data
                    val sy = data?.finalMarkByLessonId?.values?.firstOrNull()?.schoolyear
                    if (data != null && data.lessons.isNotEmpty() && sy != null)
                        SchoolYearOption(id, sy.name) else null
                }
            }.awaitAll()
        }
            .filterNotNull()
            .distinctBy { it.name }
            .sortedByDescending { it.id }
    }

    /**
     * Tries the given school year IDs (10 at a time, in parallel).
     * Returns the first ID whose school year contains today, with its response.
     */
    private suspend fun probeYears(
        server: String,
        studentId: Int,
        cookie: String,
        bearer: String?,
        ids: List<Int>,
        today: LocalDate
    ): Pair<Int, GradingListResponse>? {
        for (chunk in ids.chunked(10)) {
            val results = coroutineScope {
                chunk.map { id ->
                    async {
                        val url = UntisApiHelper.buildGradingListUrl(server, studentId, id)
                        val resp = fetchGradingList(url, cookie, bearer)
                        val data = resp?.data
                        val sy = data?.finalMarkByLessonId?.values?.firstOrNull()?.schoolyear

                        val matches = data != null && data.lessons.isNotEmpty() && sy != null &&
                            runCatching {
                                LocalDate.parse(sy.startDate) <= today &&
                                    today <= LocalDate.parse(sy.endDate)
                            }.getOrDefault(false)

                        if (matches && resp != null) id to resp else null
                    }
                }.awaitAll()
            }
            results.firstNotNullOfOrNull { it }?.let { return it }
        }
        return null
    }

    private suspend fun fetchGradingList(
        url: String,
        cookie: String,
        bearer: String?
    ): GradingListResponse? {
        var bearerCode = 0
        if (bearer != null) {
            val rBearer = try { apiService.getGradingListBearer(url, "Bearer $bearer") }
            catch (_: Exception) { null }
            bearerCode = rBearer?.code() ?: 0
            if (rBearer?.isSuccessful == true && rBearer.body()?.data != null) {
                return rBearer.body()
            }
        }

        val rCookie = try { apiService.getGradingList(url, cookie) }
        catch (_: Exception) { null }
        val cookieCode = rCookie?.code() ?: 0
        if (rCookie?.isSuccessful == true && rCookie.body()?.data != null) {
            return rCookie.body()
        }

        val authExpired = if (bearer != null) {
            (bearerCode == 401 || bearerCode == 403) &&
                (cookieCode == 401 || cookieCode == 403 || cookieCode == 0)
        } else {
            cookieCode == 401 || cookieCode == 403
        }
        if (authExpired) {
            throw SessionExpiredException()
        }

        return null
    }

    private suspend fun loadLessonGrades(
        server: String,
        studentId: Int,
        cookie: String,
        bearer: String?,
        lesson: GradingLesson,
        finalMark: String,
        diag: GradeDiag,
        minDate: LocalDate
    ): SubjectWithGrades? {
        return try {
            val url = UntisApiHelper.buildGradingLessonUrl(server, studentId, lesson.id)

            var rBearer: retrofit2.Response<com.myuntis.app.data.network.model.GradingLessonResponse>? = null
            if (bearer != null) {
                rBearer = try { apiService.getGradingLessonBearer(url, "Bearer $bearer") }
                catch (_: Exception) { null }
            }

            var resp = rBearer?.takeIf { it.isSuccessful && it.body()?.data != null }
            if (resp == null) {
                val rCookie = try { apiService.getGradingLesson(url, cookie) }
                catch (_: Exception) { null }
                if (rCookie?.isSuccessful == true && rCookie.body()?.data != null) {
                    resp = rCookie
                } else {
                    val bearerAuthFail = bearer != null && (rBearer?.code() == 401 || rBearer?.code() == 403)
                    val cookieAuthFail = rCookie?.code() == 401 || rCookie?.code() == 403
                    if ((bearer == null && cookieAuthFail) || (bearerAuthFail && (cookieAuthFail || rCookie == null))) {
                        diag.authExpired.incrementAndGet()
                        return null
                    }
                }
            }

            val grades = resp?.body()?.data?.grades
                ?: run { diag.failed.incrementAndGet(); return null }
            diag.rawGrades.addAndGet(grades.size)

            val entries = grades.mapNotNull { item ->
                val mark = item.mark ?: return@mapNotNull null
                if (mark.markValue <= 0 || mark.markDisplayValue <= 0.0) {
                    diag.droppedMark.incrementAndGet(); return@mapNotNull null
                }
                val date = item.date.untisToLocalDate()
                if (date < minDate) {
                    diag.droppedDate.incrementAndGet(); return@mapNotNull null
                }

                GradeEntry(
                    id = item.id,
                    markName = mark.name.ifBlank { mark.markDisplayValue.toString() },
                    markValue = mark.markDisplayValue,
                    description = item.text.trim(),
                    examType = item.examType?.name ?: "",
                    date = date,
                    markSchemaId = item.markSchemaId
                )
            }.sortedByDescending { it.date }

            if (entries.isEmpty()) return null

            SubjectWithGrades(
                lessonId = lesson.id,
                subjectShort = lesson.subjects.ifBlank { "?" },
                subjectLong = lesson.subjects.ifBlank { "?" },
                teachers = lesson.teachers,
                entries = entries,
                finalMarkName = finalMark
            )
        } catch (_: Exception) { null }
    }

    // Asks the server which school year is current TODAY (no cache!)
    private suspend fun fetchCurrentSchoolYearId(
        server: String,
        school: String,
        cookie: String
    ): Int {
        return try {
            val rpcUrl = UntisApiHelper.buildJsonRpcUrl(server, school)
            val resp = apiService.getCurrentSchoolYear(
                url = rpcUrl,
                sessionCookie = cookie,
                request = UntisApiHelper.buildGetCurrentSchoolYearRequest()
            )
            if (resp.code() == 401 || resp.code() == 403 || resp.body()?.error?.code == -8520) {
                throw SessionExpiredException()
            }
            resp.body()?.result?.id ?: 0
        } catch (e: SessionExpiredException) {
            throw e
        } catch (_: Exception) { 0 }
    }

    private suspend fun fetchFreshBearer(server: String, cookie: String): String? {
        return try {
            val tokenUrl = UntisApiHelper.buildTokenUrl(server)
            val response = apiService.getNewToken(tokenUrl, cookie)
            if (response.code() == 401 || response.code() == 403) {
                throw SessionExpiredException()
            }
            if (response.isSuccessful) {
                val token = response.body()?.string()
                    ?.trim()
                    ?.removeSurrounding("\"")
                    ?.takeIf { it.isNotBlank() && it.startsWith("ey") }
                if (token != null) {
                    dataStore.saveBearerToken(token)
                    token
                } else {
                    dataStore.bearerToken.first()
                }
            } else {
                dataStore.bearerToken.first()
            }
        } catch (e: SessionExpiredException) {
            throw e
        } catch (_: Exception) {
            dataStore.bearerToken.first()
        }
    }
}

private class GradeDiag {
    val authExpired = java.util.concurrent.atomic.AtomicInteger(0)
    val failed = java.util.concurrent.atomic.AtomicInteger(0)
    val rawGrades = java.util.concurrent.atomic.AtomicInteger(0)
    val droppedMark = java.util.concurrent.atomic.AtomicInteger(0)
    val droppedDate = java.util.concurrent.atomic.AtomicInteger(0)
}