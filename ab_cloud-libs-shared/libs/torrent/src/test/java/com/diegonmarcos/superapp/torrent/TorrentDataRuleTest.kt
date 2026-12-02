package com.diegonmarcos.superapp.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2039 the data rule of the torrent engine, against a fake session (no peers, no native library):
 *   R1 a process start moves 0 bytes: no session, no torrent handed over, whatever the last run left running;
 *   R2 the session exists only on an unmetered network: an add or a resume on any other network waits, a network that stops being
 *      unmetered closes the session at once, and it reopens when the network is unmetered again;
 *   R3 no seeding by default; opted in, it stops at the ratio limit or the time limit;
 *   R4 every byte is counted, by kind of network, and the counters survive a restart;
 *   R5 Stop (halt) pauses everything and closes the session; an idle list keeps no session.
 * Each rule is also broken on purpose in CI (store-torrent-2039-mutation) and this suite must go red.
 */
class TorrentDataRuleTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var settings: MemorySettings
    private lateinit var store: MemoryStore
    private lateinit var ledger: MemoryLedger
    private lateinit var keep: File
    private var now = 1_000_000L

    private val h1 = "0123456789abcdef0123456789abcdef01234567"
    private val h2 = "1123456789abcdef0123456789abcdef01234567"
    private fun magnet(h: String) = "magnet:?xt=urn:btih:$h&dn=x"

    @Before fun setUp() {
        settings = MemorySettings(File(tmp.newFolder("d"), "Torrent")); store = MemoryStore(); ledger = MemoryLedger(); keep = tmp.newFolder("k")
    }

    /** An engine as a process builds it: the network is whatever [net] says, nothing else is touched. The clock moves only when a test moves it. */
    private fun engine(b: TorrentBackend, net: NetClass? = NetClass.UNMETERED) =
        TorrentEngine(b, store, settings, keep, { now }, ledger).also { e -> net?.let { e.setNetwork(it) } }

    /** A session that also reports session-wide counters, as libtorrent does. */
    private class Counting(val inner: FakeBackend = FakeBackend()) : TorrentBackend by inner {
        var down = 0L; var up = 0L
        override fun counters(): Pair<Long, Long>? = down to up
        override fun start() { inner.start(); down = 0; up = 0 }
    }

    // ── R1 process start ─────────────────────────────────────────────────────

    @Test fun aProcessStartOpensNoSessionAndMovesNoByteEvenWithDownloadsAndSeedsLeftRunning() {
        settings.seedAfterComplete = true
        val b1 = FakeBackend()
        val first = engine(b1)
        first.addMagnet(magnet(h1)); first.addMagnet(magnet(h2))
        b1.progress(h1, "a", Phase.DOWNLOADING, 0.5f, 1000, down = 100)
        b1.progress(h2, "b", Phase.SEEDING, 1f, 1000, up = 100)
        assertEquals(listOf(TorrentState.DOWNLOADING, TorrentState.SEEDING), first.refresh().map { it.state })
        // the process dies with both running; a new process starts on unmetered Wi-Fi and everything a host might call is called
        val b2 = Counting()
        val second = engine(b2)
        second.start(); second.refresh(); second.startPolling(10); Thread.sleep(80); second.stopPolling()
        val a = second.activity()
        assertFalse("no session after a process start", b2.inner.started)
        assertTrue("nothing was handed to the session: " + b2.inner.calls, b2.inner.calls.isEmpty())
        assertFalse("nothing keeps a service alive", a.keepAlive)
        assertEquals(0, a.downloading); assertEquals(0, a.seeding); assertEquals(0, a.waiting)
        assertEquals("0 torrent bytes", 0L, second.bytes().totalDown + second.bytes().totalUp)
        assertTrue(second.state is EngineState.Stopped)
        assertEquals("what was running is shown paused, in the list", listOf(TorrentState.PAUSED, TorrentState.PAUSED), second.refresh().map { it.state })
        assertTrue("and saved paused, so a third start is the same", store.load().all { it.paused })
        // only the user's Resume opens it
        assertTrue(second.resume(h1))
        assertTrue(b2.inner.started)
        assertTrue(b2.inner.calls.contains("resume:$h1")); assertFalse(b2.inner.calls.contains("resume:$h2"))
    }

    @Test fun theEngineIsFailClosedUntilTheNetworkIsKnown() {
        val b = FakeBackend()
        val e = engine(b, net = null)
        assertEquals(NetClass.METERED, e.network); assertFalse(e.allowed)
        val r = e.addMagnet(magnet(h1))
        assertTrue(r is AddResult.Added && r.waiting)
        assertFalse(b.started)
    }

    // ── R2 unmetered only ────────────────────────────────────────────────────

    @Test fun anAddOnAMeteredNetworkWaitsAndStartsWhenTheNetworkIsUnmetered() {
        val b = FakeBackend()
        val e = engine(b, NetClass.METERED)
        var asked = 0
        e.onDownloadStarted = { asked++ }
        val r = e.addMagnet(magnet(h1))
        assertTrue("kept in the list, waiting", r is AddResult.Added && (r as AddResult.Added).waiting)
        assertTrue(r.sentence(), r.sentence().contains("unmetered Wi-Fi"))
        assertFalse("no session on a metered network", b.started); assertTrue(b.calls.isEmpty())
        assertEquals("the host shows its waiting notification", 1, asked)
        val s = e.refresh().single()
        assertTrue(s.held); assertEquals(TorrentState.QUEUED, s.state); assertEquals(0L, s.downRate)
        assertEquals(NetClass.METERED, e.waitingOn())
        val a = e.activity()
        assertEquals(0, a.downloading); assertEquals(1, a.waiting); assertTrue(a.keepAlive)
        // unmetered Wi-Fi arrives
        e.setNetwork(NetClass.UNMETERED)
        assertTrue(b.started); assertTrue(b.calls.contains("resume:$h1"))
        assertEquals(2, asked)
        assertNull(e.waitingOn())
        b.progress(h1, "x", Phase.DOWNLOADING, 0.1f, 1000, down = 50)
        val s2 = e.refresh().single()
        assertFalse(s2.held); assertEquals(TorrentState.DOWNLOADING, s2.state)
    }

    @Test fun aNetworkThatStopsBeingUnmeteredClosesTheSessionAndItReopensOnUnmetered() {
        for (bad in listOf(NetClass.METERED, NetClass.NONE)) {
            store = MemoryStore()
            val b = FakeBackend()
            val e = engine(b)
            e.addMagnet(magnet(h1))
            b.progress(h1, "x", Phase.DOWNLOADING, 0.4f, 1000, down = 500, peers = 3)
            assertEquals(TorrentState.DOWNLOADING, e.refresh().single().state)
            e.setNetwork(bad)
            assertFalse("$bad: the session is closed, not paused", b.started)
            assertEquals("stop", b.calls.last())
            val s = e.refresh().single()
            assertTrue(s.held); assertEquals(TorrentState.QUEUED, s.state); assertEquals(0L, s.downRate); assertEquals(0, s.peers)
            assertFalse("the user did not pause it: it resumes by itself", store.load().single().paused)
            assertEquals(1, e.activity().waiting)
            e.setNetwork(NetClass.UNMETERED)
            assertTrue("$bad -> unmetered: reopened", b.started)
            assertTrue(b.calls.takeLastWhile { it != "stop" }.contains("resume:$h1"))
        }
    }

    @Test fun theProbeIsReadOnEveryCallSoAChangeIsSeenWithinOnePoll() {
        val b = FakeBackend()
        var net = NetClass.UNMETERED
        val e = engine(b, net = null).also { it.networkProbe = { net } }
        e.addMagnet(magnet(h1))
        assertTrue(b.started)
        net = NetClass.METERED
        e.refresh()
        assertFalse("one poll after the phone left Wi-Fi the session is closed", b.started)
        net = NetClass.UNMETERED
        e.refresh()
        assertTrue(b.started)
        // a probe that throws is not unmetered
        e.networkProbe = { error("no connectivity service") }
        e.refresh()
        assertFalse(b.started); assertEquals(NetClass.METERED, e.network)
    }

    @Test fun aResumeOnAMeteredNetworkOpensNothing() {
        val b = FakeBackend()
        val e = engine(b)
        e.addMagnet(magnet(h1)); e.pause(h1); e.refresh()
        assertFalse(b.started)
        e.setNetwork(NetClass.METERED)
        val n = b.calls.size
        assertTrue(e.resume(h1)); e.resumeAll(); e.start(); e.setSeeding(h1, true)
        assertFalse(b.started); assertEquals("no call reached the session", n, b.calls.size)
        assertTrue(e.refresh().single().held)
    }

    @Test fun classifyOnlyCallsANetworkUnmeteredWhenEveryReadingAgrees() {
        assertEquals(NetClass.UNMETERED, TorrentNet.classify(hasNetwork = true, internet = true, notMetered = true, activeMetered = false))
        assertEquals("mobile data", NetClass.METERED, TorrentNet.classify(true, true, notMetered = false, activeMetered = true))
        assertEquals("a metered Wi-Fi or a hotspot", NetClass.METERED, TorrentNet.classify(true, true, notMetered = false, activeMetered = false))
        assertEquals("the two readings disagree: metered", NetClass.METERED, TorrentNet.classify(true, true, notMetered = true, activeMetered = true))
        assertEquals(NetClass.NONE, TorrentNet.classify(hasNetwork = false, internet = false, notMetered = false, activeMetered = false))
        assertEquals("a network without internet", NetClass.NONE, TorrentNet.classify(true, internet = false, notMetered = true, activeMetered = false))
    }

    // ── R3 seeding ───────────────────────────────────────────────────────────

    @Test fun seedingIsOffByDefaultAndAFinishedDownloadClosesTheSession() {
        assertFalse("the setting ships off", MemorySettings(tmp.newFolder()).seedAfterComplete)
        assertEquals(1f, settings.seedRatioLimit, 0f); assertEquals(60, settings.seedTimeLimitMin)
        val b = FakeBackend()
        val e = engine(b)
        e.addMagnet(magnet(h1))
        b.progress(h1, "x", Phase.SEEDING, 1f, 1000, up = 900, uploaded = 10, downloaded = 1000)
        val s = e.refresh().single()
        assertEquals(TorrentState.COMPLETED, s.state); assertFalse(s.seedEnabled); assertEquals(0L, s.upRate)
        assertTrue("the finished torrent was stopped", b.calls.contains("pause:$h1"))
        assertFalse("and with nothing left to do the session is closed", b.started)
        assertFalse(e.activity().keepAlive)
        assertFalse(store.load().single().seed)
    }

    @Test fun anOlderListThatSeededByDefaultComesBackNotSeeding() {
        val f = File(tmp.newFolder("st"), "torrents.json")
        f.writeText("""[{"id":"$h1","name":"n","magnet":"magnet:?xt=urn:btih:$h1","file":"","save":"/x","added":1,"paused":false,"seed":true,"completed":true,"size":5}]""")
        val e = FileTorrentStore(f).load().single()
        assertFalse("the old default is not an opt-in", e.seed)
        FileTorrentStore(f).save(listOf(e.copy(seed = true, seedMs = 90_000)))
        val back = FileTorrentStore(f).load().single()
        assertTrue("an opt-in written by this version is kept", back.seed); assertEquals(90_000L, back.seedMs)
    }

    @Test fun optedInSeedingKeepsTheServiceAndStopsAtTheRatioLimit() {
        settings.seedAfterComplete = true
        val b = FakeBackend()
        val e = engine(b)
        e.addMagnet(magnet(h1))
        b.progress(h1, "x", Phase.SEEDING, 1f, 1000, up = 300, uploaded = 400, downloaded = 1000)
        assertEquals(TorrentState.SEEDING, e.refresh().single().state)
        val a = e.activity()
        assertEquals(1, a.seeding); assertEquals(0, a.downloading); assertEquals(300L, a.upRate)
        assertTrue("a seeding torrent keeps its notification", a.keepAlive)
        // the default ratio limit is 1
        b.progress(h1, "x", Phase.SEEDING, 1f, 1000, up = 300, uploaded = 1000, downloaded = 1000)
        assertEquals(TorrentState.COMPLETED, e.refresh().single().state)
        assertTrue(b.calls.contains("pause:$h1")); assertFalse(b.started)
        assertFalse(e.activity().keepAlive)
    }

    @Test fun optedInSeedingStopsAtTheTimeLimit() {
        settings.seedAfterComplete = true; settings.seedRatioLimit = 0f; settings.seedTimeLimitMin = 10
        val b = FakeBackend()
        val e = engine(b)
        e.addMagnet(magnet(h1))
        b.progress(h1, "x", Phase.SEEDING, 1f, 1000, up = 5)
        assertEquals(TorrentState.SEEDING, e.refresh().single().state)
        repeat(9) { now += 60_000; assertEquals("minute ${it + 1}", TorrentState.SEEDING, e.refresh().single().state) }
        assertEquals(9 * 60_000L, e.refresh().single().seedMs)
        now += 60_000
        assertEquals("ten minutes of seeding: stopped", TorrentState.COMPLETED, e.refresh().single().state)
        assertFalse(b.started)
        // the torrent's own switch is a new opt-in with a fresh allowance
        assertTrue(e.setSeeding(h1, true))
        assertTrue(b.started)
        b.progress(h1, "x", Phase.SEEDING, 1f, 1000, up = 5)
        assertEquals(TorrentState.SEEDING, e.refresh().single().state)
        assertEquals(0L, e.refresh().single().seedMs)
    }

    @Test fun seedingWaitsOnAMeteredNetworkToo() {
        settings.seedAfterComplete = true
        val b = FakeBackend()
        val e = engine(b)
        e.addMagnet(magnet(h1))
        b.progress(h1, "x", Phase.SEEDING, 1f, 1000, up = 5)
        assertEquals(TorrentState.SEEDING, e.refresh().single().state)
        e.setNetwork(NetClass.METERED)
        assertFalse(b.started)
        val s = e.refresh().single()
        assertTrue(s.held); assertEquals(0L, s.upRate)
        assertEquals(0, e.activity().seeding); assertEquals(1, e.activity().waiting)
    }

    // ── R4 bytes ─────────────────────────────────────────────────────────────

    @Test fun bytesAreCountedByNetworkAndSurviveARestart() {
        val b = Counting()
        val e = engine(b)
        assertEquals(ByteTotals(), e.bytes())
        e.addMagnet(magnet(h1))
        b.down = 5_000; b.up = 700
        e.refresh()
        assertEquals(5_000L, e.bytes().down); assertEquals(700L, e.bytes().up); assertEquals(now, e.bytes().since)
        b.down = 9_000; b.up = 1_000
        e.refresh()
        assertEquals("deltas, not the counter again", 9_000L, e.bytes().down); assertEquals(1_000L, e.bytes().up)
        // the phone leaves Wi-Fi: what crossed before the engine noticed is booked as NOT unmetered, then the session is closed
        b.down = 9_300; b.up = 1_050
        e.setNetwork(NetClass.METERED)
        assertFalse(b.inner.started)
        assertEquals(9_000L, e.bytes().down); assertEquals(300L, e.bytes().otherDown); assertEquals(50L, e.bytes().otherUp)
        assertEquals(9_300L, e.bytes().totalDown); assertEquals(1_050L, e.bytes().totalUp)
        e.refresh(); e.refresh()
        assertEquals("a closed session counts nothing", 9_300L, e.bytes().totalDown)
        assertEquals("written when the session closes", e.bytes(), ledger.load())
        // back on Wi-Fi the session restarts its own counters at 0: they are added, not subtracted
        e.setNetwork(NetClass.UNMETERED)
        b.down = 100
        e.refresh()
        assertEquals(9_100L, e.bytes().down)
        e.halt()
        val again = engine(Counting())
        assertEquals("a new process reads the same totals", 9_400L, again.bytes().totalDown)
        again.resetBytes()
        assertEquals(0L, again.bytes().totalDown); assertEquals(0L, ledger.load().totalDown)
    }

    @Test fun aSessionWithoutCountersIsCountedFromItsTorrents() {
        val b = FakeBackend()
        val e = engine(b)
        e.addMagnet(magnet(h1)); e.addMagnet(magnet(h2))
        b.progress(h1, "a", Phase.DOWNLOADING, 0.5f, 1000, uploaded = 10, downloaded = 500)
        b.progress(h2, "b", Phase.DOWNLOADING, 0.2f, 1000, uploaded = 5, downloaded = 200)
        e.refresh()
        assertEquals(700L, e.bytes().down); assertEquals(15L, e.bytes().up)
        e.remove(h2)
        e.refresh()
        assertEquals("a removed torrent is not negative traffic", 700L, e.bytes().down)
        b.progress(h1, "a", Phase.DOWNLOADING, 0.6f, 1000, uploaded = 10, downloaded = 600)
        e.refresh()
        assertEquals(800L, e.bytes().down)
    }

    @Test fun theByteFileRoundTripsAndABrokenOneIsZero() {
        val f = File(tmp.newFolder("b"), "bytes.json")
        assertEquals(ByteTotals(), FileByteLedger(f).load())
        val t = ByteTotals(down = 1, up = 2, otherDown = 3, otherUp = 4, since = 5)
        FileByteLedger(f).save(t)
        assertEquals(t, FileByteLedger(f).load())
        f.writeText("{not json")
        assertEquals(ByteTotals(), FileByteLedger(f).load())
    }

    // ── R5 stop ──────────────────────────────────────────────────────────────

    @Test fun haltPausesEverythingAndClosesTheSession() {
        settings.seedAfterComplete = true
        val b = FakeBackend()
        val e = engine(b)
        e.addMagnet(magnet(h1)); e.addMagnet(magnet(h2))
        b.progress(h1, "a", Phase.DOWNLOADING, 0.5f, 1000, down = 100)
        b.progress(h2, "b", Phase.SEEDING, 1f, 1000, up = 100)
        e.refresh()
        e.halt()
        assertFalse(b.started)
        assertTrue(store.load().all { it.paused })
        assertFalse(e.activity().keepAlive)
        // a later network change does not bring it back: the user has to resume
        e.setNetwork(NetClass.METERED); e.setNetwork(NetClass.UNMETERED); e.start(); e.refresh()
        assertFalse(b.started)
    }
}
