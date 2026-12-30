package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.HomeGrid
import com.diegonmarcos.superapp.homegrid.HomeSection
import com.diegonmarcos.cloudc3.pages.HomeLive
import com.diegonmarcos.cloudc3.pages.ProjectIcons
import com.diegonmarcos.cloudc3.pages.ProjectsHome
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2182 on the repository's own build.json:
 *  P1 Apps by Proj and Docs draw the SAME chip for every project and category (one icon source: the Docs page);
 *  P2 Docs > Home is Cloud Me's Lnktree > Projects > Home: the same groups, leaves and tile icons, read from the one source;
 *  P3/P4 the Home grid has a tile with its own icon for every declared page (to depth 2, deeper pages sit under their parent's tile), and every page the former Home listed stays reachable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Home2182Test {
    private val dir = FleetFixtures.moduleDir()
    private val ui = Json.parseToJsonElement(File(dir, "build.json").readText()).jsonObject["ui"]!!.jsonObject
    private val nav = NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    private val index = ProjectsNav.index(ui["sections"]!!.jsonArray)
    private val projectOf = { id: String -> ProjectsNav.str(index[id], "project") }
    private val projects = nav.section("projects")!!
    /** #2219 the Docs rows: Home's pages as they are, each area (a row of the section) as a page holding its projects, drawn emoji-only as its row declares. */
    private val rawGroups = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "projects" }["groups"]!!.jsonArray.map { it.jsonObject }.associateBy { it["id"]!!.jsonPrimitive.content }
    private val docs: List<NavPage> = projects.groups.filter { !it.id.startsWith("apps_") }.flatMap { g ->
        if (g.id == "home") g.pages.filter { it.id != "prj-table" }.map { d -> projects.pages.first { it.id == d.id } }
        else listOf(NavPage(g.id, g.label, g.icon, pages = g.pages.map { d -> projects.pages.first { it.id == d.id } }, emojiOnly = rawGroups.getValue(g.id)["emoji_only"]?.jsonPrimitive?.content == "true"))
    }
    private fun flat(p: NavPage): List<NavPage> = listOf(p) + p.pages.flatMap { flat(it) }
    private fun chipOf(p: NavPage) = ProjectIcons.chip(p, docs, projectOf)
    private fun grid() = HomeGrid.sections(nav, NavHierarchy.parse(ui["sections"]!!.toString())) { sec, p -> if (sec == "projects" || sec == "containers") chipOf(p) else p }
    /** The tiles of a section's pages, wherever Home draws them (#2250 Topology under Infra, the Apps rows under Obsv). */
    private fun List<HomeSection>.tilesOf(section: String) = flatMap { s -> s.groups.flatMap { it.tiles } }.filter { it.section == section }

    // ── P1 ───────────────────────────────────────────────────────────────────────────────────────────────────────────────
    @Test
    fun `Apps by Proj draws the Docs chip of every project and every category`() {
        val apps = nav.section("containers")!!.pages.flatMap { flat(it) }   // #2219 the Apps pages are the hidden containers section's
        val leaves = docs.flatMap { it.pages }.filter { projectOf(it.id).isNotBlank() }
        assertTrue("Docs declares ${leaves.size} projects", leaves.size >= 20)
        for (leaf in leaves) {
            val page = apps.firstOrNull { it.id == projectOf(leaf.id) } ?: continue
            val chip = chipOf(page)
            assertEquals("${page.id} label", leaf.label, chip.label)
            assertEquals("${page.id} emoji_only", leaf.emojiOnly, chip.emojiOnly)
            assertEquals("${page.id} icon", leaf.icon, chip.icon)
        }
        assertEquals("every Docs project has its Apps page", leaves.map { projectOf(it.id) }.toSet(), leaves.map { projectOf(it.id) }.filter { id -> apps.any { it.id == id } }.toSet())
        val cats = apps.filter { it.id.startsWith("cat-") && !it.id.endsWith("_all") && it.pages.isNotEmpty() }
        assertTrue("categories: ${cats.map { it.id }}", cats.size >= 7)
        for (cat in cats) {
            val group = docs.first { it.pages.isNotEmpty() && HomeGrid.plain(it.label) == HomeGrid.plain(cat.label) }
            val chip = chipOf(cat)
            assertEquals("${cat.id} label", group.label, chip.label)
            assertEquals("${cat.id} emoji_only", group.emojiOnly, chip.emojiOnly)
        }
        // the project row of a category is drawn through the same function: its children are the Docs chips too
        for (cat in cats) chipOf(cat).pages.filter { projectOf(it.id).isNotBlank() || it.id.startsWith("pj-") }.forEach { c ->
            val leaf = leaves.firstOrNull { projectOf(it.id) == c.id } ?: return@forEach
            assertEquals(leaf.label, c.label)
        }
    }

    // ── #2219 the Home rows list a project's services as icons after its tile (#2270) ──
    @Test
    fun `a project row lists its services, Cloudy Network and AGI, and a project without services stays a plain tile`() {
        val groups = ProjectsHome.groups(docs)
        val leaves = groups.flatMap { it.leaves }
        val cloudy = leaves.first { it.id == "prj-unix-cloudy" }
        assertEquals(listOf("svc_network", "svc_agi", "svc_stores", "svc_obsv", Notify2436.ID), cloudy.services.map { it.id })
        assertEquals(listOf("Network", "AGI", "Stores", "Obsv", "Notify"), cloudy.services.map { it.label })
        // every project's services are its pages after Docs, #2436 each followed by the service declared under it (Notify under Obsv): nothing is typed here
        leaves.forEach { l -> assertEquals(l.id, projects.allPages().first { it.id == l.id }.pages.drop(1).flatMap { s -> listOf(s.id) + s.pages.map { it.id }.filter { it == Notify2436.ID } }, l.services.map { it.id }) }
        assertTrue(leaves.all { l -> l.services.none { it.id.endsWith("_docs") } })
    }

    // ── P2 ───────────────────────────────────────────────────────────────────────────────────────────────────────────────
    @Test
    fun `Docs Home has Cloud Me's Lnktree Projects Home groups, leaves and tile icons`() {
        val me = Json.parseToJsonElement(File(dir, "../ac_cloud-me/build.json").readText()).jsonObject["ui"]!!.jsonObject["sections"]!!.jsonArray.map { it.jsonObject }
        val lt = me.first { it["id"]!!.jsonPrimitive.content == "lnktree" }
        val mine = lt["pages"]!!.jsonArray.map { it.jsonObject }.filter { it["id"]!!.jsonPrimitive.content.startsWith("pj-") }.map { AreaOverrides.apply(it) }
        val groups = ProjectsHome.groups(docs)
        assertEquals(mine.map { it["id"]!!.jsonPrimitive.content }, groups.map { "pj-" + it.id.removePrefix("prj-") })
        assertEquals(mine.map { it["label"]!!.jsonPrimitive.content }, groups.map { it.label })
        val icons = ProjectsHome.tileIcons(ui["sections"]!!.toString())
        var n = 0
        for ((g, m) in groups.zip(mine)) {
            val leaves = (m["pages"]?.jsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())).map { it.jsonObject }
            assertEquals("${g.id} leaves", leaves.map { it["id"]!!.jsonPrimitive.content }, g.leaves.map { "pj-" + it.id.removePrefix("prj-") })
            assertEquals("${g.id} leaf labels", leaves.map { it["label"]!!.jsonPrimitive.content }, g.leaves.map { it.label })
            for ((leaf, ml) in g.leaves.zip(leaves)) {
                assertEquals("${leaf.id} tile_icon", ml["tile_icon"]!!.jsonPrimitive.content, icons[leaf.id]); n++
            }
        }
        assertTrue("$n project tiles", n >= 26)
        // the banners are Cloud Me's own table, declared on the Docs pages by the generator
        val table = Json.parseToJsonElement(File(dir, "../ac_cloud-me/data/web/me-proj-emoji.json").readText()).jsonObject["banners"]!!.jsonObject
        assertEquals(table.keys, ProjectsHome.banners(ui["sections"]!!.toString()).keys)
        for ((k, v) in ProjectsHome.banners(ui["sections"]!!.toString())) assertEquals(k, table.getValue(k).jsonObject["url"]!!.jsonPrimitive.content, v.url)
    }

    @Test
    fun `the Docs Home page is Cloud C3's console list over libs proj-home's model`() {
        val src = File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/pages/ProjectsPages.kt").src().readText()
        assertTrue("#2320", src.contains("ProjectsConsole(groups, icons, banners, onOpen)"))
        assertTrue("ProjectsHomeFragment draws ProjectsHomeScreen", Regex("class ProjectsHomeFragment[\\s\\S]{0,400}ProjectsHomeScreen \\{").containsMatchIn(src))
        assertTrue("projectsBody 'home' opens ProjectsHomeFragment", src.contains("\"home\" -> ProjectsHomeFragment()"))
        val lib = File(dir, "../ab_cloud-libs-shared/libs/proj-home/src/main/java/com/diegonmarcos/cloudlib/projhome/ProjHome.kt").readText()
        assertTrue(lib.contains("data class ProjHomeGroup("))
        val modules = Json.parseToJsonElement(File(dir, "build.json").readText()).jsonObject["modules"]!!.jsonObject
        assertTrue(modules.containsKey("libs:proj-home"))
    }

    // ── P3 / P4 ──────────────────────────────────────────────────────────────────────────────────────────────────────────
    @Test
    fun `every page to depth two has its own tile with its own icon`() {
        val g = grid()
        var n = 0
        for (s in nav.sections.filter { it.id != "home" }) {
            val tiles = g.tilesOf(s.id).associateBy { it.page }
            for (top in s.pages) for (p in listOf(top) + top.pages) {
                val shown = if (s.id == "projects" || s.id == "containers") chipOf(p) else p
                val t = tiles[p.id] ?: error("${s.id}/${p.id} has no tile")
                assertEquals("${p.id} icon", shown.icon, t.icon)
                if (shown.emojiOnly) assertTrue("${p.id} emoji_only draws its emoji", t.emoji.isNotBlank() && shown.label.startsWith(t.emoji)) else assertEquals("", t.emoji)
                assertTrue("${p.id} label", t.label.isNotBlank() && t.label.endsWith(HomeGrid.plain(shown.label)))
                n++
            }
            assertEquals("${s.id} tiles are unique", tiles.size, g.tilesOf(s.id).size)
        }
        assertTrue("$n tiles", n > 200)
    }

    @Test
    fun `an Apps by Proj tile draws the same emoji as its Docs tile`() {
        val tiles = (grid().tilesOf("projects") + grid().tilesOf("containers")).associateBy { it.page }
        for (leaf in docs.flatMap { it.pages }.filter { projectOf(it.id).isNotBlank() }) {
            val apps = tiles[projectOf(leaf.id)] ?: continue
            assertEquals(tiles.getValue(leaf.id).emoji, apps.emoji)
            assertTrue(apps.emoji.isNotBlank())
        }
    }

    @Test
    fun `every page the former Home listed is still reachable from the grid`() {
        val g = grid()
        val reach = HomeGrid.reachable(nav, g)
        val home = HomeLive.parse(ui["home"]!!.toString())
        val decl = com.diegonmarcos.cloudc3.pages.ContainerProjects.parse(File(dir, "data/container_projects.json").readText(), File(dir, "data/repos_declared.json").readText())
        val catalog = com.diegonmarcos.cloudc3.pages.ContainersModel.parse(File(dir, "data/containers_declared.json").readText())!!
        val slice = com.diegonmarcos.cloudc3.pages.FleetModel.parse(File(dir, "data/fleet_slice.json").readText())
        val rows = HomeLive.rows(nav, home, HomeLive.Inputs(), decl, catalog, slice).filter { it.page != null }
        assertTrue(rows.size > 400)
        val missing = rows.filter { it.page!! !in reach }.map { it.section + "/" + it.page }
        assertEquals("pages of the old Home with no way in", emptyList<String>(), missing)
        val all = nav.sections.filter { it.id != "home" }.flatMap { s -> s.allPages().map { it.id } }.toSet()
        assertEquals(all, reach)
    }

    // parity after the one-row change: the grid's data (sections, groups, tiles, destinations) is the declaration's, none dropped
    @Test
    fun `the one-row Home keeps every previous group, icon and destination`() {
        val g = grid()
        val drawn = g.flatMap { it.groups }
        for (s in nav.sections.filter { it.id != "home" && it.groups.isNotEmpty() }) {
            for (rg in s.rowGroups()) {
                val want = rg.pages.map { it.id }
                assertTrue("${s.id}/${rg.label} keeps every page on one row", drawn.any { row -> row.tiles.filter { it.section == s.id }.map { it.page }.containsAll(want) })
            }
        }
        assertTrue("every tile keeps icon and name", drawn.flatMap { it.tiles }.all { it.label.isNotBlank() && (it.icon.isNotBlank() || it.emoji.isNotBlank()) })
        val infra = g.first { it.id == "infra" }.groups.map { it.title }
        assertTrue("#2469 the Infra rows", infra.containsAll(listOf("Services Providers", "Services Domains", "Self-hosted", "Users Hosts", "Kernel Hosts", "Container Hosts", "Shared / Network", "Host Storage")))
        assertEquals(nav.sections.filter { it.id != "home" }.flatMap { it.allPages().map { p -> p.id } }.toSet(), HomeGrid.reachable(nav, g))
    }

    @Test
    fun `the Home grid source draws each group as one horizontalScroll Row and never wraps`() {
        val src = File(dir, "../ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/homegrid/HomeGrid.kt").readText()
        assertTrue(src.contains("horizontalScroll(rememberScrollState())"))
        assertTrue(src.contains("tags.row(s.id, g.title)"))
        assertTrue("no FlowRow", !src.contains("FlowRow("))
    }
}
