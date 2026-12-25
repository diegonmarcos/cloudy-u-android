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
import com.diegonmarcos.superapp.appstore.StoreAuto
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

/** #2337 The Queue page as it is drawn, and the persisted pause against the real auto chain. */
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
        override fun clear(q: StoreQueue.Q) { calls += "clear:$q" }
    }

    private fun job(id: String, state: DlState) = DlJob(id, id, 7L, "App $id", "fleet-$id-", 0, true, 1L, state = state, bytes = 40, total = 100,
        error = if (state == DlState.FAILED) "HTTP 500" else "")

    private fun show(jobs: List<DlJob>, control: StoreQueue.Control = StoreQueue.Control(intents = setOf("a"))) {
        val model = StoreQueue.build(jobs, emptyList(), emptyList(), control)
        compose.setContent { StoreQueueContent(StoreActivity.overall(StoreActivity.items(jobs, emptyList())), model, control, actions) }
    }

    private val three = listOf(job("a", DlState.RUNNING), job("b", DlState.QUEUED), job("d", DlState.FAILED))
    private fun tag(t: String) = compose.onNodeWithTag("store-queue:$t", useUnmergedTree = false)

    @Test fun `two tabs with counts`() {
        show(three)
        compose.onNodeWithText("Download queue (3)").assertIsDisplayed()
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

    @Test fun `stop all and clear ask first and name the count`() {
        show(three)
        tag("stop-all").performClick()
        compose.onNodeWithText("Remove 2 pending entries", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithTag("store-queue:confirm-ok", useUnmergedTree = true).performClick()
        tag("clear").performClick()
        compose.onNodeWithText("Drop 1 finished record", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("store-queue:confirm-ok", useUnmergedTree = true).performClick()
        tag("toggle").performClick()
        tag("restart-all").performClick()
        assertEquals(listOf("stopAll:DOWNLOAD", "clear:DOWNLOAD", "pauseAll:DOWNLOAD", "restartAll:DOWNLOAD"), calls)
    }

    @Test fun `buttons with nothing to act on are disabled`() {
        show(emptyList(), StoreQueue.Control())
        for (b in listOf("toggle", "stop-all", "restart-all", "clear")) tag(b).assertIsNotEnabled()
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
