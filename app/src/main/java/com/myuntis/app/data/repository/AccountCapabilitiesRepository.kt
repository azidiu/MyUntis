package com.myuntis.app.data.repository

import android.os.SystemClock
import com.google.gson.Gson
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.domain.model.TimetableResourceOption
import com.myuntis.app.domain.model.TimetableResourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class AccountCapabilities(
    val probedForAccountId: String? = null,
    val isProbing: Boolean = false,
    val classServicesSupported: Boolean = false,
    val accountSecuritySupported: Boolean = false,
    val foreignClassSupported: Boolean = false,
    val foreignTeacherSupported: Boolean = false,
    val foreignRoomSupported: Boolean = false
) {
    fun isTimetableResourceSupported(type: TimetableResourceType): Boolean = when (type) {
        TimetableResourceType.MY -> true
        TimetableResourceType.CLASS -> foreignClassSupported
        TimetableResourceType.TEACHER -> foreignTeacherSupported
        TimetableResourceType.ROOM -> foreignRoomSupported
    }
}

/**
 * Probes optional role-/school-restricted endpoints in the background at startup
 * so unsupported features (HTTP 401/403/404) stay hidden across the UI.
 */
@Singleton
class AccountCapabilitiesRepository @Inject constructor(
    private val dataStore: DataStoreManager,
    private val sessionManager: SessionManager,
    private val cache: DataCache,
    private val classRegRepository: ClassRegRepository,
    private val profileRepository: ProfileRepository,
    private val timetableRepository: TimetableRepository
) {
    private val gson = Gson()
    private val probeMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val byAccount = ConcurrentHashMap<String, AccountCapabilities>()

    private val _capabilities = MutableStateFlow(AccountCapabilities())
    val capabilities: StateFlow<AccountCapabilities> = _capabilities.asStateFlow()

    @Volatile private var currentAccountId: String? = null
    @Volatile private var lastProbedAccountId: String? = null
    @Volatile private var lastProbedAtMs: Long = 0L

    init {
        scope.launch {
            dataStore.activeAccountId.distinctUntilChanged().collect { accId ->
                currentAccountId = accId
                if (accId == null) {
                    _capabilities.value = AccountCapabilities()
                    return@collect
                }
                val mem = byAccount[accId]
                if (mem != null) {
                    _capabilities.value = mem
                } else {
                    val saved = loadPersisted(accId)
                    if (saved != null) {
                        byAccount[accId] = saved
                        _capabilities.value = saved
                    } else {
                        _capabilities.value = AccountCapabilities(probedForAccountId = accId)
                    }
                }
            }
        }
    }

    suspend fun probeAll(force: Boolean = false) {
        probeMutex.withLock {
            val accId = dataStore.currentAccountId() ?: return
            currentAccountId = accId
            val age = SystemClock.elapsedRealtime() - lastProbedAtMs
            if (!force && lastProbedAccountId == accId && age < PROBE_COOLDOWN_MS) {
                return
            }

            if (dataStore.sessionId.first().isNullOrBlank()) return
            sessionManager.ensureFresh()

            val initial = byAccount[accId] ?: loadPersisted(accId) ?: AccountCapabilities(probedForAccountId = accId)
            publish(accId, initial.copy(probedForAccountId = accId, isProbing = true))

            val profile = dataStore.userProfile.first()
            val today = LocalDate.now()
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

            coroutineScope {
                launch {
                    val supported = probeClassServices(initial.classServicesSupported)
                    updateAccount(accId) { it.copy(classServicesSupported = supported) }
                }
                launch {
                    val supported = probeProfileSecurity(initial.accountSecuritySupported)
                    updateAccount(accId) { it.copy(accountSecuritySupported = supported) }
                }
                launch {
                    val supported = probeTimetableResource(
                        type = TimetableResourceType.CLASS,
                        ownClassName = profile.className,
                        ownKlasseId = profile.klasseId,
                        monday = monday,
                        previous = initial.foreignClassSupported
                    )
                    updateAccount(accId) { it.copy(foreignClassSupported = supported) }
                }
                launch {
                    val supported = probeTimetableResource(
                        type = TimetableResourceType.TEACHER,
                        ownClassName = "",
                        ownKlasseId = 0,
                        monday = monday,
                        previous = initial.foreignTeacherSupported
                    )
                    updateAccount(accId) { it.copy(foreignTeacherSupported = supported) }
                }
                launch {
                    val supported = probeTimetableResource(
                        type = TimetableResourceType.ROOM,
                        ownClassName = "",
                        ownKlasseId = 0,
                        monday = monday,
                        previous = initial.foreignRoomSupported
                    )
                    updateAccount(accId) { it.copy(foreignRoomSupported = supported) }
                }
            }

            lastProbedAccountId = accId
            lastProbedAtMs = SystemClock.elapsedRealtime()
            updateAccount(accId) { it.copy(isProbing = false) }
        }
    }

    private suspend fun probeClassServices(previous: Boolean): Boolean {
        return try {
            when (val res = classRegRepository.getClassServices()) {
                is NetworkResult.Success -> {
                    cache.put(CacheKeys.CLASS_SERVICES, res.data)
                    true
                }
                is NetworkResult.Error -> if (res.isPermanentRejection()) false else previous
                is NetworkResult.Loading -> previous
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            previous
        }
    }

    private suspend fun probeProfileSecurity(previous: Boolean): Boolean {
        return try {
            when (val res = profileRepository.loadAccountProfileBundle()) {
                is NetworkResult.Success -> {
                    cache.put(CacheKeys.PROFILE_BUNDLE, res.data)
                    true
                }
                is NetworkResult.Error -> if (res.isPermanentRejection()) false else previous
                is NetworkResult.Loading -> previous
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            previous
        }
    }

    private suspend fun probeTimetableResource(
        type: TimetableResourceType,
        ownClassName: String,
        ownKlasseId: Int,
        monday: LocalDate,
        previous: Boolean
    ): Boolean {
        return try {
            val optsRes = timetableRepository.getTimetableFilterOptions(type, monday)
            when (optsRes) {
                is NetworkResult.Error -> if (optsRes.isPermanentRejection()) false else previous
                is NetworkResult.Loading -> previous
                is NetworkResult.Success -> {
                    val options = optsRes.data
                    if (options.isEmpty()) return false

                    val sample = selectProbeOption(type, options, ownClassName, ownKlasseId)
                        ?: return false

                    when (
                        val entriesRes = timetableRepository.getForeignLessonsForRange(
                            resourceType = type,
                            resourceId = sample.id,
                            startDate = monday,
                            endDate = monday.plusDays(5)
                        )
                    ) {
                        is NetworkResult.Success -> {
                            cache.put(CacheKeys.timetableOptions(type.name), options)
                            true
                        }
                        is NetworkResult.Error -> if (entriesRes.isPermanentRejection()) false else previous
                        is NetworkResult.Loading -> previous
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            previous
        }
    }

    private fun NetworkResult.Error.isPermanentRejection(): Boolean =
        isFeatureUnsupported || code == 401 || code == 403 || code == 404

    private suspend fun updateAccount(
        accId: String,
        transform: (AccountCapabilities) -> AccountCapabilities
    ) {
        val base = byAccount[accId] ?: AccountCapabilities(probedForAccountId = accId)
        val updated = transform(base).copy(probedForAccountId = accId)
        publish(accId, updated)
    }

    private suspend fun publish(accId: String, caps: AccountCapabilities) {
        byAccount[accId] = caps
        if (currentAccountId == accId || currentAccountId == null) {
            _capabilities.value = caps
        }
        if (!caps.isProbing) {
            runCatching {
                dataStore.saveAccountCapabilitiesRaw(accId, gson.toJson(caps.copy(isProbing = false)))
            }
        }
    }

    private suspend fun loadPersisted(accId: String): AccountCapabilities? {
        val raw = dataStore.getAccountCapabilitiesRaw(accId) ?: return null
        return runCatching {
            gson.fromJson(raw, AccountCapabilities::class.java)?.copy(
                probedForAccountId = accId,
                isProbing = false
            )
        }.getOrNull()
    }

    companion object {
        private const val PROBE_COOLDOWN_MS = 5 * 60 * 1000L

        internal fun selectProbeOption(
            type: TimetableResourceType,
            options: List<TimetableResourceOption>,
            ownClassName: String,
            ownKlasseId: Int
        ): TimetableResourceOption? {
            if (options.isEmpty()) return null
            if (type == TimetableResourceType.CLASS && (ownClassName.isNotBlank() || ownKlasseId > 0)) {
                val foreign = options.firstOrNull { opt ->
                    val sameId = ownKlasseId > 0 && opt.id == ownKlasseId
                    val sameName = ownClassName.isNotBlank() &&
                        (opt.shortName.equals(ownClassName, ignoreCase = true) ||
                            opt.displayName.equals(ownClassName, ignoreCase = true))
                    !sameId && !sameName
                }
                if (foreign != null) return foreign
            }
            return options.first()
        }
    }
}
