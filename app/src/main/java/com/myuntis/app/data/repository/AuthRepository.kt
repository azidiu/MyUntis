package com.myuntis.app.data.repository

import android.os.SystemClock
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.ClassicWriteClient
import com.myuntis.app.data.network.FormLoginOutcome
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.toSessionCookie
import com.myuntis.app.domain.model.SavedAccount
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private const val PERSON_TYPE_STUDENT = 5
private const val PERSON_TYPE_PARENT  = 12

sealed class InteractiveLoginResult {
    data object Success : InteractiveLoginResult()
    data class RequiresTwoFactor(val invalidToken: Boolean = false) : InteractiveLoginResult()
    data class Error(val message: String) : InteractiveLoginResult()
}

@Singleton
class AuthRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager,
    private val classicWriteClient: ClassicWriteClient
) {

    // Time of the last successful login (SystemClock, not persisted)
    @Volatile var lastLoginAt: Long = 0L
        private set

    suspend fun login(
        username: String,
        password: String,
        school: String,
        server: String,
        schoolDisplayName: String = "",
        schoolAddress: String = ""
    ): NetworkResult<Unit> {
        return when (val r = loginInteractive(username, password, school, server, schoolDisplayName, schoolAddress, otpCode = null)) {
            is InteractiveLoginResult.Success -> NetworkResult.Success(Unit)
            is InteractiveLoginResult.RequiresTwoFactor ->
                NetworkResult.Error("Zwei-Faktor-Code erforderlich. Bitte erneut anmelden.")
            is InteractiveLoginResult.Error -> NetworkResult.Error(r.message)
        }
    }

    suspend fun loginInteractive(
        username: String,
        password: String,
        school: String,
        server: String,
        schoolDisplayName: String = "",
        schoolAddress: String = "",
        otpCode: String? = null
    ): InteractiveLoginResult {
        return try {
            val cleanUser = username.trim()
            val cleanSchool = school.trim()
            val cleanServer = server.trim()

            // If user already submitted an OTP code, go directly to Form-Login 2FA
            if (!otpCode.isNullOrBlank()) {
                return loginViaFormAndFinalize(
                    username = cleanUser,
                    password = password,
                    school = cleanSchool,
                    server = cleanServer,
                    schoolDisplayName = schoolDisplayName,
                    schoolAddress = schoolAddress,
                    otpCode = otpCode.trim()
                )
            }

            // Standard primary path: JSON-RPC authenticate
            val url = UntisApiHelper.buildJsonRpcUrl(cleanServer, cleanSchool)
            val req = UntisApiHelper.buildLoginRequest(cleanUser, password)
            val response = apiService.authenticate(url, req)
            val body = response.body()
            val result = body?.result
            val rpcError = body?.error

            if (result != null && rpcError == null && !result.sessionId.isNullOrBlank()) {
                return finalizeSession(
                    sessionId = result.sessionId,
                    initialPersonId = result.personId ?: 0,
                    initialPersonType = result.personType ?: PERSON_TYPE_STUDENT,
                    initialKlasseId = result.klasseId ?: 0,
                    initialPersonName = result.personName ?: cleanUser,
                    username = cleanUser,
                    password = password,
                    school = cleanSchool,
                    server = cleanServer,
                    schoolDisplayName = schoolDisplayName,
                    schoolAddress = schoolAddress
                )
            }

            // Wrong password (-8504): report directly without form-login
            if (rpcError?.code == -8504) {
                return InteractiveLoginResult.Error(rpcError.message.ifBlank { "Falsches Passwort oder Benutzername" })
            }

            // Any other error (e.g., 2FA required or JSON-RPC blocked): try Form-Login (2FA)
            when (val formOutcome = loginViaFormAndFinalize(
                username = cleanUser,
                password = password,
                school = cleanSchool,
                server = cleanServer,
                schoolDisplayName = schoolDisplayName,
                schoolAddress = schoolAddress,
                otpCode = null
            )) {
                is InteractiveLoginResult.Success,
                is InteractiveLoginResult.RequiresTwoFactor -> formOutcome
                is InteractiveLoginResult.Error -> {
                    val rpcMsg = rpcError?.message?.takeIf { it.isNotBlank() }
                    InteractiveLoginResult.Error(rpcMsg ?: formOutcome.message)
                }
            }
        } catch (e: java.net.UnknownHostException) {
            InteractiveLoginResult.Error("Server nicht erreichbar. Serveradresse prüfen.")
        } catch (e: Exception) {
            InteractiveLoginResult.Error(e.localizedMessage ?: "Unbekannter Fehler")
        }
    }

    private suspend fun loginViaFormAndFinalize(
        username: String,
        password: String,
        school: String,
        server: String,
        schoolDisplayName: String,
        schoolAddress: String,
        otpCode: String?
    ): InteractiveLoginResult {
        return when (val outcome = classicWriteClient.performFormLogin(server, school, username, password, otpCode)) {
            is FormLoginOutcome.TokenRequired ->
                InteractiveLoginResult.RequiresTwoFactor(invalidToken = outcome.invalidToken)
            is FormLoginOutcome.Error ->
                InteractiveLoginResult.Error(outcome.message)
            is FormLoginOutcome.Success ->
                finalizeSession(
                    sessionId = outcome.sessionId,
                    initialPersonId = 0,
                    initialPersonType = PERSON_TYPE_STUDENT,
                    initialKlasseId = 0,
                    initialPersonName = username,
                    username = username,
                    password = password,
                    school = school,
                    server = server,
                    schoolDisplayName = schoolDisplayName,
                    schoolAddress = schoolAddress
                )
        }
    }

    private suspend fun finalizeSession(
        sessionId: String,
        initialPersonId: Int,
        initialPersonType: Int,
        initialKlasseId: Int,
        initialPersonName: String,
        username: String,
        password: String,
        school: String,
        server: String,
        schoolDisplayName: String,
        schoolAddress: String
    ): InteractiveLoginResult {
        classicWriteClient.clearCsrfCache()

        val accountId = SavedAccount.makeId(server, username)
        val previousId = dataStore.activeAccountId.first()
        if (previousId != null && previousId != accountId) {
            dataStore.clearUserData()
        }

        dataStore.saveLoginCredentials(username, password, school, server)

        val cookie = sessionId.toSessionCookie()
        var personType = initialPersonType
        var personId = when (personType) {
            PERSON_TYPE_STUDENT -> initialPersonId
            PERSON_TYPE_PARENT -> resolveStudentIdForParent(server, cookie) ?: initialPersonId
            else -> initialPersonId
        }
        var personName = initialPersonName
        var klasseId = initialKlasseId

        // If Form-Login was used (or personId still missing), resolve from app/data endpoints
        if (personId <= 0 || personName == username) {
            val appIdentity = resolveIdentityFromAppData(server, cookie)
            if (appIdentity != null) {
                if (personId <= 0 && appIdentity.personId > 0) personId = appIdentity.personId
                if (appIdentity.personType > 0) personType = appIdentity.personType
                if (klasseId <= 0 && appIdentity.klasseId > 0) klasseId = appIdentity.klasseId
                if (appIdentity.displayName.isNotBlank()) personName = appIdentity.displayName
            }
            if (personType == PERSON_TYPE_PARENT && personId <= 0) {
                personId = resolveStudentIdForParent(server, cookie) ?: personId
            }
        }

        val className = resolveClassName(server, school, sessionId, personId, personType)

        val old = dataStore.accounts.first().firstOrNull { it.id == accountId }
        dataStore.upsertAccount(
            SavedAccount(
                id            = accountId,
                displayName   = personName.ifBlank { username },
                className     = className,
                schoolName    = schoolDisplayName.ifBlank { old?.schoolName ?: "" },
                username      = username,
                password      = password,
                school        = school,
                server        = server,
                schoolAddress = schoolAddress.ifBlank { old?.safeSchoolAddress.orEmpty() }
            )
        )
        dataStore.saveSession(
            sessionId  = sessionId,
            personId   = personId,
            personType = personType,
            klasseId   = klasseId,
            fullName   = personName.ifBlank { username },
            className  = className
        )
        lastLoginAt = SystemClock.elapsedRealtime()
        return InteractiveLoginResult.Success
    }

    private data class AppIdentity(
        val personId: Int,
        val personType: Int,
        val klasseId: Int,
        val displayName: String
    )

    private suspend fun resolveIdentityFromAppData(server: String, cookie: String): AppIdentity? {
        val bearer = runCatching {
            val resp = apiService.getNewToken(UntisApiHelper.buildTokenUrl(server), cookie)
            if (resp.isSuccessful) resp.body()?.string()?.trim()?.removeSurrounding("\"")?.takeIf { it.startsWith("ey") } else null
        }.getOrNull()?.also { dataStore.saveBearerToken(it) }

        for (url in UntisApiHelper.buildAppDataCandidateUrls(server)) {
            val resp = runCatching {
                if (bearer != null) apiService.getJsonObjectBearer(url, "Bearer $bearer")
                else apiService.getJsonObjectCookie(url, cookie)
            }.getOrNull() ?: continue

            val root = resp.takeIf { it.isSuccessful }?.body() ?: continue
            val identity = parseAppDataIdentity(root)
            if (identity != null && (identity.personId > 0 || identity.displayName.isNotBlank())) {
                return identity
            }
        }
        return null
    }

    private fun parseAppDataIdentity(root: JsonObject): AppIdentity? {
        val dataObj = root.getAsJsonObject("data") ?: root
        val userObj = dataObj.getAsJsonObject("user") ?: dataObj

        val personObj = userObj.getAsJsonObject("person")
        val personId = personObj?.get("id")?.asIntOrNull()
            ?: userObj.get("personId")?.asIntOrNull()
            ?: findFirstIntByKeys(userObj, setOf("personId", "elemId", "studentId"))
            ?: 0

        val studentsArr = userObj.getAsJsonArray("students")
        val firstStudent = studentsArr?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
        val resolvedStudentId = firstStudent?.get("id")?.asIntOrNull() ?: personId
        val studentDisplayName = firstStudent?.get("displayName")?.asStringOrNull()
            ?: personObj?.get("displayName")?.asStringOrNull()
            ?: userObj.get("name")?.asStringOrNull()
            ?: ""

        val rolesText = userObj.get("roles")?.toString().orEmpty().uppercase()
        val personType = when {
            "PARENT" in rolesText || "GUARDIAN" in rolesText -> PERSON_TYPE_PARENT
            else -> PERSON_TYPE_STUDENT
        }
        val klasseId = findFirstIntByKeys(dataObj, setOf("klasseId", "classId")) ?: 0

        return AppIdentity(
            personId = if (personType == PERSON_TYPE_PARENT && resolvedStudentId > 0) resolvedStudentId else personId,
            personType = personType,
            klasseId = klasseId,
            displayName = studentDisplayName
        )
    }

    private fun findFirstIntByKeys(element: JsonElement?, keys: Set<String>): Int? {
        if (element == null || element.isJsonNull) return null
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            for (key in keys) {
                obj.get(key)?.asIntOrNull()?.takeIf { it > 0 }?.let { return it }
            }
            for ((_, child) in obj.entrySet()) {
                findFirstIntByKeys(child, keys)?.let { return it }
            }
        } else if (element.isJsonArray) {
            for (child in element.asJsonArray) {
                findFirstIntByKeys(child, keys)?.let { return it }
            }
        }
        return null
    }

    private fun JsonElement.asIntOrNull(): Int? =
        if (isJsonPrimitive) runCatching { asInt }.getOrNull() else null

    private fun JsonElement.asStringOrNull(): String? =
        if (isJsonPrimitive) runCatching { asString.trim() }.getOrNull()?.takeIf { it.isNotBlank() } else null

    suspend fun resetPassword(
        server: String,
        school: String,
        username: String,
        email: String
    ): NetworkResult<String> = classicWriteClient.performPasswordReset(server, school, username, email)

    // ── Resolve student ID for parent accounts ────────────────
    // Tries timetable/filter endpoint first (most reliable),
    // then falls back to app/data endpoint.
    private suspend fun resolveStudentIdForParent(
        server: String,
        cookie: String
    ): Int? {
        // Attempt 1: timetable/filter → preSelected student
        try {
            val filterUrl = UntisApiHelper.buildTimetableFilterUrl(server)
            val resp = apiService.getTimetableFilter(filterUrl, cookie)
            if (resp.isSuccessful) {
                val preSelected = resp.body()?.preSelected
                if (preSelected != null && preSelected.id > 0) {
                    return preSelected.id
                }
                // If preSelected is null, try students list
                val firstStudent = resp.body()?.students?.firstOrNull()?.student
                if (firstStudent != null && firstStudent.id > 0) {
                    return firstStudent.id
                }
            }
        } catch (_: Exception) {}

        // Attempt 2: Bearer token + timetable/filter
        try {
            val tokenUrl = UntisApiHelper.buildTokenUrl(server)
            val tokenResp = apiService.getNewToken(tokenUrl, cookie)
            if (tokenResp.isSuccessful) {
                val bearer = tokenResp.body()?.string()
                    ?.trim()?.removeSurrounding("\"")
                    ?.takeIf { it.startsWith("ey") }

                if (bearer != null) {
                    val filterUrl = UntisApiHelper.buildTimetableFilterUrl(server)
                    val resp = apiService.getTimetableFilterBearer(filterUrl, "Bearer $bearer")
                    if (resp.isSuccessful) {
                        val preSelected = resp.body()?.preSelected
                        if (preSelected != null && preSelected.id > 0) {
                            return preSelected.id
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        return null
    }

    // ── Resolve class name for the user ──────────────────────
    private suspend fun resolveClassName(
        server: String,
        school: String,
        sessionId: String,
        personId: Int,
        personType: Int
    ): String {
        return try {
            val cookie   = "JSESSIONID=$sessionId"
            val filterUrl = UntisApiHelper.buildTimetableFilterUrl(server)
            val resp = apiService.getTimetableFilter(filterUrl, cookie)
            if (resp.isSuccessful) {
                // For student: preSelected.displayName has class info
                // For parent: students list has the child's class
                when (personType) {
                    PERSON_TYPE_STUDENT -> {
                        resp.body()?.students
                            ?.firstOrNull { it.student?.id == personId }
                            ?.student?.displayName ?: ""
                    }
                    PERSON_TYPE_PARENT -> {
                        resp.body()?.preSelected?.displayName ?: ""
                    }
                    else -> ""
                }
            } else ""
        } catch (_: Exception) { "" }
    }

    suspend fun isLoggedIn(): Boolean =
        dataStore.sessionId.first() != null &&
                dataStore.isLoggedIn.first()

    suspend fun getSavedCredentials() =
        dataStore.loginCredentials.first().let {
            if (it.username.isBlank()) null else it
        }

    suspend fun refreshSession(): Boolean {
        return try {
            val activeId = dataStore.activeAccountId.first()
            val activeAccount = if (activeId != null) {
                dataStore.accounts.first().firstOrNull { it.id == activeId }
            } else null

            val creds = dataStore.loginCredentials.first()
            val result = if (activeAccount != null && activeAccount.username.isNotBlank()) {
                if (creds.username != activeAccount.username ||
                    creds.password != activeAccount.password ||
                    creds.school != activeAccount.school ||
                    creds.server != activeAccount.server
                ) {
                    dataStore.saveLoginCredentials(
                        activeAccount.username,
                        activeAccount.password,
                        activeAccount.school,
                        activeAccount.server
                    )
                }
                login(
                    username = activeAccount.username,
                    password = activeAccount.password,
                    school = activeAccount.school,
                    server = activeAccount.server,
                    schoolDisplayName = activeAccount.schoolName,
                    schoolAddress = activeAccount.safeSchoolAddress
                )
            } else {
                if (creds.username.isBlank()) return false
                login(creds.username, creds.password, creds.school, creds.server)
            }
            result is NetworkResult.Success
        } catch (_: Exception) { false }
    }

    suspend fun logout() {
        try {
            val sessionId = dataStore.sessionId.first()
            val creds = dataStore.loginCredentials.first()
            if (sessionId != null) {
                val url = UntisApiHelper.buildJsonRpcUrl(creds.server, creds.school)
                apiService.logout(url, "JSESSIONID=$sessionId",
                    UntisApiHelper.buildLogoutRequest())
            }
        } catch (_: Exception) {}

        lastLoginAt = 0L
        val activeId = dataStore.activeAccountId.first()
        if (activeId != null) {
            removeAccount(activeId)
        } else {
            dataStore.clearAllData()
        }
    }

    /** Removes a saved account and all of its isolated caches/colors from this device. */
    suspend fun removeAccount(accountId: String) {
        val activeId = dataStore.activeAccountId.first()
        dataStore.clearAccountData(accountId)
        dataStore.removeAccount(accountId)
        if (dataStore.accounts.first().isEmpty()) {
            dataStore.clearAllData()          // last account → wipe everything
        } else if (accountId == activeId) {
            dataStore.clearSession()
            dataStore.clearUserData()
        }
    }
}