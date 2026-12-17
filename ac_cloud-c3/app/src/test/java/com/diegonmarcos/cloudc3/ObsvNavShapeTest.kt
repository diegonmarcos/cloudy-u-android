package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.HEALTH_VIEWS
import com.diegonmarcos.cloudc3.pages.XrayModel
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
 * #2152 nav shape of Obsv > Health (and the Alerts reader: three declared channel pages, channel and post as declared detail views behind Back): every level of it (Checks > Summary | All checks | Lights | ..., Tests > Declared | Engines | ...) is a DECLARED page drawn by the shared top nav
 * (libs:bottomnav through PagedFragment); the Health, X-ray, Probes and Alerts sources hold no tab row of their own. Each rule is proven red by a planted mutation of the real text.
 */
class ObsvNavShapeTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val pagesDir get() = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages")
    private val sources get() = listOf("HealthScreens.kt", "HealthFragments.kt", "HealthReport.kt", "XrayScreens.kt", "ProbesScreens.kt", "Alerts.kt", "AlertsScreens.kt", "EnginesScreens.kt").map { File(pagesDir, it) }

    private val forbidden = listOf(
        "TabRow" to Regex("""\b(Scrollable|Primary|Secondary)?TabRow\b"""), "TabLayout" to Regex("""\bTabLayout\b"""), "ViewerSwitch" to Regex("""\bViewerSwitch\("""),
        "local Tab composable" to Regex("""fun\s+\w*Tab\w*\s*\(.*onClick"""),
        "view chips" to Regex("""(VIEWS|HOST_TABS|TABS|HEALTH_TABS|XRAY_TABS|views|tabs)\.forEach\s*\{[^}]*Chip\("""),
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
    fun `every view of Checks and Tests is a declared nested page, dispatched`() {
        val health = kids(ops()).first { it["id"]!!.jsonPrimitive.content == "ops_health" }
        val checks = kids(health).first { it["id"]!!.jsonPrimitive.content == "ops_health_checks" }
        val tests = kids(health).first { it["id"]!!.jsonPrimitive.content == "ops_health_tests" }
        assertEquals(HEALTH_VIEWS.map { "ops_health_checks_$it" }, ids(checks))
        assertEquals(XrayModel.TABS.map { "ops_health_tests_${it.first}" }, ids(tests))
        val dispatch = File(pagesDir, "TabFragments.kt").readText().substringAfter("class OpsFragment").substringBefore("\n}\n")
        assertTrue("Checks views are dispatched by parent", dispatch.contains("\"ops_health_checks\"") && dispatch.contains("HEALTH_VIEWS"))
        for (v in XrayModel.TABS.map { it.first }) assertTrue("Tests view $v is dispatched", dispatch.contains("\"$v\""))
    }

    @Test
    fun `Obsv Alerts is the three declared channel pages and its channel and post views are declared detail views behind Back, not a tab or chip row`() {
        val alerts = kids(ops()).first { it["id"]!!.jsonPrimitive.content == "alerts" }
        assertEquals(listOf("alerts_apps", "alerts_websites", "alerts_infra"), ids(alerts))
        assertEquals(listOf("channels", "channel", "post"), (alerts["views"] as JsonArray).map { it.jsonObject["id"]!!.jsonPrimitive.content })
        val src = blank(File(pagesDir, "AlertsScreens.kt").readText())
        assertTrue("the detail views go Back through the activity back handling", src.contains("BackHandler") && src.contains("AlertsView.channel(") && src.contains("AlertsView.post("))
        assertEquals(emptyList<String>(), offenders(src))
        assertTrue("no chip or segmented row", !Regex("""\b(Chip|FilterChip|AssistChip|InputChip|SuggestionChip|SegmentedButton|SingleChoiceSegmentedButtonRow)\(""").containsMatchIn(src))
        val dispatch = File(pagesDir, "TabFragments.kt").readText().substringAfter("class OpsFragment").substringBefore("\n}\n")
        for (v in listOf("apps", "websites", "infra")) assertTrue("Channels $v is dispatched", dispatch.contains("\"$v\" -> alertsPage(leafId)"))
    }

    @Test
    fun `mutation - a chip row of views planted in the Alerts reader is caught`() {
        val real = File(pagesDir, "AlertsScreens.kt").readText()
        assertEquals(emptyList<String>(), offenders(real))
        assertEquals(listOf("view chips"), offenders(real + "\nval c = { views.forEach { v -> Chip(v) {} } }"))
        assertEquals(listOf("TabRow"), offenders(real + "\nval x = { TabRow(selectedTabIndex = 0) {} }"))
    }

    @Test
    fun `mutation - a tab row, a view switch, a local Tab, a state-held tab or a row of view chips planted in a Health source is caught`() {
        val real = File(pagesDir, "HealthScreens.kt").readText()
        assertEquals(emptyList<String>(), offenders(real))
        assertEquals(listOf("TabRow"), offenders(real + "\nval x = { TabRow(selectedTabIndex = 0) {} }"))
        assertEquals(listOf("TabLayout"), offenders(real + "\nval t = TabLayout(ctx)"))
        assertEquals(listOf("ViewerSwitch"), offenders(real + "\nval v = { ViewerSwitch(\"p\", listOf(\"a\"), \"a\") {} }"))
        assertEquals(listOf("view chips"), offenders(real + "\nval c = { HEALTH_TABS.forEach { (id, l) -> HChip(id, l, true) {} } }"))
        assertEquals(listOf("tab state"), offenders(real + "\nval s = { var tab by remember { mutableStateOf(\"a\") } }"))
    }
}
