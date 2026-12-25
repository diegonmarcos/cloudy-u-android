package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.appstore.JobBoard.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2175 P1 / P2 the Store update card's figures: the overall download over EVERY app of the run, the overall install, the status
 * word, and the text block (State, Download Queue, Install, Speed, Apps), plus rule-16 parity against the card of before.
 */
class StoreRun2175Test {
    private val MB = 1_000_000L

    /** 15 apps of 10 MB planned up front: 3 installed, 1 installing, 1 verifying, 2 downloading (one at 40 %), 2 waiting for the install slot, 5 queued, 1 failed. */
    private fun fifteen(): JobBoard {
        val b = JobBoard()
        (1..15).forEach { b.plan("p$it", "App$it", 10 * MB) }
        (1..3).forEach { b.download("p$it", 10 * MB, 10 * MB); b.settle("p$it"); b.phase("p$it", Phase.INSTALLING); b.done("p$it") }
        b.download("p4", 10 * MB, 10 * MB); b.settle("p4"); b.phase("p4", Phase.INSTALLING)          // installing now
        b.download("p5", 10 * MB, 10 * MB); b.settle("p5"); b.phase("p5", Phase.VERIFYING)           // verifying: past its download
        b.download("p6", 4 * MB, 10 * MB)                                                          // downloading 40 %
        b.download("p7", 0, 10 * MB)                                                               // downloading 0 %
        b.download("p8", 10 * MB, 10 * MB); b.settle("p8")                                         // downloaded, waiting for the install slot
        b.download("p9", 10 * MB, 10 * MB); b.settle("p9")                                         // same
        b.fail("p15", "DNS: cannot resolve")
        return b
    }

    @Test fun `2432 a download being verified beside an install is not counted as installing`() {
        val b = JobBoard()
        b.plan("a", "A", 10 * MB); b.plan("b", "B", 10 * MB)
        b.download("a", 10 * MB, 10 * MB); b.settle("a"); b.phase("a", Phase.INSTALLING)
        b.download("b", 10 * MB, 10 * MB); b.phase("b", Phase.VERIFYING)
        assertEquals(1, StoreProgressCard.figures(b.rows()).installingN)
        b.settle("b"); b.phase("b", Phase.VERIFYING)   // control: the install's own check of it counts
        assertEquals(2, StoreProgressCard.figures(b.rows()).installingN)
    }

    @Test fun `P1 the overall download counts every app of the run at its full size, queued ones included`() {
        val b = fifteen()
        val r = StoreProgressCard.figures(b.rows())
        assertEquals(15, r.apps)
        assertEquals("every app at its size", 150 * MB, r.totalBytes)
        // 3 installed + installing + verifying + 2 waiting for the slot = 7 fully downloaded (70 MB), 4 MB + 0 downloading, 0 queued, failed 0
        assertEquals(74 * MB, r.downloadedBytes)
        assertEquals(3, r.installedN)
        val f = StoreProgressCard.fields(b.rows(), b.overall(), emptyMap(), emptyList())
        assertTrue(f.toString(), f.any { it.first == StoreProgressCard.F_DOWNLOAD && it.second.endsWith("(${74 * MB}/${150 * MB} B)") })
    }

    @Test fun `P2 the text block in order - State, Download Queue, Install, Speed, then the Apps`() {
        val b = fifteen()
        val f = StoreProgressCard.fields(b.rows(), b.overall(), mapOf("p6" to 2 * MB), emptyList(), startedAt = 1_000, now = 21_000)
        val keys = f.map { it.first }
        assertEquals(listOf("State", "Download Queue", "Install", "Speed"), keys.take(4))
        assertEquals("the Apps come right after the text block", "App", keys[4])
        val by = f.associate { it.first to it.second }
        // open = 15 - 3 installed - 1 failed = 11 outdated (110 MB); 2 downloading (20 MB); verifying + installing = 2
        assertEquals("11 (110.0 MB) outdated | 2 (20.0 MB) downloading | 2 installing", f[0].second)
        // queued for download: p10..p14 = 5 apps, 50 MB
        assertEquals("2 (20.0 MB) downloading, 5 (50.0 MB) in queue", by["Download Queue"])
        // 11 open - 2 installing = 9 queued for install; 3 of 15 installed
        assertEquals("2 installing, 9 queued (3/15 installed)", by["Install"])
        // now = the live sum, avg = network bytes (3*10 + 10 + 10 + 4 + 0 + 10 + 10 + 0 + 0.. = 74 MB) over 20 s
        assertEquals("${StoreProgressCard.speedText(2 * MB)} now, ${StoreProgressCard.speedText(74 * MB / 20)} avg (since this update run started)", by["Speed"])
        assertEquals("Updating", by["Status"])
    }

    @Test fun `P2 each app line says its state - queued, downloading percent, verifying, installing, installed, failed with the reason`() {
        val rows = fifteen().rows()
        val text = StoreProgressCard.fields(rows, JobBoard.Overall(0, 0, 0), emptyMap(), emptyList()).filter { it.first == "App" }.map { it.second }
        assertEquals("one line per app", 15, text.size)
        assertTrue(text.any { it.startsWith("App10 · queued") })
        assertTrue(text.any { it.startsWith("App6 · downloading · 40%") })
        assertTrue(text.any { it.startsWith("App5 · verifying") })
        assertTrue(text.any { it.startsWith("App4 · installing") })
        assertTrue(text.any { it.startsWith("App1 · installed") })
        assertTrue(text.any { it.startsWith("App15 · failed") && it.contains("error: DNS: cannot resolve") })
    }

    @Test fun `P2 the average speed counts from the run start and is zero before any byte moved`() {
        val r = StoreProgressCard.figures(JobBoard().apply { plan("a", "A", 10 * MB) }.rows())
        assertTrue(StoreProgressCard.speedLine(null, r, 5_000, 6_000).startsWith("idle now, 0 B/s avg"))
        val moved = StoreProgressCard.figures(JobBoard().apply { plan("a", "A", 10 * MB); download("a", 6 * MB, 10 * MB) }.rows())
        assertEquals("${StoreProgressCard.speedText(3 * MB)} now, ${StoreProgressCard.speedText(2 * MB)} avg (since this update run started)",
            StoreProgressCard.speedLine(3 * MB, moved, 0 + 1, 3_001))
    }

    @Test fun `P1 status - Updating while a run is on, Updates waiting with nothing running, Up to date with nothing pending`() {
        assertEquals(StoreProgressCard.UPDATING, StoreProgressCard.status(StoreProgressCard.figures(fifteen().rows())))
        assertEquals(StoreProgressCard.UPDATING, StoreProgressCard.status(StoreProgressCard.figures(emptyList(), running = true)))
        assertEquals(StoreProgressCard.WAITING, StoreProgressCard.status(StoreProgressCard.figures(emptyList(), pendingN = 13, pendingBytes = 130 * MB)))
        assertEquals(StoreProgressCard.UP_TO_DATE, StoreProgressCard.status(StoreProgressCard.figures(emptyList())))
        // idle: the State line reads the persisted queue
        assertEquals("13 (130.0 MB) outdated | 0 (0 KB) downloading | 0 installing",
            StoreProgressCard.stateLine(StoreProgressCard.figures(emptyList(), pendingN = 13, pendingBytes = 130 * MB)))
    }

    @Test fun `rule 16 every field of the card of before is still on the card`() {
        val b = JobBoard().apply {
            queue("pkg.maps", "Maps"); queue("pkg.chat", "Chat"); queue("pkg.mail", "Mail"); queue("pkg.nav", "Nav")
            download("pkg.maps", 20_000_000, 50_000_000); phase("pkg.chat", Phase.VERIFYING); fail("pkg.nav", "DNS: cannot resolve")
        }
        val speeds = mapOf("pkg.maps" to 461_000L)
        val state = listOf("Auto > 2/4 download all  ·  Maps  ·  downloading  ·  40%", "13 updates pending")
        val old = StoreProgressCard.legacyFields(b.rows(), b.overall(), speeds, state)
        val now = StoreProgressCard.fields(b.rows(), b.overall(), speeds, state)
        for ((k, v) in old) {
            assertTrue("lost from the card: $k = $v", now.any { it.first == k && (it.second == v || (k == "Speed" && it.second.startsWith(v))) })
        }
        // the old order among the old fields is kept (Progress, [Download], App rows, State lines)
        val oldKeys = old.map { it.first }.filter { it != "Speed" }
        assertEquals(oldKeys.filter { it == "Progress" || it == "Download" }, now.map { it.first }.filter { it == "Progress" || it == "Download" })
        assertEquals(state, now.filter { it.first == "State" }.map { it.second }.takeLast(2))
        assertTrue(now.any { it.first == "State" && it.second.contains("outdated") })
    }

    // ── the board of a planned run ──────────────────────────────────────────────

    @Test fun `a planned row whose download ended waits for its install, and is done only after it installed`() {
        val b = JobBoard().apply { plan("a", "A", 10 * MB); plan("b", "B", 10 * MB) }
        b.begin("a", "A"); b.download("a", 10 * MB, 10 * MB); b.settle("a")
        assertEquals(Phase.QUEUED, b.row("a")!!.phase); assertEquals("install", b.row("a")!!.waitingFor); assertFalse(b.row("a")!!.finished)
        b.begin("a", "A"); b.phase("a", Phase.INSTALLING); b.settle("a")
        assertEquals(Phase.DONE, b.row("a")!!.phase); assertTrue(b.row("a")!!.installed)
        assertEquals("the second plan joined the first run, both are there", 2, b.rows().size)
    }

    @Test fun `releasing the run keeps what installed and drops what never started`() {
        val b = JobBoard().apply { plan("a", "A", 10 * MB); plan("b", "B", 10 * MB); plan("c", "C", 10 * MB) }
        b.phase("a", Phase.INSTALLING); b.settle("a"); b.fail("c", "x")
        b.releaseStaged()
        assertEquals(setOf("a", "c"), b.rows().map { it.key }.toSet())
        assertEquals(Phase.DONE, b.row("a")!!.phase)
        assertFalse(b.row("a")!!.staged)
    }
}
