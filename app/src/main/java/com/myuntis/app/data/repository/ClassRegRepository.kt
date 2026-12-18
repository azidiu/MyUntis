package com.myuntis.app.data.repository

import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.model.ClassServiceRole
import com.myuntis.app.data.network.toSessionCookie
import com.myuntis.app.data.network.untisToLocalDate
import com.myuntis.app.data.network.untisToLocalTime
import com.myuntis.app.domain.model.ClassDuty
import com.myuntis.app.domain.model.ClassRegEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ClassRegRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager
) {
    suspend fun getEntries(): NetworkResult<List<ClassRegEntry>> {
        return try {
            sessionManager.withRetry {
                fetchEntriesOnce()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Fehler beim Laden")
        }
    }

    suspend fun getClassServices(): NetworkResult<List<ClassDuty>> {
        return try {
            sessionManager.withRetry {
                fetchClassServicesOnce()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Klassendienste konnten nicht geladen werden")
        }
    }

    private suspend fun fetchEntriesOnce(): NetworkResult<List<ClassRegEntry>> {
        val credentials = dataStore.loginCredentials.first()
        val profile = dataStore.userProfile.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val cookie = sessionId.toSessionCookie()
        val server = credentials.server
        val studentId = profile.personId

        val now = LocalDate.now()
        val startYear = if (now.monthValue >= 9) now.year else now.year - 1
        val startDate = LocalDate.of(startYear, 9, 1)
        val endDate = LocalDate.of(startYear + 1, 7, 1)

        val url = UntisApiHelper.buildClassRegUrl(server, studentId, startDate, endDate)

        // 1) Cookie
        val c = runCatching { apiService.getClassRegEvents(url, cookie) }.getOrNull()
        c?.takeIf { it.isSuccessful }?.body()?.data?.let {
            return NetworkResult.Success(mapRows(it.rows))
        }

        // 2) Bearer
        val bearer = fetchFreshBearer(server, cookie)
            ?: throw SessionExpiredException("Keine Berechtigung. Bitte neu anmelden.")
        val b = runCatching {
            apiService.getClassRegEventsBearer(url, "Bearer $bearer")
        }.getOrNull()
        b?.takeIf { it.isSuccessful }?.body()?.data?.let {
            return NetworkResult.Success(mapRows(it.rows))
        }

        if (c?.code() == 401 || c?.code() == 403 || b?.code() == 401 || b?.code() == 403) {
            throw SessionExpiredException("HTTP ${b?.code() ?: c?.code()}")
        }

        return NetworkResult.Error("Klassenbuch konnte nicht geladen werden.")
    }

    private suspend fun fetchClassServicesOnce(): NetworkResult<List<ClassDuty>> {
        val credentials = dataStore.loginCredentials.first()
        val profile = dataStore.userProfile.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val cookie = sessionId.toSessionCookie()
        val fullCookie = UntisApiHelper.buildSchoolAndSessionCookie(sessionId, credentials.school)
        val server = credentials.server

        val now = LocalDate.now()
        val startYear = if (now.monthValue >= 9) now.year else now.year - 1
        val startDate = LocalDate.of(startYear, 9, 1)
        val endDate = LocalDate.of(startYear + 1, 6, 30)
        val url = UntisApiHelper.buildClassServicesUrl(server, startDate, endDate)

        // 1) Classic session cookie (with schoolname + JSESSIONID)
        val c = runCatching { apiService.getClassServices(url, fullCookie) }.getOrNull()
        c?.takeIf { it.isSuccessful }?.body()?.data?.let {
            return NetworkResult.Success(mapDuties(it.classRoles, profile.personId))
        }

        // 2) Verify session via fresh Bearer token (throws SessionExpiredException if token endpoint rejects session)
        val freshBearer = fetchFreshBearer(server, fullCookie)
            ?: fetchFreshBearer(server, cookie)
        if (!freshBearer.isNullOrBlank()) {
            val both = runCatching {
                apiService.getClassServicesWithAuth(url, "Bearer $freshBearer", fullCookie)
            }.getOrNull()
            both?.takeIf { it.isSuccessful }?.body()?.data?.let {
                return NetworkResult.Success(mapDuties(it.classRoles, profile.personId))
            }
            val bOnly = runCatching {
                apiService.getClassServicesBearer(url, "Bearer $freshBearer")
            }.getOrNull()
            bOnly?.takeIf { it.isSuccessful }?.body()?.data?.let {
                return NetworkResult.Success(mapDuties(it.classRoles, profile.personId))
            }

            // Fresh token succeeded (session is valid), so 401/403/404 means this account has no access
            val code = both?.code() ?: bOnly?.code() ?: c?.code() ?: 0
            if (code == 401 || code == 403 || code == 404) {
                return NetworkResult.Error(
                    message = "Klassendienste sind für dieses Konto nicht freigegeben.",
                    code = code,
                    isFeatureUnsupported = true
                )
            }
            return NetworkResult.Error(
                message = "Klassendienste konnten nicht geladen werden (HTTP $code).",
                code = code
            )
        }

        val fallbackCode = c?.code() ?: 0
        if (fallbackCode == 401 || fallbackCode == 403) {
            throw SessionExpiredException("HTTP $fallbackCode")
        }
        if (fallbackCode == 404) {
            return NetworkResult.Error(
                message = "Klassendienste sind für dieses Konto nicht verfügbar.",
                code = 404,
                isFeatureUnsupported = true
            )
        }
        return NetworkResult.Error("Klassendienste konnten nicht geladen werden.")
    }

    private fun mapDuties(roles: List<ClassServiceRole>, ownPersonId: Int): List<ClassDuty> {
        return roles.map { role ->
            val fullName = listOfNotNull(
                role.foreName?.trim()?.takeIf { it.isNotBlank() },
                role.longName?.trim()?.takeIf { it.isNotBlank() }
            ).joinToString(" ").ifBlank {
                if (role.personId > 0) "Schüler #${role.personId}" else "Unbekannt"
            }
            val dutyLabel = role.duty?.label?.trim()?.takeIf { it.isNotBlank() } ?: "Klassendienst"
            ClassDuty(
                id = role.id,
                personId = role.personId,
                fullName = fullName,
                dutyLabel = dutyLabel
            )
        }.sortedWith(
            compareByDescending<ClassDuty> { it.personId == ownPersonId && ownPersonId > 0 }
                .thenBy { it.dutyLabel.lowercase() }
                .thenBy { it.fullName.lowercase() }
        )
    }

    private fun mapRows(rows: List<com.myuntis.app.data.network.model.ClassRegRow>): List<ClassRegEntry> {
        return rows.mapNotNull { row ->
            try {
                ClassRegEntry(
                    id = row.id,
                    date = row.createDate.untisToLocalDate(),
                    time = row.createTime.untisToLocalTime(),
                    subjectName = row.subjectName,
                    teacherName = row.creatorName.substringBefore(",").trim(),
                    text = row.text.trim(),
                    category = row.categoryName?.trim() ?: "",
                    reason = row.eventReasonName?.trim() ?: "",
                    isPersonal = row.elemType == "STUDENT"
                )
            } catch (_: Exception) { null }
        }.sortedByDescending { it.date }
    }

    private suspend fun fetchFreshBearer(server: String, cookie: String): String? {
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
        } catch (_: Exception) { null }
    }
}