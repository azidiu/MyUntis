package com.myuntis.app.data.repository

import android.content.Context
import com.google.gson.Gson
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.ClassicWriteClient
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.data.network.mapper.toMessage
import com.myuntis.app.data.network.mapper.toMessages
import com.myuntis.app.data.network.toSessionCookie
import com.myuntis.app.domain.model.Message
import com.myuntis.app.domain.model.MessageAttachment
import com.myuntis.app.domain.model.MessageAttachmentKind
import com.myuntis.app.domain.model.MessageFolder
import com.myuntis.app.domain.model.MessagePermissions
import com.myuntis.app.domain.model.MessageRecipientPerson
import com.myuntis.app.domain.model.MessageRecipientSection
import com.myuntis.app.domain.model.MessageReplyForm
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import retrofit2.Response
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class DownloadedMessageFile(
    val file: File,
    val mime: String,
    val name: String
)

@Singleton
class MessagesRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager,
    private val fileHelper: BoardFileHelper,
    private val classicWriteClient: ClassicWriteClient,
    @ApplicationContext private val context: Context
) {
    private val downloadLocks = ConcurrentHashMap<String, Mutex>()
    private val gson = Gson()

    suspend fun getMessages(): NetworkResult<List<Message>> =
        getMessages(MessageFolder.INBOX)

    suspend fun getMessages(
        folder: MessageFolder,
        searchText: String? = null
    ): NetworkResult<List<Message>> {
        return try {
            sessionManager.withRetry {
                fetchMessagesOnce(folder, searchText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            NetworkResult.Error("Server nicht erreichbar.")
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Fehler beim Laden der Nachrichten")
        }
    }

    suspend fun getMessageDetail(
        messageId: Int,
        folder: MessageFolder = MessageFolder.INBOX
    ): NetworkResult<Message> {
        return try {
            sessionManager.withRetry {
                fetchMessageDetailOnce(messageId, folder)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            NetworkResult.Error("Server nicht erreichbar.")
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Nachricht konnte nicht geladen werden")
        }
    }

    suspend fun markAsRead(messageId: Int): NetworkResult<Unit> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildMarkAsReadUrl(credentials.server, messageId)

                val resp = executeWithAuthFallback(
                    bearerCall = { b -> apiService.postMessageEmptyActionBearer(url, "Bearer $b") },
                    cookieCall = { apiService.postMessageEmptyActionCookie(url, cookie) },
                    bearer = bearer
                )
                if (resp.isSuccessful) NetworkResult.Success(Unit)
                else NetworkResult.Error("Als gelesen markieren fehlgeschlagen (HTTP ${resp.code()})")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            NetworkResult.Error("Als gelesen markieren fehlgeschlagen")
        }
    }

    suspend fun sendReadConfirmation(messageId: Int): NetworkResult<Unit> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildReadConfirmationUrl(credentials.server, messageId)

                val resp = executeWithAuthFallback(
                    bearerCall = { b -> apiService.postMessageEmptyActionBearer(url, "Bearer $b") },
                    cookieCall = { apiService.postMessageEmptyActionCookie(url, cookie) },
                    bearer = bearer
                )
                if (resp.isSuccessful) NetworkResult.Success(Unit)
                else NetworkResult.Error("Lesebestätigung fehlgeschlagen (HTTP ${resp.code()})")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Lesebestätigung fehlgeschlagen")
        }
    }

    suspend fun revokeSentMessage(messageId: Int): NetworkResult<Unit> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildRevokeMessageUrl(credentials.server, messageId)

                val resp = executeWithAuthFallback(
                    bearerCall = { b -> apiService.postMessageEmptyActionBearer(url, "Bearer $b") },
                    cookieCall = { apiService.postMessageEmptyActionCookie(url, cookie) },
                    bearer = bearer
                )
                if (resp.isSuccessful) NetworkResult.Success(Unit)
                else NetworkResult.Error("Nachricht konnte nicht zurückgezogen werden (HTTP ${resp.code()})")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Zurückziehen fehlgeschlagen")
        }
    }

    suspend fun deleteMessages(ids: List<Int>): NetworkResult<Unit> {
        val unique = ids.distinct()
        if (unique.isEmpty()) return NetworkResult.Success(Unit)
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildDeleteMessagesUrl(credentials.server, unique)

                var resp = executeWithAuthFallback(
                    bearerCall = { b -> apiService.deleteMessagesBearer(url, "Bearer $b") },
                    cookieCall = { apiService.deleteMessagesCookie(url, cookie) },
                    bearer = bearer
                )
                if (!resp.isSuccessful && unique.size == 1 && (resp.code() == 400 || resp.code() == 404)) {
                    val singleUrl = UntisApiHelper.buildDeleteSingleMessageUrl(credentials.server, unique.first())
                    resp = executeWithAuthFallback(
                        bearerCall = { b -> apiService.deleteMessagesBearer(singleUrl, "Bearer $b") },
                        cookieCall = { apiService.deleteMessagesCookie(singleUrl, cookie) },
                        bearer = bearer
                    )
                }
                if (resp.isSuccessful) NetworkResult.Success(Unit)
                else NetworkResult.Error("Löschen fehlgeschlagen (HTTP ${resp.code()})")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Löschen fehlgeschlagen")
        }
    }

    suspend fun getMessageRecipients(): NetworkResult<List<MessageRecipientSection>> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildMessageRecipientsUrl(credentials.server)

                val bearerResp = bearer?.let { b ->
                    runCatching { apiService.getMessageRecipientsBearer(url, "Bearer $b") }.getOrNull()
                }
                val finalResp = bearerResp?.takeIf { it.isSuccessful && it.body() != null }
                    ?: runCatching { apiService.getMessageRecipients(url, cookie) }.getOrNull()

                if (finalResp?.code() == 401) throw SessionExpiredException("HTTP 401")
                if (finalResp?.code() == 403) {
                    return@withRetry NetworkResult.Error(
                        "Nachrichtenversand ist für dieses Konto nicht freigegeben.",
                        code = 403
                    )
                }
                if (finalResp?.isSuccessful != true) {
                    return@withRetry NetworkResult.Error(
                        "Empfänger konnten nicht geladen werden (HTTP ${finalResp?.code() ?: 0})"
                    )
                }
                val sections = finalResp.body().orEmpty().mapNotNull { sec ->
                    val rawType = sec.type?.trim().orEmpty()
                    val mappedPersons = sec.persons.orEmpty().mapNotNull { p ->
                        val id = p.userId ?: p.id ?: return@mapNotNull null
                        val name = p.displayName?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        MessageRecipientPerson(
                            userId = id,
                            displayName = name,
                            tags = p.tags.orEmpty(),
                            sectionType = rawType
                        )
                    }.sortedBy { it.displayName.lowercase() }
                    if (mappedPersons.isEmpty()) null
                    else MessageRecipientSection(
                        type = rawType,
                        label = recipientSectionLabel(rawType),
                        persons = mappedPersons
                    )
                }
                NetworkResult.Success(sections)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetworkResult.Error(e.localizedMessage ?: "Empfänger konnten nicht geladen werden")
        }
    }

    suspend fun getMessagePermissions(): NetworkResult<MessagePermissions> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val sessionId = dataStore.sessionId.first()
                    ?: throw SessionExpiredException("Keine aktive Session.")
                val cookie = sessionId.toSessionCookie()
                val bearer = fetchFreshBearer(credentials.server, cookie)
                val url = UntisApiHelper.buildMessagePermissionsUrl(credentials.server)

                val bearerResp = bearer?.let { b ->
                    runCatching { apiService.getMessagePermissionsBearer(url, "Bearer $b") }.getOrNull()
                }
                val finalResp = bearerResp?.takeIf { it.isSuccessful && it.body() != null }
                    ?: runCatching { apiService.getMessagePermissions(url, cookie) }.getOrNull()

                if (finalResp?.code() == 401) throw SessionExpiredException("HTTP 401")
                if (finalResp?.code() == 403 || finalResp?.isSuccessful != true) {
                    return@withRetry NetworkResult.Success(MessagePermissions())
                }
                val body = finalResp.body() ?: return@withRetry NetworkResult.Success(MessagePermissions())
                NetworkResult.Success(
                    MessagePermissions(
                        recipientOptions = body.recipientOptions?.filter { it.isNotBlank() }
                            ?.ifEmpty { listOf("PERSON_INDIVIDUAL") }
                            ?: listOf("PERSON_INDIVIDUAL"),
                        maxFileSize = body.maxFileSize ?: 7_000_000L,
                        maxFileCount = body.maxFileCount ?: 5
                    )
                )
            }
        } catch (_: Exception) {
            NetworkResult.Success(MessagePermissions())
        }
    }

    suspend fun getReplyForm(messageId: Int): NetworkResult<MessageReplyForm> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                when (val res = classicWriteClient.fetchReplyForm(credentials.server, messageId)) {
                    is NetworkResult.Success -> {
                        val obj = res.data
                        val subject = obj.get("subject")?.takeIf { it.isJsonPrimitive }
                            ?.asString?.trim().orEmpty()
                        val recipient = obj.getAsJsonObject("recipient")
                            ?.get("displayName")?.takeIf { it.isJsonPrimitive }
                            ?.asString?.trim().orEmpty()
                        NetworkResult.Success(MessageReplyForm(subject, recipient))
                    }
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
            NetworkResult.Error(e.localizedMessage ?: "Antwortformular konnte nicht geladen werden")
        }
    }

    suspend fun sendMessage(
        subject: String,
        plainText: String,
        recipientOption: String,
        recipientPersonIds: List<Int>,
        draftMessageId: Int?,
        attachments: List<BoardFileHelper.Prepared>
    ): NetworkResult<Unit> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val payload = linkedMapOf<String, Any?>(
                    "subject" to subject.trim(),
                    "content" to plainTextToHtml(plainText),
                    "recipientOption" to recipientOption,
                    "recipientPersonIds" to recipientPersonIds
                )
                if (draftMessageId != null && draftMessageId > 0) {
                    payload["draftMessageId"] = draftMessageId
                } else {
                    payload["draftMessageId"] = null
                }
                val json = gson.toJson(payload)
                val urlV2 = UntisApiHelper.buildSendMessageUrl(credentials.server, useV2 = true)
                var res = classicWriteClient.executeMultipartMessageWrite("POST", urlV2, json, attachments)
                if (res is NetworkResult.Error && res.code == 404) {
                    val urlV1 = UntisApiHelper.buildSendMessageUrl(credentials.server, useV2 = false)
                    res = classicWriteClient.executeMultipartMessageWrite("POST", urlV1, json, attachments)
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
            NetworkResult.Error(e.localizedMessage ?: "Nachricht konnte nicht gesendet werden")
        }
    }

    suspend fun saveDraft(
        draftId: Int?,
        subject: String,
        plainText: String,
        recipientOption: String,
        recipientPersonIds: List<Int>,
        attachments: List<BoardFileHelper.Prepared>
    ): NetworkResult<Unit> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val isUpdate = draftId != null && draftId > 0
                val method = if (isUpdate) "PUT" else "POST"
                val payload = linkedMapOf<String, Any?>(
                    "subject" to subject.trim(),
                    "content" to plainTextToHtml(plainText),
                    "recipientOption" to recipientOption,
                    "recipientPersonIds" to recipientPersonIds
                )
                if (isUpdate) {
                    payload["attachmentIdsToDelete"] = emptyList<String>()
                }
                val json = gson.toJson(payload)
                val urlV2 = UntisApiHelper.buildSaveDraftUrl(credentials.server, draftId, useV2 = true)
                var res = classicWriteClient.executeMultipartMessageWrite(method, urlV2, json, attachments)
                if (res is NetworkResult.Error && res.code == 404) {
                    val urlV1 = UntisApiHelper.buildSaveDraftUrl(credentials.server, draftId, useV2 = false)
                    res = classicWriteClient.executeMultipartMessageWrite(method, urlV1, json, attachments)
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
            NetworkResult.Error(e.localizedMessage ?: "Entwurf konnte nicht gespeichert werden")
        }
    }

    suspend fun sendReply(
        messageId: Int,
        subject: String,
        plainText: String,
        attachments: List<BoardFileHelper.Prepared>
    ): NetworkResult<Unit> {
        return try {
            sessionManager.withRetry {
                val credentials = dataStore.loginCredentials.first()
                val payload = mapOf(
                    "subject" to subject.trim(),
                    "content" to plainTextToHtml(plainText)
                )
                val json = gson.toJson(payload)
                val urlV2 = UntisApiHelper.buildSendReplyUrl(credentials.server, messageId, useV2 = true)
                var res = classicWriteClient.executeMultipartMessageWrite("POST", urlV2, json, attachments)
                if (res is NetworkResult.Error && res.code == 404) {
                    val urlV1 = UntisApiHelper.buildSendReplyUrl(credentials.server, messageId, useV2 = false)
                    res = classicWriteClient.executeMultipartMessageWrite("POST", urlV1, json, attachments)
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
            NetworkResult.Error(e.localizedMessage ?: "Antwort konnte nicht gesendet werden")
        }
    }

    private fun recipientSectionLabel(type: String): String = when {
        type.contains("CLASS_TEACHER", ignoreCase = true) -> "Klassenlehrkräfte"
        type.contains("TEACHER", ignoreCase = true) -> "Lehrkräfte"
        type.contains("PARENT", ignoreCase = true) || type.contains("LEGAL_GUARDIAN", ignoreCase = true) -> "Erziehungsberechtigte"
        type.contains("STUDENT", ignoreCase = true) -> "Schülerinnen & Schüler"
        else -> "Personen"
    }

    private fun plainTextToHtml(text: String): String {
        val normalized = text.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return "<p></p>"
        return normalized.split(Regex("\n{2,}")).joinToString("") { para ->
            val escaped = para
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("\n", "<br/>")
            "<p>$escaped</p>"
        }
    }

    suspend fun getWebUntisMessagesUrl(): String {
        val server = dataStore.loginCredentials.first().server
        return UntisApiHelper.buildWebUntisMessagesPageUrl(server)
    }

    fun saveAttachment(file: File, name: String, mime: String): String? =
        fileHelper.saveToDownloads(file, name, mime)

    suspend fun downloadAttachment(
        messageId: Int,
        attachment: MessageAttachment
    ): NetworkResult<DownloadedMessageFile> {
        val lockKey = "${messageId}_${attachment.effectiveKey}"
        val lock = downloadLocks.getOrPut(lockKey) { Mutex() }
        return lock.withLock {
            val cacheDir = File(context.cacheDir, "messages").apply { mkdirs() }
            val prefix = lockKey.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64) + "__"

            cacheDir.listFiles()
                ?.firstOrNull { it.name.startsWith(prefix) && it.length() > 0 && !it.name.endsWith(".part") }
                ?.let { cached ->
                    val name = attachment.name
                    val mime = resolveCachedMime(cached, attachment.resolvedMime)
                    return@withLock NetworkResult.Success(DownloadedMessageFile(cached, mime, name))
                }

            try {
                sessionManager.withRetry {
                    downloadAttachmentOnce(messageId, attachment, cacheDir, prefix)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: java.net.UnknownHostException) {
                NetworkResult.Error("Keine Internetverbindung.")
            } catch (e: Exception) {
                NetworkResult.Error(e.localizedMessage ?: "Anhang konnte nicht geladen werden.")
            }
        }
    }

    private suspend fun downloadAttachmentOnce(
        messageId: Int,
        attachment: MessageAttachment,
        cacheDir: File,
        prefix: String
    ): NetworkResult<DownloadedMessageFile> {
        val credentials = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")
        val server = credentials.server
        val cookie = sessionId.toSessionCookie()
        val bearer = fetchFreshBearer(server, cookie)

        var lastErrorCode: Int? = null
        var sawAuthFailure = false

        suspend fun tryStorageEndpoint(): DownloadedMessageFile? {
            val candidateIds = listOf(attachment.storageId, attachment.id)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()

            for (storageUuid in candidateIds) {
                val infoUrl = UntisApiHelper.buildAttachmentStorageUrl(server, storageUuid)
                val infoResp = executeWithAuthFallback(
                    bearerCall = { b -> apiService.getAttachmentStorageUrlBearer(infoUrl, "Bearer $b") },
                    cookieCall = { apiService.getAttachmentStorageUrl(infoUrl, cookie) },
                    bearer = bearer
                )
                if (!infoResp.isSuccessful) {
                    lastErrorCode = infoResp.code()
                    continue
                }
                val info = infoResp.body() ?: continue
                val signedUrl = resolveDownloadUrl(server, info.downloadUrl) ?: continue
                val extraHeaders = info.additionalHeaders.orEmpty()
                    .mapNotNull { h ->
                        val k = h.key?.trim()
                        val v = h.value
                        if (!k.isNullOrBlank() && v != null &&
                            !k.equals("host", ignoreCase = true) &&
                            !k.equals("content-length", ignoreCase = true)
                        ) {
                            k to v
                        } else null
                    }
                    .toMap()

                when (val dl = downloadFromUrl(
                    url = signedUrl,
                    extraHeaders = extraHeaders,
                    cookie = cookie,
                    bearer = bearer,
                    attachment = attachment,
                    cacheDir = cacheDir,
                    prefix = prefix
                )) {
                    is StreamOutcome.Saved -> return dl.file
                    is StreamOutcome.HttpError -> lastErrorCode = dl.code
                    StreamOutcome.AuthFailure -> sawAuthFailure = true
                    StreamOutcome.InvalidBody -> {}
                }
            }
            return null
        }

        suspend fun tryDirectUrls(): DownloadedMessageFile? {
            val urls = UntisApiHelper.buildMessageAttachmentUrls(server, messageId, attachment)
            for (url in urls) {
                when (val dl = downloadFromUrl(
                    url = url,
                    extraHeaders = emptyMap(),
                    cookie = cookie,
                    bearer = bearer,
                    attachment = attachment,
                    cacheDir = cacheDir,
                    prefix = prefix
                )) {
                    is StreamOutcome.Saved -> return dl.file
                    is StreamOutcome.HttpError -> lastErrorCode = dl.code
                    StreamOutcome.AuthFailure -> sawAuthFailure = true
                    StreamOutcome.InvalidBody -> {}
                }
            }
            return null
        }

        val isStorageAttachment = attachment.kind == MessageAttachmentKind.STORAGE ||
            attachment.storageId.isNotBlank()

        if (isStorageAttachment) {
            tryStorageEndpoint()?.let { return NetworkResult.Success(it) }
            tryDirectUrls()?.let { return NetworkResult.Success(it) }
        } else {
            tryDirectUrls()?.let { return NetworkResult.Success(it) }
            val idLooksLikeUuid = attachment.id.trim().let { it.length >= 32 && it.contains('-') }
            if (idLooksLikeUuid) {
                tryStorageEndpoint()?.let { return NetworkResult.Success(it) }
            }
        }

        if (sawAuthFailure) {
            throw SessionExpiredException("Authentifizierung fehlgeschlagen")
        }
        return NetworkResult.Error(
            if (lastErrorCode != null) "Anhang konnte nicht geladen werden (HTTP $lastErrorCode)."
            else "Anhang konnte nicht heruntergeladen werden."
        )
    }

    private sealed interface StreamOutcome {
        data class Saved(val file: DownloadedMessageFile) : StreamOutcome
        data class HttpError(val code: Int) : StreamOutcome
        data object AuthFailure : StreamOutcome
        data object InvalidBody : StreamOutcome
    }

    private suspend fun downloadFromUrl(
        url: String,
        extraHeaders: Map<String, String>,
        cookie: String,
        bearer: String?,
        attachment: MessageAttachment,
        cacheDir: File,
        prefix: String
    ): StreamOutcome {
        val isUntisSessionHost = isWebUntisSessionUrl(url)
        val resp: Response<ResponseBody> = if (isUntisSessionHost) {
            val bearerResp = bearer?.let { b ->
                runCatching { apiService.downloadFileBearer(url, "Bearer $b") }.getOrNull()
            }
            when {
                bearerResp != null && bearerResp.isSuccessful && bearerResp.body() != null -> bearerResp
                bearerResp?.code() == 401 || bearerResp?.code() == 403 -> {
                    bearerResp.body()?.close()
                    val cookieResp = apiService.downloadFileCookie(url, cookie)
                    if (cookieResp.code() == 401 || cookieResp.code() == 403) {
                        cookieResp.body()?.close()
                        throw SessionExpiredException("HTTP ${cookieResp.code()}")
                    }
                    cookieResp
                }
                else -> {
                    bearerResp?.body()?.close()
                    val cookieResp = apiService.downloadFileCookie(url, cookie)
                    if (cookieResp.code() == 401 || cookieResp.code() == 403) {
                        cookieResp.body()?.close()
                        throw SessionExpiredException("HTTP ${cookieResp.code()}")
                    }
                    cookieResp
                }
            }
        } else {
            apiService.downloadPublicFileWithHeaders(url, extraHeaders)
        }

        if (!resp.isSuccessful) {
            val code = resp.code()
            resp.body()?.close()
            if (isUntisSessionHost && (code == 401 || code == 403)) {
                throw SessionExpiredException("HTTP $code")
            }
            return StreamOutcome.HttpError(code)
        }

        val body = resp.body() ?: return StreamOutcome.InvalidBody
        val headerContentType = resp.headers()["Content-Type"]?.substringBefore(';')?.trim()?.lowercase()
        if (headerContentType == "text/html" || headerContentType == "application/json") {
            body.close()
            return StreamOutcome.InvalidBody
        }

        val dispName = parseContentDispositionFilename(resp.headers()["Content-Disposition"])
        val rawName = dispName?.takeIf { it.isNotBlank() } ?: attachment.name
        val tmp = File(cacheDir, "$prefix${System.currentTimeMillis()}.part")

        val savedResult = withContext(Dispatchers.IO) {
            try {
                body.byteStream().use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                if (tmp.length() == 0L) {
                    tmp.delete()
                    return@withContext null
                }
                val sniffedMime = sniffFileMime(tmp)
                if (sniffedMime == "text/html" || sniffedMime == "application/json") {
                    tmp.delete()
                    return@withContext null
                }
                val effectiveMime = chooseEffectiveMime(
                    sniffedMime = sniffedMime,
                    headerMime = headerContentType,
                    modelMime = attachment.resolvedMime
                )
                val finalName = ensureFileExtension(rawName, effectiveMime)
                val safeName = finalName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(cacheDir, "$prefix$safeName")
                dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                DownloadedMessageFile(dest, effectiveMime, finalName)
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        }

        return if (savedResult != null) StreamOutcome.Saved(savedResult) else StreamOutcome.InvalidBody
    }

    private fun resolveDownloadUrl(server: String, rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val host = server.trim().lowercase().removeSuffix(".webuntis.com")
        val base = "https://$host.webuntis.com"
        return if (trimmed.startsWith("/")) "$base$trimmed" else "$base/${trimmed.trimStart('/')}"
    }

    private fun isWebUntisSessionUrl(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        if (host == "storage.webuntis.com" || host.startsWith("storage.")) return false
        return host == "webuntis.com" || host.endsWith(".webuntis.com")
    }

    private fun parseContentDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*UTF-8''([^;]+)""", RegexOption.IGNORE_CASE)
            .find(header)
        if (utf8Match != null) {
            return runCatching { URLDecoder.decode(utf8Match.groupValues[1].trim(), "UTF-8") }.getOrNull()
        }
        val plainMatch = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE)
            .find(header)
        return plainMatch?.groupValues?.get(1)?.trim()
    }

    private fun resolveCachedMime(file: File, fallbackMime: String): String {
        val sniffed = runCatching { sniffFileMime(file) }.getOrNull()
        return chooseEffectiveMime(sniffed, null, fallbackMime)
    }

    private fun sniffFileMime(file: File): String? {
        val buf = ByteArray(32)
        val read = file.inputStream().use { it.read(buf) }
        if (read <= 0) return null
        val head = buf.copyOf(read)
        if (read >= 4 && head[0] == 0x25.toByte() && head[1] == 0x50.toByte() &&
            head[2] == 0x44.toByte() && head[3] == 0x46.toByte()
        ) return "application/pdf"
        if (read >= 4 && head[0] == 0x89.toByte() && head[1] == 0x50.toByte() &&
            head[2] == 0x4E.toByte() && head[3] == 0x47.toByte()
        ) return "image/png"
        if (read >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() &&
            head[2] == 0xFF.toByte()
        ) return "image/jpeg"
        if (read >= 4 && head[0] == 0x47.toByte() && head[1] == 0x49.toByte() &&
            head[2] == 0x46.toByte() && head[3] == 0x38.toByte()
        ) return "image/gif"
        if (read >= 12 && head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'E'.code.toByte() &&
            head[10] == 'B'.code.toByte() && head[11] == 'P'.code.toByte()
        ) return "image/webp"
        val ascii = String(head, Charsets.UTF_8).trimStart()
        if (ascii.startsWith("<!DOCTYPE html", true) || ascii.startsWith("<html", true)) {
            return "text/html"
        }
        if (ascii.startsWith("{\"errorCode\"") || ascii.startsWith("{\"error\"")) {
            return "application/json"
        }
        return null
    }

    private fun chooseEffectiveMime(
        sniffedMime: String?,
        headerMime: String?,
        modelMime: String
    ): String {
        if (!sniffedMime.isNullOrBlank()) return sniffedMime
        if (!headerMime.isNullOrBlank() && headerMime != "application/octet-stream") return headerMime
        return modelMime.ifBlank { "application/octet-stream" }
    }

    private fun ensureFileExtension(name: String, mime: String): String {
        if (name.contains('.') && name.substringAfterLast('.').length in 2..5) return name
        val ext = when (mime) {
            "application/pdf" -> "pdf"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "application/msword" -> "doc"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/vnd.ms-excel" -> "xls"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            "application/vnd.ms-powerpoint" -> "ppt"
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            "text/plain" -> "txt"
            else -> ""
        }
        return if (ext.isNotEmpty()) "$name.$ext" else name
    }

    private suspend fun fetchMessagesOnce(
        folder: MessageFolder,
        searchText: String?
    ): NetworkResult<List<Message>> {
        val credentials = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val server = credentials.server
        val cookie = sessionId.toSessionCookie()
        val url = UntisApiHelper.buildMessagesFolderUrl(server, folder, searchText = searchText)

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

        val messages = resp.body()?.toMessages(folder) ?: emptyList()
        return NetworkResult.Success(messages)
    }

    private suspend fun fetchMessageDetailOnce(
        messageId: Int,
        folder: MessageFolder
    ): NetworkResult<Message> {
        val credentials = dataStore.loginCredentials.first()
        val sessionId = dataStore.sessionId.first()
            ?: throw SessionExpiredException("Keine aktive Session.")

        val server = credentials.server
        val cookie = sessionId.toSessionCookie()
        val url = UntisApiHelper.buildMessageDetailForFolderUrl(server, folder, messageId)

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

        var detail = resp.body()?.toMessage(isDetailLoaded = true, folder = folder)
            ?: return NetworkResult.Error("Leere Antwort vom Server.")

        if (folder == MessageFolder.SENT && detail.confirmationTotalCount == null) {
            val statusUrl = UntisApiHelper.buildSentMessageConfirmationStatusUrl(server, messageId)
            val statusResp = runCatching {
                executeWithAuthFallback(
                    bearerCall = { b -> apiService.getSentConfirmationStatusBearer(statusUrl, "Bearer $b") },
                    cookieCall = { apiService.getSentConfirmationStatus(statusUrl, cookie) },
                    bearer = bearer
                )
            }.getOrNull()
            val statusBody = statusResp?.takeIf { it.isSuccessful }?.body()
            if (statusBody != null) {
                detail = detail.copy(
                    confirmationConfirmedCount = statusBody.confirmedRequestCount,
                    confirmationTotalCount = statusBody.totalRequestCount
                )
            }
        }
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
