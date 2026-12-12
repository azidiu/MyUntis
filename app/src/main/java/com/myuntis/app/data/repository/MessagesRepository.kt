package com.myuntis.app.data.repository

import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.mapper.toMessage
import com.myuntis.app.data.network.mapper.toMessages
import com.myuntis.app.data.network.toSessionCookie
import com.myuntis.app.domain.model.Message
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MessagesRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager
) {

    suspend fun getMessages(): NetworkResult<List<Message>> {
        return try {
            sessionManager.withRetry {
                fetchMessagesOnce()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            NetworkResult.Error("Server nicht erreichbar.")
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Fehler beim Laden der Nachrichten")
        }
    }

    suspend fun getMessageDetail(messageId: Int): NetworkResult<Message> {
        return try {
            sessionManager.withRetry {
                fetchMessageDetailOnce(messageId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            NetworkResult.Error("Server nicht erreichbar.")
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Nachricht konnte nicht geladen werden")
        }
    }

    private suspend fun fetchMessagesOnce(): NetworkResult<List<Message>> {
        val credentials = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val server = credentials.server
        val cookie = sessionId.toSessionCookie()
        val url = UntisApiHelper.buildMessagesUrl(server)

        val bearer = fetchFreshBearer(server, cookie)
        val resp = executeWithAuthFallback(
            bearerCall = { b -> apiService.getMessagesBearer(url, "Bearer $b") },
            cookieCall = { apiService.getMessages(url, cookie) },
            bearer = bearer
        )

        if (resp.code() == 401 || resp.code() == 403 || (bearer == null && resp.code() == 404)) {
            throw SessionExpiredException("HTTP ${resp.code()}")
        }
        if (!resp.isSuccessful) {
            return NetworkResult.Error("HTTP ${resp.code()}: ${resp.message()}")
        }

        val messages = resp.body()?.toMessages() ?: emptyList()
        return NetworkResult.Success(messages)
    }

    private suspend fun fetchMessageDetailOnce(messageId: Int): NetworkResult<Message> {
        val credentials = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val server = credentials.server
        val cookie = sessionId.toSessionCookie()
        val url = UntisApiHelper.buildMessageDetailUrl(server, messageId)

        val bearer = fetchFreshBearer(server, cookie)
        val resp = executeWithAuthFallback(
            bearerCall = { b -> apiService.getMessageDetailBearer(url, "Bearer $b") },
            cookieCall = { apiService.getMessageDetail(url, cookie) },
            bearer = bearer
        )

        if (resp.code() == 401 || resp.code() == 403 || (bearer == null && resp.code() == 404)) {
            throw SessionExpiredException("HTTP ${resp.code()}")
        }
        if (!resp.isSuccessful) {
            return NetworkResult.Error("HTTP ${resp.code()}: ${resp.message()}")
        }

        val detail = resp.body()?.toMessage(isDetailLoaded = true)
            ?: return NetworkResult.Error("Leere Antwort vom Server.")
        return NetworkResult.Success(detail)
    }

    private suspend fun <T> executeWithAuthFallback(
        bearerCall: suspend (String) -> Response<T>,
        cookieCall: suspend () -> Response<T>,
        bearer: String?
    ): Response<T> {
        val bearerResp = bearer?.let { b -> runCatching { bearerCall(b) }.getOrNull() }
        if (bearerResp != null && bearerResp.isSuccessful && bearerResp.body() != null) {
            return bearerResp
        }
        if (bearerResp?.code() == 401 || bearerResp?.code() == 403) {
            throw SessionExpiredException("HTTP ${bearerResp.code()}")
        }
        val cookieResp = cookieCall()
        if (cookieResp.code() == 401 || cookieResp.code() == 403) {
            throw SessionExpiredException("HTTP ${cookieResp.code()}")
        }
        return if (cookieResp.isSuccessful) cookieResp else (bearerResp ?: cookieResp)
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
        } catch (_: Exception) {
            dataStore.bearerToken.first()
        }
    }
}
