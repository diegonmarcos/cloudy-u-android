package com.diegonmarcos.cloudc3

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2168 nav shape of Stores: two rows (Workflows | Releases | Deployments, then the pages of the group) declared in build.json with nav_mode horizontal_two_rows and drawn by the shared nav
 * (libs:ui-nav-bars through PagedFragment, as Cloud C3 Network); the Stores page sources hold no tab row or chip row of their own. Each rule is proven red by a planted mutation of the real source text.
 */
class StoresNavShapeTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val pagesDir get() = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages")
    private val factorySources get() = pagesDir.sources().filter { f -> (f.name.startsWith("Stores") || f.name == "ShipPages.kt") && f.name.endsWith(".kt") }

    /** What a hand-rolled tab or view-switch row looks like in a factory source: a Compose or View tab widget, the viewer switch, a local Tab composable, or a list of view ids drawn as chips. */
    private val forbidden = listOf(
        "TabRow" to Regex("""\b(Scrollable|Primary|Secondary)?TabRow\b"""), "TabLayout" to Regex("""\bTabLayout\b"""), "ViewerSwitch" to Regex("""\bViewerSwitch\("""),
        "local Tab composable" to Regex("""fun\s+\w*Tab\w*\s*\(.*onClick"""), "view chips" to Regex("""(VIEWS|HOST_TABS|views|tabs)\.forEach\s*\{[^}]*Chip\("""),
    )
    private fun blank(src: String) = src.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\n]*"), "")
    private fun offenders(src: String): List<String> = forbidden.filter { (_, rx) -> rx.containsMatchIn(blank(src)) }.map { it.first }

    @Test
    fun `the Stores page sources draw no tab row of their own`() {
        assertTrue("there are Stores page sources", factorySources.size >= 5)
        for (f in factorySources) assertEquals(f.name, emptyList<String>(), offenders(f.readText()))
    }

    @Test
    fun `Stores is two rows Workflows, Releases, Deployments over its flat pages, every page dispatched`() {
        val ui = Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
        val stores = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "stores" }
        assertEquals("horizontal_two_rows", stores["nav_mode"]!!.jsonPrimitive.content)
        val groups = stores["groups"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("RoadMaps", "Tickets", "Agents", "Pipeline", "Releases", "Deploys"), groups.map { it["label"]!!.jsonPrimitive.content })
        fun gp(o: JsonObject) = o["pages"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("stores_roadmap_items", "stores_roadmap_project", "stores_roadmap_repo", "stores_roadmap_category", "stores_roadmap_family", "stores_roadmap_scope", "stores_roadmap_priority", "stores_roadmap_timeline"), gp(groups[0]))
        assertEquals(listOf("stores_tickets_summary", "stores_tickets_hold", "stores_tickets_backlog", "stores_tickets_history"), gp(groups[1]))
        assertEquals(listOf("stores_agents_active", "stores_agents_idle", "stores_agents_history"), gp(groups[2]))
        assertEquals(listOf("stores_commits", "stores_workflows", "stores_queues", "stores_builds"), gp(groups[3]))
        assertEquals(listOf("stores_releases", "stores_images", "stores_bin"), gp(groups[4]))
        assertEquals(listOf("stores_deploy_actions", "stores_deployments", "stores_js", "stores_wasm", "stores_bin_apk", "stores_bin_deb"), gp(groups[5]))
        val flat = stores["pages"]!!.jsonArray.map { it.jsonObject }
        // #2509 the flat list starts with Tickets (its first page is where Stores opens), RoadMaps is the row above it
        assertEquals((listOf(groups[1], groups[0]) + groups.drop(2)).flatMap { gp(it) }, flat.map { it["id"]!!.jsonPrimitive.content })
        assertEquals(listOf("Summary", "On Hold", "Backlog", "History", "Items", "By project", "By repo", "By category", "By family", "By scope", "By priority", "Timeline", "Active", "Idle", "History", "Commits", "Actions", "Queue", "Builds", "All", "Images", "Bin", "Actions", "Containers", "Webapps-Js", "Webapps-Wasm", "Bin-Apk", "Bin-Deb"), flat.map { it["label"]!!.jsonPrimitive.content })
        assertTrue("no page nests pages: the groups are the rows", flat.all { it["pages"] == null })
        val dispatch = File(pagesDir, "TabFragments.kt").src().readText().substringAfter("class StoresFragment").substringBefore("\n}\n")
        for (leaf in flat.map { it["id"]!!.jsonPrimitive.content }) assertTrue("$leaf is dispatched", dispatch.contains("\"$leaf\""))
        assertTrue("StoresFragment draws the declared groups", dispatch.contains("override fun section()"))
    }

    @Test
    fun `mutation - a tab row, a view switch, a local Tab or a row of view chips planted in a factory source is caught`() {
        val real = factorySources.first { it.name == "StoresScreens.kt" }.readText()
        assertEquals(emptyList<String>(), offenders(real))
        assertEquals(listOf("TabRow"), offenders(real + "\nval x = { TabRow(selectedTabIndex = 0) {} }"))
        assertEquals(listOf("TabLayout"), offenders(real + "\nval t = TabLayout(ctx)"))
        assertEquals(listOf("ViewerSwitch"), offenders(real + "\nval v = { ViewerSwitch(\"p\", listOf(\"a\"), \"a\") {} }"))
        assertEquals(listOf("local Tab composable"), offenders(real + "\n@Composable private fun ViewTab(label: String, onClick: () -> Unit) {}"))
        assertEquals(listOf("view chips"), offenders(real + "\nval r = { VIEWS.forEach { v -> Chip(v, false, \"t\") {} } }"))
        assertEquals("a commented-out row is not drawn", emptyList<String>(), offenders(real + "\n// TabRow(selectedTabIndex = 0)"))
    }
}
