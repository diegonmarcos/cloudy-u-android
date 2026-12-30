package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.cloudc3.pages.DeployActions
import com.diegonmarcos.cloudc3.pages.DeployBins
import com.diegonmarcos.cloudc3.pages.DeployContainers
import com.diegonmarcos.cloudc3.pages.DeployWebapps
import com.diegonmarcos.cloudc3.pages.DeploySort
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.DeploysModel.Page
import com.diegonmarcos.superapp.bottomnav.NavDecl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2481 the Deploys reorganisation: tab order, nothing of the previous pages lost, the old links, the column sort and no baked data. Each check is shown to catch its mutant. */
class Deploys2481Test {
    private val ui = Json.parseToJsonElement(java.io.File(FleetFixtures.moduleDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
    private val nav = NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    private val aliases = Declarations.parseAliases(ui["aliases"]!!.toString())

    // ── nav shape ────────────────────────────────────────────────────────────
    private val order = listOf("Actions", "Containers", "Webapps-Js", "Webapps-Wasm", "Bin-Apk", "Bin-Deb")
    private fun tabs(): List<String> = nav.section("stores")!!.groups.first { it.label == "Deploys" }.pages.map { it.label }
    private fun wrongOrder(got: List<String>) = got != order

    @Test
    fun `the Deploys tabs are in the declared order, a swapped pair is caught`() {
        assertEquals(order, tabs())
        assertTrue(wrongOrder(listOf(order[1], order[0]) + order.drop(2)))
        assertEquals(listOf("Overview", "Declared vs Deployed", "Declared", "Deployed"), DeployContainers.Sub.entries.map { it.title })
    }

    // ── old links ────────────────────────────────────────────────────────────
    private val links = mapOf("stores/declared" to DeployContainers.Sub.DECLARED, "stores/cont-declared" to DeployContainers.Sub.DECLARED,
        "stores/deployed" to DeployContainers.Sub.DEPLOYED, "stores/cont-deployed" to DeployContainers.Sub.DEPLOYED,
        "stores_drift" to DeployContainers.Sub.DEPLOYED, "stores/stores_drift" to DeployContainers.Sub.DEPLOYED, "stores_deployments_drift" to DeployContainers.Sub.DEPLOYED)

    private fun lost(a: Declarations.Aliases) = links.filter { (path, sub) -> C3Nav.resolvePath(nav, a, path) != Target("stores", "stores_deployments") || DeployContainers.subOf(path) != sub }.keys

    @Test
    fun `old Cont-Declared and Cont-Deployed links open the matching subpage, a dropped alias is caught`() {
        assertEquals(emptySet<String>(), lost(aliases))
        assertTrue(lost(Declarations.Aliases(aliases.sections, aliases.pages - "stores/cont-deployed")).contains("stores/cont-deployed"))
        assertNull(DeployContainers.subOf("stores/stores_deployments"))
    }

    // ── field parity ─────────────────────────────────────────────────────────
    /** Every column, chip and export of the previous Cont-Declared, Cont-Deployed and Actions pages, written out. */
    private val columnsBefore = listOf("class", "host", "ram", "image", "data", "idle", "deploy", "deployed", "state", "cpu", "up", "uptodate", "drift",
        "dstate", "live", "kind", "framework", "repo", "mesh", "public", "disk", "cpulim", "url1")
    private val chipsBefore = listOf("", "always", "idle_disk", "idle_pull", "noclass", "ci", "not_deployed", "vm", "phone", "event", "running", "idle", "absent", "drift", "not_declared", "unhealthy", "outdated")
    private val actionsBefore = listOf("Engine / script", "Type", "Trigger", "Target hosts", "What it changes", "Last run", "Result", "Run id", "Commit", "Next run", "Source")

    private fun missing(before: List<String>, now: List<String>) = before - now.toSet()

    @Test
    fun `every column, state filter and action column is still there, a dropped one is caught`() {
        val cols = DeploysModel.compareColumns().map { it.id }
        assertEquals(emptyList<String>(), missing(columnsBefore, cols))
        assertEquals(listOf("uptodate"), missing(columnsBefore, cols - "uptodate"))
        assertEquals(emptyList<String>(), missing(chipsBefore, DeploysModel.compareChips().map { it.first }))
        assertEquals(emptyList<String>(), missing(actionsBefore, DeployActions.COLUMNS))
        for (page in Page.entries) assertEquals(emptyList<String>(), missing(DeploysModel.columns(page).map { it.id }, cols))
    }

    @Test
    fun `Declared vs Deployed holds every row, cell value and fact of both pages`() {
        val i = Deploys2481Fixture.input()
        val d = DeploysModel.items(Page.DECLARED, i)
        val l = DeploysModel.items(Page.DEPLOYED, i)
        val both = DeploysModel.compare(d, l).associateBy { it.key }
        for (item in d + l) assertTrue(item.key, item.key in both)
        for (item in d + l) assertEquals(item.key, emptyList<Any>(), item.detail.facts - both.getValue(item.key).detail.facts.toSet())
        for (item in l) for ((col, cell) in item.cells) if (!cell.text.startsWith("n/a")) assertEquals("${item.key} $col", cell.text, both.getValue(item.key).text(col))
        val alpha = d.first { it.name == "alpha" }
        assertEquals("512M", both.getValue(alpha.key).text(DeploysModel.RAM_DECLARED))
    }

    // ── sort ─────────────────────────────────────────────────────────────────
    private fun rank(vararg v: String, down: Boolean = false) = DeploySort.byText(v.toList(), down) { it }
    private fun sorts(f: (List<String>) -> List<String>) = f(listOf("10", "9", "100")) == listOf("9", "10", "100")

    @Test
    fun `numbers, sizes, percents, ages and dates rank by value, not as text`() {
        assertTrue(sorts { rank(*it.toTypedArray()) })
        assertTrue("a text sort on a numeric column is caught", !sorts { it.sorted() })
        assertTrue("a column that does not sort is caught", !sorts { it })
        assertEquals(listOf("7K", "223M", "1.05G"), rank("1.05G", "7K", "223M"))
        assertEquals(listOf("2.5%", "12%"), rank("12%", "2.5%"))
        assertEquals(listOf("59 m", "2 h \u00B7 90", "3 d"), rank("3 d", "59 m", "2 h \u00B7 90"))
        assertEquals(listOf("2026-02-09 \u00B7 b", "2026-11-01 \u00B7 a"), rank("2026-11-01 \u00B7 a", "2026-02-09 \u00B7 b"))
        assertEquals(listOf("1.9.0", "1.10.0"), rank("1.10.0", "1.9.0"))
    }

    @Test
    fun `a second tap reverses, a third clears, the arrow shows the direction and no value stays last`() {
        val one = DeploySort.toggle("", "ram")
        val two = DeploySort.toggle(one, "ram")
        assertEquals("ram" to "-ram", one to two)
        assertEquals("", DeploySort.toggle(two, "ram"))
        assertEquals("cpu", DeploySort.toggle(two, "cpu"))
        assertTrue("a lost direction is caught", DeploySort.arrow(one, "ram") != DeploySort.arrow(two, "ram"))
        assertEquals("", DeploySort.arrow(one, "cpu"))
        assertEquals(listOf("2", "1", "n/a: x", "-"), rank("n/a: x", "1", "-", "2", down = true))
    }

    @Test
    fun `every column of the containers table ranks its rows both ways`() {
        val items = DeploysModel.compare(DeploysModel.items(Page.DECLARED, Deploys2481Fixture.input()), DeploysModel.items(Page.DEPLOYED, Deploys2481Fixture.input()))
        for (col in DeploysModel.compareColumns().map { it.id } + listOf(DeploySort.NAME, DeploySort.STATE, DeploySort.DEPLOYS)) {
            assertEquals(col, items.map { it.key }.toSet(), DeploySort.sorted(items, col).map { it.key }.toSet())
            assertEquals(col, items.size, DeploySort.sorted(items, "-$col").size)
        }
        val names = DeploySort.sorted(items, DeploySort.NAME).map { it.name.lowercase() }
        assertEquals(names.reversed(), DeploySort.sorted(items, "-${DeploySort.NAME}").map { it.name.lowercase() })
    }

    // ── binaries ─────────────────────────────────────────────────────────────
    @Test
    fun `Bin-Apk reads version, commit, ABIs, asset, run, installed and drift from the sources`() {
        val apk = DeployBins.items(DeployBins.Kind.APK, Deploys2481Fixture.binReads(), Deploys2481Fixture.NOW).single()
        assertEquals("Cloud-C3", apk.name)
        for ((col, want) in mapOf("version" to "2.0", "arch" to "arm64-v8a, x86_64", "commit" to "0123456", "asset" to "Cloud-C3.apk", "ghcr" to "ghcr.io/diegonmarcos/cloud-c3",
            "run" to "555", "installed" to "a37 1.9", "drift" to "DRIFT: behind on a37")) assertEquals(col, want, apk.text(col))
        assertEquals(DeploysModel.MATCHES, DeployBins.items(DeployBins.Kind.APK, Deploys2481Fixture.binReads(20), Deploys2481Fixture.NOW).single().text("drift"))
        for (c in DeployBins.columns(DeployBins.Kind.APK)) assertTrue(c.id, apk.text(c.id).isNotBlank())
    }

    @Test
    fun `Bin-Deb reads package, version, arch and asset`() {
        val deb = DeployBins.items(DeployBins.Kind.DEB, Deploys2481Fixture.binReads(), Deploys2481Fixture.NOW).single()
        assertEquals(listOf("c3-store", "0.1.0", "amd64", "c3-store_0.1.0_amd64.deb"), listOf(deb.name, deb.text("version"), deb.text("arch"), deb.text("asset")))
        for (c in DeployBins.columns(DeployBins.Kind.DEB)) assertTrue(c.id, deb.text(c.id).isNotBlank())
    }

    @Test
    fun `every view draws every row of every page, the webapps and the binaries too`() {
        val doc = DeployWebapps.parse(java.io.File(FleetFixtures.moduleDir(), "data/webapps_declared.json").readText())
        val sets = DeployWebapps.Shelf.entries.map { DeployWebapps.items(Page.DEPLOYED, it, doc, emptyMap()) } +
            DeployBins.Kind.entries.map { DeployBins.items(it, Deploys2481Fixture.binReads(), Deploys2481Fixture.NOW) } +
            listOf(DeploysModel.items(Page.DEPLOYED, Deploys2481Fixture.input()))
        for (items in sets) for ((view, _) in DeploysModel.VIEWS)
            assertEquals(view, items.map { it.key }.sorted(), DeploysModel.ordered(DeploysModel.lines(items, view) { "" }).map { it.key }.sorted())
    }

    @Test
    fun `nothing is baked - without a read the binary pages are empty`() {
        for (kind in DeployBins.Kind.entries) assertEquals(emptyList<Any>(), DeployBins.items(kind, emptyMap(), Deploys2481Fixture.NOW))
    }
}
