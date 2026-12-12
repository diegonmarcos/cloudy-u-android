package com.diegonmarcos.cloudstore

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.torrent.MemorySettings
import com.diegonmarcos.superapp.torrent.MemoryStore
import com.diegonmarcos.superapp.torrent.NetClass
import com.diegonmarcos.superapp.torrent.TorrentState
import com.diegonmarcos.superapp.torrent.Phase
import com.diegonmarcos.superapp.torrent.RawStatus
import com.diegonmarcos.superapp.torrent.TorrentBackend
import com.diegonmarcos.superapp.torrent.TorrentEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowPowerManager
import java.io.File

/** #2101 The torrent service (never foreground, no own notification: the SuperApp shows its card): starts on an active add, keeps the engine alive, updates the notification, stops when downloads end. */
@RunWith(RobolectricTestRunner::class)
class TorrentServiceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val h = "0123456789abcdef0123456789abcdef01234567"
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private class Session : TorrentBackend {
        val raw = LinkedHashMap<String, RawStatus>()
        var started = false; var stops = 0
        override fun start() { started = true }
        override fun stop() { started = false; stops++ }
        override fun addMagnet(id: String, magnet: String, saveDir: File, paused: Boolean) { raw[id] = RawStatus(id, "", Phase.DOWNLOADING, paused, 0f, 1000, 0, 100, 0, 1, 2, 0, 0) }
        override fun addTorrent(id: String, file: File, saveDir: File, paused: Boolean) = addMagnet(id, "", saveDir, paused)
        override fun snapshot(): Map<String, RawStatus> = LinkedHashMap(raw)
        override fun pause(id: String) { raw[id]?.let { raw[id] = it.copy(paused = true) } }
        override fun resume(id: String) { raw[id]?.let { raw[id] = it.copy(paused = false) } }
        override fun remove(id: String, deleteFiles: Boolean) { raw.remove(id) }
    }

    private lateinit var session: Session
    private lateinit var engine: TorrentEngine
    private lateinit var settings: MemorySettings
    private lateinit var store: MemoryStore
    private var starts = 0
    private val before = TorrentService.engineOf

    @Before fun setUp() {
        session = Session()
        settings = MemorySettings(File(tmp.newFolder("d"), "Torrent")); store = MemoryStore()
        // #2039 the engine is fail-closed: these tests run on unmetered Wi-Fi unless one says otherwise
        engine = TorrentEngine(session, store, settings, tmp.newFolder("k")).also { it.setNetwork(NetClass.UNMETERED) }
        TorrentService.engineOf = { engine }
        engine.onDownloadStarted = { starts++ }
    }

    @After fun tearDown() { TorrentService.engineOf = before }

    /** The worker thread posts back to the main looper: spin until [cond] or fail. */
    private fun await(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (cond()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out: $what")
    }

    private fun startService() = Robolectric.buildService(TorrentService::class.java, Intent(app, TorrentService::class.java)).create().startCommand(0, 1)
    /** #2101 the torrent card as the SuperApp gets it (the Store posts no notification of its own): the newest published card. */
    private fun note(): com.diegonmarcos.superapp.core.BackgroundApps.Card? = shadowOf(app).broadcastIntents
        .filter { it.action == com.diegonmarcos.superapp.core.BackgroundApps.ACTION_CARD }
        .mapNotNull { com.diegonmarcos.superapp.core.BackgroundApps.fromBundle(it.getBundleExtra(com.diegonmarcos.superapp.core.BackgroundApps.X_MARK)) }
        .lastOrNull { it.id == TorrentService.NOTE_ID }
    private fun cardText(c: com.diegonmarcos.superapp.core.BackgroundApps.Card?) = c?.fields?.firstOrNull()?.value.orEmpty()
    private fun noOwnNotification() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.isEmpty()

    @Test fun startsOnActiveAddAndShowsAggregateNotification() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        assertEquals("an active add asks the host to start the service", 1, starts)
        val c = startService()
        assertEquals("#2101 never a foreground service", null, shadowOf(c.get()).lastForegroundNotification)
        await("the card shows the numbers") { cardText(note()).contains("1 downloading") }
        val text = cardText(note())
        assertTrue(text, text.contains("↓") && text.contains("peers"))
        assertEquals(listOf("Pause all", "Stop", "Open"), note()!!.buttons.map { it.label })
        assertEquals("Torrents", note()!!.title)
        assertTrue("#2101 no notification of the Store's own", noOwnNotification())
    }

    @Test fun keepsTheEngineSessionAliveWhileDownloading() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        val c = startService()
        await("session started") { session.started }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6))
        assertTrue(session.started); assertEquals(0, session.stops)
        assertFalse(shadowOf(c.get()).isStoppedBySelf)
    }

    @Test fun locksAreHeldOnlyWhileBytesMoveAndReleasedAtOnce() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        val c = startService()
        await("wakelock held while downloading") { ShadowPowerManager.getLatestWakeLock()?.isHeld == true }
        session.raw[h] = session.raw.getValue(h).copy(phase = Phase.FINISHED, progress = 1f)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        await("service stopped") { shadowOf(c.get()).isStoppedBySelf }
        assertFalse("wakelock released when downloads finish", ShadowPowerManager.getLatestWakeLock()?.isHeld == true)
    }

    @Test fun stopsItselfWhenAllPaused() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        val c = startService()
        await("running") { note() != null }
        engine.pauseAll()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        await("stopped when all paused") { shadowOf(c.get()).isStoppedBySelf }
        assertTrue("the card leaves the SuperApp", shadowOf(app).broadcastIntents.any { it.action == com.diegonmarcos.superapp.core.BackgroundApps.ACTION_RETRACT })
    }

    @Test fun pauseAllActionPausesTheDownloadsAndStopsTheService() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        val c = startService()
        await("running") { note() != null }
        c.get().onStartCommand(Intent(TorrentService.ACTION_PAUSE_ALL), 0, 2)
        await("paused and stopped") { shadowOf(c.get()).isStoppedBySelf }
        assertTrue(engine.status(h)!!.state == com.diegonmarcos.superapp.torrent.TorrentState.PAUSED)
    }

    // ── #2039 the data rule, as the notification shows it ──

    private fun noteText() = cardText(note())

    @Test fun onAMeteredNetworkTheNotificationSaysWaitingAndNoSessionExistsUntilUnmeteredWifi() {
        engine.setNetwork(NetClass.METERED)
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        assertEquals("the add asks for the notification even though nothing can run yet", 1, starts)
        val c = startService()
        await("the notification says it is waiting") { noteText().contains("1 waiting for unmetered Wi-Fi") }
        assertFalse(noteText(), noteText().contains("downloading"))
        assertFalse("no session on a metered network", session.started)
        assertFalse("no wake lock while waiting", ShadowPowerManager.getLatestWakeLock()?.isHeld == true)
        assertEquals(listOf("Pause all", "Stop", "Open"), note()!!.buttons.map { it.label })
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(5))
        assertFalse("the service keeps waiting", shadowOf(c.get()).isStoppedBySelf)
        assertFalse(session.started)
        // unmetered Wi-Fi arrives: the session opens and the notification says downloading
        engine.setNetwork(NetClass.UNMETERED)
        assertTrue(session.started)
        await("downloading again") { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2)); noteText().contains("1 downloading") }
        // and leaving it closes the session again
        engine.setNetwork(NetClass.METERED)
        assertFalse(session.started)
        await("waiting again") { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2)); noteText().contains("waiting for unmetered Wi-Fi") }
    }

    @Test fun stopHaltsTheEngineEverythingPausedAndTheSessionClosed() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        val c = startService()
        await("running") { session.started && noteText().contains("1 downloading") }
        c.get().onStartCommand(Intent(TorrentService.ACTION_STOP), 0, 2)
        await("stopped") { shadowOf(c.get()).isStoppedBySelf }
        await("session closed") { !session.started }
        assertTrue("paused, so nothing brings it back but the user", store.load().single().paused)
        assertEquals(TorrentState.PAUSED, engine.status(h)!!.state)
    }

    /** #2101 the transfer asks the SuperApp to host the process and lets it go at the end; no foreground time budget exists any more. */
    @Test fun theTransferIsHostedNotForegroundAndTheHostIsReleasedAtTheEnd() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        val c = startService()
        await("running") { session.started && noteText().contains("1 downloading") }
        assertEquals(null, shadowOf(c.get()).lastForegroundNotification)
        assertTrue(noOwnNotification())
        c.get().onStartCommand(Intent(TorrentService.ACTION_STOP), 0, 2)
        await("stopped") { shadowOf(c.get()).isStoppedBySelf }
        await("session closed") { !session.started && store.load().single().paused }
    }

    @Test fun anOptedInSeedingTorrentKeepsItsNotificationAndTheDefaultDoesNot() {
        settings.seedAfterComplete = true
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        val c = startService()
        await("running") { noteText().contains("1 downloading") }
        session.raw[h] = session.raw.getValue(h).copy(phase = Phase.SEEDING, progress = 1f, upRate = 2048)
        await("the notification says seeding") { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2)); noteText().contains("1 seeding") }
        assertTrue(noteText(), noteText().contains("↑ 2.0 KB/s"))
        assertFalse(shadowOf(c.get()).isStoppedBySelf); assertTrue(session.started)
        // seeding switched off for this torrent: nothing left to do, the service and the session end
        engine.setSeeding(h, false)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        await("stopped") { shadowOf(c.get()).isStoppedBySelf }
        await("session closed") { !session.started }
    }

    @Test fun idleSyncDoesNotStartTheService() {
        TorrentService.sync(app, engine)
        assertEquals(null, shadowOf(app).nextStartedService)
    }

    @Test fun syncStartsTheServiceForAnActiveRememberedDownload() {
        engine.addMagnet("magnet:?xt=urn:btih:$h&dn=x")
        TorrentService.sync(app, engine)
        assertEquals(TorrentService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
    }
}
