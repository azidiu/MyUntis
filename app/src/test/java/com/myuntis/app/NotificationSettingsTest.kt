package com.myuntis.app

import com.myuntis.app.data.notifications.NotifType
import com.myuntis.app.data.notifications.NotificationSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSettingsTest {

    @Test
    fun defaultIntervalIs30Minutes() {
        val settings = NotificationSettings()
        assertEquals(30, settings.checkIntervalMinutes)
        assertEquals("30 Min.", settings.intervalText)
    }

    @Test
    fun intervalFormattingHandlesMinutesAndHours() {
        assertEquals("5 Min.", NotificationSettings.formatInterval(5))
        assertEquals("15 Min.", NotificationSettings.formatInterval(15))
        assertEquals("1 Std.", NotificationSettings.formatInterval(60))
        assertEquals("2 Std.", NotificationSettings.formatInterval(120))
        assertEquals("5 Minuten", NotificationSettings.formatIntervalLong(5))
        assertEquals("1 Stunde", NotificationSettings.formatIntervalLong(60))
        assertEquals("4 Stunden", NotificationSettings.formatIntervalLong(240))
    }

    @Test
    fun newMessageNotificationTypeTargetsMessagesRoute() {
        assertTrue(NotifType.entries.contains(NotifType.NEW_MESSAGE))
        assertEquals("messages", NotifType.NEW_MESSAGE.route)
        assertEquals("new_message", NotifType.NEW_MESSAGE.channelId)
    }
}
