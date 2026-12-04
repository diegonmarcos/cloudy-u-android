package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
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
import java.util.Collections

/**
 * #2038 point 1 leftover: in Configs > Cache & Data the rows of "Pages: declared size and on disk" are tappable. A page row opens its
 * detail with Refresh (this page), Clear (this page, after a confirm) and Open; the Total line is not a row of a page and opens nothing.
 * Refresh and Clear run the same operations as the page's own card (whose actions stay); Open goes through the app's one target path,
 * the page inside the app when a cached section declares it, else its URL. Mutations: .github/workflows/configs-table-rows-2038-mutation.yml.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CacheTableRows2038Test {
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

    private inner class Disk : CacheDisk {
        override fun pages(): List<LnktreePage> = static.pages
        override fun row(p: LnktreePage, memo: LnktreeCacheStore.ScanMemo): CacheManagerModel.PageRow =
            CacheManagerModel.PageRow(p.id, p.url, static.sizes.of(p.id), LnktreeCacheStore.PageUsage(1500, 2, 9000, 3, 0), 1_700_000_000_000L, "complete", 0, null, emptyMap(), emptyMap(), 0L)
        override fun folderSpecs(): List<CacheManagerModel.FolderSpec> = emptyList()
        override fun folder(spec: CacheManagerModel.FolderSpec, seen: MutableSet<Any>): CacheManagerModel.Bucket =
            CacheManagerModel.Bucket(spec.label, spec.kind, spec.dir.path, FolderScan.Folder(spec.label, 0L, 0, 0L, 0))
        override fun android(): Triple<Long, Long, Long>? = null
        override fun store(): CacheScan.StoreTotals = CacheScan.StoreTotals(9000, 4000, 123456)
        override fun ledger(): Map<String, Long> = emptyMap()
    }

    private class Ops : CachePageOps {
        val refreshed: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val cleared: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun refresh(ctx: Context, p: LnktreePage) { refreshed += p.id }
        override fun clear(ctx: Context, p: LnktreePage, all: List<LnktreePage>) { cleared += p.id + " of " + all.joinToString(",") { it.id } }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag("cache-manager").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    @Test fun `a page row opens its detail with Refresh, Clear after a confirm, and Open, and the Total line opens nothing`() {
        val ops = Ops()
        val targets = mutableListOf<String>()
        val scan = CacheScan(Disk(), scope, Dispatchers.IO, timeoutMs = 60_000)
        compose.setContent {
            CompositionLocalProvider(LocalMeTarget provides { targets += it }) { CacheManagerScreen(scan = scan, static = static, ops = ops) }
        }
        compose.waitUntil(20_000) { scan.passes == 1 }
        compose.waitForIdle()
        val list = compose.onNodeWithTag("cache-manager")
        list.performScrollToNode(hasTestTag("cache-table"))
        compose.onNodeWithTag("cache-table-row-total").assertDoesNotExist()
        compose.onNodeWithTag("cache-table-refresh-alpha").assertDoesNotExist()
        tap("cache-table-row-alpha")
        // Refresh this page
        tap("cache-table-refresh-alpha")
        compose.waitUntil(10_000) { ops.refreshed.isNotEmpty() }
        assertEquals(listOf("alpha"), ops.refreshed.toList())
        // Clear asks first, then clears this page only (shared files of the other pages kept)
        tap("cache-table-clear-alpha")
        assertTrue("cleared without a confirm", ops.cleared.isEmpty())
        tap("cache-table-cancel-alpha")
        assertTrue("Cancel cleared", ops.cleared.isEmpty())
        tap("cache-table-clear-alpha")
        tap("cache-table-clear-confirm-alpha")
        compose.waitUntil(10_000) { ops.cleared.isNotEmpty() }
        assertEquals(listOf("alpha of alpha,beta"), ops.cleared.toList())
        // Open: no cached section declares "alpha" here, so its URL
        tap("cache-table-open-alpha")
        assertEquals(listOf("https://site.example/a.html"), targets.toList())
        // the page card keeps its own Refresh, run by the same operation
        tap("cache-refresh-beta")
        compose.waitUntil(10_000) { ops.refreshed.size == 2 }
        assertEquals(listOf("alpha", "beta"), ops.refreshed.toList())
    }

    @Test fun `Open targets the page inside the app when a cached section declares it, else the URL`() {
        assertEquals("page:lnktree/vcard-prof", CachePageOpen.target("vcard-prof", "https://x.example/p", { if (it == "vcard-prof") "lnktree" else null }))
        assertEquals("https://x.example/p", CachePageOpen.target("nope", "https://x.example/p", { null }))
    }

    @Test fun `the real section lookup never claims a page id no section declares`() {
        assertEquals(null, CachePageOpen.sectionOf("no-such-page-2038"))
        // every page the cache walks is found in the section it came from
        val app = RuntimeEnvironment.getApplication()
        for (p in LnktreeCache.pages(app)) assertTrue("${p.id} has no section", CachePageOpen.sectionOf(p.id) != null)
    }
}
