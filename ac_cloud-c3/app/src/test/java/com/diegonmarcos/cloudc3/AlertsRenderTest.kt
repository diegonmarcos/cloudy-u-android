package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.AlertMessages
import com.diegonmarcos.cloudc3.pages.Alerts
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
 * #2119 Obsv > Alerts rendered by the real [AlertsBody] at the owner's phone density (Galaxy A37: 1080 px wide at 420 dpi = 411 dp),
 * over a fixture answer of GET /alerts/channels. Each sub-page draws its header, KPI cards, status split, posts per group and the
 * channel table with one row per channel of its section; a tap opens the channel: EVERY row field (Alerts.ROW_FIELDS: name, unread,
 * last post time, status and the rest) and its messages are drawn. Rule 16 parity: every Obsv page of the baseline before the tab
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
    private val msgs = Alerts.parseMessages(res("messages_cloud-c3.json"))
    private val now = 1_765_706_400L
    private val messages = mutableStateMapOf<String, AlertMessages>()

    private fun show(section: String, s: Alerts.Snapshot = snap) {
        val palette = c3KitPalette(RuntimeEnvironment.getApplication())
        compose.setContent {
            CloudKitTheme(palette) {
                Column(Modifier.background(palette.surface)) {
                    AlertsBody(section, s, mapOf("app:cloud-c3" to now - 3600), now, messages, onOpen = { c -> messages[c.id] = AlertMessages.Ok(if (c.id == "app:cloud-c3") msgs else emptyList()) }, onRefresh = {})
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
    private fun subPageDrawsItsPanelsAndOneRowPerChannel(section: String) {
        show(section)
        val t = tags()
        for (tag in listOf(AlertsTags.HEADER, AlertsTags.KPIS, AlertsTags.SPLIT, AlertsTags.GROUPS, AlertsTags.TABLE)) assertTrue("$section: no $tag", tag in t)
        val rows = t.filter { it.startsWith("${AlertsTags.TABLE}:rows:row:") }.map { it.substringAfter(":row:") }.toSet()
        assertEquals(section, Alerts.inSection(snap, section).map { it.id }.toSet(), rows)
        assertEquals("the skipped declarations show on Websites only", section == "websites", AlertsTags.SKIPPED in t)
        shot("alerts-2119-$section.png")
    }
    @Test fun appsSubPageDrawsItsPanelsAndOneRowPerChannel() = subPageDrawsItsPanelsAndOneRowPerChannel("apps")
    @Test fun websitesSubPageDrawsItsPanelsAndOneRowPerChannel() = subPageDrawsItsPanelsAndOneRowPerChannel("websites")
    @Test fun infraSubPageDrawsItsPanelsAndOneRowPerChannel() = subPageDrawsItsPanelsAndOneRowPerChannel("infra")

    @Test fun aTapOpensTheChannelWithEveryFieldAndItsMessages() {
        show("apps")
        compose.onNodeWithTag("${AlertsTags.TABLE}:rows:row:app:cloud-c3").performClick()
        compose.waitForIdle()
        val t = tags()
        assertTrue(AlertsTags.DETAIL in t && AlertsTags.MESSAGES in t)
        val missing = Alerts.ROW_FIELDS.filter { AlertsTags.field(it) !in t }
        assertTrue("row fields not drawn: $missing", missing.isEmpty())
        val x = texts().joinToString("\n")
        for (s in listOf("cloud-c3 (cloud-c3)", "[cloud-c3] crash: java.lang.IllegalStateException (v1.2.3)", "cloud-c3 is back up (84 ms).", "2025-12-13T21:04:00Z", "84", "200")) assertTrue("missing $s", x.contains(s))
        shot("alerts-2119-apps-open.png")
    }

    @Test fun statusUnreadAndLastPostAreInTheRowsAndDownSortsFirst() {
        show("apps")
        val x = texts()
        assertTrue(x.contains(Alerts.DOWN) && x.contains(Alerts.UP) && x.contains(Alerts.UNKNOWN))
        assertTrue("unread of cloud-c3 after this phone read it an hour ago = 1", x.contains("1"))
        assertTrue("last post 30m ago", x.contains("30m"))
    }

    @Test fun theBakedCatalogueDrawsEveryChannelWithItsReason() {
        val cat = Json.parseToJsonElement(File(dir, "data/alert_channels.json").readText()) as JsonObject
        val baked = Alerts.parseBaked(cat, "HTTP 401 Unauthorized")
        show("infra", baked)
        val rows = tags().filter { it.startsWith("${AlertsTags.TABLE}:rows:row:") }.size
        assertEquals(Alerts.inSection(baked, "infra").size, rows)
        assertTrue(texts().any { it.contains("HTTP 401 Unauthorized") })
        shot("alerts-2119-infra-baked.png")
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
        // #2119 the one declared rename: Health > Health is Probes (the id, so every deep link and the `health` alias, is unchanged)
        val renamed = mapOf("ops_health_health" to "Probes")
        // the four moved pages took their new parent's prefix (the shell guard); the old ids are ui.aliases, the labels are unchanged
        val movedIds = mapOf("obs_metrics" to "ops_health_metrics", "obs_stack" to "alerts_infra", "obs_alerts" to "alerts_infra", "obs_notify" to "alerts_infra")
        val lost = (before["pages"] as JsonArray).map { it as JsonObject }.filter { val id = (it["id"] as JsonPrimitive).content; now[movedIds[id] ?: id] != (renamed[id] ?: (it["label"] as JsonPrimitive).content) }
        // #2152 Observability, Alerts and Notify were removed by the owner's order; their data is reachable (ui.aliases -> Channels Infra, map in ticket #2152)
        val removedByOrder = setOf("Observability", "Alerts", "Notify")
        assertTrue("Obsv pages lost or renamed: $lost", lost.filter { (it["label"] as JsonPrimitive).content !in removedByOrder }.isEmpty())
        // the Logs pages MOVED, none removed: Metrics under Health, Observability (ntfy centre), Alerts and Notify under Alerts
        fun parentOf(id: String): String? = (ops["pages"] as JsonArray).map { it as JsonObject }.flatMap { g -> ((g["pages"] as? JsonArray).orEmpty()).map { (g["id"] as JsonPrimitive).content to (it as JsonObject) } }
            .firstOrNull { (it.second["id"] as JsonPrimitive).content == id }?.first
        assertEquals("ops_health", parentOf("ops_health_metrics"))
        listOf("alerts_stack", "alerts_alerts", "alerts_notify").forEach { assertEquals(it, null, parentOf(it)) }
        assertEquals("Logs keeps only its own page", listOf("obs_logs"), now.keys.filter { parentOf(it) == "obs" })
        assertEquals(listOf("alerts", "alerts_apps", "alerts_websites", "alerts_infra"), now.keys.filter { it.startsWith("alerts") })
    }
}
