package com.diegonmarcos.cloudstore

import android.app.Application
import android.content.ComponentName
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.fragment.app.FragmentActivity
import com.diegonmarcos.superapp.appstore.StoreActivity
import com.diegonmarcos.superapp.appstore.StoreActivityPanel
import com.diegonmarcos.superapp.appstore.StoreAuto
import com.diegonmarcos.superapp.appstore.BatchInstall
import com.diegonmarcos.superapp.appstore.StoreHistory
import com.diegonmarcos.superapp.updater.cache.ApkCache
import com.diegonmarcos.superapp.appstore.StoreStages
import com.diegonmarcos.superapp.appstore.StoreJobs
import com.diegonmarcos.superapp.appstore.JobBoard
import com.diegonmarcos.superapp.appstore.StoreEngine
import com.diegonmarcos.superapp.appstore.StoreQueue
import com.diegonmarcos.superapp.appstore.StoreQueueActions
import com.diegonmarcos.superapp.appstore.StoreQueueContent
import com.diegonmarcos.superapp.appstore.StoreQueueControl
import com.diegonmarcos.superapp.appstore.dl.DlJob
import com.diegonmarcos.superapp.appstore.dl.DlState
import com.diegonmarcos.superapp.updater.Fleet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** #2337 #2407 The Queue page as it is drawn, and the persisted pause against the real auto chain. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w420dp-h1200dp")
class StoreQueuePageTest {
    private val compose = createAndroidComposeRule<FragmentActivity>()

    /** The host activity is not in the manifest: registered before the compose rule launches it (as AccessPageTest does). */
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, FragmentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val calls = ArrayList<String>()
    private val actions = object : StoreQueueActions {
        override fun pause(e: StoreQueue.Entry) { calls += "pause:${e.key}" }
        override fun resume(e: StoreQueue.Entry) { calls += "resume:${e.key}" }
        override fun stop(e: StoreQueue.Entry) { calls += "stop:${e.key}" }
        override fun restart(e: StoreQueue.Entry) { calls += "restart:${e.key}" }
        override fun top(e: StoreQueue.Entry) { calls += "top:${e.key}" }
        override fun details(e: StoreQueue.Entry) { calls += "details:${e.key}" }
        override fun pauseAll(q: StoreQueue.Q) { calls += "pauseAll:$q" }
        override fun resumeAll(q: StoreQueue.Q) { calls += "resumeAll:$q" }
        override fun stopAll(q: StoreQueue.Q) { calls += "stopAll:$q" }
        override fun restartAll(q: StoreQueue.Q) { calls += "restartAll:$q" }
        override fun retry(r: StoreHistory.Record) { calls += "retry:${r.key}" }
        override fun detailsOf(r: StoreHistory.Record) { calls += "detailsOf:${r.key}" }
        override fun clearHistory() { calls += "clearHistory" }
    }

    private fun job(id: String, state: DlState) = DlJob(id, id, 7L, "App $id", "fleet-$id-", 0, true, 1L, state = state, bytes = 40, total = 100,
        error = if (state == DlState.FAILED) "HTTP 500" else "")

    private fun show(jobs: List<DlJob>, control: StoreQueue.Control = StoreQueue.Control(intents = setOf("a")), openFailed: Boolean = false,
                     staged: List<StoreQueue.Staged> = emptyList()) {
        val model = StoreQueue.build(jobs, emptyList(), emptyList(), control, staged)
        val history = StoreHistory.observe(StoreHistory.Book(), model.download + model.install, 1_000, 500).records
        compose.setContent {
            StoreQueueContent(StoreActivity.overall(StoreActivity.items(jobs, emptyList())), model, control, actions,
                openFailed = openFailed, history = history)
        }
    }

    private val three = listOf(job("a", DlState.RUNNING), job("b", DlState.QUEUED), job("d", DlState.FAILED))
    private fun tag(t: String) = compose.onNodeWithTag("store-queue:$t", useUnmergedTree = false)

    @Test fun `three tabs with counts, a queue tab holds active entries only`() {
        show(three, staged = listOf(StoreQueue.Staged("s", "App s")))
        compose.onNodeWithText("Download queue (2)").assertIsDisplayed()
        compose.onNodeWithText("History (1)").assertIsDisplayed()
        tag("group:FAILED").assertDoesNotExist()
        tag("row:d").assertDoesNotExist()
        compose.onNodeWithText("Install queue (1)").assertIsDisplayed()
        tag("tab:DOWNLOAD").assertIsSelected()
        tag("tab:INSTALL").performClick()
        tag("tab:INSTALL").assertIsSelected()
        tag("group:QUEUED").assertIsDisplayed()
    }

    @Test fun `a tapped row expands with the icons on top of every field`() {
        show(three)
        tag("row:b").performScrollTo().performClick()
        for (i in listOf("pause", "stop", "restart", "top", "details")) tag("row:b:$i").assertExists()
        for (f in listOf("Phase:", "Percent:", "Bytes:", "Queue position: #1", "Last error:", "Retry count:", "Source:", "Cache:", "File:"))
            compose.onNodeWithText(f, substring = true, useUnmergedTree = true).assertExists()
        val icons = compose.onNodeWithTag("store-queue:row:b:icons", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        val fields = compose.onNodeWithTag("store-queue:row:b:fields", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertTrue("icons at the top of the expanded card", icons < fields)
        tag("row:b:stop").performScrollTo().performClick()
        assertEquals(listOf("stop:b"), calls)
        compose.onNodeWithText("Queue position: #1", useUnmergedTree = true).performScrollTo().performClick()   // a second tap collapses
        compose.onNodeWithTag("store-queue:row:b:fields", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun `history lists finished entries, filters them, and a failed row expands with Retry and every field`() {
        show(three + job("z", DlState.DONE))
        tag("tab:HISTORY").performClick().assertIsSelected()
        tag("hist:D:d").assertExists()
        tag("hist:D:z").assertExists()
        tag("result:DONE").performClick()
        tag("hist:D:d").assertDoesNotExist()
        tag("result:FAILED").performClick()
        tag("hist:D:z").assertDoesNotExist()
        tag("from:INSTALL").performClick()
        tag("hist:D:d").assertDoesNotExist()
        tag("from:INSTALL").performClick()
        tag("hist:D:d").performClick()
        for (f in listOf("Queue: Download", "Result: Failed", "Finished:", "Duration:", "Size:", "Phase:", "Percent:", "Bytes:", "Last error: HTTP 500",
            "Retry count:", "Source:", "Cache:", "File:")) compose.onNodeWithText(f, substring = true, useUnmergedTree = true).assertExists()
        tag("hist:D:d:retry").performClick()
        tag("hist:D:d:details").performClick()
        assertEquals(listOf("retry:d", "detailsOf:d"), calls)
    }

    @Test fun `the warning opens history on Failed`() {
        show(three + job("z", DlState.DONE), openFailed = true)
        tag("tab:HISTORY").assertIsSelected()
        tag("result:FAILED").assertIsSelected()
        tag("hist:D:d").assertExists()
        tag("hist:D:z").assertDoesNotExist()
    }

    /** The Releases line lists active work only and links to History; the Phone page (no link) keeps its Done / Failed section. */
    @Test fun `releases shows the active queues only`() {
        val releases = androidx.compose.runtime.mutableStateOf(true)
        try {
            StoreEngine.resetForTest()
            StoreJobs.board.reset()
            StoreJobs.board.queue("run.one", "Running one")
            StoreJobs.board.queue("bad.one", "Bad one"); StoreJobs.board.fail("bad.one", "boom")
            compose.setContent {
                StoreActivityPanel(0, {}, onOpenQueue = { calls += "queue:$it" },
                    onOpenHistory = if (releases.value) ({ calls += "history" }) else null)
            }
            compose.onNodeWithTag("store-activity:head", useUnmergedTree = true).performClick()
            compose.onNodeWithTag("store-activity:run.one", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("store-activity:finished", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("store-activity:open-history", useUnmergedTree = true).performClick()
            compose.onNodeWithTag("store-activity:errors", useUnmergedTree = true).performClick()
            assertEquals(listOf("history", "queue:true"), calls)
            releases.value = false
            compose.onNodeWithTag("store-activity:finished", useUnmergedTree = true).assertExists()
        } finally {
            StoreJobs.board.reset()
        }
    }

    @Test fun `the history is persisted, Retry asks again and Clear history empties it for good`() {
        val ctx = RuntimeEnvironment.getApplication()
        try {
            StoreEngine.resetForTest()
            StoreJobs.board.reset()
            StoreQueueControl.update(ctx) { it.remove(StoreQueue.Removed(StoreQueue.Q.DOWNLOAD, "ext.app", "Ext")) }
            StoreQueueControl.syncHistory(ctx)
            val r = StoreQueueControl.history(ctx).records.single()
            assertEquals(StoreHistory.Result.STOPPED, r.result)
            assertTrue("in the queue's prefs store", ctx.getSharedPreferences("store_auto", 0).contains("queue_history"))
            StoreQueueControl.retry(ctx, r)
            assertTrue("asked again", !StoreQueueControl.load(ctx).removedIn(StoreQueue.Q.DOWNLOAD, "ext.app"))
            StoreQueueControl.update(ctx) { it.remove(StoreQueue.Removed(StoreQueue.Q.DOWNLOAD, "ext.app", "Ext")) }
            StoreQueueControl.clearHistory(ctx)
            StoreQueueControl.syncHistory(ctx)
            assertEquals(emptyList<StoreHistory.Record>(), StoreQueueControl.history(ctx).records)
        } finally {
            StoreJobs.board.reset(); StoreQueueControl.update(ctx) { StoreQueue.Control() }
        }
    }

    @Test fun `stop all and clear history ask first and name the count`() {
        show(three)
        tag("stop-all").performClick()
        compose.onNodeWithText("Remove 2 pending entries", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag("store-queue:confirm-ok", useUnmergedTree = true).performClick()
        tag("toggle").performClick()
        tag("restart-all").performClick()
        tag("tab:HISTORY").performClick()
        tag("clear-history").performClick()
        compose.onNodeWithText("Drop 1 history entry", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("store-queue:confirm-ok", useUnmergedTree = true).performClick()
        assertEquals(listOf("stopAll:DOWNLOAD", "pauseAll:DOWNLOAD", "restartAll:DOWNLOAD", "clearHistory"), calls)
    }

    @Test fun `buttons with nothing to act on are disabled`() {
        show(emptyList(), StoreQueue.Control())
        for (b in listOf("toggle", "stop-all", "restart-all")) tag(b).assertIsNotEnabled()
        tag("tab:HISTORY").performClick()
        tag("clear-history").assertIsNotEnabled()
    }

    @Test fun `a paused queue offers resume all`() {
        show(three, StoreQueue.Control(downloadPaused = true))
        tag("toggle").assertIsEnabled().assertTextContains("Resume all", substring = true)
    }

    /** #2337 A cached APK: a paused install queue opens no install; resumed, the same Update hands it to the installer. */
    @Test fun `a cached update installs when the queue runs and waits when it is paused`() {
        val ctx = RuntimeEnvironment.getApplication()
        val app = Fleet.parse(com.diegonmarcos.superapp.appstore.BuildConfig.CONSTELLATION_FLEET_B64)
            .first { it.kind == "app" && !it.blocked && it.pkg != ctx.packageName }
        val installer = StoreStages.installer; val free = ApkCache.freeBytes
        val handed = ArrayList<String>()
        try {
            ApkCache.freeBytes = { 40_000_000_000L }
            ApkCache.clear(ctx)
            val apk = java.io.ByteArrayOutputStream().also { bos ->
                java.util.zip.ZipOutputStream(bos).use { z -> z.putNextEntry(java.util.zip.ZipEntry("AndroidManifest.xml")); z.write(1); z.closeEntry() }
            }.toByteArray()
            val file = java.io.File(ApkCache.dir(ctx), "fleet-${app.id}-dl.apk").also { it.writeBytes(apk) }
            val sha = java.security.MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
            ApkCache.writeRecord(file, ApkCache.Record(app.pkg, 99L, sha, null, apk.size.toLong()))   // as a finished download records it
            StoreStages.installer = { _, a, _ -> handed += a.pkg; null }
            StoreQueueControl.update(ctx) { it.pauseQueue(StoreQueue.Q.INSTALL) }
            StoreStages.install(ctx, app)
            assertEquals("paused: no session", emptyList<String>(), handed)
            assertEquals(JobBoard.Phase.PAUSED, StoreJobs.board.row(app.pkg)?.phase)
            StoreQueueControl.update(ctx) { it.resumeQueue(StoreQueue.Q.INSTALL) }
            StoreStages.install(ctx, app)
            assertEquals("running: the cached APK reaches the installer", listOf(app.pkg), handed)
        } finally {
            StoreStages.installer = installer; ApkCache.freeBytes = free; ApkCache.clear(ctx)
            StoreJobs.board.reset(); StoreQueueControl.update(ctx) { StoreQueue.Control() }
        }
    }

    /** #2432 An APK left on disk is in the Install queue from the start, and that entry is what a surface offers. */
    @Test fun `a staged APK is adopted into the install queue`() {
        val ctx = RuntimeEnvironment.getApplication()
        val app = Fleet.parse(com.diegonmarcos.superapp.appstore.BuildConfig.CONSTELLATION_FLEET_B64)
            .first { it.kind == "app" && !it.blocked && it.pkg != ctx.packageName }
        val free = ApkCache.freeBytes
        try {
            StoreEngine.resetForTest()
            StoreJobs.board.reset()
            ApkCache.freeBytes = { 40_000_000_000L }
            ApkCache.clear(ctx)
            assertEquals(StoreQueue.Act.GET, StoreQueue.offer(StoreQueueControl.model(ctx), app.pkg).act)
            val file = java.io.File(ApkCache.dir(ctx), "fleet-${app.id}-dl.apk").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
            ApkCache.writeRecord(file, ApkCache.Record(app.pkg, 99L, "0".repeat(64), null, 3L))
            val m = StoreQueueControl.model(ctx)
            assertEquals(listOf(app.pkg), StoreQueue.active(m.install).map { it.key })
            assertEquals(StoreQueue.Act.INSTALL, StoreQueue.offer(m, app.pkg).act)
            StoreQueueControl.syncHistory(ctx)
            assertEquals("the surfaces' model holds it", listOf(app.pkg), StoreQueueControl.live.value.install.map { it.key })
        } finally {
            ApkCache.freeBytes = free; ApkCache.clear(ctx); StoreJobs.board.reset(); StoreQueueControl.update(ctx) { StoreQueue.Control() }
            StoreQueueControl.syncHistory(ctx)   // the process-wide view of the disk is empty again
        }
    }

    /**
     * #2432 The two-app timeline: A's install does not end until B's download did, and B's download does not end until A's install
     * began. Only queues that walk in parallel get through both waits.
     */
    @Test fun `B downloads while A installs`() {
        val ctx = RuntimeEnvironment.getApplication()
        val apk = java.io.File(ctx.filesDir, "probe.apk").also { f ->
            java.util.zip.ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(java.util.zip.ZipEntry("AndroidManifest.xml")); z.write(1); z.closeEntry() }
        }
        val verified = com.diegonmarcos.superapp.updater.apk.VerifiedApk.structural(apk)!!
        val installingA = java.util.concurrent.CountDownLatch(1)
        val downloadedB = java.util.concurrent.CountDownLatch(1)
        val waits = java.util.Collections.synchronizedList(ArrayList<Boolean>())
        fun await(l: java.util.concurrent.CountDownLatch) { waits.add(l.await(10, java.util.concurrent.TimeUnit.SECONDS)) }
        val engine = object : BatchInstall.Engine {
            override fun stage(ctx: android.content.Context, t: BatchInstall.Target): com.diegonmarcos.superapp.updater.apk.VerifiedApk {
                if (t.pkg == "q.b") { await(installingA); downloadedB.countDown() }
                return verified
            }
            override fun install(ctx: android.content.Context, t: BatchInstall.Target, apk: com.diegonmarcos.superapp.updater.apk.VerifiedApk): String? {
                if (t.pkg == "q.a") { installingA.countDown(); await(downloadedB) }
                return null
            }
        }
        try {
            StoreJobs.board.reset()
            // four apps over three download workers: B needs a worker that an install must not be holding
            val out = BatchInstall.run(ctx, listOf("q.a", "q.x", "q.y", "q.b").map { BatchInstall.Target(it, it, null, null) }, engine)
            assertEquals("neither side waited the other out", listOf(true, true), waits.toList())
            assertEquals(4, out.count { it.installed })
        } finally {
            StoreJobs.board.reset(); StoreQueueControl.update(ctx) { StoreQueue.Control() }
        }
    }

    @Test fun `the auto chain never resumes a queue the user paused, and the pause is persisted`() {
        val ctx = RuntimeEnvironment.getApplication()
        val fleet = Fleet.parse(com.diegonmarcos.superapp.appstore.BuildConfig.CONSTELLATION_FLEET_B64)
        val app = fleet.first { it.kind == "app" && !it.blocked && it.pkg != ctx.packageName }
        val remote = StoreAuto.remote; val overlap = StoreAuto.overlap
        try {
            StoreEngine.resetForTest()
            StoreAuto.overlap = false
            StoreAuto.remote = { _, _ -> Fleet.State.UpdateAvailable("9.9", "0123456789ab", 1000L, source = "mesh") }
            StoreQueueControl.update(ctx) { it.pauseQueue(StoreQueue.Q.DOWNLOAD) }
            val s = StoreAuto.run(ctx, listOf(app), StoreAuto.TRIGGER_API)
            assertEquals(StoreAuto.QUEUED, s.queue.single().status)
            assertNull("nothing was asked of the engine", StoreEngine.peek(app.id))
            assertTrue("still paused after the pass", StoreQueueControl.load(ctx).downloadPaused)
        } finally {
            StoreAuto.remote = remote; StoreAuto.overlap = overlap; StoreQueueControl.update(ctx) { StoreQueue.Control() }
        }
    }
}
