package com.diegonmarcos.cloudlib.webengine

import android.app.NotificationManager
import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** #2457 the page gets a Notification API whose notifications are Android's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebNotificationsTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val manager get() = ctx.getSystemService(NotificationManager::class.java)

    @Test fun `a shown notification is posted and closed by its tag`() {
        val web = WebView(ctx)
        WebNotifications.onMessage(ctx, web, """{"type":"show","id":1,"title":"c3-bot","body":"hello","tag":"ch1"}""", null) { null }
        val posted = shadowOf(manager).getNotification("ch1", 0)
        assertEquals("c3-bot", posted.extras.getString("android.title"))
        assertEquals("hello", posted.extras.getCharSequence("android.text").toString())
        WebNotifications.onMessage(ctx, web, """{"type":"close","id":1,"tag":"ch1"}""", null) { null }
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `permission follows the app's notification permission`() {
        shadowOf(manager).setNotificationsEnabled(true)
        assertEquals("granted", WebNotifications.permission(ctx))
        shadowOf(manager).setNotificationsEnabled(false)
        assertEquals("default", WebNotifications.permission(ctx))
    }

    @Test fun `the script defines Notification only where the WebView has none`() {
        val js = WebNotifications.script("granted")
        assertTrue(js.contains("if (window.Notification || !window.c3Notify) return;"))
        assertTrue(js.contains("window.Notification = N;") && js.contains("var state = 'granted'") && js.contains("N.requestPermission"))
    }
}
