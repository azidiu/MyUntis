package com.myuntis.app

import android.app.Application
import com.myuntis.app.data.notifications.NotificationScheduler
import com.myuntis.app.data.notifications.Notifier
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

// =============================================================
// APPLICATION CLASS
// =============================================================
@HiltAndroidApp
class MyUntisApplication : Application() {

    @Inject
    lateinit var notifier: Notifier

    @Inject
    lateinit var scheduler: NotificationScheduler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Erstellt die Notification Channels für Android 8+
        notifier.ensureChannels()
        appScope.launch {
            runCatching { scheduler.sync() }
        }
    }
}