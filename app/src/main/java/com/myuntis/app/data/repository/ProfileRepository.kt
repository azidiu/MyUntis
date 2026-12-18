package com.myuntis.app.data.repository

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.ClassicWriteClient
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.toSessionCookie
import com.myuntis.app.domain.model.ProfileAccessData
import com.myuntis.app.domain.model.ProfileGeneralData
import com.myuntis.app.domain.model.ProfileLanguage
import com.myuntis.app.domain.model.TotpSetupData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class AccountProfileBundle(
    val general: ProfileGeneralData,
    val rawProfileJson: JsonObject?,
    val access: ProfileAccessData,
    val languages: List<ProfileLanguage>
)

@Singleton
class ProfileRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val classicWriteClient: ClassicWriteClient,
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager
) {
    private val gson = Gson()

    suspend fun loadAccountProfileBundle(): NetworkResult<AccountProfileBundle> {
        return try {
            sessionManager.withRetry {
                loadBundleOnce()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Kontodaten konnten nicht geladen werden")
        }
    }

    private suspend fun loadBundleOnce(): NetworkResult<AccountProfileBundle> = withContext(Dispatchers.IO) {
        val creds = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")
        val cookie = sessionId.toSessionCookie()
        val fullCookie = UntisApiHelper.buildSchoolAndSessionCookie(sessionId, creds.school)
        val server = creds.server

        var resolvedFreshBearer: String? = null
        var tokenChecked = false
        suspend fun ensureFreshBearer(): String? {
            if (!tokenChecked) {
                tokenChecked = true
                val resp = runCatching {
                    apiService.getNewToken(UntisApiHelper.buildTokenUrl(server), fullCookie)
                }.getOrNull()
                if (resp?.code() == 401 || resp?.code() == 403) {
                    throw SessionExpiredException("Session abgelaufen (${resp.code()})")
                }
                resolvedFreshBearer = resp?.takeIf { it.isSuccessful }
                    ?.body()?.string()?.trim()?.removeSurrounding("\"")
                    ?.takeIf { it.startsWith("ey") }
                    ?.also { dataStore.saveBearerToken(it) }
                if (resolvedFreshBearer == null) {
                    val altResp = runCatching {
                        apiService.getNewToken(UntisApiHelper.buildTokenUrl(server), cookie)
                    }.getOrNull()
                    if (altResp?.code() == 401 || altResp?.code() == 403) {
                        throw SessionExpiredException("Session abgelaufen (${altResp.code()})")
                    }
                    resolvedFreshBearer = altResp?.takeIf { it.isSuccessful }
                        ?.body()?.string()?.trim()?.removeSurrounding("\"")
                        ?.takeIf { it.startsWith("ey") }
                        ?.also { dataStore.saveBearerToken(it) }
                }
            }
            return resolvedFreshBearer
        }

        suspend fun fetchJson(url: String): Pair<Int, JsonObject?> {
            // 1) Classic WebUntis endpoints typically expect JSESSIONID + schoolname Cookie
            val c = runCatching { apiService.getJsonObjectCookie(url, fullCookie) }.getOrNull()
            if (c != null && c.isSuccessful && c.body() != null) {
                return c.code() to c.body()
            }

            // 2) Try fresh Bearer + Cookie and Bearer alone
            val freshBearer = ensureFreshBearer()
            if (!freshBearer.isNullOrBlank()) {
                val both = runCatching {
                    apiService.getJsonObjectWithAuth(url, "Bearer $freshBearer", fullCookie)
                }.getOrNull()
                if (both != null && both.isSuccessful && both.body() != null) {
                    return both.code() to both.body()
                }
                val b = runCatching { apiService.getJsonObjectBearer(url, "Bearer $freshBearer") }.getOrNull()
                if (b != null && b.isSuccessful && b.body() != null) {
                    return b.code() to b.body()
                }
                val code = both?.code() ?: b?.code() ?: c?.code() ?: 0
                return code to null
            }

            val code = c?.code() ?: 0
            if (code == 401 || code == 403) {
                throw SessionExpiredException("HTTP $code")
            }
            return code to null
        }

        val (genCode, genObj) = fetchJson(UntisApiHelper.buildProfileGeneralUrl(server))
        if (genCode == 401 || genCode == 403 || genCode == 404) {
            return@withContext NetworkResult.Error(
                message = "Kontoverwaltung ist für dieses Konto nicht freigegeben.",
                code = genCode,
                isFeatureUnsupported = true
            )
        }
        val genData = genObj?.objOrNull("data")
        val rawProfile = genData?.objOrNull("profile")

        if (genData == null || rawProfile == null) {
            return@withContext NetworkResult.Error(
                message = "Kontodaten konnten nicht geladen werden (HTTP $genCode).",
                code = genCode.takeIf { it > 0 }
            )
        }

        val general = ProfileGeneralData(
            pwChangeAllowed = genData.boolOr("pwChangeAllowed", false),
            email = rawProfile.strOr("email", ""),
            forwardMessageToEmail = rawProfile.boolOr("forwardMessageToEmail", false),
            languageCode = rawProfile.strOr("languageCode", "de"),
            userTaskNotifications = rawProfile.boolOr("userTaskNotifications", false),
            itemOnStartPage = rawProfile.strOrNull("itemOnStartPage"),
            showLessonsOfDay = rawProfile.boolOrNull("showLessonsOfDay"),
            showNextDayPeriods = rawProfile.boolOrNull("showNextDayPeriods")
        )

        val (_, accessObj) = fetchJson(UntisApiHelper.buildProfileAccessUrl(server))
        val accessData = accessObj?.objOrNull("data")
        val totpCreds = accessData?.objOrNull("totpCredentials")
        val access = ProfileAccessData(
            canUseTotp = accessData?.boolOr("canUseTotp", false) ?: false,
            isTotpRequired = totpCreds?.boolOr("isTotpRequired", false) ?: false,
            secret = totpCreds?.strOr("secret", "") ?: ""
        )

        val (_, langObj) = fetchJson(UntisApiHelper.buildProfileLanguagesUrl(server))
        val langArray = langObj?.objOrNull("data")?.getAsJsonArray("languages")
            ?: langObj?.getAsJsonArray("languages")
        val languages = langArray?.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val key = obj.strOrNull("key") ?: return@mapNotNull null
            val name = obj.strOrNull("name") ?: key
            ProfileLanguage(key = key, name = name)
        }.orEmpty()

        NetworkResult.Success(
            AccountProfileBundle(
                general = general,
                rawProfileJson = rawProfile.deepCopy(),
                access = access,
                languages = languages
            )
        )
    }

    suspend fun saveProfileGeneral(
        general: ProfileGeneralData,
        baseProfileJson: JsonObject?
    ): NetworkResult<Unit> {
        val creds = dataStore.loginCredentials.first()
        if (creds.server.isBlank()) return NetworkResult.Error("Nicht angemeldet")

        val payload = baseProfileJson?.deepCopy() ?: JsonObject()
        payload.addProperty("email", general.email.trim())
        payload.addProperty("forwardMessageToEmail", general.forwardMessageToEmail)
        payload.addProperty("languageCode", general.languageCode.trim().ifBlank { "de" })
        payload.addProperty("userTaskNotifications", general.userTaskNotifications)
        if (general.itemOnStartPage != null) {
            payload.addProperty("itemOnStartPage", general.itemOnStartPage)
        }
        if (general.showLessonsOfDay != null) {
            payload.addProperty("showLessonsOfDay", general.showLessonsOfDay)
        }
        if (general.showNextDayPeriods != null) {
            payload.addProperty("showNextDayPeriods", general.showNextDayPeriods)
        }

        val url = UntisApiHelper.buildProfileGeneralUrl(creds.server)
        return when (val r = sessionManager.withRetry {
            classicWriteClient.postClassicWrite(url, gson.toJson(payload))
        }) {
            is NetworkResult.Success -> NetworkResult.Success(Unit)
            is NetworkResult.Error -> r
            is NetworkResult.Loading -> NetworkResult.Error("Unbekannter Status")
        }
    }

    suspend fun changePassword(oldPassword: String, newPassword: String): NetworkResult<Unit> {
        val creds = dataStore.loginCredentials.first()
        if (creds.server.isBlank()) return NetworkResult.Error("Nicht angemeldet")
        if (oldPassword.isBlank() || newPassword.isBlank()) {
            return NetworkResult.Error("Bitte aktuelles und neues Passwort eingeben.")
        }

        val payload = JsonObject().apply {
            addProperty("oldPassword", oldPassword)
            addProperty("newPassword", newPassword)
        }
        val url = UntisApiHelper.buildProfilePasswordUrl(creds.server)
        return when (val r = sessionManager.withRetry {
            classicWriteClient.postClassicWrite(url, gson.toJson(payload))
        }) {
            is NetworkResult.Success -> {
                dataStore.updatePassword(newPassword)
                NetworkResult.Success(Unit)
            }
            is NetworkResult.Error -> r
            is NetworkResult.Loading -> NetworkResult.Error("Unbekannter Status")
        }
    }

    suspend fun createTotpSecret(): NetworkResult<TotpSetupData> {
        val creds = dataStore.loginCredentials.first()
        if (creds.server.isBlank()) return NetworkResult.Error("Nicht angemeldet")

        val url = UntisApiHelper.buildProfileTotpCreateUrl(creds.server)
        return when (val r = sessionManager.withRetry {
            classicWriteClient.postClassicWrite(url, "{}")
        }) {
            is NetworkResult.Success -> {
                val data = r.data.objOrNull("data") ?: r.data
                val totp = data.objOrNull("totpCredentials")
                val secret = totp?.strOrNull("secret")
                    ?: data.strOrNull("secret")
                    ?: ""
                val qrText = data.strOrNull("qrText")
                    ?: totp?.strOrNull("qrText")
                    ?: ""
                if (secret.isBlank()) {
                    NetworkResult.Error("2FA-Schlüssel konnte nicht erzeugt werden.")
                } else {
                    NetworkResult.Success(TotpSetupData(secret = secret, qrText = qrText))
                }
            }
            is NetworkResult.Error -> r
            is NetworkResult.Loading -> NetworkResult.Error("Unbekannter Status")
        }
    }

    suspend fun enableTotp(secret: String, tokenInput: String): NetworkResult<Unit> {
        val creds = dataStore.loginCredentials.first()
        if (creds.server.isBlank()) return NetworkResult.Error("Nicht angemeldet")
        val tokenNum = tokenInput.filter { it.isDigit() }.toIntOrNull()
            ?: return NetworkResult.Error("Bitte einen gültigen 6-stelligen Code eingeben.")

        val payload = JsonObject().apply {
            addProperty("key", secret.trim())
            addProperty("token", tokenNum)
            addProperty("algorithm", "STANDARD")
        }
        val url = UntisApiHelper.buildProfileTotpUrl(creds.server)
        return when (val r = sessionManager.withRetry {
            classicWriteClient.postClassicWrite(url, gson.toJson(payload))
        }) {
            is NetworkResult.Success -> NetworkResult.Success(Unit)
            is NetworkResult.Error -> r
            is NetworkResult.Loading -> NetworkResult.Error("Unbekannter Status")
        }
    }

    suspend fun disableTotp(): NetworkResult<Unit> {
        val creds = dataStore.loginCredentials.first()
        if (creds.server.isBlank()) return NetworkResult.Error("Nicht angemeldet")

        val url = UntisApiHelper.buildProfileTotpUrl(creds.server)
        return when (val r = sessionManager.withRetry {
            classicWriteClient.deleteClassicWrite(url, "{}")
        }) {
            is NetworkResult.Success -> NetworkResult.Success(Unit)
            is NetworkResult.Error -> r
            is NetworkResult.Loading -> NetworkResult.Error("Unbekannter Status")
        }
    }

    private fun JsonObject.objOrNull(key: String): JsonObject? {
        val el: JsonElement = get(key) ?: return null
        return if (el.isJsonObject) el.asJsonObject else null
    }

    private fun JsonObject.strOrNull(key: String): String? {
        val el: JsonElement = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asString }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.strOr(key: String, default: String): String =
        strOrNull(key) ?: default

    private fun JsonObject.boolOrNull(key: String): Boolean? {
        val el: JsonElement = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asBoolean }.getOrNull()
    }

    private fun JsonObject.boolOr(key: String, default: Boolean): Boolean =
        boolOrNull(key) ?: default
}
