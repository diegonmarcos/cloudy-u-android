package com.diegonmarcos.cloudstore

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.FleetHost
import com.diegonmarcos.superapp.updater.BatchForeground
import com.diegonmarcos.superapp.updater.BatchForegroundService
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2101 While a batch runs the Store is kept alive WITHOUT a foreground service and posts NO notification of its own: it asks the
 * SuperApp to host its process (FleetHost) and publishes its card (update state, Stop, Open, a tap that opens it) to the SuperApp.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoreKeepAliveBadgeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val nm get() = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val defaultLines = BatchForeground.statusLines
    private val defaultFields = BatchForeground.cardFields

    @Before fun plainLines() { BatchForeground.cardFields = null }   // StoreStages (another class in this JVM) may have wired the fields

    @After fun restore() {
        BatchForeground.statusLines = defaultLines
        BatchForeground.cardFields = defaultFields
        while (BatchForeground.isHeld()) BatchForeground.end(app)
    }

    private fun state() { BatchForeground.statusLines = { listOf("Downloading Maps 1.2 · 40% · 2 of 5", "3 updates pending") } }

    private fun installHub() {
        val pi = PackageInfo().apply { packageName = BackgroundApps.HUB_PACKAGE; applicationInfo = ApplicationInfo().apply { packageName = BackgroundApps.HUB_PACKAGE } }
        shadowOf(app.packageManager).installPackage(pi)
    }

    private fun sent(action: String) = shadowOf(app).broadcastIntents.filter { it.action == action }
    private fun lastCard() = sent(BackgroundApps.ACTION_CARD).lastOrNull()?.let { BackgroundApps.fromBundle(it.getBundleExtra(BackgroundApps.X_MARK)) }

    @Test fun `the card carries the update state, Stop, Open and a tap that opens the app`() {
        state()
        val c = BatchForeground.card(app)
        assertEquals(BatchForeground.ID, c.id)
        assertTrue("a tap must open the app", c.content != null)
        assertEquals(listOf("Stop", "Open"), c.buttons.map { it.label })
        assertEquals(listOf("Downloading Maps 1.2 · 40% · 2 of 5", "3 updates pending"), BackgroundApps.lines(c))
    }

    @Test fun `a batch asks the SuperApp to host it, publishes its card, posts nothing, and lets the host go at its end`() {
        installHub(); state()
        BatchForeground.begin(app)
        assertTrue(BatchForeground.hostRequested)
        assertEquals(BatchForeground.HOST_KEY, sent(FleetHost.ACTION_HOST).single().getStringExtra(FleetHost.X_KEY))
        assertTrue(BackgroundApps.lines(lastCard()!!).contains("3 updates pending"))
        assertTrue("no notification of the Store's own", shadowOf(nm).allNotifications.isEmpty())
        BatchForeground.end(app)
        assertEquals(BatchForeground.HOST_KEY, sent(FleetHost.ACTION_RELEASE).single().getStringExtra(FleetHost.X_KEY))
        assertFalse(BatchForeground.isHeld())
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test fun `without the SuperApp the batch runs unhosted (the fallback) and still posts nothing`() {
        BatchForeground.begin(app)
        assertFalse(BatchForeground.hostRequested)
        assertTrue(sent(FleetHost.ACTION_HOST).isEmpty())
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test fun `the Stop service never enters the foreground and posts nothing`() {
        state()
        val svc = Robolectric.buildService(BatchForegroundService::class.java).create().get()
        svc.onStartCommand(android.content.Intent(app, BatchForegroundService::class.java).setAction(BatchForeground.ACTION_STOP), 0, 1)
        assertNull(shadowOf(svc).lastForegroundNotification)
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test fun `with no wired status the card still shows a line and never goes empty`() {
        BatchForeground.statusLines = { emptyList() }
        assertTrue(BackgroundApps.lines(BatchForeground.card(app)).single().isNotBlank())
    }
}
