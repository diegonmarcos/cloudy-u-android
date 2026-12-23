package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.HealthBoard
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2155 nav shape of Obsv > Health: its five sub-pages (Summary | Infra | Services | Containers | Engines) are DECLARED pages drawn by the shared top nav
 * (libs:bottomnav through PagedFragment), in that order and nothing nested under them; the Health and Alerts sources hold no tab row and no row of
 * page chips of their own (the header's counts are a state FILTER, not navigation). #2152 the Alerts reader: three declared channel pages, channel and
 * post as declared detail views behind Back. Each rule is proven red by a planted mutation of the real text.
 */
class ObsvNavShapeTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val pagesDir get() = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages")
    private val sources get() = listOf("HealthPages.kt", "HealthBoard.kt", "HealthStore.kt", "Alerts.kt", "AlertsScreens.kt").map { File(pagesDir, it).src() }

    private val forbidden = listOf(
        "TabRow" to Regex("""\b(Scrollable|Primary|Secondary)?TabRow\b"""), "TabLayout" to Regex("""\bTabLayout\b"""), "ViewerSwitch" to Regex("""\bViewerSwitch\("""),
        "local Tab composable" to Regex("""fun\s+\w*Tab\w*\s*\(.*onClick"""),
        "view chips" to Regex("""(VIEWS|HOST_TABS|TABS|HEALTH_TABS|XRAY_TABS|PAGES|AREAS|views|tabs|pages)\.forEach\s*\{[^}]*(Chip|Pill)\("""),
        "tab state" to Regex("""var\s+tab\s+by\s+remember"""),
    )
    private fun blank(src: String) = src.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\n]*"), "")
    private fun offenders(src: String): List<String> = forbidden.filter { (_, rx) -> rx.containsMatchIn(blank(src)) }.map { it.first }

    @Test
    fun `the Obsv sources draw no tab row of their own`() {
        for (f in sources) { assertTrue("${f.name} exists", f.isFile); assertEquals(f.name, emptyList<String>(), offenders(f.readText())) }
    }

    private fun ops(): JsonObject {
        val ui = Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
        return ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "ops" }
    }
    private fun kids(o: JsonObject) = (o["pages"] as? JsonArray).orEmpty().map { it.jsonObject }
    private fun ids(o: JsonObject) = kids(o).map { it["id"]!!.jsonPrimitive.content }

    @Test
    fun `Health is exactly Summary, Infra, Network, Stores, Webs, Apps, Containers, Sec, Engines - declared in that order, only Infra and Network nest their views, each dispatched`() {
        val health = kids(ops()).first { it["id"]!!.jsonPrimitive.content == HealthBoard.PARENT }
        assertEquals(listOf("ops_health_summary", "ops_health_infra", "ops_health_network", "ops_health_stores", "ops_health_webs", "ops_health_apps", "ops_health_containers", "ops_health_sec", "ops_health_engines", "ops_health_apps_proj", "ops_health_apps_host"), ids(health))   // #2219 + Apps by Proj | Apps by Host (AppsFragment)
        assertEquals(HealthBoard.PAGES.map { HealthBoard.pageId(it) }, ids(health).filter { !it.startsWith("ops_health_apps_") })
        assertEquals(listOf("Summary", "Infra", "Network", "Stores", "Webs", "Apps", "Containers", "Sec", "Engines", "Apps by Proj", "Apps by Host"), kids(health).map { it["label"]!!.jsonPrimitive.content })
        assertEquals(HealthBoard.PAGES.map { HealthBoard.label(it) }, kids(health).map { it["label"]!!.jsonPrimitive.content }.dropLast(2))
        // #2248 only Infra and Network have second-row views, exactly these; nothing else nests
        assertEquals(mapOf("ops_health_infra" to listOf("overview", "host", "consumers", "profiler").map { "ops_health_infra_$it" }, "ops_health_network" to listOf("topology", "paths", "layers", "profiler").map { "ops_health_network_$it" }),
            kids(health).filter { kids(it).isNotEmpty() }.associate { it["id"]!!.jsonPrimitive.content to ids(it) })
        val dispatch = File(pagesDir, "TabFragments.kt").src().readText().substringAfter("class OpsFragment").substringBefore("\n}\n")
        for (v in HealthBoard.PAGES) assertTrue("Health > $v is dispatched to the Health page", Regex("\"$v\" -> .*HealthPageFragment\\.newInstance\\(HealthBoard\\.${v.uppercase()}\\)").containsMatchIn(dispatch))
    }

    @Test
    fun `the old Health page ids resolve to one of the nine`() {
        val aliases = Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject["aliases"]!!.jsonObject["pages"]!!.jsonObject
        val now = HealthBoard.PAGES.map { "ops/" + HealthBoard.pageId(it) }
        val old = listOf("health", "ops_health_checks", "ops_health_checks_summary", "ops_health_checks_table", "ops_health_checks_lights", "ops_health_checks_containers", "ops_health_checks_vms",
            "ops_health_checks_mesh", "ops_health_checks_more", "ops_health_checks_profile", "ops_health_checks_cause", "ops_health_uptime", "ops_health_health", "ops_health_tests",
            "ops_health_tests_declared", "ops_health_tests_engines", "ops_health_tests_full", "ops_health_tests_vms", "ops_health_tests_services", "ops_health_tests_suites", "ops_health_metrics",
            "obs_metrics", "ops_health_probe_url", "ops_health_probe_ip", "ops_health_probe_svc", "ops_health_probe_api")
        for (id in old) assertTrue("$id resolves to a Health sub-page, got ${aliases[id]}", aliases[id]?.jsonPrimitive?.content in now)
        assertEquals("ops/ops_health_summary", aliases["health"]!!.jsonPrimitive.content)
        assertEquals("ops/ops_health_engines", aliases["ops_health_tests"]!!.jsonPrimitive.content)
        assertEquals("ops/ops_health_infra", aliases["ops_health_uptime"]!!.jsonPrimitive.content)
    }

    @Test
    fun `Obsv Alerts is the three declared channel pages and its channel and post views are declared detail views behind Back, not a tab or chip row`() {
        val alerts = kids(ops()).first { it["id"]!!.jsonPrimitive.content == "alerts" }
        assertEquals(listOf("alerts_apps", "alerts_websites", "alerts_infra", "alerts_network", "alerts_stores", "alerts_obsv"), ids(alerts))
        assertEquals(listOf("channels", "channel", "post"), (alerts["views"] as JsonArray).map { it.jsonObject["id"]!!.jsonPrimitive.content })
        val src = blank(File(pagesDir, "AlertsScreens.kt").src().readText())
        assertTrue("the detail views go Back through the activity back handling", src.contains("BackHandler") && src.contains("AlertsView.channel(") && src.contains("AlertsView.post("))
        assertEquals(emptyList<String>(), offenders(src))
        assertTrue("no chip or segmented row", !Regex("""\b(Chip|FilterChip|AssistChip|InputChip|SuggestionChip|SegmentedButton|SingleChoiceSegmentedButtonRow)\(""").containsMatchIn(src))
        val dispatch = File(pagesDir, "TabFragments.kt").src().readText().substringAfter("class OpsFragment").substringBefore("\n}\n")
        // #2155 Health > Infra shares the view name with Channels Infra: that arm picks by parent and still ends in alertsPage(leafId)
        for (v in listOf("apps", "websites", "infra", "network", "stores", "obsv")) assertTrue("Channels $v is dispatched", Regex("\"$v\" -> (if \\(parentId == HealthBoard\\.PARENT\\) \\S+ else )?alertsPage\\(leafId\\)(   //[^\n]*)?\n").containsMatchIn(dispatch))
    }

    @Test
    fun `mutation - a chip row of views planted in the Alerts reader is caught`() {
        val real = File(pagesDir, "AlertsScreens.kt").src().readText()
        assertEquals(emptyList<String>(), offenders(real))
        assertEquals(listOf("view chips"), offenders(real + "\nval c = { views.forEach { v -> Chip(v) {} } }"))
        assertEquals(listOf("TabRow"), offenders(real + "\nval x = { TabRow(selectedTabIndex = 0) {} }"))
    }

    @Test
    fun `mutation - a tab row, a view switch, a local Tab, a state-held tab or a row of view chips planted in a Health source is caught`() {
        val real = File(pagesDir, "HealthPages.kt").src().readText()
        assertEquals(emptyList<String>(), offenders(real))
        assertEquals(listOf("TabRow"), offenders(real + "\nval x = { TabRow(selectedTabIndex = 0) {} }"))
        assertEquals(listOf("TabLayout"), offenders(real + "\nval t = TabLayout(ctx)"))
        assertEquals(listOf("ViewerSwitch"), offenders(real + "\nval v = { ViewerSwitch(\"p\", listOf(\"a\"), \"a\") {} }"))
        assertEquals(listOf("view chips"), offenders(real + "\nval c = { HEALTH_TABS.forEach { (id, l) -> HChip(id, l, true) {} } }"))
        assertEquals(listOf("view chips"), offenders(real + "\nval c = { HealthBoard.PAGES.forEach { p -> StatePill(p, true, p) { open(p) } } }"))
        assertEquals(listOf("tab state"), offenders(real + "\nval s = { var tab by remember { mutableStateOf(\"a\") } }"))
    }
}
