package com.myuntis.app.data.repository

import android.os.SystemClock
import com.myuntis.app.data.network.NetworkResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown internally by repository helpers when WebUntis signals an expired session (401/403/-8520). */
class SessionExpiredException(message: String = "Session abgelaufen") : Exception(message)

/**
 * Keeps the WebUntis session alive.
 * - Preemptively refreshes if older than MAX_AGE_MS.
 * - Supports single-flight [forceRefresh] and [withRetry] so requests recover
 *   seamlessly when the server invalidates JSESSIONID/Bearer tokens early.
 */
@Singleton
class SessionManager @Inject constructor(
    private val authRepository: AuthRepository
) {
    private val mutex = Mutex()   // only ONE re-login at a time
    @Volatile private var refreshGen = 0L

    private val _renewed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits after the app returns from background and a new session was created. */
    val sessionRenewed: SharedFlow<Unit> = _renewed.asSharedFlow()

    /** Call before network loads. Cheap if the session is still fresh. */
    suspend fun ensureFresh() {
        refreshIfStale()
    }

    /** Call when the app returns from the background. */
    suspend fun onAppResumed() {
        if (refreshIfStale()) _renewed.tryEmit(Unit)
    }

    /**
     * Forces a fresh login even if [lastLoginAt] is younger than [MAX_AGE_MS],
     * using single-flight locking so parallel requests only trigger one login.
     * Does NOT emit [sessionRenewed] so callers inside [withRetry] never trigger
     * background preload loops on persistent endpoint errors.
     */
    suspend fun forceRefresh(): Boolean {
        val genBefore = refreshGen
        return mutex.withLock {
            // Another coroutine already refreshed while we waited on the mutex → reuse it
            if (refreshGen != genBefore) {
                return@withLock true
            }
            val last = authRepository.lastLoginAt
            if (last != 0L && SystemClock.elapsedRealtime() - last < MIN_RETRY_COOLDOWN_MS) {
                return@withLock false
            }
            val ok = authRepository.refreshSession()
            if (ok) refreshGen++
            ok
        }
    }

    /**
     * Runs [block] after ensuring the session is fresh.
     * If [SessionExpiredException] is thrown or [block] returns an auth-related error,
     * silently renews the session via [forceRefresh] and retries [block] once.
     */
    suspend fun <T> withRetry(block: suspend () -> NetworkResult<T>): NetworkResult<T> {
        ensureFresh()
        val firstAttempt = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            NetworkResult.Error(e.message ?: "Session abgelaufen")
        }

        val needsRetry = firstAttempt is NetworkResult.Error &&
            !firstAttempt.isFeatureUnsupported &&
            (firstAttempt.isSessionExpired || isSessionErrorMessage(firstAttempt.message))
        if (!needsRetry) return firstAttempt

        if (!forceRefresh()) {
            return firstAttempt
        }

        return try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            NetworkResult.Error(e.message ?: "Session abgelaufen. Bitte neu anmelden.")
        }
    }

    private fun isSessionErrorMessage(message: String): Boolean {
        return message.contains("401") ||
            message.contains("403") ||
            message.contains("Session", ignoreCase = true) ||
            message.contains("Berechtigung", ignoreCase = true) ||
            message.contains("Token-Fehler", ignoreCase = true)
    }

    // true = a new login was performed
    private suspend fun refreshIfStale(): Boolean = mutex.withLock {
        val last = authRepository.lastLoginAt
        val fresh = last != 0L && SystemClock.elapsedRealtime() - last < MAX_AGE_MS
        if (fresh) {
            false
        } else {
            val ok = authRepository.refreshSession()
            if (ok) refreshGen++
            ok
        }
    }

    companion object {
        private const val MAX_AGE_MS = 5 * 60 * 1000L       // 5 minutes
        private const val MIN_RETRY_COOLDOWN_MS = 2_000L    // prevent rapid re-login loops
    }
}