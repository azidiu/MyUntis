package com.myuntis.app.data.network

import com.myuntis.app.data.network.model.*
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*
import com.myuntis.app.data.network.model.ClassRegResponse
import com.myuntis.app.data.network.model.ExamsResponse
import com.google.gson.JsonObject
import okhttp3.RequestBody
import retrofit2.http.PATCH
import retrofit2.http.DELETE
import okhttp3.MultipartBody
import retrofit2.http.Multipart
import retrofit2.http.Part
import retrofit2.http.Streaming
import com.myuntis.app.data.network.model.CalendarEntryDetailResponse

// =============================================================
// UNTIS API SERVICE
// =============================================================
interface UntisApiService {

    // ── JSON-RPC (Auth, Homework, Grades, Absences) ───────────

    @POST
    suspend fun authenticate(
        @Url url: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<LoginResult>>

    @POST
    suspend fun logout(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<Any>>

    @POST
    suspend fun getCurrentStudent(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<ApiStudent>>

    @POST
    suspend fun getKlassen(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<List<ApiKlasse>>>

    @POST
    suspend fun getHomeworks(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<List<ApiHomework>>>

    @POST
    suspend fun getGrades(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<List<ApiGrade>>>

    @POST
    suspend fun getAbsences(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<List<ApiAbsence>>>

    // School search – no auth required, public API
    @POST
    suspend fun searchSchools(
        @Url url: String,
        @Body request: SchoolSearchRequest
    ): Response<SchoolSearchResponse>

    // ── Schwarzes Brett (board.zidiu1.com) ────────────────────────
    @POST
    suspend fun boardAuth(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Header("X-Untis-Host") untisHost: String
    ): Response<BoardAuthResponse>

    @GET
    suspend fun boardGetPosts(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<BoardPostsResponse>

    @POST
    suspend fun boardCreatePost(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<BoardPost>

    @PATCH
    suspend fun boardUpdatePost(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<BoardPost>

    @PATCH
    suspend fun boardUpdateMe(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Body body: RequestBody
    ): Response<ResponseBody>

    @DELETE
    suspend fun boardDeletePost(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @POST
    suspend fun boardReportPost(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    // ── Messages REST v1 ──────────────────────────────────────────
    @GET
    suspend fun getMessagesBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<ApiMessagesResponse>

    @GET
    suspend fun getMessages(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ApiMessagesResponse>

    @GET
    suspend fun getMessageDetailBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<ApiMessageItem>

    @GET
    suspend fun getMessageDetail(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ApiMessageItem>

    @GET
    suspend fun getAttachmentStorageUrlBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<ApiAttachmentStorageUrlResponse>

    @GET
    suspend fun getAttachmentStorageUrl(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ApiAttachmentStorageUrlResponse>

    // ── REST Timetable API (modern WebUntis) ──────────────────
    // Uses Cookie authentication (JSESSIONID from JSON-RPC login)

    @GET
    suspend fun getTimetableRest(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<RestTimetableResponse>

    // Fallback: Bearer token authentication
    @GET
    suspend fun getTimetableRestBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<RestTimetableResponse>

    @GET
    suspend fun getTimetableRestWithAuth(
        @Url url: String,
        @Header("Authorization") bearerToken: String,
        @Header("Cookie") sessionCookie: String
    ): Response<RestTimetableResponse>

    // Fetches a short-lived JWT Bearer token from the active session
    // Response body is a raw JWT string (not JSON-wrapped)
    @GET
    suspend fun getNewToken(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ResponseBody>
    // ── Homework REST API ─────────────────────────────────────────
// URL: /WebUntis/api/homeworks/lessons?startDate=YYYYMMDD&endDate=YYYYMMDD
// Authentication: Cookie (JSESSIONID)

    @GET
    suspend fun getHomeworksRest(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<HomeworkApiResponse>

    // Fallback with Bearer token
    @GET
    suspend fun getHomeworksRestBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<HomeworkApiResponse>
    // ── Grades REST API ───────────────────────────────────────────
    @GET
    suspend fun getGradesRest(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<GradesApiResponse>

    @GET
    suspend fun getGradesRestBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<GradesApiResponse>

    // ── Absences REST API ─────────────────────────────────────────
    @GET
    suspend fun getAbsencesRest(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<AbsencesApiResponse>

    @GET
    suspend fun getAbsencesRestBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<AbsencesApiResponse>


    // ── School Year (JSON-RPC) ────────────────────────────────────
    @POST
    suspend fun getCurrentSchoolYear(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<ApiSchoolYear>>

    // ── Timegrid (JSON-RPC) ───────────────────────────────────────
    @POST
    suspend fun getTimegridUnits(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<List<ApiTimegridDay>>>

    // ── Grading List REST ─────────────────────────────────────────
    @GET
    suspend fun getGradingList(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<GradingListResponse>

    @GET
    suspend fun getGradingListBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<GradingListResponse>

    // ── Grading per Lesson REST ───────────────────────────────────
    @GET
    suspend fun getGradingLesson(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<GradingLessonResponse>

    @GET
    suspend fun getGradingLessonBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<GradingLessonResponse>

    // ── Absences Students (correct endpoint) ─────────────────────
    @GET
    suspend fun getAbsencesStudents(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<AbsencesStudentsResponse>

    @GET
    suspend fun getAbsencesStudentsBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<AbsencesStudentsResponse>

    @GET
    suspend fun getClassRegEvents(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ClassRegResponse>

    @GET
    suspend fun getExams(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ExamsResponse>

    @GET
    suspend fun getClassRegEventsBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<ClassRegResponse>

    // Timetable filter – resolves student ID for parent accounts
    @GET
    suspend fun getTimetableFilter(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<TimetableFilterResponse>

    // Same but with Bearer token
    @GET
    suspend fun getTimetableFilterBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<TimetableFilterResponse>

    // Mensa plans (api.zidiu1.com, read-only key)
    @GET
    suspend fun getMensaPlans(
        @Url url: String,
        @Header("X-API-Key") apiKey: String
    ): Response<JsonObject>

    // Mensa image catalog (bilder.zidiu1.com)
    @GET
    suspend fun getMensaImageIndex(
        @Url url: String,
        @Header("Cache-Control") cacheControl: String = "no-cache"
    ): Response<JsonObject>

    // GitHub App Update checks
    @GET
    suspend fun getRawJson(
        @Url url: String,
        @Header("Cache-Control") cacheControl: String = "no-cache"
    ): Response<ResponseBody>

    // Authenticated binary file download (messages attachments, etc.)
    @Streaming
    @GET
    suspend fun downloadFileBearer(
        @Url url: String,
        @Header("Authorization") bearerToken: String
    ): Response<ResponseBody>

    @Streaming
    @GET
    suspend fun downloadFileCookie(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ResponseBody>

    @Streaming
    @GET
    suspend fun downloadPublicFile(
        @Url url: String
    ): Response<ResponseBody>

    @Streaming
    @GET
    suspend fun downloadPublicFileWithHeaders(
        @Url url: String,
        @HeaderMap headers: Map<String, String>
    ): Response<ResponseBody>

    // School information JSON (api.zidiu1.com, read-only key)
    @GET
    suspend fun getSchoolInfo(
        @Url url: String,
        @Header("X-API-Key") apiKey: String
    ): Response<JsonObject>

    @Multipart
    @POST
    suspend fun boardUpload(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part
    ): Response<BoardUploadResponse>

    @Streaming
    @GET
    suspend fun boardDownload(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<ResponseBody>

    @POST
    suspend fun boardVote(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<VoteResult>

    @DELETE
    suspend fun boardUnvote(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<VoteResult>

    @GET
    suspend fun boardStorage(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<StorageResponse>

    @GET
    suspend fun getCalendarEntryDetailBearer(
        @Url url: String,
        @Header("Authorization") authorization: String
    ): Response<CalendarEntryDetailResponse>

    @GET
    suspend fun getCalendarEntryDetail(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<CalendarEntryDetailResponse>

    // ── Holidays (JSON-RPC) ───────────────────────────────────────
    @POST
    suspend fun getHolidays(
        @Url url: String,
        @Header("Cookie") sessionCookie: String,
        @Body request: JsonRpcRequest
    ): Response<JsonRpcResponse<List<ApiHoliday>>>

    // ── Absences Meta / Detail / Times / Excuse Report ────────────
    @GET
    suspend fun getAbsencesMetaBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<AbsencesMetaResponse>

    @GET
    suspend fun getAbsencesMeta(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<AbsencesMetaResponse>

    @GET
    suspend fun getAbsenceDetailBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<AbsenceDetailResponse>

    @GET
    suspend fun getAbsenceDetail(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<AbsenceDetailResponse>

    @GET
    suspend fun getAbsenceTimesBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<AbsenceTimesResponse>

    @GET
    suspend fun getAbsenceTimes(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<AbsenceTimesResponse>

    @GET
    suspend fun getExcuseReportStatusBearer(
        @Url url: String,
        @Header("Authorization") bearer: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ExcuseReportResponse>

    @GET
    suspend fun getExcuseReportStatus(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ExcuseReportResponse>

    // ── Class Services (Klassendienste) ───────────────────────────
    @GET
    suspend fun getClassServicesBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<ClassServicesResponse>

    @GET
    suspend fun getClassServicesWithAuth(
        @Url url: String,
        @Header("Authorization") bearer: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ClassServicesResponse>

    @GET
    suspend fun getClassServices(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ClassServicesResponse>

    // ── Messages Center Extra Actions / Recipients / Permissions ──
    @GET
    suspend fun getSentConfirmationStatusBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<ApiMessageConfirmationStatus>

    @GET
    suspend fun getSentConfirmationStatus(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ApiMessageConfirmationStatus>

    @GET
    suspend fun getMessageRecipientsBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<List<ApiRecipientSection>>

    @GET
    suspend fun getMessageRecipients(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<List<ApiRecipientSection>>

    @GET
    suspend fun getMessagePermissionsBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<ApiMessagePermissionsResponse>

    @GET
    suspend fun getMessagePermissions(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ApiMessagePermissionsResponse>

    @POST
    suspend fun postMessageEmptyActionBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<ResponseBody>

    @POST
    suspend fun postMessageEmptyActionCookie(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ResponseBody>

    @DELETE
    suspend fun deleteMessagesBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<ResponseBody>

    @DELETE
    suspend fun deleteMessagesCookie(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<ResponseBody>

    // ── Generic JSON / Dynamic Responses (AppData, Filter, Profile) ─
    @GET
    suspend fun getJsonObjectBearer(
        @Url url: String,
        @Header("Authorization") bearer: String
    ): Response<JsonObject>

    @GET
    suspend fun getJsonObjectWithAuth(
        @Url url: String,
        @Header("Authorization") bearer: String,
        @Header("Cookie") sessionCookie: String
    ): Response<JsonObject>

    @GET
    suspend fun getJsonObjectCookie(
        @Url url: String,
        @Header("Cookie") sessionCookie: String
    ): Response<JsonObject>
}