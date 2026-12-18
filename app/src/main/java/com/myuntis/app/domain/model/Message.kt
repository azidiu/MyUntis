package com.myuntis.app.domain.model

import java.time.LocalDateTime

// =============================================================
// MESSAGE - Domain Models
// =============================================================
enum class MessageAttachmentKind {
    FILE,
    STORAGE,
    BLOB,
    LINK
}

data class MessageAttachment(
    val id: String = "",
    val storageId: String = "",
    val name: String,
    val downloadUrl: String? = null,
    val mimeType: String? = null,
    val size: Long = 0L,
    val kind: MessageAttachmentKind = MessageAttachmentKind.FILE,
    val messageId: Int = 0
) {
    val effectiveKey: String
        get() = listOf(id, storageId, downloadUrl.orEmpty(), name)
            .firstOrNull { it.isNotBlank() }
            ?: name

    val resolvedMime: String
        get() {
            val rawMime = mimeType?.trim()?.substringBefore(';')?.lowercase().orEmpty()
            if (rawMime.isNotBlank() && rawMime != "application/octet-stream") return rawMime
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "pdf" -> "application/pdf"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "doc" -> "application/msword"
                "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "xls" -> "application/vnd.ms-excel"
                "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                "ppt" -> "application/vnd.ms-powerpoint"
                "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                "txt" -> "text/plain"
                else -> rawMime.ifBlank { "application/octet-stream" }
            }
        }

    val isImage: Boolean get() = resolvedMime.startsWith("image/")
    val isPdf: Boolean get() = resolvedMime == "application/pdf"
    val canPreviewInApp: Boolean get() = isImage || isPdf

    /** True if this entry is a browser web link rather than a WebUntis binary download. */
    val isExternalWebLink: Boolean
        get() {
            val url = downloadUrl?.trim().orEmpty()
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) return false
            if (kind == MessageAttachmentKind.LINK) return true
            val lower = url.lowercase()
            val isUntisApiFile = lower.contains(".webuntis.com/") &&
                (lower.contains("/api/") || lower.contains("attachment") || lower.contains("download"))
            return !isUntisApiFile && mimeType.isNullOrBlank() && id.isBlank() && storageId.isBlank()
        }
}

data class MessageReply(
    val id: Int,
    val sender: String,
    val sentDateTime: LocalDateTime,
    val body: String
)

enum class MessageFolder(val label: String) {
    INBOX("Eingang"),
    SENT("Gesendet"),
    DRAFTS("Entwürfe")
}

data class MessageRecipientPerson(
    val userId: Int,
    val displayName: String,
    val tags: List<String> = emptyList(),
    val sectionType: String = ""
)

data class MessageRecipientSection(
    val type: String,
    val label: String,
    val persons: List<MessageRecipientPerson>
)

data class MessagePermissions(
    val recipientOptions: List<String> = listOf("TEACHER"),
    val maxFileSize: Long = 7_000_000L,
    val maxFileCount: Int = 5
)

data class MessageReplyForm(
    val subject: String,
    val recipientDisplayName: String
)

data class Message(
    val id: Int,
    val subject: String,
    val preview: String = "",
    val body: String = "",
    val sender: String,
    val senderClass: String = "",
    val sentDateTime: LocalDateTime,
    val isRead: Boolean = false,
    val hasAttachments: Boolean = false,
    val isReply: Boolean = false,
    val requiresConfirmation: Boolean = false,
    val isDetailLoaded: Boolean = false,
    val attachments: List<MessageAttachment> = emptyList(),
    val replyHistory: List<MessageReply> = emptyList(),
    val allowDeletion: Boolean = false,
    val isReplyAllowed: Boolean = false,
    val isRevoked: Boolean = false,
    val recipientsSummary: String = "",
    val recipientPersonIds: List<Int> = emptyList(),
    val confirmationConfirmedCount: Int? = null,
    val confirmationTotalCount: Int? = null,
    val confirmationDate: String? = null,
    val allowSendRequestConfirmation: Boolean = false,
    val folder: MessageFolder = MessageFolder.INBOX
)