package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.FactoryViews
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2149 nav shape of the Stores factory: every level of it (Floor, Registry, Matrix, By artifact, By host and its Catalog, Installed, History) is a DECLARED page of the Stores section drawn by the
 * shared top nav (libs:bottomnav through PagedFragment); the factory sources hold no tab row of their own. Each rule is proven red by a planted mutation of the real source text.
 */
class StoresNavShapeTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val pagesDir get() = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages")
    private val factorySources get() = pagesDir.listFiles { f -> f.name.startsWith("StoresFactory") && f.name.endsWith(".kt") }!!.toList()

    /** What a hand-rolled tab or view-switch row looks like in a factory source: a Compose or View tab widget, the viewer switch, a local Tab composable, or a list of view ids drawn as chips. */
    private val forbidden = listOf(
        "TabRow" to Regex("""\b(Scrollable|Primary|Secondary)?TabRow\b"""), "TabLayout" to Regex("""\bTabLayout\b"""), "ViewerSwitch" to Regex("""\bViewerSwitch\("""),
        "local Tab composable" to Regex("""fun\s+\w*Tab\w*\s*\(.*onClick"""), "view chips" to Regex("""(VIEWS|HOST_TABS|views|tabs)\.forEach\s*\{[^}]*Chip\("""),
    )
    private fun blank(src: String) = src.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\n]*"), "")
    private fun offenders(src: String): List<String> = forbidden.filter { (_, rx) -> rx.containsMatchIn(blank(src)) }.map { it.first }

    @Test
    fun `the factory sources draw no tab row of their own`() {
        assertTrue("there are factory sources", factorySources.size >= 2)
        for (f in factorySources) assertEquals(f.name, emptyList<String>(), offenders(f.readText()))
    }

    @Test
    fun `every factory view is a declared Stores page, the sub-pages of By host are nested pages`() {
        val ui = Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
        val stores = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "stores" }
        val top = stores["pages"]!!.jsonArray.map { it.jsonObject }
        fun ids(o: JsonObject) = o["pages"]?.jsonArray?.map { it.jsonObject["id"]!!.jsonPrimitive.content }.orEmpty()
        val declared = top.map { it["id"]!!.jsonPrimitive.content } + top.flatMap { ids(it) }
        for ((page, _) in FactoryViews.PAGE_VIEW) assertTrue("$page is declared", page in declared)
        assertEquals(listOf("stores_host_catalog", "stores_host_installed", "stores_host_history"), ids(top.first { it["id"]!!.jsonPrimitive.content == "stores_host" }))
        val dispatch = File(pagesDir, "TabFragments.kt").readText().substringAfter("class StoresFragment").substringBefore("\n}\n")
        for (page in FactoryViews.PAGE_VIEW.keys) { val key = page.removePrefix("stores_host_"); assertTrue("$page is dispatched (as $key)", dispatch.contains("\"$key\"")) }
    }

    @Test
    fun `mutation - a tab row, a view switch, a local Tab or a row of view chips planted in a factory source is caught`() {
        val real = factorySources.first { it.name == "StoresFactoryScreen.kt" }.readText()
        assertEquals(emptyList<String>(), offenders(real))
        assertEquals(listOf("TabRow"), offenders(real + "\nval x = { TabRow(selectedTabIndex = 0) {} }"))
        assertEquals(listOf("TabLayout"), offenders(real + "\nval t = TabLayout(ctx)"))
        assertEquals(listOf("ViewerSwitch"), offenders(real + "\nval v = { ViewerSwitch(\"p\", listOf(\"a\"), \"a\") {} }"))
        assertEquals(listOf("local Tab composable"), offenders(real + "\n@Composable private fun ViewTab(label: String, onClick: () -> Unit) {}"))
        assertEquals(listOf("view chips"), offenders(real + "\nval r = { VIEWS.forEach { v -> Chip(v, false, \"t\") {} } }"))
        assertEquals("a commented-out row is not drawn", emptyList<String>(), offenders(real + "\n// TabRow(selectedTabIndex = 0)"))
    }
}
