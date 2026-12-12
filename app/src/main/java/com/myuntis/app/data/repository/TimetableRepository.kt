package com.myuntis.app.data.repository

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.mapper.toLessons
import com.myuntis.app.data.network.mapper.toTimegridSlots
import com.myuntis.app.data.network.model.CalendarEntryDetail
import com.myuntis.app.data.network.toSessionCookie
import com.myuntis.app.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import javax.inject.Singleton

// Simple serialization container – no LocalDate/LocalTime in Gson
private data class CachedLesson(
    val id: Int, val date: String, val start: String, val end: String,
    val ss: String, val sl: String, val si: Int,
    val te: List<String>, val ro: List<String>,
    val lt: String, val lc: String
)

private fun Lesson.toCached() = CachedLesson(
    id = id,
    date = date.toString(),
    start = startTime.toString().take(5),
    end = endTime.toString().take(5),
    ss = subject.shortName,
    sl = subject.longName,
    si = subject.id,
    te = teachers, ro = rooms,
    lt = lessonType.name, lc = code.name
)

private fun CachedLesson.toDomain(): Lesson? = try {
    Lesson(
        id = id,
        date = LocalDate.parse(date),
        startTime = LocalTime.parse(start),
        endTime = LocalTime.parse(end),
        subject = Subject(id = si, shortName = ss, longName = sl),
        teachers = te, rooms = ro,
        lessonType = runCatching { LessonType.valueOf(lt) }.getOrDefault(LessonType.REGULAR),
        code = runCatching { LessonCode.valueOf(lc) }.getOrDefault(LessonCode.NONE)
    )
} catch (_: Exception) { null }

@Singleton
class TimetableRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager
) {

    val timegridFlow: Flow<List<TimegridSlot>> = dataStore.timegridSlots

    suspend fun getCachedTimegridSlots(): List<TimegridSlot> =
        dataStore.loadTimegridSlots()

    /** Fetches WebUntis timegrid units via JSON-RPC and caches them per active account. */
    suspend fun fetchTimegridSlots(forceRefresh: Boolean = false): List<TimegridSlot> {
        val cached = dataStore.loadTimegridSlots()
        if (!forceRefresh && cached.isNotEmpty()) return cached

        val credentials = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first() ?: return cached
        if (credentials.server.isBlank() || credentials.school.isBlank()) return cached

        return try {
            val url = UntisApiHelper.buildJsonRpcUrl(credentials.server, credentials.school)
            val resp = apiService.getTimegridUnits(
                url = url,
                sessionCookie = sessionId.toSessionCookie(),
                request = UntisApiHelper.buildTimegridRequest()
            )
            if (resp.code() == 401 || resp.code() == 403 || resp.body()?.error?.code == -8520) {
                throw SessionExpiredException()
            }
            val slots = resp.body()?.result?.toTimegridSlots().orEmpty()
            if (slots.isNotEmpty()) {
                dataStore.saveTimegridSlots(slots)
                slots
            } else {
                cached
            }
        } catch (e: SessionExpiredException) {
            throw e
        } catch (_: Exception) {
            cached
        }
    }

    // ── Public API ────────────────────────────────────────────

    suspend fun getTodayLessons() =
        fetchLessons(LocalDate.now(), LocalDate.now())

    suspend fun getLessonsForRange(startDate: LocalDate, endDate: LocalDate) =
        fetchLessons(startDate, endDate)

    /**
     * Fetches the real timetable for any collection of [dates] (e.g. absence dates
     * outside the ±4 week prefetch window). Clusters nearby weeks to minimize API calls
     * and returns a map with an entry for every requested date (emptyList if no lessons).
     */
    suspend fun getLessonsForDates(dates: Collection<LocalDate>): NetworkResult<Map<LocalDate, List<Lesson>>> {
        val uniqueDates = dates.distinct().sorted()
        if (uniqueDates.isEmpty()) return NetworkResult.Success(emptyMap())

        val mondays = uniqueDates
            .map { it.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
            .distinct()
            .sorted()

        // Cluster nearby Mondays (max 4 weeks per cluster) to keep requests fast
        val clusters = mutableListOf<Pair<LocalDate, LocalDate>>()
        var clusterStart = mondays.first()
        var clusterEnd = clusterStart
        for (i in 1 until mondays.size) {
            val m = mondays[i]
            val withinGap = !m.isAfter(clusterEnd.plusWeeks(2))
            val withinSpan = !m.isAfter(clusterStart.plusWeeks(3))
            if (withinGap && withinSpan) {
                clusterEnd = m
            } else {
                clusters.add(clusterStart to clusterEnd.plusDays(6))
                clusterStart = m
                clusterEnd = m
            }
        }
        clusters.add(clusterStart to clusterEnd.plusDays(6))

        val resultByDate = mutableMapOf<LocalDate, List<Lesson>>()
        var lastError: NetworkResult.Error? = null

        for ((start, end) in clusters) {
            val r = try {
                sessionManager.withRetry {
                    doFetch(start, end, replaceKnownSubjects = false, persistCache = false)
                }
            } catch (e: java.net.UnknownHostException) {
                NetworkResult.Error("Server nicht erreichbar.")
            } catch (e: Exception) {
                NetworkResult.Error(e.localizedMessage ?: "Fehler")
            }

            when (r) {
                is NetworkResult.Success -> {
                    val grouped = r.data.groupBy { it.date }
                    var d = start
                    while (!d.isAfter(end)) {
                        resultByDate[d] = grouped[d].orEmpty()
                        d = d.plusDays(1)
                    }
                }
                is NetworkResult.Error -> lastError = r
                else -> {}
            }
        }

        return if (resultByDate.isNotEmpty() || lastError == null) {
            NetworkResult.Success(resultByDate)
        } else {
            lastError
        }
    }

    // Loads today ±4 weeks in a single network call.
    // Called at login and on manual refresh for instant week-navigation.
    suspend fun prefetchMultipleWeeks(
        center: LocalDate = LocalDate.now(),
        weeksBefore: Int = 3,
        weeksAhead: Int = 5
    ): NetworkResult<List<Lesson>> {
        val monday = center.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val start = monday.minusWeeks(weeksBefore.toLong())
        val end = monday.plusWeeks(weeksAhead.toLong()).plusDays(5)
        return sessionManager.withRetry {
            runCatching { fetchTimegridSlots(forceRefresh = true) }
                .onFailure { if (it is SessionExpiredException) throw it }
            doFetch(start, end, replaceKnownSubjects = true, persistCache = true)
        }
    }

    // Reads the persisted cache from DataStore for the active account.
    suspend fun getCachedLessons(): Map<LocalDate, List<Lesson>> {
        return try {
            val raw = dataStore.loadTimetableCacheRaw()
                ?: return emptyMap()
            val type = object : TypeToken<List<CachedLesson>>() {}.type
            val items: List<CachedLesson> = Gson().fromJson(raw, type)
            items.mapNotNull { it.toDomain() }
                .groupBy { it.date }
        } catch (_: Exception) { emptyMap() }
    }

    /** Extra info for one lesson (exam topic, homework, substitution text ...). */
    suspend fun getLessonDetail(lesson: Lesson): NetworkResult<CalendarEntryDetail> {
        return sessionManager.withRetry {
            val credentials = dataStore.loginCredentials.first()
            val profile = dataStore.userProfile.first()
            val sessionId = dataStore.sessionId.first()
                ?: throw SessionExpiredException("Keine aktive Session.")
            val cookie = sessionId.toSessionCookie()

            val url = UntisApiHelper.buildCalendarEntryDetailUrl(
                credentials.server, profile.personId,
                LocalDateTime.of(lesson.date, lesson.startTime),
                LocalDateTime.of(lesson.date, lesson.endTime)
            )

            val bearer = refreshBearer(credentials.server, cookie)
            var resp = bearer?.let { b ->
                runCatching { apiService.getCalendarEntryDetailBearer(url, "Bearer $b") }.getOrNull()
            }
            if (resp?.isSuccessful != true || resp.body() == null) {
                resp = runCatching { apiService.getCalendarEntryDetail(url, cookie) }.getOrNull()
            }

            if (resp?.code() == 401 || resp?.code() == 403) {
                throw SessionExpiredException()
            }

            val entries = resp?.takeIf { it.isSuccessful }?.body()?.calendarEntries
                ?: throw SessionExpiredException("Details konnten nicht geladen werden.")

            val match = entries.firstOrNull { it.subject?.shortName == lesson.subject.shortName }
                ?: entries.firstOrNull()
                ?: return@withRetry NetworkResult.Error("Keine Details vorhanden.")

            NetworkResult.Success(match)
        }
    }

    // ── Core fetch ────────────────────────────────────────────

    private suspend fun fetchLessons(
        startDate: LocalDate,
        endDate: LocalDate
    ): NetworkResult<List<Lesson>> {
        return try {
            sessionManager.withRetry {
                doFetch(startDate, endDate, replaceKnownSubjects = false, persistCache = true)
            }
        } catch (e: java.net.UnknownHostException) {
            NetworkResult.Error("Server nicht erreichbar.")
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Fehler")
        }
    }

    private suspend fun doFetch(
        startDate: LocalDate,
        endDate: LocalDate,
        replaceKnownSubjects: Boolean,
        persistCache: Boolean = true
    ): NetworkResult<List<Lesson>> {
        val credentials = dataStore.loginCredentials.first()
        val profile = dataStore.userProfile.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val server = credentials.server
        val cookie = sessionId.toSessionCookie()

        val url = UntisApiHelper.buildRestTimetableUrl(
            server = server,
            studentId = profile.personId,
            startDate = startDate,
            endDate = endDate
        )

        val bearer = refreshBearer(server, cookie)
            ?: throw SessionExpiredException("Token-Fehler. Session wird erneuert.")

        val response = apiService.getTimetableRestBearer(url, "Bearer $bearer")

        if (response.code() == 401 || response.code() == 403) {
            throw SessionExpiredException("HTTP ${response.code()}")
        }
        if (!response.isSuccessful) {
            return NetworkResult.Error("HTTP ${response.code()}: ${response.message()}")
        }

        val lessons = response.body()?.toLessons()
            ?.sortedWith(compareBy({ it.date }, { it.startTime }))
            ?: emptyList()

        // Persist to DataStore (merged, pruned to ±6 weeks)
        val mergedLessons = if (persistCache) saveToCache(lessons) else lessons

        // Strictly collect subjects for the active account AND the current school year
        val startYear = TimegridHourCalculator.currentSchoolYearStartYear()
        val yearStart = LocalDate.of(startYear, 9, 1)
        val yearEnd = yearStart.plusYears(1).minusDays(1)

        val sourceLessons = if (replaceKnownSubjects) {
            mergedLessons.ifEmpty { lessons }
        } else {
            lessons
        }

        val currentYearLessons = sourceLessons.filter {
            it.date in yearStart..yearEnd && !it.isCancelled
        }

        if (currentYearLessons.isNotEmpty()) {
            val realSubjects = currentYearLessons
                .map { it.subject.shortName.trim() }
                .filter { it.isNotBlank() && it != "-" && it != "EVT" }
                .distinct()
            val hasEvents = currentYearLessons.any { it.subject.shortName == "EVT" }
            val subjectList = (if (hasEvents) realSubjects + "EVT" else realSubjects).sorted()

            if (replaceKnownSubjects) {
                dataStore.replaceKnownSubjectsForYear(startYear, subjectList)
            } else {
                dataStore.addKnownSubjectsForYear(startYear, subjectList)
            }
        }

        return NetworkResult.Success(lessons)
    }

    // ── Cache helpers ─────────────────────────────────────────

    // Merges new lessons into existing cache, prunes old entries.
    private suspend fun saveToCache(newLessons: List<Lesson>): List<Lesson> {
        if (newLessons.isEmpty()) return getCachedLessons().values.flatten()
        return try {
            val existing = getCachedLessons()
            val newDates = newLessons.map { it.date }.toSet()

            // Keep old lessons whose dates are NOT covered by this fetch
            val preserved = existing.values
                .flatten()
                .filter { it.date !in newDates }

            // Prune: only keep lessons within ±6 weeks of today
            val cutoff = LocalDate.now().minusWeeks(5)
            val limit = LocalDate.now().plusWeeks(7)
            val merged = (preserved + newLessons)
                .filter { it.date >= cutoff && it.date <= limit }

            val json = Gson().toJson(merged.map { it.toCached() })
            dataStore.saveTimetableCacheRaw(json)
            merged
        } catch (_: Exception) {
            newLessons
        }
    }

    private suspend fun refreshBearer(server: String, cookie: String): String? {
        return try {
            val tokenUrl = UntisApiHelper.buildTokenUrl(server)
            val response = apiService.getNewToken(tokenUrl, cookie)
            if (response.code() == 401 || response.code() == 403) {
                throw SessionExpiredException()
            }
            if (response.isSuccessful) {
                response.body()?.string()
                    ?.trim()?.removeSurrounding("\"")
                    ?.takeIf { it.startsWith("ey") }
                    ?.also { dataStore.saveBearerToken(it) }
            } else null
        } catch (e: SessionExpiredException) {
            throw e
        } catch (_: Exception) {
            dataStore.bearerToken.first()
        }
    }
}