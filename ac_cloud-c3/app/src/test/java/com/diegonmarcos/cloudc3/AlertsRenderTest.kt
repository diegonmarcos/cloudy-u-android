package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.Alerts
import com.diegonmarcos.cloudc3.pages.AlertsFeed
import com.diegonmarcos.cloudc3.pages.AlertsReader
import com.diegonmarcos.cloudc3.pages.AlertsBody
import com.diegonmarcos.cloudc3.pages.AlertsTags
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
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

/**
 * Obsv > Alerts, the channel reader, rendered by the real [AlertsBody] at the owner's phone density (Galaxy A37: 1080 px wide at 420 dpi = 411 dp),
 * over a fixture catalogue and a fixture ntfy poll. Each sub-page draws its header (as of, unread, mark all read), KPI cards, posts per group and
 * one row per channel (name, group, unread badge, last post time, last post title), latest activity first; a tap opens the channel posts
 * (newest first, marks it read), a tap on a post opens it in full (message, priority, tags, links), Back walks up; no uptime figure is drawn. Rule 16 parity: every Obsv page of the baseline before the tab
 * (test/fixtures/obsv-2119-before.json) is still declared with its label. Screenshots go to app/build/c3-1983/ (the Ship artifact).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h2600dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlertsRenderTest {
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

    private val dir = FleetFixtures.moduleDir()
    private fun res(name: String) = File(dir, "app/src/test/resources/alerts/$name").readText()
    private val snap = Alerts.parseLive(res("channels_live.json"))
    private val now = 1_765_706_400L
    private val cache = AlertsFeed.merge(AlertsFeed.Cache(asOfS = now), AlertsFeed.parsePosts(res("ntfy_poll.ndjson")), now)
    private val opened = mutableListOf<String>()
    private var markedAll = 0

    private fun show(section: String, s: Alerts.Snapshot = snap, c: AlertsFeed.Cache = cache, error: String? = null) {
        val palette = c3KitPalette(RuntimeEnvironment.getApplication())
        compose.setContent {
            CloudKitTheme(palette) {
                Column(Modifier.background(palette.surface)) {
                    AlertsBody(section, s, c, mapOf("app:cloud-drive" to 1765700000L), now, error, onOpenChannel = { opened += it.id }, onMarkAllRead = { markedAll++ }, onRefresh = {})
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tags(): Set<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }.toSet()
    private fun texts(): List<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes().flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }

    /** Best effort, as AnalyticsConsoleRenderTest.save: the PNG is an artifact, never an assertion (a capture that cannot reach idle must not hide the field asserts). */
    private fun shot(name: String) = runCatching {
        val out = File(dir, "app/build/c3-1983").apply { mkdirs() }
        java.io.FileOutputStream(File(out, name)).use { compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    // one test per sub-page: a compose rule takes setContent once per test
    private fun subPageDrawsTheReaderListAndOneRowPerChannel(section: String) {
        show(section)
        val t = tags()
        for (tag in listOf(AlertsTags.HEADER, AlertsTags.KPIS, AlertsTags.GROUPS, AlertsTags.LIST, AlertsTags.SEARCH, AlertsTags.GROUP_FILTER, AlertsTags.MARK_ALL)) assertTrue("$section: no $tag", tag in t)
        val rows = t.filter { it.startsWith("alerts_row:") }.map { it.removePrefix("alerts_row:") }.toSet()
        assertEquals(section, Alerts.inSection(snap, section).map { it.id }.toSet(), rows)
        assertEquals("the skipped declarations show on Websites only", section == "websites", AlertsTags.SKIPPED in t)
        val x = texts().joinToString("\n")
        for (w in listOf("Latency", "HTTP", "TLS", "Crashes", "Status", "up", "down")) assertTrue("$section draws the uptime word '$w'", !texts().contains(w) && !x.contains("$w ms"))
        shot("alerts-$section.png")
    }
    @Test fun appsSubPageDrawsTheReaderListAndOneRowPerChannel() = subPageDrawsTheReaderListAndOneRowPerChannel("apps")
    @Test fun websitesSubPageDrawsTheReaderListAndOneRowPerChannel() = subPageDrawsTheReaderListAndOneRowPerChannel("websites")
    @Test fun infraSubPageDrawsTheReaderListAndOneRowPerChannel() = subPageDrawsTheReaderListAndOneRowPerChannel("infra")

    @Test fun aRowShowsNameGroupUnreadBadgeLastTimeAndTheLastPostTitleLatestFirst() {
        show("apps")
        val x = texts()
        for (s in listOf("cloud-c3", "ac_cloud-c3", "[cloud-c3] crash: java.lang.IllegalStateException (v1.2.3)", "30m", "as of ${AlertsReader.asOf(now)}", "2 unread")) assertTrue("missing $s", x.any { it.contains(s) })
        val t = tags()
        for (f in listOf("name", "group", "unread", "last_time", "last_title")) assertTrue("field $f", AlertsTags.field(f) in t)
        val top = listOf("app:cloud-c3", "app:cloud-drive", "app:cloud-camera").map { compose.onNodeWithTag(AlertsTags.row(it)).fetchSemanticsNode().boundsInRoot.top }
        assertTrue("latest activity first, no post last: $top", top[0] < top[1] && top[1] < top[2])
        shot("alerts-apps-list.png")
    }

    @Test fun aTapOpensTheChannelPostsNewestFirstAndMarksItRead() {
        show("apps")
        compose.onNodeWithTag(AlertsTags.row("app:cloud-c3")).performClick()
        compose.waitForIdle()
        assertEquals(listOf("app:cloud-c3"), opened)
        val t = tags()
        assertTrue(AlertsTags.CHANNEL in t && AlertsTags.BACK in t && AlertsTags.LIST !in t)
        val posts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.TestTag] }.filter { it.startsWith("alerts_post_row:") }
        assertEquals(listOf("alerts_post_row:m2", "alerts_post_row:m1"), posts)
        val x = texts()
        assertTrue(x.any { it.contains("sync failed") } && x.any { it.contains("RECOVERED") } && x.contains("●"))
        assertTrue("two posts, no Load more", AlertsTags.LOAD_MORE !in t)
        shot("alerts-channel.png")
    }

    @Test fun aTapOnAPostShowsItInFullAndBackWalksUp() {
        show("apps")
        compose.onNodeWithTag(AlertsTags.row("app:cloud-c3")).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(AlertsTags.postRow("m2")).performClick(); compose.waitForIdle()
        val t = tags()
        assertTrue(AlertsTags.POST in t && AlertsTags.CHANNEL !in t)
        for (f in listOf("message", "priority", "tags", "click")) assertTrue("post field $f", AlertsTags.field(f) in t)
        val x = texts().joinToString("\n")
        assertTrue(x.contains("sync failed\n\tat com.diegonmarcos.cloudc3.Sync.run(Sync.kt:42)") && x.contains("https://example.org/crash/42") && x.contains("boom") && x.contains("4"))
        shot("alerts-post.png")
        compose.onNodeWithTag(AlertsTags.BACK).performClick(); compose.waitForIdle()
        assertTrue(AlertsTags.CHANNEL in tags())
        compose.onNodeWithTag(AlertsTags.BACK).performClick(); compose.waitForIdle()
        assertTrue(AlertsTags.LIST in tags())
    }

    @Test fun anAttachmentIsALinkOfThePost() {
        show("apps")
        compose.onNodeWithTag(AlertsTags.row("app:cloud-c3")).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(AlertsTags.postRow("m1")).performClick(); compose.waitForIdle()
        assertTrue(AlertsTags.field("attachment") in tags() && texts().any { it.contains("https://example.org/f/log.txt") })
    }

    @Test fun markAllReadIsOneTapInTheHeader() {
        show("infra")
        compose.onNodeWithTag(AlertsTags.MARK_ALL).performClick()
        assertEquals(1, markedAll)
    }

    @Test fun anErrorIsShownAndTheCachedPostsStayReadable() {
        show("apps", error = "rate limited by ntfy (HTTP 429), next read in 120s (showing cached posts)")
        assertTrue(texts().any { it.contains("HTTP 429") && it.contains("cached") })
        assertTrue(AlertsTags.row("app:cloud-c3") in tags())
    }

    @Test fun theBakedCatalogueListsEveryChannelAndSaysItHasNoTopics() {
        val cat = Json.parseToJsonElement(File(dir, "data/alert_channels.json").readText()) as JsonObject
        val baked = Alerts.parseBaked(cat, "the channel list has not been read yet")
        show("infra", baked, AlertsFeed.Cache(), error = baked.why)
        val rows = tags().filter { it.startsWith("alerts_row:") }.size
        assertEquals(Alerts.inSection(baked, "infra").size, rows)
        assertTrue(texts().any { it.contains("not read yet") })
        shot("alerts-infra-baked.png")
    }

    @Test fun obsvParityNoPageOfTheBaselineIsLost() {
        val before = Json.parseToJsonElement(File(dir, "test/fixtures/obsv-2119-before.json").readText()) as JsonObject
        val build = Json.parseToJsonElement(File(dir, "build.json").readText()) as JsonObject
        val ops = ((build["ui"] as JsonObject)["sections"] as JsonArray).map { it as JsonObject }.first { (it["id"] as JsonPrimitive).contentOrNull == "ops" }
        fun walk(ps: JsonArray?, out: MutableMap<String, String>): Map<String, String> {
            ps.orEmpty().map { it as JsonObject }.forEach { p -> out[(p["id"] as JsonPrimitive).content] = (p["label"] as JsonPrimitive).content; walk(p["pages"] as? JsonArray, out) }
            return out
        }
        val now = walk(ops["pages"] as JsonArray, mutableMapOf())
        val renamed = emptyMap<String, String>()
        // the four moved pages took their new parent's prefix (the shell guard); the old ids are ui.aliases, the labels are unchanged
        val movedIds = mapOf("obs_stack" to "alerts_infra", "obs_alerts" to "alerts_infra", "obs_notify" to "alerts_infra")
        val lost = (before["pages"] as JsonArray).map { it as JsonObject }.filter { val id = (it["id"] as JsonPrimitive).content; now[movedIds[id] ?: id] != (renamed[id] ?: (it["label"] as JsonPrimitive).content) }
        // #2152 Observability, Alerts and Notify were removed by the owner's order; their data is reachable (ui.aliases -> Channels Infra, map in ticket #2152)
        val removedByOrder = setOf("Observability", "Alerts", "Notify")
        // #2155 Health was redesigned by order into Summary | Infra | Services | Containers | Engines: Uptime, Tests, the old Health (Probes) and Metrics are deleted pages whose ids are ui.aliases to one of the five
        val redesigned2155 = setOf("ops_health_uptime", "ops_health_tests", "ops_health_health", "obs_metrics")
        assertTrue("Obsv pages lost or renamed: $lost", lost.filter { (it["id"] as JsonPrimitive).content !in redesigned2155 && (it["label"] as JsonPrimitive).content !in removedByOrder }.isEmpty())
        val aliases = (((build["ui"] as JsonObject)["aliases"] as JsonObject)["pages"] as JsonObject)
        redesigned2155.forEach { id -> assertTrue("$id resolves to a Health sub-page", (aliases[id] as? JsonPrimitive)?.content.orEmpty().startsWith("ops/ops_health_")) }
        // the Logs pages MOVED, none removed: Metrics under Health, Observability (ntfy centre), Alerts and Notify under Alerts
        fun parentOf(id: String): String? = (ops["pages"] as JsonArray).map { it as JsonObject }.flatMap { g -> ((g["pages"] as? JsonArray).orEmpty()).map { (g["id"] as JsonPrimitive).content to (it as JsonObject) } }
            .firstOrNull { (it.second["id"] as JsonPrimitive).content == id }?.first
        assertEquals(listOf("ops_health_summary", "ops_health_infra", "ops_health_network", "ops_health_stores", "ops_health_webs", "ops_health_apps", "ops_health_containers", "ops_health_sec", "ops_health_engines", "ops_health_apps_proj", "ops_health_apps_host"), now.keys.filter { parentOf(it) == "ops_health" })
        listOf("alerts_stack", "alerts_alerts", "alerts_notify").forEach { assertEquals(it, null, parentOf(it)) }
        assertEquals("Logs keeps its own page and Logcat Fleet (#2209)", listOf("obs_logs", "obs_logcat"), now.keys.filter { parentOf(it) == "obs" })
        assertEquals(listOf("alerts", "alerts_apps", "alerts_websites", "alerts_infra", "alerts_network", "alerts_stores", "alerts_obsv"), now.keys.filter { it.startsWith("alerts") })
    }
}
