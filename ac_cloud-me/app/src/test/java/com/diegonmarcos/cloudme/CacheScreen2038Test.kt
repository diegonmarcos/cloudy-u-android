package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * #2038 the Cache & Data PAGE with a disk that does not answer: it is not stuck on "Measuring the device…". Every declared page is drawn
 * with its declared size, each says its read is in progress, and when the disk answers the rows fill in. Copy as Markdown puts the report
 * on the clipboard. The scan itself (failure, timeout, kept answers) is CacheScan2038Test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CacheScreen2038Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun tearDown() { scope.cancel() }

    private val static = CacheStatic(PageSizes.parse("""{"measured_at":"2026-12-02T14:19:55Z","totals":{"unique_bytes":123456,"unique_files":7,"unmeasurable_files":2},"pages":{
        "alpha":{"url":"https://site.example/a.html","bytes":11500,"files":5,"own_host_bytes":1800,"other_host_bytes":9700,"document_bytes":1500,"asset_bytes":10000,"unmeasurable":[]},
        "beta":{"url":"https://site.example/b.html","bytes":2048,"files":2,"own_host_bytes":2048,"other_host_bytes":0,"document_bytes":1024,"asset_bytes":1024,"unmeasurable":[]}}}"""))

    private inner class Disk(val gate: CountDownLatch) : CacheDisk {
        private fun slow() { gate.await(30, TimeUnit.SECONDS) }
        override fun pages(): List<LnktreePage> { slow(); return static.pages }
        override fun row(p: LnktreePage, memo: LnktreeCacheStore.ScanMemo): CacheManagerModel.PageRow {
            slow()
            if (p.id == "beta") throw java.io.IOException("unreadable")
            return CacheManagerModel.PageRow(p.id, p.url, static.sizes.of(p.id), LnktreeCacheStore.PageUsage(1500, 2, 9000, 3, 0), 1_700_000_000_000L, "complete", 0, null, emptyMap(), emptyMap(), 0L)
        }
        override fun folderSpecs(): List<CacheManagerModel.FolderSpec> { slow(); return listOf(CacheManagerModel.FolderSpec("data/no_backup", "data", File("/x/no_backup"))) }
        override fun folder(spec: CacheManagerModel.FolderSpec, seen: MutableSet<Any>): CacheManagerModel.Bucket { slow(); return CacheManagerModel.Bucket(spec.label, spec.kind, spec.dir.path, FolderScan.Folder(spec.label, 1610612736L, 51, 1_700_000_000_000L, 0)) }
        override fun android(): Triple<Long, Long, Long>? { slow(); return Triple(1L, 3L, 2L) }
        override fun store(): CacheScan.StoreTotals { slow(); return CacheScan.StoreTotals(9000, 4000, 123456) }
        override fun ledger(): Map<String, Long> { slow(); return emptyMap() }
    }

    /** A ConfigsRow carries its tag on the row and its words in the two texts under it. */
    private fun says(tag: String, text: String) =
        compose.onNode(hasText(text, substring = true) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).assertExists("the row $tag does not say: $text")

    @Test fun `the page draws every declared page at once while the disk is silent, then fills in, and a failed row says why`() {
        val gate = CountDownLatch(1)
        val scan = CacheScan(Disk(gate), scope, Dispatchers.IO, timeoutMs = 60_000)
        compose.setContent { CacheManagerScreen(scan = scan, static = static) }
        compose.waitForIdle()
        val list = compose.onNodeWithTag("cache-manager")
        // the disk has answered nothing: the page is there, with the declared size of every page
        says("cache-progress", "0 of 2 pages read")
        compose.onNodeWithTag("cache-export-markdown").assertExists()
        for ((id, size) in listOf("alpha" to "11.2 kB in 5 files", "beta" to "2.0 kB in 2 files")) {
            list.performScrollToNode(hasTestTag("cache-declared-$id"))
            says("cache-declared-$id", size)
        }
        list.performScrollToNode(hasTestTag("cache-state-beta"))
        assertTrue("no row was read", scan.rows.values.none { it.value != null })
        gate.countDown()
        compose.waitUntil(20_000) { scan.passes == 1 }
        compose.waitForIdle()
        list.performScrollToNode(hasTestTag("cache-docs-alpha"))
        says("cache-docs-alpha", "1.5 kB in 2 files")
        list.performScrollToNode(hasTestTag("cache-state-beta"))
        says("cache-state-beta", "could not be read: IOException: unreadable")
        list.performScrollToNode(hasTestTag("cache-progress"))
        says("cache-progress", "done: 1 of 2 pages read")
        // Export > Copy as Markdown
        list.performScrollToNode(hasTestTag("cache-export-markdown"))
        compose.onNodeWithTag("cache-export-markdown").performClick()
        compose.waitForIdle()
        val app = RuntimeEnvironment.getApplication()
        val md = (app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip!!.getItemAt(0).text.toString()
        assertTrue(md, md.startsWith("# Cloud Me: Cache & Data") && md.contains("| alpha | 11.2 kB | 5 | 10.3 kB |") && md.contains("| data/no_backup | data | 1.50 GB | 51 |"))
        assertEquals(2, md.lines().count { it.startsWith("| alpha |") || it.startsWith("| beta |") })
    }
}
