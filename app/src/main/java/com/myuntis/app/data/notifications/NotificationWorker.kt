package com.myuntis.app.data.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class NotificationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun checker(): NotificationChecker
        fun scheduler(): NotificationScheduler
    }

    override suspend fun doWork(): Result {
        val customNoteId = inputData.getString(KEY_CUSTOM_NOTE_ID)
        val customNoteAccountId = inputData.getString(KEY_CUSTOM_NOTE_ACCOUNT_ID)
        val reminder = inputData.getBoolean(KEY_REMINDER, false)
        val force    = inputData.getBoolean(KEY_FORCE, false)
        val fastChain = inputData.getBoolean(KEY_FAST_CHAIN, false)
        val watchdog = inputData.getBoolean(KEY_WATCHDOG, false)
        return try {
            val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
            when {
                !customNoteId.isNullOrBlank() && !customNoteAccountId.isNullOrBlank() -> {
                    deps.checker().runCustomNoteReminder(customNoteAccountId, customNoteId)
                }
                // Exact-time job: only the homework reminders (also fine while the app is open)
                reminder -> deps.checker().runReminders()
                // Watchdog for <15 min intervals: only acts if fast-check chain was dropped by the OS
                watchdog -> {
                    val fastAlive = hasActiveFastCheck()
                    if (!fastAlive) {
                        deps.scheduler().scheduleNextFastCheckIfNeeded(replace = false)
                        if (!AppForeground.isForeground) {
                            deps.checker().runChecks()
                            deps.scheduler().scheduleReminder(replace = false)
                        }
                    }
                }
                // Periodic / fast-interval job: stays quiet while the user is in the app (unless "Jetzt prüfen")
                !force && AppForeground.isForeground -> {
                    deps.checker().recordStatus("App war geöffnet, Prüfung übersprungen")
                }
                else -> {
                    deps.checker().runChecks()
                    deps.scheduler().scheduleReminder(replace = false)   // makes sure tomorrow's job exists
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success()      // the next run tries again
        } finally {
            if (fastChain) {
                withContext(NonCancellable) {
                    runCatching {
                        EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
                            .scheduler().scheduleNextFastCheckIfNeeded(replace = true)
                    }
                }
            }
        }
    }

    private fun hasActiveFastCheck(): Boolean {
        return runCatching {
            val infos = WorkManager.getInstance(applicationContext)
                .getWorkInfosForUniqueWork(NotificationScheduler.FAST_CHECK_WORK)
                .get()
            infos.any {
                it.state == WorkInfo.State.ENQUEUED ||
                    it.state == WorkInfo.State.RUNNING ||
                    it.state == WorkInfo.State.BLOCKED
            }
        }.getOrDefault(false)
    }

    companion object {
        const val KEY_FORCE = "force"
        const val KEY_REMINDER = "reminder"
        const val KEY_FAST_CHAIN = "fast_chain"
        const val KEY_WATCHDOG = "watchdog"
        const val KEY_CUSTOM_NOTE_ID = "custom_note_id"
        const val KEY_CUSTOM_NOTE_ACCOUNT_ID = "custom_note_account_id"
    }
}