package com.myuntis.app.data.network

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.repository.BoardFileHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

sealed class FormLoginOutcome {
    data class Success(val sessionId: String) : FormLoginOutcome()
    data class TokenRequired(val invalidToken: Boolean) : FormLoginOutcome()
    data class Error(val message: String) : FormLoginOutcome()
}

/**
 * Handles WebUntis requests requiring raw HTML scraping (CSRF + Tenant-Id),
 * Classic-Writes (POST/DELETE JSON with X-CSRF-TOKEN & Tenant-Id, no Bearer),
 * MessageCenter Multipart-Writes (fresh JWT Bearer + Tenant-Id + SchoolYear header),
 * Form-Login 2FA (non-redirecting), Password Reset, and Binary Report Downloads.
 */
@Singleton
class ClassicWriteClient @Inject constructor(
    @Named("rawOkHttpClient") private val rawOkHttp: OkHttpClient,
    private val guardedOkHttp: OkHttpClient,
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager
) {
    private val csrfCache = ConcurrentHashMap<String, Pair<String, String>>()

    companion object {
        private const val TAG = "ClassicWriteClient"
        private val CSRF_REGEX = Regex(""""csrfToken"\s*:\s*"([^"]+)"""")
        private val TENANT_REGEX = Regex(""""tenantId"\s*:\s*"?([A-Za-z0-9_-]+)"?""")

        fun extractCsrfAndTenant(html: String): Pair<String?, String?> {
            val csrf = CSRF_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            val tenant = TENANT_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            return csrf to tenant
        }

        fun decodeJwtTenantId(jwt: String?): String? {
            if (jwt.isNullOrBlank()) return null
            val parts = jwt.trim().split(".")
            if (parts.size < 2) return null
            return runCatching {
                val payloadBytes = Base64.getUrlDecoder().decode(padBase64(parts[1]))
                val json = String(payloadBytes, Charsets.UTF_8)
                val obj = JsonParser.parseString(json).asJsonObject
                val elem = obj.get("tenant_id") ?: obj.get("tenantId") ?: return@runCatching null
                elem.asString.takeIf { it.isNotBlank() }
            }.getOrNull()
        }

        private fun padBase64(s: String): String {
            val rem = s.length % 4
            return if (rem == 0) s else s + "=".repeat(4 - rem)
        }

        fun extractClassicWriteError(body: String): String? {
            val trimmed = body.trim()
            if (trimmed.isBlank()) return null
            if (trimmed.startsWith("<")) return "Sitzung abgelaufen (HTML-Antwort)"
            return runCatching {
                val el = JsonParser.parseString(trimmed)
                if (!el.isJsonObject) return@runCatching null
                val obj = el.asJsonObject

                obj.stringField("errorMessage")?.let { return@runCatching it }

                obj.getAsJsonArray("validationErrors")?.firstOrNull()?.let { first ->
                    if (first.isJsonObject) {
                        first.asJsonObject.stringField("errorMessage")?.let { return@runCatching it }
                        first.asJsonObject.stringField("message")?.let { return@runCatching it }
                    }
                }

                obj.getAsJsonArray("errors")?.let { arr ->
                    if (arr.size() > 0) {
                        val first = arr[0]
                        if (first.isJsonObject) {
                            val errObj = first.asJsonObject
                            val detail = listOfNotNull(
                                errObj.stringField("title"),
                                errObj.stringField("detail"),
                                errObj.stringField("message"),
                                errObj.stringField("code")
                            ).firstOrNull()
                            if (detail != null) return@runCatching detail
                        } else if (first.isJsonPrimitive) {
                            return@runCatching first.asString
                        }
                        return@runCatching "Aktion vom Server abgelehnt"
                    }
                }

                val dataObj = obj.getAsJsonObject("data")
                dataObj?.getAsJsonArray("conflicts")?.let { conflicts ->
                    if (conflicts.size() > 0) {
                        val first = conflicts[0]
                        if (first.isJsonObject) {
                            first.asJsonObject.stringField("message")?.let { return@runCatching it }
                        }
                        return@runCatching "Zeitkonflikt mit einem vorhandenen Eintrag"
                    }
                }

                if (obj.has("error") && obj.get("error").isJsonObject) {
                    obj.getAsJsonObject("error").stringField("message")?.let { return@runCatching it }
                }

                obj.stringField("message")?.takeIf {
                    obj.has("status") && obj.get("status").asInt >= 400
                }
            }.getOrNull()
        }

        fun isClassicWriteSuccess(httpCode: Int, body: String): Boolean {
            if (httpCode !in 200..299) return false
            val trimmed = body.trim()
            if (trimmed.startsWith("<")) return false
            if (trimmed.isEmpty()) return true
            return extractClassicWriteError(trimmed) == null
        }

        private fun JsonObject.stringField(key: String): String? {
            val el: JsonElement = get(key) ?: return null
            if (el.isJsonNull || !el.isJsonPrimitive) return null
            return el.asString.trim().takeIf { it.isNotBlank() }
        }
    }

    fun clearCsrfCache() {
        csrfCache.clear()
    }

    suspend fun getFreshTokenAndTenant(
        server: String,
        cookie: String
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val resp = apiService.getNewToken(UntisApiHelper.buildTokenUrl(server), cookie)
        val jwt = if (resp.isSuccessful) resp.body()?.string()?.trim().orEmpty() else ""
        if (jwt.count { it == '.' } < 2) {
            val fallback = dataStore.bearerToken.first().orEmpty()
            val tenant = decodeJwtTenantId(fallback).orEmpty()
            return@withContext fallback to tenant
        }
        dataStore.saveBearerToken(jwt)
        val tenant = decodeJwtTenantId(jwt).orEmpty()
        jwt to tenant
    }

    suspend fun resolveCurrentSchoolYearId(server: String, school: String, cookie: String): Int {
        val cached = dataStore.schoolyearId.first()
        if (cached > 0) return cached
        return runCatching {
            val resp = apiService.getCurrentSchoolYear(
                UntisApiHelper.buildJsonRpcUrl(server, school),
                cookie,
                UntisApiHelper.buildGetCurrentSchoolYearRequest()
            )
            val id = resp.body()?.result?.id ?: 0
            if (id > 0) dataStore.saveSchoolYearId(id)
            id
        }.getOrDefault(0)
    }

    suspend fun fetchCsrfAndTenant(
        server: String,
        school: String,
        cookie: String?,
        forceRefresh: Boolean = false
    ): Triple<String, String, String> = withContext(Dispatchers.IO) {
        val cacheKey = "${server.trim().lowercase()}|${school.trim()}|${cookie.orEmpty()}"
        if (!forceRefresh) {
            csrfCache[cacheKey]?.let { (csrf, tenant) ->
                return@withContext Triple(csrf, tenant, cookie.orEmpty())
            }
        }

        val url = UntisApiHelper.buildWebUntisEntryUrl(server, school)
        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "text/html,application/xhtml+xml,application/json")
        if (!cookie.isNullOrBlank()) {
            reqBuilder.header("Cookie", cookie)
        }

        rawOkHttp.newCall(reqBuilder.build()).execute().use { resp ->
            val html = resp.body?.string().orEmpty()
            val newJsession = resp.headers("Set-Cookie")
                .firstOrNull { it.contains("JSESSIONID=", ignoreCase = true) }
                ?.substringAfter("JSESSIONID=")
                ?.substringBefore(";")
                ?.trim()

            val (csrf, parsedTenant) = extractCsrfAndTenant(html)
            val jwtTenant = decodeJwtTenantId(dataStore.bearerToken.first())
            val tenant = parsedTenant ?: jwtTenant ?: ""
            val resolvedCsrf = csrf.orEmpty()

            if (resolvedCsrf.isNotBlank() && !cookie.isNullOrBlank()) {
                csrfCache[cacheKey] = resolvedCsrf to tenant
            }
            Triple(resolvedCsrf, tenant, newJsession ?: "")
        }
    }

    suspend fun postClassicWrite(url: String, jsonBody: String): NetworkResult<JsonObject> =
        executeClassicWrite("POST", url, jsonBody)

    suspend fun deleteClassicWrite(url: String, jsonBody: String): NetworkResult<JsonObject> =
        executeClassicWrite("DELETE", url, jsonBody)

    private suspend fun executeClassicWrite(
        method: String,
        url: String,
        jsonBody: String
    ): NetworkResult<JsonObject> = withContext(Dispatchers.IO) {
        val creds = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
        if (creds.server.isBlank() || creds.school.isBlank() || sessionId.isNullOrBlank()) {
            return@withContext NetworkResult.Error("Nicht angemeldet", isSessionExpired = true)
        }
        val cookie = UntisApiHelper.buildSchoolAndSessionCookie(sessionId, creds.school)

        suspend fun attempt(forceRefreshCsrf: Boolean): Triple<Int, String, String?> {
            val (csrf, tenantRaw, _) = fetchCsrfAndTenant(creds.server, creds.school, cookie, forceRefreshCsrf)
            val tenant = tenantRaw.ifBlank {
                decodeJwtTenantId(dataStore.bearerToken.first()).orEmpty()
            }
            val body = jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder()
                .url(url)
                .method(method, body)
                .header("Cookie", cookie)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .apply {
                    if (csrf.isNotBlank()) header("X-CSRF-TOKEN", csrf)
                    if (tenant.isNotBlank()) header("Tenant-Id", tenant)
                }
                .build()

            return guardedOkHttp.newCall(req).execute().use { resp ->
                Triple(resp.code, resp.body?.string().orEmpty(), resp.header("X-Untis-Session-Expired"))
            }
        }

        try {
            var (code, respBody, expiredHdr) = attempt(forceRefreshCsrf = false)
            if (code == 403 && expiredHdr == null && !respBody.trim().startsWith("<")) {
                Log.d(TAG, "ClassicWrite 403 -> refreshing CSRF and retrying once")
                val cacheKey = "${creds.server.trim().lowercase()}|${creds.school.trim()}|$cookie"
                csrfCache.remove(cacheKey)
                val retry = attempt(forceRefreshCsrf = true)
                code = retry.first
                respBody = retry.second
                expiredHdr = retry.third
            }

            if (code == 401 || expiredHdr != null || respBody.trim().startsWith("<")) {
                return@withContext NetworkResult.Error("Sitzung abgelaufen", isSessionExpired = true)
            }

            if (isClassicWriteSuccess(code, respBody)) {
                val parsed = runCatching {
                    val el = JsonParser.parseString(respBody.ifBlank { "{}" })
                    if (el.isJsonObject) el.asJsonObject else JsonObject()
                }.getOrDefault(JsonObject())
                NetworkResult.Success(parsed)
            } else {
                val errMsg = extractClassicWriteError(respBody)
                    ?: "Anfrage fehlgeschlagen (HTTP $code)"
                NetworkResult.Error(errMsg)
            }
        } catch (e: Exception) {
            NetworkResult.Error("Verbindungsfehler: ${e.localizedMessage ?: "Unbekannt"}")
        }
    }

    suspend fun fetchReplyForm(server: String, messageId: Int): NetworkResult<JsonObject> =
        withContext(Dispatchers.IO) {
            val creds = dataStore.loginCredentials.first()
            val sessionId = dataStore.sessionId.first()
            if (creds.server.isBlank() || sessionId.isNullOrBlank()) {
                return@withContext NetworkResult.Error("Nicht angemeldet", isSessionExpired = true)
            }
            val cookie = UntisApiHelper.buildSchoolAndSessionCookie(sessionId, creds.school)
            val simpleCookie = sessionId.toSessionCookie()
            val (jwt, jwtTenant) = getFreshTokenAndTenant(server, simpleCookie)
            val syId = resolveCurrentSchoolYearId(server, creds.school, simpleCookie)

            val req = Request.Builder()
                .url(UntisApiHelper.buildReplyFormUrl(server, messageId))
                .get()
                .header("Cookie", cookie)
                .header("Accept", "application/json")
                .apply {
                    if (jwt.isNotBlank()) header("Authorization", "Bearer $jwt")
                    if (jwtTenant.isNotBlank()) header("Tenant-Id", jwtTenant)
                    if (syId > 0) header("X-Webuntis-Api-School-Year-Id", syId.toString())
                }
                .build()

            try {
                guardedOkHttp.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.code == 401 || resp.header("X-Untis-Session-Expired") != null) {
                        return@withContext NetworkResult.Error("Sitzung abgelaufen", isSessionExpired = true)
                    }
                    if (!resp.isSuccessful) {
                        val msg = extractClassicWriteError(body) ?: "Antwortformular nicht ladbar (HTTP ${resp.code})"
                        return@withContext NetworkResult.Error(msg)
                    }
                    val obj = JsonParser.parseString(body).asJsonObject
                    NetworkResult.Success(obj)
                }
            } catch (e: Exception) {
                NetworkResult.Error(e.localizedMessage ?: "Verbindungsfehler")
            }
        }

    suspend fun executeMultipartMessageWrite(
        method: String,
        url: String,
        requestJson: String,
        attachments: List<BoardFileHelper.Prepared>
    ): NetworkResult<JsonObject> = withContext(Dispatchers.IO) {
        val creds = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
        if (creds.server.isBlank() || sessionId.isNullOrBlank()) {
            return@withContext NetworkResult.Error("Nicht angemeldet", isSessionExpired = true)
        }
        val cookie = UntisApiHelper.buildSchoolAndSessionCookie(sessionId, creds.school)
        val simpleCookie = sessionId.toSessionCookie()
        val (jwt, jwtTenant) = getFreshTokenAndTenant(creds.server, simpleCookie)
        val syId = resolveCurrentSchoolYearId(creds.server, creds.school, simpleCookie)

        val mpBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)
        mpBuilder.addFormDataPart(
            "request",
            null,
            requestJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        )
        attachments.forEach { file ->
            mpBuilder.addFormDataPart(
                "attachments",
                file.name,
                file.bytes.toRequestBody(file.mime.toMediaType())
            )
        }
        val multipartBody = mpBuilder.build()

        val req = Request.Builder()
            .url(url)
            .method(method, multipartBody)
            .header("Cookie", cookie)
            .header("Accept", "application/json")
            .apply {
                if (jwt.isNotBlank()) header("Authorization", "Bearer $jwt")
                if (jwtTenant.isNotBlank()) header("Tenant-Id", jwtTenant)
                if (syId > 0) header("X-Webuntis-Api-School-Year-Id", syId.toString())
            }
            .build()

        try {
            guardedOkHttp.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 401 || resp.header("X-Untis-Session-Expired") != null) {
                    return@withContext NetworkResult.Error("Sitzung abgelaufen", isSessionExpired = true)
                }
                if (resp.isSuccessful && !body.trim().startsWith("<")) {
                    val parsed = runCatching {
                        val el = JsonParser.parseString(body.ifBlank { "{}" })
                        if (el.isJsonObject) el.asJsonObject else JsonObject()
                    }.getOrDefault(JsonObject())
                    NetworkResult.Success(parsed)
                } else {
                    val err = extractClassicWriteError(body) ?: "HTTP ${resp.code}"
                    NetworkResult.Error(err, code = resp.code)
                }
            }
        } catch (e: Exception) {
            NetworkResult.Error("Verbindungsfehler: ${e.localizedMessage ?: "Unbekannt"}")
        }
    }

    suspend fun performFormLogin(
        server: String,
        school: String,
        username: String,
        password: String,
        otpCode: String?
    ): FormLoginOutcome = withContext(Dispatchers.IO) {
        try {
            val (csrf, tenant, anonSession) = fetchCsrfAndTenant(
                server = server,
                school = school,
                cookie = null,
                forceRefresh = true
            )
            val anonCookie = if (anonSession.isNotBlank()) {
                UntisApiHelper.buildSchoolAndSessionCookie(anonSession, school)
            } else {
                val enc = Base64.getEncoder().encodeToString(school.trim().toByteArray(Charsets.UTF_8))
                "schoolname=\"_$enc\""
            }

            val formBuilder = FormBody.Builder()
                .add("school", school.trim())
                .add("j_username", username.trim().lowercase())
                .add("j_password", password)
            if (!otpCode.isNullOrBlank()) {
                formBuilder.add("token", otpCode.trim())
            }

            val noRedirectClient = rawOkHttp.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

            val req = Request.Builder()
                .url(UntisApiHelper.buildFormLoginUrl(server))
                .post(formBuilder.build())
                .header("Cookie", anonCookie)
                .header("Accept", "application/json")
                .apply {
                    if (csrf.isNotBlank()) header("X-CSRF-TOKEN", csrf)
                    if (tenant.isNotBlank()) header("Tenant-Id", tenant)
                }
                .build()

            noRedirectClient.newCall(req).execute().use { resp ->
                val newSession = resp.headers("Set-Cookie")
                    .lastOrNull { it.contains("JSESSIONID=", ignoreCase = true) }
                    ?.substringAfter("JSESSIONID=")
                    ?.substringBefore(";")
                    ?.trim()
                    ?: anonSession

                val body = resp.body?.string().orEmpty().trim()
                if (resp.code in 300..399 && newSession.isNotBlank()) {
                    return@withContext FormLoginOutcome.Success(newSession)
                }
                val stateObj = runCatching {
                    if (body.startsWith("{")) JsonParser.parseString(body).asJsonObject else null
                }.getOrNull()
                val state = stateObj?.stringField("state").orEmpty()
                when (state.uppercase()) {
                    "SUCCESS" -> {
                        if (newSession.isNotBlank()) FormLoginOutcome.Success(newSession)
                        else FormLoginOutcome.Error("Anmeldung fehlgeschlagen (keine Sitzung)")
                    }
                    "TOKEN_REQUIRED" -> {
                        val invalid = stateObj?.get("invalidToken")?.asBoolean == true
                        FormLoginOutcome.TokenRequired(invalidToken = invalid)
                    }
                    "LOGIN_ERROR" -> FormLoginOutcome.Error("Ungültige Anmeldedaten oder Code.")
                    else -> {
                        val msg = extractClassicWriteError(body)
                            ?: "Anmeldung fehlgeschlagen (HTTP ${resp.code})"
                        FormLoginOutcome.Error(msg)
                    }
                }
            }
        } catch (e: Exception) {
            FormLoginOutcome.Error("Verbindungsfehler: ${e.localizedMessage ?: "Unbekannt"}")
        }
    }

    suspend fun performPasswordReset(
        server: String,
        school: String,
        username: String,
        email: String
    ): NetworkResult<String> = withContext(Dispatchers.IO) {
        try {
            val (csrf, tenant, anonSession) = fetchCsrfAndTenant(
                server = server,
                school = school,
                cookie = null,
                forceRefresh = true
            )
            val anonCookie = if (anonSession.isNotBlank()) {
                UntisApiHelper.buildSchoolAndSessionCookie(anonSession, school)
            } else ""

            val payload = Gson().toJson(
                mapOf(
                    "username" to username.trim(),
                    "email" to email.trim()
                )
            )
            val req = Request.Builder()
                .url(UntisApiHelper.buildPasswordResetUrl(server))
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .apply {
                    if (anonCookie.isNotBlank()) header("Cookie", anonCookie)
                    if (csrf.isNotBlank()) header("X-CSRF-TOKEN", csrf)
                    if (tenant.isNotBlank()) header("Tenant-Id", tenant)
                }
                .build()

            rawOkHttp.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty().trim()
                if (resp.isSuccessful && !body.startsWith("<")) {
                    val obj = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
                    val errors = obj?.getAsJsonArray("errors")
                    if (errors == null || errors.size() == 0) {
                        return@withContext NetworkResult.Success(
                            "Falls die Angaben korrekt sind, wurde eine E-Mail zum Zurücksetzen gesendet."
                        )
                    }
                    val first = errors[0].asJsonObject
                    val code = first.stringField("code").orEmpty()
                    val readable = when (code) {
                        "INVALID_USER_DATA" -> "Benutzername oder E-Mail-Adresse stimmt nicht."
                        "SEND_EMAIL_FAILURE" -> "E-Mail konnte nicht gesendet werden."
                        "PW_RESET_NOT_ALLOWED" -> "Passwort-Reset ist für dieses Konto nicht erlaubt."
                        "INTERNAL_ERROR" -> "Serverfehler beim Zurücksetzen."
                        else -> extractClassicWriteError(body) ?: "Zurücksetzen fehlgeschlagen."
                    }
                    return@withContext NetworkResult.Error(readable)
                }
                val err = extractClassicWriteError(body) ?: "Zurücksetzen fehlgeschlagen (HTTP ${resp.code})"
                NetworkResult.Error(err)
            }
        } catch (e: Exception) {
            NetworkResult.Error("Verbindungsfehler: ${e.localizedMessage ?: "Unbekannt"}")
        }
    }

    suspend fun downloadReportPdf(
        url: String,
        cookie: String,
        bearer: String?
    ): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Cookie", cookie)
                .apply {
                    if (!bearer.isNullOrBlank()) header("Authorization", "Bearer $bearer")
                }
                .build()
            rawOkHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val bytes = resp.body?.bytes() ?: return@withContext null
                if (bytes.isEmpty()) return@withContext null
                val head = String(bytes, 0, minOf(bytes.size, 32), Charsets.UTF_8).trimStart()
                if (contentType.contains("text/html") ||
                    contentType.contains("application/json") ||
                    head.startsWith("<") ||
                    head.startsWith("{")
                ) {
                    return@withContext null
                }
                bytes
            }
        } catch (_: Exception) {
            null
        }
    }
}
