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
 * #2151 nav shape of Stores, after Cloud Store (Releases | Workflow | Drive): three declared top pages with nested sub-pages, drawn by the shared top nav (libs:bottomnav through
 * PagedFragment, selection highlighted by the lib's default); the Stores page sources hold no tab row of their own and the declaration has no groups. Each rule is proven red by a planted mutation of the real source text.
 */
class StoresNavShapeTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val pagesDir get() = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages")
    private val factorySources get() = pagesDir.listFiles { f -> (f.name.startsWith("Stores") || f.name == "ShipPages.kt") && f.name.endsWith(".kt") }!!.toList()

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
    fun `Stores is Releases, Workflow and Deployments with nested pages and no groups, every leaf dispatched`() {
        val ui = Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
        val stores = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "stores" }
        assertTrue("no groups and no two-row mode: the nesting is the shared nav's", stores["groups"] == null && stores["nav_mode"] == null)
        val top = stores["pages"]!!.jsonArray.map { it.jsonObject }
        fun ids(o: JsonObject) = o["pages"]?.jsonArray?.map { it.jsonObject["id"]!!.jsonPrimitive.content }.orEmpty()
        assertEquals(listOf("stores_releases", "stores_workflow", "stores_deployments"), top.map { it["id"]!!.jsonPrimitive.content })
        assertEquals(listOf("Releases", "Workflow", "Deployments"), top.map { it["label"]!!.jsonPrimitive.content })
        assertEquals(listOf("stores_workflow_commits", "stores_workflow_queue", "stores_builds", "stores_workflow_apps"), ids(top[1]).take(4))
        val dispatch = File(pagesDir, "TabFragments.kt").readText().substringAfter("class StoresFragment").substringBefore("\n}\n")
        for (leaf in top.flatMap { ids(it) }) assertTrue("$leaf is dispatched", dispatch.contains("\"$leaf\""))
        assertFalse("StoresFragment declares no section() of groups", dispatch.contains("override fun section()"))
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
