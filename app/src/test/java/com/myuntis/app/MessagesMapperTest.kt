package com.myuntis.app

import com.google.gson.Gson
import com.myuntis.app.data.network.mapper.toMessage
import com.myuntis.app.data.network.mapper.toMessages
import com.myuntis.app.data.network.model.ApiMessageItem
import com.myuntis.app.data.network.model.ApiMessagesResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class MessagesMapperTest {

    private val gson = Gson()

    @Test
    fun parsesListResponseWithIncomingAndNullPreview() {
        val json = """
            {
              "incomingMessages": [
                {
                  "id": 145559,
                  "subject": "Verkürzter Unterricht am 23.12.26",
                  "contentPreview": "Liebe Schülerinnen und Schüler...",
                  "sender": {"className": null, "displayName": "admin", "imageUrl": null, "userId": 806},
                  "sentDateTime": "2026-12-10T07:28:00",
                  "allowMessageDeletion": true,
                  "hasAttachments": false,
                  "isMessageRead": false,
                  "isReply": false,
                  "isReplyAllowed": true
                },
                {
                  "id": 140502,
                  "subject": "Einladung zu einer Online-Befragung im Anhang",
                  "contentPreview": null,
                  "sender": {"className": null, "displayName": "admin", "imageUrl": null, "userId": 806},
                  "sentDateTime": "2026-09-29T14:58:00",
                  "allowMessageDeletion": true,
                  "hasAttachments": true,
                  "isMessageRead": true,
                  "isReply": false,
                  "isReplyAllowed": true
                }
              ],
              "readConfirmationMessages": [
                {
                  "id": 145999,
                  "subject": "Wichtige Elterninfo",
                  "contentPreview": "Bitte bestätigen",
                  "sender": {"className": null, "displayName": "Direktion", "imageUrl": null, "userId": 10},
                  "sentDateTime": "2026-12-11T09:00:00",
                  "hasAttachments": false,
                  "isMessageRead": false
                }
              ]
            }
        """.trimIndent()

        val resp = gson.fromJson(json, ApiMessagesResponse::class.java)
        val messages = resp.toMessages()

        assertEquals(3, messages.size)
        // Sorted newest first
        assertEquals(145999, messages[0].id)
        assertTrue(messages[0].requiresConfirmation)
        assertFalse(messages[0].isRead)

        assertEquals(145559, messages[1].id)
        assertEquals("admin", messages[1].sender)
        assertEquals("Liebe Schülerinnen und Schüler...", messages[1].preview)
        assertEquals(LocalDateTime.of(2026, 12, 10, 7, 28), messages[1].sentDateTime)
        assertFalse(messages[1].isRead)

        assertEquals(140502, messages[2].id)
        assertEquals("", messages[2].preview)
        assertTrue(messages[2].hasAttachments)
        assertTrue(messages[2].isRead)
    }

    @Test
    fun parsesMessageDetailResponseWithContent() {
        val json = """
            {
              "id": 145559,
              "subject": "Verkürzter Unterricht am 23.12.26",
              "content": "Liebe Schülerinnen und Schüler,\nam Mittwoch, den 23. Dezember, endet der Unterricht um 12:15 Uhr.\n",
              "sender": {"className": null, "displayName": "admin", "imageUrl": null, "userId": 806},
              "sentDateTime": "2026-12-10T07:28:00",
              "allowMessageDeletion": true,
              "attachments": [{"id": 12, "name": "Info.pdf"}],
              "blobAttachment": null,
              "storageAttachments": [],
              "isReply": false,
              "isReplyAllowed": true,
              "isReportMessage": false,
              "isReplyForbidden": false,
              "replyHistory": [],
              "requestConfirmation": null
            }
        """.trimIndent()

        val item = gson.fromJson(json, ApiMessageItem::class.java)
        val msg = item.toMessage(isDetailLoaded = true)

        assertEquals(145559, msg.id)
        assertEquals("Verkürzter Unterricht am 23.12.26", msg.subject)
        assertTrue(msg.body.contains("12:15 Uhr"))
        assertTrue(msg.isDetailLoaded)
        assertTrue(msg.hasAttachments)
        assertEquals(1, msg.attachments.size)
        assertEquals("Info.pdf", msg.attachments[0].name)
        assertEquals("12", msg.attachments[0].id)
    }
}
