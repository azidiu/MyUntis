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
        assertEquals("application/pdf", msg.attachments[0].resolvedMime)
        assertTrue(msg.attachments[0].canPreviewInApp)
    }

    @Test
    fun parsesStorageAttachmentsAndBuildsCandidateUrls() {
        val json = """
            {
              "id": 146111,
              "subject": "Elternbrief",
              "content": "Siehe Anhang.",
              "sender": {"displayName": "Sekretariat"},
              "sentDateTime": "2026-12-12T08:15:00",
              "attachments": [],
              "storageAttachments": [
                {
                  "storageId": "abc-123-def",
                  "fileName": "Einladung.pdf",
                  "mimeType": "application/pdf",
                  "size": 245000
                }
              ],
              "blobAttachment": {
                "id": "blob-9",
                "name": "Foto.png",
                "url": "/WebUntis/api/rest/view/v1/messages/146111/attachments/blob-9"
              }
            }
        """.trimIndent()

        val msg = gson.fromJson(json, ApiMessageItem::class.java).toMessage(isDetailLoaded = true)
        assertEquals(2, msg.attachments.size)

        val storageAtt = msg.attachments[0]
        assertEquals("abc-123-def", storageAtt.storageId)
        assertEquals("Einladung.pdf", storageAtt.name)
        assertTrue(storageAtt.isPdf)
        assertFalse(storageAtt.isExternalWebLink)

        val storageUrls = com.myuntis.app.data.network.UntisApiHelper.buildMessageAttachmentUrls(
            server = "lbs-brixen",
            messageId = msg.id,
            att = storageAtt
        )
        assertTrue(storageUrls.any { it.contains("/storage/attachments/abc-123-def") })

        val blobAtt = msg.attachments[1]
        assertEquals("Foto.png", blobAtt.name)
        assertTrue(blobAtt.isImage)
        val blobUrls = com.myuntis.app.data.network.UntisApiHelper.buildMessageAttachmentUrls(
            server = "lbs-brixen",
            messageId = msg.id,
            att = blobAtt
        )
        assertEquals(
            "https://lbs-brixen.webuntis.com/WebUntis/api/rest/view/v1/messages/146111/attachments/blob-9",
            blobUrls.first()
        )
    }

    @Test
    fun detectsExternalWebLinksWithoutBreakingBinaryFiles() {
        val json = """
            {
              "id": 146222,
              "subject": "Umfrage",
              "content": "Bitte ausfüllen.",
              "sender": {"displayName": "admin"},
              "sentDateTime": "2026-12-13T10:00:00",
              "attachments": [
                {
                  "name": "Zur Umfrage",
                  "link": "https://example.org/survey/123"
                }
              ]
            }
        """.trimIndent()

        val msg = gson.fromJson(json, ApiMessageItem::class.java).toMessage(isDetailLoaded = true)
        assertEquals(1, msg.attachments.size)
        assertTrue(msg.attachments[0].isExternalWebLink)
    }

    @Test
    fun parsesRealWebUntisStorageAttachmentWithIdAndAttachmentStorageUrlResponse() {
        val msgJson = """
            {
              "id": 143959,
              "subject": "Sicherheit im Werkstattunterricht",
              "content": "Im Anhang finden Sie das Schreiben.",
              "sender": {"displayName": "Dau-Son", "userId": 806},
              "sentDateTime": "2026-11-20T09:00:00",
              "attachments": [],
              "blobAttachment": null,
              "storageAttachments": [
                {
                  "id": "59f84aa6-8890-4320-9421-a7ea0e010e82",
                  "name": "Arbeitsschuhe in den Werkstätten_Elternbrief.pdf"
                }
              ]
            }
        """.trimIndent()

        val msg = gson.fromJson(msgJson, ApiMessageItem::class.java).toMessage(isDetailLoaded = true)
        assertEquals(1, msg.attachments.size)
        val att = msg.attachments[0]
        assertEquals("59f84aa6-8890-4320-9421-a7ea0e010e82", att.id)
        assertEquals(com.myuntis.app.domain.model.MessageAttachmentKind.STORAGE, att.kind)
        assertTrue(att.isPdf)

        val storageInfoUrl = com.myuntis.app.data.network.UntisApiHelper.buildAttachmentStorageUrl(
            server = "lbs-brixen",
            attachmentId = att.id
        )
        assertEquals(
            "https://lbs-brixen.webuntis.com/WebUntis/api/rest/view/v1/messages/59f84aa6-8890-4320-9421-a7ea0e010e82/attachmentstorageurl",
            storageInfoUrl
        )

        val storageRespJson = """
            {
              "additionalHeaders": [
                {"key": "x-amz-server-side-encryption-customer-key", "value": "abc="},
                {"key": "x-amz-server-side-encryption-customer-key-md5", "value": "def=="},
                {"key": "host", "value": "storage.webuntis.com"},
                {"key": "x-amz-server-side-encryption-customer-algorithm", "value": "AES256"}
              ],
              "downloadUrl": "https://storage.webuntis.com/untis-sts-prod/file.pdf?X-Amz-Signature=123"
            }
        """.trimIndent()

        val parsedResp = gson.fromJson(
            storageRespJson,
            com.myuntis.app.data.network.model.ApiAttachmentStorageUrlResponse::class.java
        )
        assertEquals(
            "https://storage.webuntis.com/untis-sts-prod/file.pdf?X-Amz-Signature=123",
            parsedResp.downloadUrl
        )
        assertEquals(4, parsedResp.additionalHeaders?.size)
        assertEquals(
            "AES256",
            parsedResp.additionalHeaders?.firstOrNull {
                it.key == "x-amz-server-side-encryption-customer-algorithm"
            }?.value
        )
    }
}
