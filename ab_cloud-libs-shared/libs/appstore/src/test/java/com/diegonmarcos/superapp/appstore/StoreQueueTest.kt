package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.appstore.StoreQueue.Group
import com.diegonmarcos.superapp.appstore.StoreQueue.Q
import com.diegonmarcos.superapp.appstore.dl.DlJob
import com.diegonmarcos.superapp.appstore.dl.DlState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2337 The two queues: the split, what each control leaves behind, persistence, and that no field of the old list and card is lost. */
class StoreQueueTest {

    private fun job(id: String, state: DlState, bytes: Long = 0, error: String = "", at: Long = 1) =
        DlJob(id, id, 7L, id.uppercase(), "fleet-$id-", 0, true, at, state = state, bytes = bytes, total = 100, error = error,
            failures = if (state == DlState.FAILED) 2 else 0, mirrorName = "mesh", file = if (state == DlState.DONE) "fleet-$id.apk" else "")

    private val jobs = listOf(job("a", DlState.RUNNING, 40, at = 1), job("b", DlState.QUEUED, at = 2), job("c", DlState.PAUSED, 30, at = 3),
        job("d", DlState.FAILED, 10, "HTTP 500", at = 4), job("e", DlState.DONE, 100, at = 5))

    private fun board() = JobBoard().apply {
        plan("e", "E", 100); download("e", 100, 100); settle("e")
        queue("f", "F"); phase("f", JobBoard.Phase.INSTALLING)
        queue("g", "G"); phase("g", JobBoard.Phase.INSTALLING); fail("g", "INSTALL_FAILED_X")
    }

    private val auto = listOf(
        StoreQueue.Auto("h", "h", "H", StoreAuto.PENDING, bytes = 100, version = "1.2"),
        StoreQueue.Auto("i", "i", "I", StoreAuto.RETRY, attempts = 1, retryMax = 3, nextText = "14:05", reason = "not finished"),
    )
    private val asked = StoreQueue.Control(intents = setOf("a"))

    private fun model(c: StoreQueue.Control = asked, rows: List<JobBoard.Row> = board().rows()) = StoreQueue.build(jobs, rows, auto, c)
    private fun List<StoreQueue.Entry>.of(k: String) = firstOrNull { it.key == k }
    private fun List<StoreQueue.Entry>.state(k: String) = of(k)?.let { it.group to it.chip }

    @Test fun `the one list splits into a download queue and an install queue`() {
        val m = model()
        assertEquals(Group.RUNNING to "downloading", m.download.state("a"))
        assertEquals(Group.QUEUED to "queued", m.download.state("b"))
        assertEquals(Group.PAUSED to "paused", m.download.state("c"))
        assertEquals(Group.FAILED to "failed", m.download.state("d"))
        assertEquals(Group.DONE to StoreQueue.DONE_WAITING_INSTALL, m.download.state("e"))
        assertEquals("#2432 a downloading app is not in the install queue", null, m.install.state("a"))
        assertEquals("a download nobody asked to install is not in the install queue", null, m.install.state("b"))
        assertEquals(Group.QUEUED to "queued", m.install.state("e"))
        assertEquals(Group.RUNNING to StoreQueue.INSTALLING, m.install.state("f"))
        assertEquals(Group.FAILED to "failed", m.install.state("g"))
        assertEquals("an install failure is not a download failure", null, m.download.state("g"))
        assertEquals(Group.QUEUED to StoreQueue.WAITING_USER, m.install.state("h"))
        assertEquals(Group.QUEUED to "retry", m.install.state("i"))
        assertEquals("queued #1", m.download.of("b")!!.chipText())
        assertEquals("downloading 40%", m.download.of("a")!!.chipText())
    }

    @Test fun `the header card carries every total`() {
        val m = model()
        val d = StoreQueue.header(Q.DOWNLOAD, m.download).joinToString("|")
        for (s in listOf("1 downloading", "1 queued", "1 paused", "1 failed", "done waiting install", " of ", "/s")) assertTrue("$s in $d", s in d)
        val i = StoreQueue.header(Q.INSTALL, m.install).joinToString("|")
        for (s in listOf("1 installing", "waiting for you", "paused", "1 failed", "done", "1 retrying", "retries")) assertTrue("$s in $i", s in i)
    }

    @Test fun `pause all stops what is queued and the toggle says resume`() {
        assertEquals("Pause all", StoreQueue.bar(Q.DOWNLOAD, model().download, asked).toggle)
        val paused = asked.pauseQueue(Q.DOWNLOAD)
        val m = model(paused)
        assertEquals(Group.PAUSED to "paused", m.download.state("b"))
        assertEquals("Resume all", StoreQueue.bar(Q.DOWNLOAD, m.download, paused).toggle)
        assertTrue(paused.downloadHeld("b"))
        assertFalse("the other queue keeps going", paused.installHeld("e"))
        assertFalse(paused.resumeQueue(Q.DOWNLOAD).downloadHeld("b"))
        val inst = asked.pauseQueue(Q.INSTALL)
        assertEquals("the running install finishes", Group.RUNNING to StoreQueue.INSTALLING, model(inst).install.state("f"))
        assertEquals("the next one does not start", Group.PAUSED to "paused", model(inst).install.state("e"))
    }

    @Test fun `pause and resume of one entry`() {
        val c = asked.pause(Q.DOWNLOAD, "b")
        assertEquals(Group.PAUSED to "paused", model(c).download.state("b"))
        assertEquals(Group.QUEUED to "queued", model(c.resume(Q.DOWNLOAD, "b")).download.state("b"))
        val e = model().install.of("e")!!
        assertTrue(StoreQueue.canPause(e)); assertFalse("a running install cannot pause", StoreQueue.canPause(model().install.of("f")!!))
        assertEquals(Group.PAUSED to "paused", model(asked.pause(Q.INSTALL, "e")).install.state("e"))
    }

    @Test fun `stop drops the entry, restart all takes failed and stopped, an ask brings it back`() {
        val c = asked.remove(StoreQueue.Removed(Q.DOWNLOAD, "b", "B"))
        val m = model(c)
        assertEquals(Group.DONE to StoreQueue.REMOVED, m.download.state("b"))
        assertTrue(c.downloadHeld("b"))
        assertEquals(listOf("b", "d"), StoreQueue.restartable(m.download).map { it.key })
        assertEquals("queue order is kept", listOf("a", "b", "c", "d", "e"), m.download.map { it.key }.filter { it in "abcde" }.sorted())
        assertFalse("a stopped download is not pending", "b" in StoreQueue.stoppable(m.download).map { it.key })
        assertFalse(c.ask(listOf("b")).downloadHeld("b"))
        assertTrue(StoreQueue.restartable(model().install).map { it.key }.contains("g"))
    }

    @Test fun `clear drops finished records only, and only of its queue`() {
        val before = model()
        val gone = StoreQueue.clearable(before.download).map { it.key }
        assertTrue("d" in gone && "e" in gone)
        assertFalse("running work is never cleared", gone.any { it == "a" || it == "b" || it == "c" })
        val m = model(asked.clear(Q.DOWNLOAD, gone))
        assertEquals(null, m.download.state("d")); assertEquals(Group.RUNNING to "downloading", m.download.state("a"))
        assertEquals("the install queue keeps its own", before.install.state("e"), m.install.state("e"))
    }

    @Test fun `buttons with nothing to act on are disabled`() {
        val b = StoreQueue.bar(Q.DOWNLOAD, emptyList(), StoreQueue.Control())
        assertFalse(b.canToggle || b.canStop || b.canRestart || b.canClear)
    }

    @Test fun `move to top reorders the queue`() {
        val jobs = listOf(job("x", DlState.QUEUED, at = 1), job("y", DlState.QUEUED, at = 2))
        assertEquals(listOf("x", "y"), StoreQueue.build(jobs, emptyList(), emptyList(), StoreQueue.Control()).download.map { it.key })
        assertEquals(listOf("y", "x"), StoreQueue.build(jobs, emptyList(), emptyList(), StoreQueue.Control().moveToTop("y")).download.map { it.key })
    }

    @Test fun `the control state survives a round trip`() {
        val c = StoreQueue.Control(true, false, setOf("a"), setOf("b"), listOf(StoreQueue.Removed(Q.INSTALL, "c", "C", "1.0")), setOf("D:d"), listOf("e"), setOf("f"))
        assertEquals(c, StoreQueue.Control.fromJson(org.json.JSONObject(c.toJson().toString())))
        assertEquals(StoreQueue.Control(), StoreQueue.Control.fromJson(null))
    }

    /** NEVER SIMPLIFY: every field of the old queue list (Activity items) and of the background card's row is on a queue entry. */
    @Test fun `field parity with the activity list and the progress card`() {
        val rows = board().rows()
        val m = model(rows = rows)
        val items = StoreActivity.items(jobs, rows, auto.map { StoreActivity.QueueEntry(it.key, it.label, it.status, it.attempts, it.retryMax, it.nextText, it.reason) })
        for (i in items) {
            val entries = m.download.filter { it.key == i.key } + m.install.filter { it.key == i.key }
            assertTrue("${i.key} is in a queue", entries.isNotEmpty())
            val fields = entries.flatMap { StoreQueue.fields(it) }
            fun has(k: String, v: (String) -> Boolean) = assertTrue("${i.key}: $k in $fields", fields.any { it.first == k && v(it.second) })
            assertTrue("${i.key}: name", entries.any { it.label == i.label })
            if (i.reason.isNotEmpty()) has("Last error") { it == i.reason }
            if (i.percent >= 0) has("Percent") { it == "${i.percent}%" }
            if (i.retries > 0) has("Retry count") { it.startsWith("${i.retries}") }
            if (i.nextText.isNotEmpty()) has("Retry count") { i.nextText in it }
            assertTrue("${i.key}: phase '${i.phaseText()}' in $fields", fields.any { it.first == "Phase" && (it.second == i.phaseText() || i.group != StoreActivity.Group.FINISHED) })
            assertTrue("${i.key}: bytes", entries.any { it.item.bytes == i.bytes })
        }
        for (r in rows) {
            val line = StoreProgressCard.row(r, 0, 0)
            val entries = m.download.filter { it.key == r.key } + m.install.filter { it.key == r.key }
            assertTrue("card row has a queue entry: $line", entries.isNotEmpty())
            if (r.reason.isNotEmpty()) assertTrue(entries.any { e -> StoreQueue.fields(e).any { it.second == r.reason } })
        }
        for (e in m.download + m.install) {
            val keys = StoreQueue.fields(e).map { it.first }
            for (k in listOf("Phase", "Percent", "Bytes", "Queue position", "Last error", "Retry count", "Source", "Cache", "File"))
                assertTrue("$k on ${e.queue}/${e.key}", k in keys)
        }
        // the card's bounded list and the Activity line are unchanged
        assertTrue(StoreProgressCard.lines((1..25).map { JobBoard.Row("p$it", "P$it", JobBoard.Phase.QUEUED) }, JobBoard.Overall(0, 25, 0)).last().startsWith("+"))
        assertTrue("failed" in StoreActivity.overall(items).text() || StoreActivity.overall(items).failed > 0)
    }

    // ── #2407 History ────────────────────────────────────────────────────

    private fun all(m: StoreQueue.Model) = m.download + m.install
    private fun seen(now: Long = 1000, book: StoreHistory.Book = StoreHistory.Book(), m: StoreQueue.Model = model(), cap: Int = 500) =
        StoreHistory.observe(book, all(m), now, cap)

    @Test fun `a queue tab lists and counts active entries only`() {
        val m = model()
        for (list in listOf(m.download, m.install)) {
            assertTrue(StoreQueue.active(list).all { it.group == Group.RUNNING || it.group == Group.QUEUED || it.group == Group.PAUSED })
            assertEquals(StoreQueue.active(list).size, StoreQueue.count(list))
        }
        assertEquals(listOf("a", "b", "c"), StoreQueue.active(m.download).map { it.key }.sorted())
        assertEquals(listOf("e", "f", "h", "i"), StoreQueue.active(m.install).map { it.key }.sorted())
    }

    /** NEVER SIMPLIFY: every field the Done and Failed groups showed is in History. */
    @Test fun `every finished entry is in History with every field its row had`() {
        val m = model(asked.remove(StoreQueue.Removed(Q.DOWNLOAD, "b", "B")))
        val finished = all(m).filter { !it.pending }
        assertEquals(listOf("D:b", "D:d", "D:e", "D:f", "D:h", "D:i", "I:g"), finished.map { "${it.queue.mark}:${it.key}" }.sorted())
        val book = StoreHistory.observe(StoreHistory.Book(), all(m), 1000, 500, extra = { if (it.queue == Q.INSTALL) listOf("Session id" to "7") else emptyList() })
        assertEquals(finished.size, book.records.size)
        for (e in finished) {
            val r = book.records.single { it.queue == e.queue && it.key == e.key }
            assertEquals(listOf(e.label, e.version, e.chipText(), e.item.reason), listOf(r.label, r.version, r.chip, r.error))
            assertEquals(e.item.bytes to e.item.total, r.bytes to r.total)
            assertTrue("${e.key}: ${r.fields}", r.fields.containsAll(StoreQueue.fields(e)))
            if (e.queue == Q.INSTALL) assertTrue("Session id" to "7" in r.fields)
        }
        assertEquals(StoreHistory.Result.STOPPED, book.records.single { it.key == "b" }.result)
        assertEquals("done · waiting install", book.records.single { it.key == "e" }.chip)
    }

    @Test fun `one finish is one record, a new run records again, newest first, with its duration`() {
        val running = listOf(job("x", DlState.RUNNING, 40, at = 100))
        val failed = listOf(job("x", DlState.FAILED, 40, "HTTP 500", at = 100))
        fun m(j: List<DlJob>) = StoreQueue.build(j, emptyList(), emptyList(), StoreQueue.Control())
        fun step(b: StoreHistory.Book, j: List<DlJob>, now: Long) = StoreHistory.observe(b, all(m(j)), now, 500, mapOf("x" to 100L))
        var b = step(StoreHistory.Book(), running, 500)
        assertTrue("running is not history", b.records.isEmpty())
        b = step(b, failed, 4100)
        assertEquals(4000L, b.records.single().durationMs)
        assertEquals("seen again, not recorded again", b, step(b, failed, 9000))
        b = step(step(b, running, 10_000), listOf(job("x", DlState.DONE, 100, at = 100)), 12_000)
        assertEquals(listOf(StoreHistory.Result.DONE, StoreHistory.Result.FAILED), StoreHistory.view(b.records, null, null).map { it.result })
        assertEquals("K counts failures only", 1, StoreHistory.failed(b.records))
        assertEquals("a Retry records the next finish even when it was too quick to be seen running", 3, step(b.again(Q.DOWNLOAD, "x"), failed, 13_000).records.size)
        assertEquals("Clear empties and nothing comes back", emptyList<StoreHistory.Record>(), step(b.cleared(), listOf(job("x", DlState.DONE, 100, at = 100)), 14_000).records)
    }

    @Test fun `the filters take result and queue`() {
        val r = seen().records
        assertEquals(listOf("d", "g"), StoreHistory.view(r, StoreHistory.Result.FAILED, null).map { it.key }.sorted())
        assertEquals(listOf("g"), StoreHistory.view(r, StoreHistory.Result.FAILED, Q.INSTALL).map { it.key })
        assertEquals(listOf("e", "f", "h", "i"), StoreHistory.view(r, StoreHistory.Result.DONE, null).map { it.key }.sorted())
        assertEquals(listOf("d", "e", "f", "h", "i"), StoreHistory.view(r, null, Q.DOWNLOAD).map { it.key }.sorted())
    }

    @Test fun `the history survives a round trip and drops the oldest past its declared cap`() {
        val book = seen()
        assertEquals(book, StoreHistory.fromJson(org.json.JSONObject(StoreHistory.toJson(book).toString())))
        assertEquals(StoreHistory.Book(), StoreHistory.fromJson(null))
        val older = seen(1000, m = StoreQueue.build(listOf(job("old", DlState.DONE, 100)), emptyList(), emptyList(), StoreQueue.Control()))
        val capped = seen(2000, older, cap = book.records.size)
        assertEquals(book.records.size, capped.records.size)
        assertFalse("the oldest goes first", capped.records.any { it.key == "old" })
        assertEquals(500, BuildConfig.QUEUE_HISTORY_MAX)
    }

    @Test fun `the card's two queue lines say when a queue is paused`() {
        val f = StoreProgressCard.fields(board().rows(), JobBoard.Overall(0, 0, 0), emptyMap(), emptyList(),
            control = StoreQueue.Control(downloadPaused = true)).toMap()
        assertTrue(f.getValue(StoreProgressCard.F_DOWNLOAD_QUEUE).endsWith(StoreProgressCard.PAUSED_BY_YOU))
        assertFalse(f.getValue(StoreProgressCard.F_INSTALL).endsWith(StoreProgressCard.PAUSED_BY_YOU))
    }

    @Test fun `a paused row is not turned into done or dropped when its verb or run ends`() {
        val b = JobBoard().apply { plan("a", "A", 10); download("a", 5, 10); paused("a"); settle("a"); releaseStaged() }
        assertEquals(JobBoard.Phase.PAUSED, b.row("a")!!.phase)
        assertEquals(StoreActivity.Phase.PAUSED, StoreActivity.items(emptyList(), b.rows())[0].phase)
        b.download("a", 7, 10)
        assertEquals(JobBoard.Phase.DOWNLOADING, b.row("a")!!.phase)
    }

    // ── #2432 the two queues ─────────────────────────────────────────────

    private fun staged(k: String, error: String = "", waiting: Boolean = false) =
        StoreQueue.Staged(k, k.uppercase(), k, "v7", 100, "fleet-$k.apk", "fleet release", waiting, error)

    private fun one(state: DlState?, st: List<StoreQueue.Staged> = emptyList(), a: List<StoreQueue.Auto> = emptyList(),
                    rows: List<JobBoard.Row> = emptyList(), c: StoreQueue.Control = StoreQueue.Control(intents = setOf("x"))) =
        StoreQueue.build(listOfNotNull(state?.let { job("x", it, 40) }), rows, a, c, st)

    @Test fun `a downloading app is never in the install tab`() {
        for (s in listOf(DlState.QUEUED, DlState.RUNNING, DlState.VERIFYING, DlState.PAUSED)) {
            // even with an older APK of it still on disk
            for (st in listOf(emptyList(), listOf(staged("x")))) {
                val m = one(s, st)
                assertTrue("$s is in the download queue", m.download.single().pending)
                assertEquals("$s: $st", 0, StoreQueue.count(m.install))
                assertEquals("$s offers nothing but the download's state", StoreQueue.Act.NONE, StoreQueue.offer(m, "x").act)
            }
        }
        val chain = one(null, a = listOf(StoreQueue.Auto("x", "x", "X", StoreAuto.DOWNLOADING)))
        assertEquals(0, StoreQueue.count(chain.install))
        val row = one(null, rows = listOf(JobBoard.Row("x", "X", JobBoard.Phase.DOWNLOADING)))
        assertEquals(0, StoreQueue.count(row.install))
    }

    @Test fun `a completed download moves from the download queue to the install queue`() {
        val before = one(DlState.RUNNING)
        assertEquals(1 to 0, StoreQueue.count(before.download) to StoreQueue.count(before.install))
        val after = one(DlState.DONE, listOf(staged("x")))
        assertEquals(0 to 1, StoreQueue.count(after.download) to StoreQueue.count(after.install))
        assertEquals("queued #1", after.install.single().chipText())
    }

    @Test fun `every staged APK is an install queue entry, and Install is offered only for one`() {
        val none = StoreQueue.build(emptyList(), emptyList(), emptyList(), StoreQueue.Control())
        assertEquals(StoreQueue.Offer(StoreQueue.Act.GET, StoreQueue.GET), StoreQueue.offer(none, "x"))
        // adopted at start: no engine record, no board row, no intent
        val m = one(null, listOf(staged("x")), c = StoreQueue.Control())
        assertEquals(listOf("x"), StoreQueue.active(m.install).map { it.key })
        assertTrue(m.download.isEmpty())
        assertEquals(StoreQueue.Act.INSTALL, StoreQueue.offer(m, "x").act)
        assertEquals("Install queue · queued #1", StoreQueue.offer(m, "x").state)
        // the chain still calls it queued, the disk says it is downloaded
        val queuedByChain = one(null, listOf(staged("x")), a = listOf(StoreQueue.Auto("x", "x", "X", StoreAuto.QUEUED)))
        assertEquals(0 to 1, StoreQueue.count(queuedByChain.download) to StoreQueue.count(queuedByChain.install))
        // each state of the entry is the surfaces' state
        fun act(st: StoreQueue.Staged, c: StoreQueue.Control = StoreQueue.Control()) = StoreQueue.offer(one(null, listOf(st), c = c), "x").act
        assertEquals(StoreQueue.Act.NONE, act(staged("x", waiting = true)))
        assertEquals(StoreQueue.Act.RETRY, act(staged("x", error = "INSTALL_FAILED_X")))
        assertEquals(StoreQueue.Act.RESUME, act(staged("x"), StoreQueue.Control().pause(Q.INSTALL, "x")))
        assertEquals(StoreQueue.Act.RESTART, act(staged("x"), StoreQueue.Control().remove(StoreQueue.Removed(Q.INSTALL, "x", "X"))))
        val installing = one(DlState.DONE, listOf(staged("x")), rows = listOf(JobBoard.Row("x", "X", JobBoard.Phase.INSTALLING)))
        assertEquals(StoreQueue.Offer(StoreQueue.Act.NONE, "installing", "Install queue · installing"), StoreQueue.offer(installing, "x"))
        // Install is never offered without an entry, whatever the download's state
        for (s in DlState.values()) {
            val o = one(s)
            if (StoreQueue.offer(o, "x").act == StoreQueue.Act.INSTALL) assertTrue("$s", o.install.any { it.key == "x" && it.pending })
        }
    }

    /** NEVER SIMPLIFY: the #2407 row's fields, header totals and icons. */
    @Test fun `parity with the 2407 queue rows`() {
        val e = one(null, listOf(staged("x"))).install.single()
        assertEquals(listOf("Phase", "Percent", "Bytes", "Queue position", "Last error", "Retry count", "Version", "Package", "Source", "Cache", "File"),
            StoreQueue.fields(e).map { it.first })
        val f = StoreQueue.fields(e).toMap()
        assertEquals("v7", f["Version"]); assertEquals("cached", f["Cache"]); assertEquals("fleet-x.apk", f["File"]); assertEquals("fleet release", f["Source"])
        assertTrue(StoreQueue.canPause(e) && StoreQueue.canStop(e) && StoreQueue.canTop(e) && StoreQueue.canRestart(e))
        val paused = one(null, listOf(staged("x")), c = StoreQueue.Control().pause(Q.INSTALL, "x"))
        assertTrue(StoreQueue.canResume(paused.install.single(), StoreQueue.Control()))
        val m = model()
        assertTrue(StoreQueue.canPause(m.download.of("a")!!) && StoreQueue.canRestart(m.download.of("a")!!))
        assertTrue(StoreQueue.canTop(m.download.of("c")!!))
        val head = StoreQueue.header(Q.INSTALL, m.install).joinToString("|")
        for (s in listOf("installing", "queued", "waiting for you", "paused", "failed", "done", "retrying", "retries")) assertTrue("$s in $head", s in head)
    }

    /** No surface runs an install, or captions one, beside the queues. */
    @Test fun `every install surface reads the queue offer`() {
        fun src(f: String) = java.io.File("src/main/java/com/diegonmarcos/superapp/appstore/$f").readText()
        for (f in listOf("StoreCloudFragment.kt", "StorePhoneFragment.kt", "StoreSearchPage.kt", "ApkDetailSheet.kt")) {
            assertTrue("$f reads queueOffer", "queueOffer(" in src(f))
            assertFalse("$f installs outside the queue", "FleetInstall.run(" in src(f) || "ExternalInstall.run(" in src(f))
        }
    }

    /** #2432 The Activity list, the Releases line, the header bar and the card are the Queue page's entries, counts and order. */
    @Test fun `every compact view is the queue model's`() {
        for (c in listOf(asked, asked.pauseQueue(Q.DOWNLOAD), asked.remove(StoreQueue.Removed(Q.DOWNLOAD, "b", "B")))) {
            val m = model(c)
            val page = StoreQueue.active(m.download).sortedBy { it.group } + StoreQueue.active(m.install).sortedBy { it.group }
            val open = StoreQueue.view(m).filter { it.group != StoreActivity.Group.FINISHED }
            assertEquals("same entries, same order", page.map { it.key }, open.map { it.key })
            assertEquals("same states", page.map { it.item.phase }, open.map { it.phase })
            val o = StoreQueue.overall(m)
            assertEquals("the header is the sum of the tabs", StoreQueue.count(m.download) + StoreQueue.count(m.install), o.active + o.paused)
            assertEquals(page.count { it.group == Group.PAUSED }, o.paused)
            val card = StoreQueue.cardRows(m, board().rows())
            assertEquals(StoreQueue.view(m).map { it.key }, card.map { it.key })
            assertEquals(o.paused, card.count { it.phase == JobBoard.Phase.PAUSED })
            val full = (m.download + m.install).map { it.key }.toSet()
            assertTrue("nothing the full page does not hold", full.containsAll(StoreQueue.view(m).map { it.key }))
        }
        fun src(f: String) = java.io.File("src/main/java/com/diegonmarcos/superapp/appstore/$f").readText()
        assertFalse("the panel keeps no list of its own", "StoreActivity.items(" in src("StoreActivityPanel.kt"))
        assertTrue("the card is built from the model", "StoreQueue.cardRows(" in src("StoreStages.kt"))
    }

    /** #2432 The phone's 49: a stopped queue was listed as "paused" by the compact view while the page held nothing. */
    @Test fun `a stopped queue is History's in every view, a paused one is in the Download tab in every view`() {
        val waiting = (1..49).map { StoreQueue.Auto("p$it", "p$it", "P$it", StoreAuto.QUEUED) }
        val stopped = waiting.fold(StoreQueue.Control()) { c, a -> c.remove(StoreQueue.Removed(Q.DOWNLOAD, a.key, a.label)) }
        val gone = StoreQueue.build(emptyList(), emptyList(), waiting, stopped)
        assertEquals(0 to 0, StoreQueue.count(gone.download) to StoreQueue.overall(gone).paused)
        assertTrue(StoreQueue.view(gone).isEmpty())
        assertEquals(49, StoreHistory.observe(StoreHistory.Book(), all(gone), 1, 500).records.count { it.result == StoreHistory.Result.STOPPED })
        val paused = StoreQueue.build(emptyList(), emptyList(), waiting, StoreQueue.Control().pauseQueue(Q.DOWNLOAD))
        assertEquals(49 to 49, StoreQueue.count(paused.download) to StoreQueue.overall(paused).paused)
        assertTrue(paused.download.all { StoreQueue.canResume(it, StoreQueue.Control()) && StoreQueue.canStop(it) })
    }

    @Test fun `the install slot goes to the entry moved to the top`() {
        val runner = JobRunner(JobBoard())
        runner.rank = { if (it == "y") 0 else 5 }
        val order = java.util.Collections.synchronizedList(ArrayList<String>())
        val inside = java.util.concurrent.CountDownLatch(1); val go = java.util.concurrent.CountDownLatch(1)
        val first = kotlin.concurrent.thread { runner.install("w") { inside.countDown(); go.await() } }
        inside.await()
        val waiting = listOf("x", "y").map { k -> kotlin.concurrent.thread { runner.install(k) { order.add(k) } }.also { Thread.sleep(100) } }
        go.countDown(); first.join(); waiting.forEach { it.join() }
        assertEquals(listOf("y", "x"), order.toList())
    }
}
