package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.cloudc3.pages.HomeGrid
import com.diegonmarcos.superapp.homegrid.HomeSection
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.superapp.bottomnav.NavDecl
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2250 on the repository's own build.json:
 *  H Home IS the declared hierarchy (the one the navbars draw): parents, rows and pages, with mutants that prove the check can fail;
 *  P field parity with the layout before the reorganisation (test/resources/nav/nav2250_before.json): every page and row still exists, only the declared moves;
 *  R the moved places still resolve, and the down-containers report keeps every line on Obsv > Health > Containers.
 */
class Hierarchy2250Test {
    private val dir = FleetFixtures.moduleDir()
    private val ui = Json.parseToJsonElement(File(dir, "build.json").readText()).jsonObject["ui"]!!.jsonObject
    private val sectionsJson = ui["sections"]!!
    private fun navOf(sections: JsonElement) = NavDecl.parse(sections.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    private val nav = navOf(sectionsJson)
    private val hierarchy = NavHierarchy.parse(sectionsJson.toString())
    private val aliases = Declarations.parseAliases(ui["aliases"]!!.toString())
    private fun gridOf(sections: JsonElement) = HomeGrid.sections(navOf(sections), NavHierarchy.parse(sections.toString()))

    private fun JsonElement.s(k: String) = (jsonObject[k] as? JsonPrimitive)?.content.orEmpty()
    private fun JsonElement.arr(k: String) = (jsonObject[k] as? JsonArray).orEmpty()

    /** The declared hierarchy read straight from the JSON, no app code: one line per row, `SECTION / parent / row: page, page > child`. */
    private fun declared(sections: JsonElement): List<String> {
        val all = sections.jsonArray.associateBy { it.s("id") }
        val bar = ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content }
        val inside = sections.jsonArray.flatMap { s -> s.arr("parents").map { it.s("hosts") } + s.arr("hosts").map { it.s("section") } }.toSet()
        fun tiles(s: JsonElement, ids: List<String>) = ids.flatMap { id -> s.arr("pages").first { it.s("id") == id }.let { p -> listOf(id) + p.arr("pages").map { it.s("id") } } }
        fun rows(s: JsonElement, parent: String): List<String> = s.arr("groups").map { g -> "$parent / ${g.s("label")}: " + tiles(s, g.jsonObject["pages"]!!.jsonArray.map { it.jsonPrimitive.content }) }
        return (bar + sections.jsonArray.map { it.s("id") }.filter { it !in bar && it !in inside }).filter { it != "home" }.flatMap { id ->
            val s = all.getValue(id)
            val lines = when {
                s.arr("parents").isNotEmpty() -> s.arr("parents").flatMap { p ->
                    val own = p.arr("groups").map { it.jsonPrimitive.content }
                    s.arr("groups").filter { it.s("id") in own }.map { g -> "${p.s("label")} / ${g.s("label")}: " + tiles(s, g.jsonObject["pages"]!!.jsonArray.map { it.jsonPrimitive.content }) } +
                        all[p.s("hosts")]?.let { rows(it, p.s("label")) }.orEmpty()
                }
                s.arr("groups").isNotEmpty() -> rows(s, "")
                else -> s.arr("pages").flatMap { top ->
                    listOf(" / ${HomeGrid.plain(top.s("label"))}: " + tiles(s, listOf(top.s("id")))) + s.arr("hosts").filter { h -> top.arr("pages").any { it.s("id") == h.s("page") } }.map { h ->
                        val from = all.getValue(h.s("section"))
                        val row = from.arr("groups").first { it.s("id") == h.s("group") }
                        " / ${HomeGrid.plain(top.s("label"))} > ${HomeGrid.plain(top.arr("pages").first { it.s("id") == h.s("page") }.s("label"))}: " + tiles(from, row.jsonObject["pages"]!!.jsonArray.map { it.jsonPrimitive.content })
                    }
                }
            }
            lines.map { "${s.s("label").uppercase()} / $it" }
        }
    }

    private fun home(grid: List<HomeSection>) = grid.flatMap { s -> s.groups.map { g -> "${s.title} / ${g.parent} / ${g.title}: " + g.tiles.map { it.page } } }

    private fun mutate(section: String, f: (JsonObject) -> JsonObject): JsonElement = JsonArray(sectionsJson.jsonArray.map { if (it.s("id") == section) f(it.jsonObject) else it })

    // ── H ────────────────────────────────────────────────────────────────────────────────────────────────────────────────
    @Test
    fun `Home is the declared hierarchy, row for row and page for page`() {
        assertEquals(declared(sectionsJson), home(gridOf(sectionsJson)))
    }

    @Test
    fun `Home shows the bar's parents, all four Obsv children and Infra as Bare, Services, Diagrams`() {
        val g = gridOf(sectionsJson)
        assertEquals(listOf("INFRA", "NETWORK", "PROJECTS", "AGI", "STORES", "OBSV", "CONFIGS"), g.map { it.title })
        assertEquals(listOf("Alerts", "Health", "Health > Apps by Proj", "Health > Apps by Host", "Self Healing System", "Analytics", "Logs"), g.first { it.id == "ops" }.groups.map { it.title })
        val infra = g.first { it.id == "infra" }.groups
        assertEquals(listOf("Providers", "Hosts", "Storage", "Diagrams"), infra.map { it.parent }.distinct())
        assertEquals(listOf("Services Providers", "Services Domains", "Self-hosted"), infra.filter { it.parent == "Providers" }.map { it.title })
        assertEquals(listOf("Users Hosts", "Kernel Hosts", "Container Hosts"), infra.filter { it.parent == "Hosts" }.map { it.title })
        assertEquals(listOf("Shared / Network", "Host Storage"), infra.filter { it.parent == "Storage" }.map { it.title })
        assertEquals(nav.section("topology")!!.groups.map { it.label }, infra.filter { it.parent == "Diagrams" }.map { it.title })
    }

    @Test
    fun `every declared page to depth two is on Home exactly once`() {
        val tiles = gridOf(sectionsJson).flatMap { s -> s.groups.flatMap { g -> g.tiles.map { it.section to it.page } } }
        val want = nav.sections.filter { it.id != "home" }.flatMap { s -> s.pages.flatMap { listOf(s.id to it.id) + it.pages.map { c -> s.id to c.id } } }
        assertEquals(want.sortedBy { it.toString() }, tiles.sortedBy { it.toString() })
    }

    @Test
    fun `mutants - a Home that drifted from the declaration is red`() {
        val now = home(gridOf(sectionsJson))
        // the declaration loses Obsv's Analytics: a Home still showing today's rows no longer matches it
        val lost = mutate("ops") { s -> JsonObject(s + ("pages" to JsonArray(s["pages"]!!.jsonArray.filterNot { it.s("id") == "analytics" }))) }
        assertFalse(declared(lost) == now)
        // and a Home generated from it follows, with no edit of its own
        assertEquals(declared(lost), home(gridOf(lost)))
        // a row of Infra in no parent would drop off the navbar: Home shows it without one, so the comparison is red
        val orphan = mutate("infra") { s -> JsonObject(s + ("parents" to JsonArray(s["parents"]!!.jsonArray.drop(1)))) }
        assertFalse(declared(orphan) == home(gridOf(orphan)))
        // Diagrams no longer drawing Topology puts it back as a parent of its own
        val unhosted = mutate("infra") { s -> JsonObject(s + ("parents" to JsonArray(s["parents"]!!.jsonArray.take(3)))) }
        assertTrue("TOPOLOGY" in gridOf(unhosted).map { it.title })
    }

    // ── P ────────────────────────────────────────────────────────────────────────────────────────────────────────────────
    private val before = Json.parseToJsonElement(javaClass.classLoader!!.getResource("nav/nav2250_before.json")!!.readText()).jsonObject
    /** The moved pages, old place -> new place: the projects table, and #2481 Deployed, now a subpage of Containers (its id stays an alias). */
    private val moved = mapOf(("infra" to "projects") to ("projects" to "prj-table"), ("stores" to "stores_drift") to ("stores" to "stores_deployments"),
        ("stores" to "stores_tickets_open") to ("stores" to "stores_tickets_backlog"), ("stores" to "stores_tickets_all") to ("stores" to "stores_tickets_history"))

    @Test
    fun `every page of the previous layout is still declared with its label, icon, kind and project`() {
        val index = ProjectsNav.index(sectionsJson.jsonArray)
        val pages = before["pages"]!!.jsonArray
        assertTrue(pages.size > 400)
        for (old in pages) {
            val key = old.s("section") to old.s("id")
            val (sec, id) = moved[key] ?: key
            val now = nav.section(sec)!!.allPages().firstOrNull { it.id == id } ?: error("$key is gone")
            assertEquals("$key icon", Notify2436.icon(id, old.s("icon")), now.icon)
            // #2469 the Storage page is one page per storage kind: its id now lists the Object Buckets
            val was = if (key == ("infra" to "projects")) "📋 Table" else if (key == ("infra" to "storage")) "Object Buckets" else Notify2436.label(id, Unix2276.label(id, old.s("label")))
            // #2459 #2481 Declared and Deployed are the subpages of Containers (every link to the old pages still resolves)
            assertEquals("$key label", mapOf("stores_deployments" to "Containers", "stores_tickets_backlog" to "Backlog", "stores_tickets_history" to "History")[id] ?: was, now.label)
            if (sec == "projects" && key !in moved) {
                assertEquals("$key kind", old.s("kind"), ProjectsNav.str(index[id], "kind"))
                assertEquals("$key project", Notify2436.project(id, old.s("project")), ProjectsNav.str(index[id], "project"))
            }
        }
        assertEquals("projects_table", ProjectsNav.str(index["prj-table"], "kind"))
    }

    @Test
    fun `every row of the previous layout is still a row holding its pages`() {
        for (row in before["rows"]!!.jsonArray) {
            val id = row.s("id")
            // #2469 the four Infra rows are regrouped under Providers, Hosts and Storage: every page of each stays in one of the new rows
            if (row.s("section") == "infra") {
                val held = nav.section("infra")!!.groups.flatMap { g -> g.pages.map { it.id } }
                for (page in row.jsonObject["pages"]!!.jsonArray.map { it.jsonPrimitive.content }) if (("infra" to page) !in moved) assertTrue("row $id lost $page", page in held)
                continue
            }
            if (id == "projects_row") continue   // its one page is Projects > Docs > Table now (checked above)
            val now = nav.section(row.s("section"))!!.groups.firstOrNull { it.id == id } ?: error("row $id is gone")
            assertEquals("row $id label", if (row.s("section") == "projects" && id == "home") "Docs" else row.s("label"), now.label)
            val want = row.jsonObject["pages"]!!.jsonArray.map { it.jsonPrimitive.content }.filter { (row.s("section") to it) !in moved }
            // #2468 the VPN row holds the tier pages under VPN Tunnels, in their order; nothing left the row
            val held = now.pages.flatMap { listOf(it.id) + it.pages.map { c -> c.id } }
            assertEquals("row $id pages", Notify2436.arrange(Unix2276.arrange(want)), held.filter { it in want })
        }
        val parented = hierarchy.parentsOf("infra").flatMap { it.groups }
        assertEquals("every Infra row sits under one parent", nav.section("infra")!!.groups.map { it.id }, parented)
    }

    // ── R ────────────────────────────────────────────────────────────────────────────────────────────────────────────────
    @Test
    fun `moved places resolve, Topology opens under Infra Diagrams`() {
        // the drawer and the title dropdown list it there too, every page kept, and no section of its own
        val drawer = C3Nav.drawerRows(nav, hierarchy)
        assertTrue(drawer.none { it.section == "topology" })
        assertEquals(1, drawer.first { it.page == "infra_diagrams" }.depth)
        for (p in nav.section("topology")!!.allPages()) assertTrue(p.id, drawer.any { it.section == "infra" && it.page == p.id })
        for (p in nav.section("infra")!!.allPages()) assertTrue(p.id, drawer.any { it.section == "infra" && it.page == p.id })
        assertEquals(Target("projects", "prj-table"), C3Nav.resolvePath(nav, aliases, "infra/projects"))
        assertEquals(Target("infra", "topo_infra_release"), NavHierarchy.place(hierarchy, C3Nav.resolve(nav, aliases, "release")!!))
        assertEquals(Target("infra", "infra_diagrams"), NavHierarchy.place(hierarchy, Target("topology")))
        assertEquals(Target("ops", "analytics"), NavHierarchy.place(hierarchy, Target("ops", "analytics")))
        assertFalse("topology" in nav.bottomNav)
    }

    @Test
    fun `the down-containers report keeps every line on Obsv Health Containers and left Home`() {
        val pages = File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/pages")
        val card = File(pages, "DownContainersCard.kt").src().readText()
        val strings = Regex("name=\"(down_[a-z_]+)\"").findAll(File(dir, "app/src/main/res/values/strings.xml").readText()).map { it.groupValues[1] }.toList()
        assertTrue("$strings", strings.size >= 14)
        val sheet = File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/cloud/ContainerSheetActions.kt").src().readText()
        for (s in strings) assertTrue("R.string.$s is no longer drawn", "R.string.$s)" in card + sheet || "R.string.$s," in card + sheet)
        assertTrue("ContainerSheet.Sheet(" in card)
        assertTrue("HealthBoard.CONTAINERS -> ({ item { DownContainersCard() } })" in File(pages, "HealthPages.kt").src().readText())
        assertFalse("FleetDown" in File(pages, "SimplePages.kt").src().readText())
    }
}
