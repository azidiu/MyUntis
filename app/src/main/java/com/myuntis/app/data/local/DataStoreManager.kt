package com.myuntis.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.myuntis.app.data.network.model.BoardCache
import com.myuntis.app.data.network.model.BoardSession
import com.myuntis.app.data.notifications.NotifType
import com.myuntis.app.data.notifications.NotificationSettings
import com.myuntis.app.domain.model.CustomNote
import com.myuntis.app.domain.model.GradeSubjectSort
import com.myuntis.app.domain.model.PersonalizationSettings
import com.myuntis.app.domain.model.SavedAccount
import com.myuntis.app.domain.model.TimegridHourCalculator
import com.myuntis.app.domain.model.TimegridSlot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

private data class CachedTimegridSlot(
    val dayOfWeek: Int,
    val name: String,
    val start: String,
    val end: String
)

// =============================================================
// DATASTORE MANAGER
// =============================================================
@Singleton
class DataStoreManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val dataStore: DataStore<Preferences> = context.dataStore

    companion object {
        val KEY_USERNAME = stringPreferencesKey("username")
        val KEY_PASSWORD = stringPreferencesKey("password")
        val KEY_SCHOOL = stringPreferencesKey("school")
        val KEY_SERVER = stringPreferencesKey("server")
        val KEY_SESSION_ID = stringPreferencesKey("session_id")
        val KEY_PERSON_ID = intPreferencesKey("person_id")
        val KEY_PERSON_TYPE = intPreferencesKey("person_type")
        val KEY_KLASSE_ID = intPreferencesKey("klasse_id")
        val KEY_FULL_NAME = stringPreferencesKey("full_name")
        val KEY_CLASS_NAME = stringPreferencesKey("class_name")
        val KEY_IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        val KEY_DARK_MODE = booleanPreferencesKey("dark_mode")
        val KEY_AUTO_SYNC = booleanPreferencesKey("auto_sync")
        val KEY_LAST_SYNC = longPreferencesKey("last_sync_timestamp")
        val KEY_BEARER_TOKEN = stringPreferencesKey("bearer_token")

        // Legacy global keys (kept only for cleanup so nothing leaks across accounts/years)
        val KEY_COMPLETED_HOMEWORK = stringPreferencesKey("completed_homework_ids")
        val KEY_SCHOOLYEAR_ID = intPreferencesKey("schoolyear_id")
        val KEY_SUBJECT_COLORS = stringPreferencesKey("subject_colors_v2")
        val KEY_KNOWN_SUBJECTS = stringPreferencesKey("known_subjects")
        val KEY_SUBJECTS_YEAR = intPreferencesKey("known_subjects_year")
        val KEY_TIMETABLE_CACHE = stringPreferencesKey("timetable_cache_v2")

        val KEY_ACCOUNTS = stringPreferencesKey("accounts_v1")
        val KEY_ACTIVE_ACCOUNT = stringPreferencesKey("active_account_id")
        val KEY_LOGIN_INTENT = stringPreferencesKey("login_intent")

        val KEY_MENSA_CACHE = stringPreferencesKey("mensa_cache_v1")
        val KEY_MENSA_IMAGES_CACHE = stringPreferencesKey("mensa_images_cache_v1")
        val KEY_MENSA_VEG = booleanPreferencesKey("mensa_vegetarian")
        val KEY_SCHOOL_INFO_CACHE = stringPreferencesKey("school_info_cache_v1")
        val KEY_BOARD_SESSIONS = stringPreferencesKey("board_sessions_v1")
        private val KEY_NOTIF_REMIND = intPreferencesKey("notif_remind_minutes")
        private val KEY_NOTIF_INTERVAL_MINUTES = intPreferencesKey("notif_check_interval_minutes")
        private val KEY_NOTIF_STATUS = stringPreferencesKey("notif_status")
        private val KEY_GRADE_SUBJECT_SORT = stringPreferencesKey("grade_subject_sort")
        private val KEY_WEATHER_THEME_ENABLED = booleanPreferencesKey("personalization_weather_enabled")
        private val KEY_SEASON_THEME_ENABLED = booleanPreferencesKey("personalization_season_enabled")
        private val KEY_DASHBOARD_TILE_ORDER = stringPreferencesKey("dashboard_tile_order_v1")
        private val KEY_DUCK_ENABLED = booleanPreferencesKey("personalization_duck_enabled")
        private val KEY_DUCK_SKIN_OVERRIDE = stringPreferencesKey("personalization_duck_skin_override")
        private val KEY_DUCK_FACE_OVERRIDE = stringPreferencesKey("personalization_duck_face_override")
    }

    private fun notifKey(type: NotifType) = booleanPreferencesKey("notif_${type.key}")

    private fun resolveAccountId(prefs: Preferences): String? {
        val active = prefs[KEY_ACTIVE_ACCOUNT]?.takeIf { it.isNotBlank() }
        if (active != null) return active
        val server = prefs[KEY_SERVER]?.takeIf { it.isNotBlank() } ?: return null
        val username = prefs[KEY_USERNAME]?.takeIf { it.isNotBlank() } ?: return null
        return SavedAccount.makeId(server, username)
    }

    private fun subjectColorsKey(accId: String) =
        stringPreferencesKey("subject_colors_$accId")

    private fun knownSubjectsKey(accId: String, schoolYear: Int) =
        stringPreferencesKey("known_subjects_${accId}_$schoolYear")

    private fun knownSubjectsYearKey(accId: String) =
        intPreferencesKey("known_subjects_year_$accId")

    private fun timetableCacheKey(accId: String) =
        stringPreferencesKey("timetable_cache_$accId")

    private fun timegridCacheKey(accId: String) =
        stringPreferencesKey("timegrid_cache_$accId")

    private fun schoolyearKey(accId: String) =
        intPreferencesKey("schoolyear_id_$accId")

    private fun completedHomeworkKey(accId: String) =
        stringPreferencesKey("completed_homework_$accId")

    private fun customNotesKey(accId: String) =
        stringPreferencesKey("custom_notes_$accId")

    private fun accountCapabilitiesKey(accId: String) =
        stringPreferencesKey("account_capabilities_$accId")

    // ----- READ OPERATIONS (Flow) -----

    val loginCredentials: Flow<LoginCredentials> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences())
            else throw exception
        }
        .map { preferences ->
            LoginCredentials(
                username = preferences[KEY_USERNAME] ?: "",
                password = preferences[KEY_PASSWORD] ?: "",
                school = preferences[KEY_SCHOOL] ?: "",
                server = preferences[KEY_SERVER] ?: ""
            )
        }

    val isLoggedIn: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { preferences -> preferences[KEY_IS_LOGGED_IN] ?: false }

    val sessionId: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { preferences -> preferences[KEY_SESSION_ID] }

    val userProfile: Flow<UserProfile> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { preferences ->
            UserProfile(
                personId = preferences[KEY_PERSON_ID] ?: 0,
                personType = preferences[KEY_PERSON_TYPE] ?: 5,
                klasseId = preferences[KEY_KLASSE_ID] ?: 0,
                fullName = preferences[KEY_FULL_NAME] ?: "",
                className = preferences[KEY_CLASS_NAME] ?: ""
            )
        }

    val isDarkMode: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { preferences -> preferences[KEY_DARK_MODE] ?: false }

    val isAutoSync: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { preferences -> preferences[KEY_AUTO_SYNC] ?: true }

    val bearerToken: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_BEARER_TOKEN] }

    val schoolyearId: Flow<Int> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val accId = resolveAccountId(prefs) ?: return@map 0
            prefs[schoolyearKey(accId)] ?: 0
        }

    // ── Subject colors (strictly per active account) ─────────────
    val subjectColors: Flow<Map<String, String>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val accId = resolveAccountId(prefs) ?: return@map emptyMap()
            val raw = prefs[subjectColorsKey(accId)] ?: return@map emptyMap()
            raw.split(";").filter { it.contains(":") }.associate { entry ->
                val i = entry.indexOf(":")
                entry.substring(0, i) to entry.substring(i + 1)
            }.filterValues { it.isNotBlank() }
        }

    // ── Known subjects (strictly per active account + current school year) ──
    val knownSubjects: Flow<List<String>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val accId = resolveAccountId(prefs) ?: return@map emptyList()
            val currentYear = TimegridHourCalculator.currentSchoolYearStartYear()
            if (prefs[knownSubjectsYearKey(accId)] != currentYear) return@map emptyList()
            (prefs[knownSubjectsKey(accId, currentYear)] ?: "")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }

    // ── Timegrid slots (per active account) ─────────────────────
    val timegridSlots: Flow<List<TimegridSlot>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val accId = resolveAccountId(prefs) ?: return@map emptyList()
            parseTimegridJson(prefs[timegridCacheKey(accId)])
        }

    private fun parseTimegridJson(raw: String?): List<TimegridSlot> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val type = object : TypeToken<List<CachedTimegridSlot>>() {}.type
            val items: List<CachedTimegridSlot> = Gson().fromJson(raw, type) ?: emptyList()
            items.mapNotNull {
                runCatching {
                    TimegridSlot(
                        dayOfWeek = it.dayOfWeek,
                        name = it.name,
                        startTime = LocalTime.parse(it.start),
                        endTime = LocalTime.parse(it.end)
                    )
                }.getOrNull()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ── Mensa ─────────────────────────────────────────────────
    val mensaVegetarian: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_MENSA_VEG] ?: false }

    // ── Notifications ─────────────────────────────────────────────
    val notificationSettings: Flow<NotificationSettings> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            NotificationSettings(
                enabled = NotifType.entries.filter { type ->
                    p[notifKey(type)] ?: (type == NotifType.CUSTOM_NOTES)
                }.toSet(),
                reminderMinutes = p[KEY_NOTIF_REMIND] ?: (17 * 60),
                checkIntervalMinutes = (p[KEY_NOTIF_INTERVAL_MINUTES]
                    ?: NotificationSettings.DEFAULT_CHECK_INTERVAL_MINUTES)
                    .coerceIn(5, 240)
            )
        }

    val notifStatus: Flow<String> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_NOTIF_STATUS] ?: "" }

    suspend fun saveNotifStatus(text: String) {
        dataStore.edit { it[KEY_NOTIF_STATUS] = text }
    }

    suspend fun setSubjectColor(subjectShort: String, hexColor: String) {
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            val key = subjectColorsKey(accId)
            val raw = prefs[key] ?: ""
            val map = raw.split(";").filter { it.contains(":") }.associate { e ->
                val i = e.indexOf(":"); e.substring(0, i) to e.substring(i + 1)
            }.toMutableMap()
            if (hexColor.isBlank()) map.remove(subjectShort) else map[subjectShort] = hexColor
            prefs[key] = map.entries.joinToString(";") { "${it.key}:${it.value}" }
        }
    }

    suspend fun addKnownSubjectsForYear(schoolYear: Int, subjects: List<String>) {
        val currentYear = TimegridHourCalculator.currentSchoolYearStartYear()
        if (schoolYear != currentYear) return
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            val yearKey = knownSubjectsYearKey(accId)
            val subjKey = knownSubjectsKey(accId, schoolYear)
            val sameYear = prefs[yearKey] == schoolYear
            val current = if (sameYear) {
                (prefs[subjKey] ?: "").split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
            } else {
                // Prune any older school-year keys for this account
                val prefix = "known_subjects_${accId}_"
                prefs.asMap().keys.filter { it.name.startsWith(prefix) && it != subjKey }
                    .forEach { prefs.remove(it) }
                mutableSetOf()
            }
            current.addAll(subjects.map { it.trim() }.filter { it.isNotBlank() })
            prefs[subjKey] = current.sorted().joinToString(",")
            prefs[yearKey] = schoolYear
            // Clean legacy global keys so old data never lingers
            prefs.remove(KEY_KNOWN_SUBJECTS)
            prefs.remove(KEY_SUBJECTS_YEAR)
        }
    }

    suspend fun replaceKnownSubjectsForYear(schoolYear: Int, subjects: List<String>) {
        val currentYear = TimegridHourCalculator.currentSchoolYearStartYear()
        if (schoolYear != currentYear) return
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            val yearKey = knownSubjectsYearKey(accId)
            val subjKey = knownSubjectsKey(accId, schoolYear)
            val prefix = "known_subjects_${accId}_"
            prefs.asMap().keys.filter { it.name.startsWith(prefix) && it != subjKey }
                .forEach { prefs.remove(it) }

            val cleaned = subjects.map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
            prefs[subjKey] = cleaned.joinToString(",")
            prefs[yearKey] = schoolYear
            prefs.remove(KEY_KNOWN_SUBJECTS)
            prefs.remove(KEY_SUBJECTS_YEAR)
        }
    }

    suspend fun saveTimegridSlots(slots: List<TimegridSlot>) {
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            val cached = slots.map {
                CachedTimegridSlot(
                    dayOfWeek = it.dayOfWeek,
                    name = it.name,
                    start = it.startTime.toString().take(5),
                    end = it.endTime.toString().take(5)
                )
            }
            prefs[timegridCacheKey(accId)] = Gson().toJson(cached)
        }
    }

    suspend fun loadTimegridSlots(): List<TimegridSlot> {
        return try {
            val prefs = dataStore.data.first()
            val accId = resolveAccountId(prefs) ?: return emptyList()
            parseTimegridJson(prefs[timegridCacheKey(accId)])
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ----- WRITE OPERATIONS -----

    suspend fun saveLoginCredentials(
        username: String,
        password: String,
        school: String,
        server: String
    ) {
        dataStore.edit { preferences ->
            preferences[KEY_USERNAME] = username
            preferences[KEY_PASSWORD] = password
            preferences[KEY_SCHOOL] = school
            preferences[KEY_SERVER] = server
        }
    }

    suspend fun updatePassword(newPassword: String) {
        dataStore.edit { prefs ->
            prefs[KEY_PASSWORD] = newPassword
            val accId = resolveAccountId(prefs)
            if (accId != null) {
                val list = parseAccounts(prefs[KEY_ACCOUNTS]).map { acc ->
                    if (acc.id == accId) acc.copy(password = newPassword) else acc
                }
                prefs[KEY_ACCOUNTS] = Gson().toJson(list)
            }
        }
    }

    suspend fun saveBearerToken(token: String) {
        dataStore.edit { it[KEY_BEARER_TOKEN] = token }
    }

    suspend fun saveSession(
        sessionId: String,
        personId: Int,
        personType: Int,
        klasseId: Int,
        fullName: String,
        className: String
    ) {
        dataStore.edit { preferences ->
            preferences[KEY_SESSION_ID] = sessionId
            preferences.remove(KEY_BEARER_TOKEN)
            preferences[KEY_PERSON_ID] = personId
            preferences[KEY_PERSON_TYPE] = personType
            preferences[KEY_KLASSE_ID] = klasseId
            preferences[KEY_FULL_NAME] = fullName
            preferences[KEY_CLASS_NAME] = className
            preferences[KEY_IS_LOGGED_IN] = true
        }
    }

    suspend fun clearSession() {
        dataStore.edit { preferences ->
            preferences.remove(KEY_SESSION_ID)
            preferences.remove(KEY_BEARER_TOKEN)
            preferences[KEY_IS_LOGGED_IN] = false
        }
    }

    suspend fun clearAllData() {
        dataStore.edit { preferences ->
            preferences.clear()
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        dataStore.edit { it[KEY_DARK_MODE] = enabled }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_SYNC] = enabled }
    }

    suspend fun updateLastSync() {
        dataStore.edit { it[KEY_LAST_SYNC] = System.currentTimeMillis() }
    }

    suspend fun getCompletedHomeworkIds(): Set<Int> {
        val prefs = dataStore.data.first()
        val accId = resolveAccountId(prefs) ?: return emptySet()
        val raw = prefs[completedHomeworkKey(accId)] ?: ""
        return raw.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()
    }

    suspend fun setHomeworkCompleted(id: Int, completed: Boolean) {
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            val key = completedHomeworkKey(accId)
            val current = (prefs[key] ?: "")
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .toMutableSet()

            if (completed) current.add(id) else current.remove(id)
            prefs[key] = current.joinToString(",")
        }
    }

    suspend fun saveSchoolYearId(id: Int) {
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            prefs[schoolyearKey(accId)] = id
        }
    }

    suspend fun saveTimetableCacheRaw(json: String) {
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            prefs[timetableCacheKey(accId)] = json
        }
    }

    suspend fun loadTimetableCacheRaw(): String? {
        return try {
            val prefs = dataStore.data.first()
            val accId = resolveAccountId(prefs) ?: return null
            prefs[timetableCacheKey(accId)]
        } catch (_: Exception) { null }
    }

    // ── Multiple accounts ─────────────────────────────────────────
    private fun parseAccounts(raw: String?): List<SavedAccount> = try {
        if (raw.isNullOrBlank()) emptyList()
        else Gson().fromJson<List<SavedAccount>>(
            raw, object : TypeToken<List<SavedAccount>>() {}.type
        ) ?: emptyList()
    } catch (_: Exception) { emptyList() }

    val accounts: Flow<List<SavedAccount>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { parseAccounts(it[KEY_ACCOUNTS]) }

    val activeAccountId: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_ACTIVE_ACCOUNT] }

    suspend fun isAccountsInitialized(): Boolean =
        dataStore.data.first()[KEY_ACCOUNTS] != null

    suspend fun upsertAccount(account: SavedAccount) {
        dataStore.edit { prefs ->
            val list = parseAccounts(prefs[KEY_ACCOUNTS]).toMutableList()
            val i = list.indexOfFirst { it.id == account.id }
            if (i >= 0) list[i] = account else list.add(account)
            prefs[KEY_ACCOUNTS] = Gson().toJson(list)
            prefs[KEY_ACTIVE_ACCOUNT] = account.id
        }
    }

    suspend fun removeAccount(id: String) {
        dataStore.edit { prefs ->
            val list = parseAccounts(prefs[KEY_ACCOUNTS]).filterNot { it.id == id }
            prefs[KEY_ACCOUNTS] = Gson().toJson(list)
            if (prefs[KEY_ACTIVE_ACCOUNT] == id) {
                prefs.remove(KEY_ACTIVE_ACCOUNT)
            }
        }
    }

    suspend fun setLoginIntent(intent: String) {
        dataStore.edit { it[KEY_LOGIN_INTENT] = intent }
    }

    suspend fun consumeLoginIntent(): String {
        var value = ""
        dataStore.edit { prefs ->
            value = prefs[KEY_LOGIN_INTENT] ?: ""
            prefs.remove(KEY_LOGIN_INTENT)
        }
        return value
    }

    /** Clears legacy global keys so older app state cannot bleed into per-account views. */
    suspend fun clearUserData() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_TIMETABLE_CACHE)
            prefs.remove(KEY_KNOWN_SUBJECTS)
            prefs.remove(KEY_SUBJECTS_YEAR)
            prefs.remove(KEY_SUBJECT_COLORS)
            prefs.remove(KEY_SCHOOLYEAR_ID)
            prefs.remove(KEY_COMPLETED_HOMEWORK)
            prefs.remove(KEY_BEARER_TOKEN)
        }
    }

    /** Completely removes all stored preferences, colors, subjects and caches for [accountId]. */
    suspend fun clearAccountData(accountId: String) {
        dataStore.edit { prefs ->
            prefs.remove(subjectColorsKey(accountId))
            prefs.remove(knownSubjectsYearKey(accountId))
            prefs.remove(timetableCacheKey(accountId))
            prefs.remove(timegridCacheKey(accountId))
            prefs.remove(schoolyearKey(accountId))
            prefs.remove(completedHomeworkKey(accountId))
            prefs.remove(stringPreferencesKey("board_cache_$accountId"))
            prefs.remove(stringSetPreferencesKey("board_done_$accountId"))
            prefs.remove(stringSetPreferencesKey("notif_reminded_$accountId"))
            prefs.remove(customNotesKey(accountId))

            val subjPrefix = "known_subjects_${accountId}_"
            val notifPrefix = "notif_seen_"
            prefs.asMap().keys.filter { key ->
                key.name.startsWith(subjPrefix) ||
                    (key.name.startsWith(notifPrefix) && key.name.endsWith("_$accountId"))
            }.forEach { prefs.remove(it) }
        }
    }

    // ── Mensa ─────────────────────────────────────────────────
    suspend fun setMensaVegetarian(value: Boolean) { dataStore.edit { it[KEY_MENSA_VEG] = value } }
    suspend fun saveMensaCache(json: String) { dataStore.edit { it[KEY_MENSA_CACHE] = json } }

    suspend fun loadMensaCache(): String? =
        try { dataStore.data.first()[KEY_MENSA_CACHE] } catch (_: Exception) { null }

    suspend fun saveMensaImagesCache(json: String) { dataStore.edit { it[KEY_MENSA_IMAGES_CACHE] = json } }

    suspend fun loadMensaImagesCache(): String? =
        try { dataStore.data.first()[KEY_MENSA_IMAGES_CACHE] } catch (_: Exception) { null }

    // ── Schulinformationen ────────────────────────────────────
    suspend fun saveSchoolInfoCache(json: String) {
        dataStore.edit { it[KEY_SCHOOL_INFO_CACHE] = json }
    }

    suspend fun loadSchoolInfoCache(): String? =
        try { dataStore.data.first()[KEY_SCHOOL_INFO_CACHE] } catch (_: Exception) { null }

    // ── Schwarzes Brett ───────────────────────────────────────────
    private fun parseBoardSessions(raw: String?): Map<String, BoardSession> = try {
        if (raw.isNullOrBlank()) emptyMap()
        else Gson().fromJson<Map<String, BoardSession>>(
            raw, object : TypeToken<Map<String, BoardSession>>() {}.type
        ) ?: emptyMap()
    } catch (_: Exception) { emptyMap() }

    suspend fun loadBoardSessions(): Map<String, BoardSession> =
        parseBoardSessions(dataStore.data.first()[KEY_BOARD_SESSIONS])

    suspend fun saveBoardSession(accountId: String, session: BoardSession) {
        dataStore.edit { prefs ->
            val map = parseBoardSessions(prefs[KEY_BOARD_SESSIONS]).toMutableMap()
            map[accountId] = session
            prefs[KEY_BOARD_SESSIONS] = Gson().toJson(map)
        }
    }

    suspend fun loadBoardCache(accountId: String): BoardCache? = try {
        dataStore.data.first()[stringPreferencesKey("board_cache_$accountId")]
            ?.let { Gson().fromJson(it, BoardCache::class.java) }
    } catch (_: Exception) { null }

    suspend fun saveBoardCache(accountId: String, cache: BoardCache) {
        dataStore.edit { it[stringPreferencesKey("board_cache_$accountId")] = Gson().toJson(cache) }
    }

    // "done" ticks, only on this phone, per account
    fun boardDoneIds(accountId: String): Flow<Set<String>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[stringSetPreferencesKey("board_done_$accountId")] ?: emptySet() }

    suspend fun setBoardDone(accountId: String, postId: String, done: Boolean) {
        dataStore.edit { prefs ->
            val key = stringSetPreferencesKey("board_done_$accountId")
            val set = (prefs[key] ?: emptySet()).toMutableSet()
            if (done) set.add(postId) else set.remove(postId)
            prefs[key] = set
        }
    }

    // ── Notifications ─────────────────────────────────────────────
    suspend fun setNotifEnabled(type: NotifType, enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[notifKey(type)] = enabled
            if (enabled) {
                val prefix = "notif_seen_${type.key}_"
                prefs.asMap().keys.filter { it.name.startsWith(prefix) }.forEach { prefs.remove(it) }
            }
        }
    }

    suspend fun setReminderMinutes(minutes: Int) {
        dataStore.edit { it[KEY_NOTIF_REMIND] = minutes }
    }

    suspend fun setCheckIntervalMinutes(minutes: Int) {
        dataStore.edit { it[KEY_NOTIF_INTERVAL_MINUTES] = minutes.coerceIn(5, 240) }
    }

    suspend fun getSeen(type: NotifType, accountId: String): Set<String>? =
        dataStore.data.first()[stringSetPreferencesKey("notif_seen_${type.key}_$accountId")]

    suspend fun saveSeen(type: NotifType, accountId: String, ids: Set<String>) {
        dataStore.edit { it[stringSetPreferencesKey("notif_seen_${type.key}_$accountId")] = ids }
    }

    suspend fun getReminded(accountId: String): Set<String> =
        dataStore.data.first()[stringSetPreferencesKey("notif_reminded_$accountId")] ?: emptySet()

    suspend fun saveReminded(accountId: String, ids: Set<String>) {
        dataStore.edit { it[stringSetPreferencesKey("notif_reminded_$accountId")] = ids }
    }

    // ── Custom Notes (local, per account) ────────────────────────
    private fun parseCustomNotes(raw: String?): List<CustomNote> = try {
        if (raw.isNullOrBlank()) emptyList()
        else Gson().fromJson<List<CustomNote>>(
            raw, object : TypeToken<List<CustomNote>>() {}.type
        ) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    val customNotes: Flow<List<CustomNote>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val accId = resolveAccountId(prefs) ?: return@map emptyList()
            parseCustomNotes(prefs[customNotesKey(accId)])
        }

    suspend fun currentAccountId(): String? = try {
        resolveAccountId(dataStore.data.first())
    } catch (_: Exception) {
        null
    }

    suspend fun getCustomNotesForAccount(accountId: String): List<CustomNote> = try {
        parseCustomNotes(dataStore.data.first()[customNotesKey(accountId)])
    } catch (_: Exception) {
        emptyList()
    }

    suspend fun saveCustomNotesForAccount(accountId: String, notes: List<CustomNote>) {
        dataStore.edit { prefs ->
            prefs[customNotesKey(accountId)] = Gson().toJson(notes)
        }
    }

    suspend fun saveCustomNotes(notes: List<CustomNote>): String? {
        var resolvedId: String? = null
        dataStore.edit { prefs ->
            val accId = resolveAccountId(prefs) ?: return@edit
            resolvedId = accId
            prefs[customNotesKey(accId)] = Gson().toJson(notes)
        }
        return resolvedId
    }

    // ── Grade subject sort preference ────────────────────────────
    val gradeSubjectSort: Flow<GradeSubjectSort> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> GradeSubjectSort.fromKey(prefs[KEY_GRADE_SUBJECT_SORT]) }

    suspend fun setGradeSubjectSort(sort: GradeSubjectSort) {
        dataStore.edit { it[KEY_GRADE_SUBJECT_SORT] = sort.key }
    }

    // ── Account capabilities (per account) ───────────────────────
    suspend fun getAccountCapabilitiesRaw(accountId: String): String? = try {
        dataStore.data.first()[accountCapabilitiesKey(accountId)]
    } catch (_: Exception) {
        null
    }

    suspend fun saveAccountCapabilitiesRaw(accountId: String, json: String) {
        dataStore.edit { it[accountCapabilitiesKey(accountId)] = json }
    }

    // ── Personalization (all disabled / default order initially) ──
    val personalizationSettings: Flow<PersonalizationSettings> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val order = (prefs[KEY_DASHBOARD_TILE_ORDER] ?: "")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            PersonalizationSettings(
                weatherEnabled = prefs[KEY_WEATHER_THEME_ENABLED] ?: false,
                seasonEnabled = prefs[KEY_SEASON_THEME_ENABLED] ?: false,
                dashboardTileOrder = order,
                duckEnabled = prefs[KEY_DUCK_ENABLED] ?: false,
                duckSkinOverride = prefs[KEY_DUCK_SKIN_OVERRIDE]?.takeIf { it.isNotBlank() },
                duckFaceOverride = prefs[KEY_DUCK_FACE_OVERRIDE]?.takeIf { it.isNotBlank() }
            )
        }

    suspend fun setWeatherThemeEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_WEATHER_THEME_ENABLED] = enabled }
    }

    suspend fun setSeasonThemeEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_SEASON_THEME_ENABLED] = enabled }
    }

    suspend fun setDuckEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_DUCK_ENABLED] = enabled }
    }

    suspend fun setDuckSkinOverride(presetName: String?) {
        dataStore.edit { prefs ->
            if (presetName.isNullOrBlank()) prefs.remove(KEY_DUCK_SKIN_OVERRIDE)
            else prefs[KEY_DUCK_SKIN_OVERRIDE] = presetName
        }
    }

    suspend fun setDuckFaceOverride(faceName: String?) {
        dataStore.edit { prefs ->
            if (faceName.isNullOrBlank()) prefs.remove(KEY_DUCK_FACE_OVERRIDE)
            else prefs[KEY_DUCK_FACE_OVERRIDE] = faceName
        }
    }

    suspend fun setDashboardTileOrder(order: List<String>) {
        dataStore.edit { prefs ->
            val cleaned = order.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (cleaned.isEmpty()) prefs.remove(KEY_DASHBOARD_TILE_ORDER)
            else prefs[KEY_DASHBOARD_TILE_ORDER] = cleaned.joinToString(",")
        }
    }

    suspend fun updateAccountSchoolAddress(accountId: String, address: String) {
        if (address.isBlank()) return
        dataStore.edit { prefs ->
            val list = parseAccounts(prefs[KEY_ACCOUNTS]).map { acc ->
                if (acc.id == accountId && acc.safeSchoolAddress.isBlank()) {
                    acc.copy(schoolAddress = address)
                } else acc
            }
            prefs[KEY_ACCOUNTS] = Gson().toJson(list)
        }
    }

    private fun schoolWeatherCacheKey(schoolKey: String) =
        stringPreferencesKey("school_weather_cache_$schoolKey")

    suspend fun loadSchoolWeatherCacheRaw(schoolKey: String): String? = try {
        dataStore.data.first()[schoolWeatherCacheKey(schoolKey)]
    } catch (_: Exception) {
        null
    }

    suspend fun saveSchoolWeatherCacheRaw(schoolKey: String, json: String) {
        dataStore.edit { it[schoolWeatherCacheKey(schoolKey)] = json }
    }
}

private val Context.dataStore: DataStore<Preferences>
        by preferencesDataStore(name = "myuntis_prefs")

data class LoginCredentials(
    val username: String,
    val password: String,
    val school: String,
    val server: String
)

data class UserProfile(
    val personId: Int,
    val personType: Int,
    val klasseId: Int,
    val fullName: String,
    val className: String
)