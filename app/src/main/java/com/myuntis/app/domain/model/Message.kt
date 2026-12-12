package com.myuntis.app.domain.model

import java.time.LocalDateTime

// =============================================================
// MESSAGE - Domain Models
// =============================================================
data class MessageAttachment(
    val id: String = "",
    val name: String,
    val downloadUrl: String? = null
)

data class MessageReply(
    val id: Int,
    val sender: String,
    val sentDateTime: LocalDateTime,
    val body: String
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
    val replyHistory: List<MessageReply> = emptyList()
)