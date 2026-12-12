package com.myuntis.app.data.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.myuntis.app.data.local.DataStoreManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: DataStoreManager
) {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /**
     * Starts or updates background checks with the configured interval (default 30 min).
     * Pass [replaceInterval] = true when the user changes the check interval in Settings.
     */
    suspend fun sync(replaceInterval: Boolean = false) {
        val wm = WorkManager.getInstance(context)
        val s = dataStore.notificationSettings.first()
        if (!s.anyEnabled) {
            wm.cancelUniqueWork(WORK_NAME)
            wm.cancelUniqueWork(FAST_CHECK_WORK)
            wm.cancelUniqueWork(REMINDER_WORK)
            return
        }

        val intervalMin = s.checkIntervalMinutes.coerceIn(5, 240)
        if (intervalMin < 15) {
            // WorkManager periodic tasks have a 15-min floor; chain exact OneTime delays for 5/10 min.
            wm.cancelUniqueWork(WORK_NAME)
            scheduleFastCheck(intervalMin, replace = replaceInterval)
        } else {
            wm.cancelUniqueWork(FAST_CHECK_WORK)
            val periodic = PeriodicWorkRequestBuilder<NotificationWorker>(
                intervalMin.toLong(), TimeUnit.MINUTES
            )
                .setConstraints(online)
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_NAME,
                if (replaceInterval) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
                periodic
            )
        }
        scheduleReminder(replace = false)
    }

    /** Schedules the next fast (<15 min) check if fast polling is active. */
    suspend fun scheduleNextFastCheckIfNeeded() {
        val s = dataStore.notificationSettings.first()
        if (!s.anyEnabled) return
        val intervalMin = s.checkIntervalMinutes.coerceIn(5, 240)
        if (intervalMin < 15) {
            scheduleFastCheck(intervalMin, replace = true)
        }
    }

    private fun scheduleFastCheck(intervalMinutes: Int, replace: Boolean) {
        val wm = WorkManager.getInstance(context)
        val request = OneTimeWorkRequestBuilder<NotificationWorker>()
            .setInitialDelay(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(online)
            .setInputData(workDataOf(NotificationWorker.KEY_FAST_CHAIN to true))
            .build()
        wm.enqueueUniqueWork(
            FAST_CHECK_WORK,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }

    /**
     * One job that starts at the reminder time (today, or tomorrow if it has passed).
     * replace = true when the user changed the time. Otherwise a pending job is kept.
     */
    suspend fun scheduleReminder(replace: Boolean) {
        val wm = WorkManager.getInstance(context)
        val s = dataStore.notificationSettings.first()
        if (!(s.isOn(NotifType.HOMEWORK_TAB) || s.isOn(NotifType.HOMEWORK_BOARD))) {
            wm.cancelUniqueWork(REMINDER_WORK)
            return
        }
        val now = LocalDateTime.now()
        var target = now.toLocalDate().atTime(s.reminderMinutes / 60, s.reminderMinutes % 60)
        if (!target.isAfter(now)) target = target.plusDays(1)

        val request = OneTimeWorkRequestBuilder<NotificationWorker>()
            .setInitialDelay(Duration.between(now, target).toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(online)
            .setInputData(workDataOf(NotificationWorker.KEY_REMINDER to true))
            .build()
        wm.enqueueUniqueWork(
            REMINDER_WORK,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }

    /** One full check right now, also while the app is open ("Jetzt prüfen"). */
    fun runNow() {
        val request = OneTimeWorkRequestBuilder<NotificationWorker>()
            .setConstraints(online)
            .setInputData(workDataOf(NotificationWorker.KEY_FORCE to true))
            .build()
        WorkManager.getInstance(context).enqueue(request)
    }

    companion object {
        const val WORK_NAME = "notification_check"
        const val FAST_CHECK_WORK = "notification_fast_check"
        const val REMINDER_WORK = "homework_reminder"
    }
}