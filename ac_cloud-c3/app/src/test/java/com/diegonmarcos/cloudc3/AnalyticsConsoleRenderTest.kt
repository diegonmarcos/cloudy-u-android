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
import com.diegonmarcos.cloudc3.pages.Analytics
import com.diegonmarcos.cloudc3.pages.AnalyticsConsole
import com.diegonmarcos.cloudc3.pages.AnalyticsConsoleBody
import com.diegonmarcos.cloudc3.pages.AnalyticsConsoleState
import com.diegonmarcos.cloudc3.pages.AnalyticsTags
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import java.io.File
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
 * #2105 the Analytics console rendered by the real [AnalyticsConsoleBody] over the repository's declarations and fixture reads, at the
 * owner's phone density (Galaxy A37: 1080 px wide at 420 dpi = 411 dp). Rule 16 FIELD PARITY with the #2047 page: every section, KPI
 * tool and field, breakdown, control and the All sites table of the old Matomo and Umami sub-pages is drawn by some view of the console
 * (proven red by a view that drops Cities). Screenshots of Overview and of one table view are written to app/build/c3-1983/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h2600dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnalyticsConsoleRenderTest {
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

    private val decl = AnalyticsFixtures.decl
    private val endpoints = listOf(Analytics.Endpoint("http://<routes.json private_url>/mcp", false, "mesh"), Analytics.Endpoint("https://<routes.json public_url>/mcp", true, "public"))

    private fun show(st: AnalyticsConsoleState, console: AnalyticsConsole.Decl = AnalyticsFixtures.console) {
        val palette = c3KitPalette(RuntimeEnvironment.getApplication())
        compose.setContent {
            CloudKitTheme(palette) { Column(Modifier.background(palette.surface)) { AnalyticsConsoleBody(decl, console, endpoints, st, AnalyticsFixtures.window) } }
        }
        compose.waitForIdle()
    }

    private fun tags(): Set<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true)
        .fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }.toSet()
    private fun texts(): List<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes().flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }

    /** Every tag and text the console draws over all its views (and the custom range, which only shows when picked). */
    private fun sweep(st: AnalyticsConsoleState, console: AnalyticsConsole.Decl): Pair<Set<String>, List<String>> {
        show(st, console)
        val t = mutableSetOf<String>(); val x = mutableListOf<String>()
        console.views.forEach { v ->
            compose.runOnIdle { st.view = v.id }
            compose.waitForIdle()
            t += tags(); x += texts()
        }
        compose.runOnIdle { st.range = "custom" }
        compose.waitForIdle()
        t += tags()
        return t to x
    }

    /** The #2047 page's sections (the phone list included) that the console does not draw for [source]; empty = parity. */
    private fun missing(source: String, tags: Set<String>, texts: List<String>): List<String> {
        val src = decl.source(source)!!
        val bad = mutableListOf<String>()
        fun tag(t: String, why: String) { if (t !in tags) bad += why }
        fun prefix(t: String, why: String) { if (tags.none { it.startsWith(t) }) bad += why }
        fun text(t: String) { if (texts.none { it.contains(t) }) bad += "text '$t'" }
        // controls
        tag(AnalyticsTags.ROUTE, "route chip"); tag(AnalyticsTags.COMPARE, "compare"); tag(AnalyticsTags.REFRESH, "refresh"); tag(AnalyticsTags.AUTO_REFRESH, "auto-refresh")
        tag(AnalyticsTags.CUSTOM_FROM, "custom from"); tag(AnalyticsTags.CUSTOM_TO, "custom to")
        decl.ranges.forEach { tag(AnalyticsTags.range(it.id), "range ${it.id}") }
        decl.periods.forEach { tag(AnalyticsTags.period(it.id), "period ${it.id}") }
        AnalyticsFixtures.console.sources.forEach { tag(AnalyticsTags.source(it.id), "source ${it.id}") }
        prefix("analytics_site_", "site selector")
        // sections
        tag(AnalyticsTags.REALTIME, "real-time"); tag(AnalyticsTags.SERIES, "page views over time"); prefix(AnalyticsTags.OVERVIEW, "all sites")
        src.kpis.forEach { k -> prefix(AnalyticsTags.kpi(k.tool), "kpi ${k.tool} ${k.method}"); k.fields.forEach { f -> tag("analytics_field_${k.tool}${k.method}_${f.key}", "field ${k.tool} ${f.key}") } }
        src.breakdowns.forEach { tag(AnalyticsTags.breakdown(it.id), "breakdown ${it.id}") }
        src.notServed.forEach { tag(AnalyticsTags.notServed(it.id), "not served ${it.id}") }
        // the phone's list of sections (2026-12-13, A37), by their titles, and the site table's columns
        if (source == "umami") listOf("Summary", "Real-time (last 30 min)", "Page views over time", "Top pages", "Referrers", "Countries", "Devices", "Browsers", "Operating systems",
            "Events", "Entry pages", "Exit pages", "Cities", "Campaigns", "Goals", "UTM sources", "UTM media", "UTM contents", "UTM terms", "Top page titles", "Query parameters",
            "Channels", "All sites", "Page views", "Unique visitors", "Visits", "Bounces", "Today", "Yesterday", "Last 7 days", "Last 30 days", "This month", "This year", "Custom",
            "Range", "Day", "Week", "Month", "Year", "Compare with the previous period", "Refresh").forEach(::text)
        return bad
    }

    @Test fun `field parity - every section of the #2047 Matomo page is in the console`() {
        val (t, x) = sweep(AnalyticsFixtures.state("matomo", "overview"), AnalyticsFixtures.console)
        assertEquals(emptyList<String>(), missing("matomo", t, x))
    }

    @Test fun `field parity - every section of the #2047 Umami page and the phone's list is in the console`() {
        val (t, x) = sweep(AnalyticsFixtures.state("umami", "overview"), AnalyticsFixtures.console)
        assertEquals(emptyList<String>(), missing("umami", t, x))
    }

    @Test fun `field parity - Both merged draws every section of both sources`() {
        val (t, x) = sweep(AnalyticsFixtures.state("both", "overview"), AnalyticsFixtures.console)
        assertEquals(emptyList<String>(), missing("matomo", t, x) + missing("umami", t, x))
        assertTrue(AnalyticsTags.SOURCE_SPLIT in t)
    }

    @Test fun `the parity check goes red when a view drops a section`() {
        val c = AnalyticsFixtures.console
        val cut = c.copy(views = c.views.map { v -> v.copy(sections = v.sections - "cities") })
        val (t, x) = sweep(AnalyticsFixtures.state("umami", "overview"), cut)
        assertTrue(missing("umami", t, x).contains("breakdown cities"))
    }

    private fun save(name: String) = runCatching {
        val out = File(FleetFixtures.moduleDir(), "app/build/c3-1983").apply { mkdirs() }
        java.io.FileOutputStream(File(out, name)).use { compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `A37 screenshot - Overview, both sources merged`() {
        show(AnalyticsFixtures.state("both", "overview"))
        AnalyticsFixtures.console.kpis.forEach { compose.onNodeWithTag(AnalyticsTags.headline(it.id), useUnmergedTree = true).assertExists() }
        compose.onNodeWithTag(AnalyticsTags.SERIES, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(AnalyticsTags.SOURCE_SPLIT, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(AnalyticsTags.ROUTE, useUnmergedTree = true).assertExists()
        save("c3-2105-analytics-overview-a37.png")
    }

    @Test fun `A37 screenshot - Content tables, sortable and searchable with a drilled page`() {
        val st = AnalyticsFixtures.state("both", "content")
        show(st)
        compose.onNodeWithTag("analytics_table_pages:search", useUnmergedTree = true).assertDoesNotExist()  // 5 rows: no search field under 7
        compose.onNodeWithTag("analytics_table_pages:sort:count", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("analytics_table_pages:row:/blog/fleet", useUnmergedTree = true).assertExists()
        save("c3-2105-analytics-content-a37.png")
    }

    @Test fun `each panel states the real cause and offers a retry`() {
        val st = AnalyticsFixtures.state("umami", "overview", why = "upstream HTTP 401: HTTP 401")
        st.reports["umami"] = st.reports["umami"]!!.copy(via = "public")
        show(st)
        compose.onNodeWithTag("${AnalyticsTags.panel("kpis")}:error", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("${AnalyticsTags.panel("kpis")}:retry", useUnmergedTree = true).assertExists()
        assertTrue(texts().any { it.contains("HTTP 401") })
        // the chip names the route that answered (public), never "-"
        assertTrue(texts().any { it.contains("public") })
        val before = st.refresh
        compose.onNodeWithTag("${AnalyticsTags.panel("kpis")}:retry", useUnmergedTree = true).performClick()
        compose.runOnIdle { assertEquals(before + 1, st.refresh) }
        save("c3-2105-analytics-error-a37.png")
    }
}
