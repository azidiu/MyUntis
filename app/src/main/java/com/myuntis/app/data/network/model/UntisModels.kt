package com.myuntis.app.data.network.model

import com.google.gson.annotations.SerializedName

// =============================================================
// WEBUNTIS JSON-RPC REQUEST/RESPONSE MODELS
// =============================================================
// WebUntis uses JSON-RPC 2.0 protocol.
// Every request is a POST with this structure:
// {
//   "id": "unique-id",
//   "method": "methodName",
//   "params": { ... },
//   "jsonrpc": "2.0"
// }
// =============================================================

// ----- JSON-RPC BASE STRUCTURES -----

// Generic request wrapper for all JSON-RPC calls
data class JsonRpcRequest(
    @SerializedName("id") val id: String = "1",
    @SerializedName("method") val method: String,
    @SerializedName("params") val params: Any,
    @SerializedName("jsonrpc") val jsonrpc: String = "2.0"
)

// Generic response wrapper - result can be any type T
data class JsonRpcResponse<T>(
    @SerializedName("id") val id: String?,
    @SerializedName("result") val result: T?,
    @SerializedName("error") val error: JsonRpcError?,
    @SerializedName("jsonrpc") val jsonrpc: String?
)

// Error object returned when something goes wrong
data class JsonRpcError(
    @SerializedName("code") val code: Int,
    @SerializedName("message") val message: String,
    @SerializedName("data") val data: Any? = null
)

// ----- AUTHENTICATION -----

// Login request parameters
data class LoginParams(
    @SerializedName("user") val user: String,
    @SerializedName("password") val password: String,
    @SerializedName("client") val client: String = "MyUntis-App"
)

// Login response result
data class LoginResult(
    @SerializedName("sessionId") val sessionId: String? = null,
    @SerializedName("personType") val personType: Int? = null,    // 2=Teacher, 5=Student
    @SerializedName("personId") val personId: Int? = null,
    @SerializedName("klasseId") val klasseId: Int? = null,  // Class ID for students
    @SerializedName("personName") val personName: String? = null
)

// ----- CURRENT USER INFO -----

data class ApiStudent(
    @SerializedName("id") val id: Int,
    @SerializedName("name") val name: String,             // Username
    @SerializedName("longName") val longName: String,     // Full name
    @SerializedName("foreName") val foreName: String = "", // First name
    @SerializedName("gender") val gender: String? = null
)

data class ApiKlasse(
    @SerializedName("id") val id: Int,
    @SerializedName("name") val name: String,             // e.g., "3AHIT"
    @SerializedName("longName") val longName: String = ""
)

// ----- TIMETABLE -----

// A single period/lesson from the API
data class ApiPeriod(
    @SerializedName("id") val id: Int,
    @SerializedName("date") val date: Int,                // YYYYMMDD format
    @SerializedName("startTime") val startTime: Int,      // HHMM format (e.g., 800)
    @SerializedName("endTime") val endTime: Int,          // HHMM format (e.g., 850)
    @SerializedName("su") val subjects: List<ApiRef> = emptyList(),
    @SerializedName("te") val teachers: List<ApiRef> = emptyList(),
    @SerializedName("ro") val rooms: List<ApiRef> = emptyList(),
    @SerializedName("kl") val classes: List<ApiRef> = emptyList(),
    @SerializedName("lstype") val lessonType: String? = null, // "ls","oh","sb","bs","ex"
    @SerializedName("code") val code: String? = null,     // "cancelled","irregular"
    @SerializedName("activityType") val activityType: String? = null
)

// Reference object (subject, teacher, room) - contains id and short name
// Gson ignoriert Kotlin's null safety - alle String-Felder MÜSSEN nullable sein
// sonst setzt Gson bei fehlenden Werten null auf nicht-nullable Felder → Runtime Crash / "null"-String
data class ApiRef(
    @SerializedName("id")       val id: Int = 0,
    @SerializedName("name")     val name: String? = null,
    @SerializedName("longname") val longName: String? = null,
    @SerializedName("orgname")  val orgName: String? = null,
    @SerializedName("state")    val state: String? = null
)

// Timetable request params (for a date range)
data class TimetableParams(
    @SerializedName("options") val options: TimetableOptions
)

data class TimetableOptions(
    @SerializedName("id") val id: Int,
    @SerializedName("startDate") val startDate: Int,      // YYYYMMDD
    @SerializedName("endDate") val endDate: Int,          // YYYYMMDD
    @SerializedName("element") val element: TimetableElement,
    @SerializedName("showLsText") val showLsText: Boolean = true,
    @SerializedName("showStudentgroup") val showStudentgroup: Boolean = true,
    @SerializedName("showLsNumber") val showLsNumber: Boolean = true,
    @SerializedName("showSubstText") val showSubstText: Boolean = true,
    @SerializedName("showInfo") val showInfo: Boolean = true,
    @SerializedName("showBooking") val showBooking: Boolean = false
)

data class TimetableElement(
    @SerializedName("id") val id: Int,
    @SerializedName("type") val type: Int              // 1=class, 2=teacher, 5=student
)

// ----- HOMEWORK -----

data class ApiHomework(
    @SerializedName("homeworkId") val id: Int,
    @SerializedName("lessonId") val lessonId: Int,
    @SerializedName("date") val date: Int,              // YYYYMMDD
    @SerializedName("dueDate") val dueDate: Int,        // YYYYMMDD
    @SerializedName("text") val text: String,
    @SerializedName("remark") val remark: String? = null,
    @SerializedName("completed") val completed: Boolean = false,
    @SerializedName("teachers") val teachers: List<ApiRef> = emptyList(),
    @SerializedName("subjects") val subjects: List<ApiRef> = emptyList()
)

data class HomeworkParams(
    @SerializedName("startDate") val startDate: Int,
    @SerializedName("endDate") val endDate: Int
)

// ----- GRADES -----

data class ApiGrade(
    @SerializedName("id") val id: Int,
    @SerializedName("subject") val subject: ApiRef,
    @SerializedName("schoolyearId") val schoolyearId: Int? = null,
    @SerializedName("grade") val grade: ApiGradeValue,
    @SerializedName("date") val date: Int,              // YYYYMMDD
    @SerializedName("lastUpdate") val lastUpdate: Long? = null,
    @SerializedName("examType") val examType: ApiRef? = null,
    @SerializedName("teachers") val teachers: List<ApiRef> = emptyList()
)

data class ApiGradeValue(
    @SerializedName("id") val id: Int,
    @SerializedName("name") val name: String,           // e.g., "1", "Sehr gut"
    @SerializedName("longname") val longName: String? = null
)

// ----- ABSENCES -----

data class ApiAbsence(
    @SerializedName("id") val id: Int,
    @SerializedName("startDate") val startDate: Int,    // YYYYMMDD
    @SerializedName("startTime") val startTime: Int,    // HHMM
    @SerializedName("endDate") val endDate: Int,
    @SerializedName("endTime") val endTime: Int,
    @SerializedName("isExcused") val isExcused: Boolean,
    @SerializedName("excuse") val excuse: ApiExcuse? = null,
    @SerializedName("subject") val subject: ApiRef? = null,
    @SerializedName("teachers") val teachers: List<ApiRef> = emptyList()
)

data class ApiExcuse(
    @SerializedName("text") val text: String? = null,
    @SerializedName("excuseStatus") val excuseStatus: ApiRef? = null
)

// ----- MESSAGES (REST v1/v2) -----

data class ApiMessagesResponse(
    @SerializedName("incomingMessages") val incomingMessages: List<ApiMessageItem>? = emptyList(),
    @SerializedName("readConfirmationMessages") val readConfirmationMessages: List<ApiMessageItem>? = emptyList(),
    @SerializedName("sentMessages") val sentMessages: List<ApiMessageItem>? = null,
    @SerializedName("draftMessages") val draftMessages: List<ApiMessageItem>? = null,
    @SerializedName("messages") val messages: List<ApiMessageItem>? = null
)

data class ApiMessageRecipientGroup(
    @SerializedName("id") val id: Int? = null,
    @SerializedName("displayName") val displayName: String? = null,
    @SerializedName("name") val name: String? = null
)

data class ApiMessageConfirmationStatus(
    @SerializedName("confirmedRequestCount") val confirmedRequestCount: Int? = null,
    @SerializedName("totalRequestCount") val totalRequestCount: Int? = null
)

data class ApiMessageItem(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("subject") val subject: String? = null,
    @SerializedName("contentPreview") val contentPreview: String? = null,
    @SerializedName("content") val content: String? = null,
    @SerializedName("body") val body: String? = null,
    @SerializedName("bodyContent") val bodyContent: String? = null,
    @SerializedName("sender") val sender: ApiMessageSender? = null,
    @SerializedName("sentDateTime") val sentDateTime: String? = null,
    @SerializedName("allowMessageDeletion") val allowMessageDeletion: Boolean = false,
    @SerializedName("hasAttachments") val hasAttachments: Boolean = false,
    @SerializedName("isMessageRead") val isMessageRead: Boolean? = null,
    @SerializedName("isRead") val isRead: Boolean? = null,
    @SerializedName("isReply") val isReply: Boolean = false,
    @SerializedName("isReplyAllowed") val isReplyAllowed: Boolean = false,
    @SerializedName("isRevoked") val isRevoked: Boolean? = null,
    @SerializedName("recipientPersons") val recipientPersons: List<ApiMessageSender>? = null,
    @SerializedName("recipientGroups") val recipientGroups: List<ApiMessageRecipientGroup>? = null,
    @SerializedName("attachments") val attachments: List<ApiMessageAttachment>? = null,
    @SerializedName("storageAttachments") val storageAttachments: List<ApiMessageAttachment>? = null,
    @SerializedName("blobAttachment") val blobAttachment: ApiMessageAttachment? = null,
    @SerializedName("replyHistory") val replyHistory: List<ApiMessageReply>? = null,
    @SerializedName("requestConfirmation") val requestConfirmation: ApiMessageConfirmation? = null,
    @SerializedName("requestConfirmationStatus") val requestConfirmationStatus: ApiMessageConfirmationStatus? = null
)

data class ApiMessageSender(
    @SerializedName("userId") val userId: Int? = null,
    @SerializedName("id") val id: Int? = null,
    @SerializedName("displayName") val displayName: String? = null,
    @SerializedName("className") val className: String? = null,
    @SerializedName("imageUrl") val imageUrl: String? = null
)

data class ApiMessageAttachment(
    @SerializedName("id") val id: String? = null,
    @SerializedName("attachmentId") val attachmentId: String? = null,
    @SerializedName("fileId") val fileId: String? = null,
    @SerializedName("storageId") val storageId: String? = null,
    @SerializedName("storageKey") val storageKey: String? = null,
    @SerializedName("key") val key: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("fileName") val fileName: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("downloadUrl") val downloadUrl: String? = null,
    @SerializedName("url") val url: String? = null,
    @SerializedName("href") val href: String? = null,
    @SerializedName("link") val link: String? = null,
    @SerializedName("mimeType") val mimeType: String? = null,
    @SerializedName("contentType") val contentType: String? = null,
    @SerializedName("size") val size: Long? = null
)

data class ApiMessageReply(
    @SerializedName("id") val id: Int = 0,
    @SerializedName("content") val content: String? = null,
    @SerializedName("sender") val sender: ApiMessageSender? = null,
    @SerializedName("sentDateTime") val sentDateTime: String? = null
)

data class ApiMessageConfirmation(
    @SerializedName("confirmedDateTime") val confirmedDateTime: String? = null,
    @SerializedName("confirmationDate") val confirmationDate: String? = null,
    @SerializedName("isConfirmationRequested") val isConfirmationRequested: Boolean? = null,
    @SerializedName("allowSendRequestConfirmation") val allowSendRequestConfirmation: Boolean? = null
)

data class ApiAttachmentStorageHeader(
    @SerializedName("key") val key: String? = null,
    @SerializedName("value") val value: String? = null
)

data class ApiAttachmentStorageUrlResponse(
    @SerializedName("additionalHeaders") val additionalHeaders: List<ApiAttachmentStorageHeader>? = null,
    @SerializedName("downloadUrl") val downloadUrl: String? = null
)

data class ApiRecipientSection(
    @SerializedName("type") val type: String? = null,
    @SerializedName("persons") val persons: List<ApiRecipientPerson>? = null
)

data class ApiRecipientPerson(
    @SerializedName("userId") val userId: Int? = null,
    @SerializedName("id") val id: Int? = null,
    @SerializedName("displayName") val displayName: String? = null,
    @SerializedName("tags") val tags: List<String>? = null
)

data class ApiMessagePermissionsResponse(
    @SerializedName("recipientOptions") val recipientOptions: List<String>? = null,
    @SerializedName("maxFileSize") val maxFileSize: Long? = null,
    @SerializedName("maxFileCount") val maxFileCount: Int? = null
)

data class ApiReplyFormResponse(
    @SerializedName("subject") val subject: String? = null,
    @SerializedName("recipient") val recipient: ApiReplyFormRecipient? = null
)

data class ApiReplyFormRecipient(
    @SerializedName("displayName") val displayName: String? = null
)

// ----- HOLIDAYS (JSON-RPC) -----

data class ApiHoliday(
    @SerializedName("name") val name: String? = null,
    @SerializedName("longName") val longName: String? = null,
    @SerializedName("startDate") val startDate: Int = 0,
    @SerializedName("endDate") val endDate: Int = 0
)

// ----- TIMEGRID -----

data class ApiTimegridDay(
    @SerializedName("day") val day: Int,
    @SerializedName("timeUnits") val timeUnits: List<ApiTimegridUnit> = emptyList()
)

data class ApiTimegridUnit(
    @SerializedName("name") val name: String? = null,
    @SerializedName("startTime") val startTime: Int,
    @SerializedName("endTime") val endTime: Int
)