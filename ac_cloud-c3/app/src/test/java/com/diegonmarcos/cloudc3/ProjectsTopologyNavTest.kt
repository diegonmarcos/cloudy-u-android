package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2171 Containers is merged into Projects and Topology takes its bottom-nav slot: the shape of both tabs as the PHONE'S parser reads them (NavDecl),
 * held against the frozen baseline of the old Containers and Projects pages (test/fixtures/containers-projects-2171-before.json). The python twin
 * (test/test-c3-nav-2171.sh) adds the mutation proofs and the discovery guard over the Kotlin sources.
 */
class ProjectsTopologyNavTest {
    private fun moduleDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }

    private val ui: JsonObject by lazy { Json.parseToJsonElement(File(moduleDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject }
    private val before: JsonObject by lazy { Json.parseToJsonElement(File(moduleDir(), "test/fixtures/containers-projects-2171-before.json").readText()).jsonObject }
    private val nav: NavDecl by lazy {
        NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    }
    private val aliases: Declarations.Aliases by lazy { Declarations.parseAliases(ui["aliases"]!!.toString()) }

    private fun flat(p: NavPage): List<NavPage> = listOf(p) + p.pages.flatMap { flat(it) }
    private fun ids(a: kotlinx.serialization.json.JsonArray) = a.map { it.jsonObject["id"]!!.jsonPrimitive.content }

    @Test
    fun `neither Containers nor Topology is a bar tab, Topology is drawn under Infra Diagrams`() {
        assertEquals(listOf("infra", "network", "projects", "home", "agi", "stores", "ops"), nav.bottomNav)
        assertEquals(listOf("Infra", "Network", "Projects", "Home", "AGI", "Stores", "Obsv"), nav.bottomSections().map { it.label })
        assertEquals(listOf("topology"), NavHierarchy.parse(ui["sections"]!!.toString()).parentsOf("infra").map { it.hosts }.filter { it.isNotBlank() })
        assertEquals("the baseline slot was Containers", "containers", before["bottom_nav"]!!.jsonArray[4].jsonPrimitive.content)
        assertFalse("the Containers section is no bottom tab (#2219: hidden, hosted by Obsv > Health)", "containers" in nav.bottomNav)
    }

    @Test
    fun `Projects has the Docs rows and the hidden Containers section has Apps by Proj and Apps by Host`() {
        val p = nav.section("projects")!!
        assertEquals(SecondRowMode.ManyRows, p.rows)
        val oldPages = before["projects"]!!.jsonObject["pages"]!!.jsonArray.map { it.jsonObject }
        assertEquals("#2219 Home and one row per area", listOf("Docs") + oldPages.filter { it["pages"] != null }.map { it["label"]!!.jsonPrimitive.content }, p.groups.map { it.label })
        val wantDocs = oldPages.filter { it["pages"] == null }.map { it["id"]!!.jsonPrimitive.content } + "prj-table" + oldPages.filter { it["pages"] != null }.flatMap { a -> a["pages"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content } }
        assertEquals("the Docs rows hold today's Projects pages: Home | Repos | Table, then each area's projects", Unix2276.arrange(wantDocs), Unix2276.withoutAdded(p.groups.flatMap { g -> g.pages.map { it.id } }))
        val s = nav.section("containers")!!
        assertEquals(SecondRowMode.ManyRows, s.rows)
        assertEquals(listOf("Apps by Proj", "Apps by Host"), s.groups.map { it.label })
        val cats = before["categories"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("all") + cats.map { "cat-" + it.lowercase() }, s.groups[0].pages.map { it.id })
        assertEquals(listOf("All") + cats, s.groups[0].pages.map { it.label })
        val vm = before["containers"]!!.jsonObject["pages"]!!.jsonArray.map { it.jsonObject }.filter { it["id"]!!.jsonPrimitive.content.startsWith("vm-") }
        assertEquals(vm.map { it["id"]!!.jsonPrimitive.content }, s.groups[1].pages.map { it.id })
        assertEquals(vm.map { it["label"]!!.jsonPrimitive.content }, s.groups[1].pages.map { it.label })
        val named = s.groups.flatMap { g -> g.pages.map { it.id } }
        assertEquals("every top page is in exactly one row (no invented fourth row)", s.pages.map { it.id }.sorted(), named.sorted())
        assertEquals("rowGroups is exactly the declared rows", 2, s.rowGroups().size)
    }

    @Test
    fun `every page of today's Containers and Projects is still declared with its label and icon`() {
        val have = (nav.section("projects")!!.pages + nav.section("containers")!!.pages).flatMap { flat(it) }.associateBy { it.id }
        // #2219 Projects moved three things and nothing else: an area page is a ROW now (group), `<project>_services` is `<project>_docs_services` under Docs, and a project's own
        // children are Docs | its row services; a service's Docs page sits under Docs > Services labelled with the service. Containers pages are unchanged.
        val rows = nav.section("projects")!!.groups.associateBy { it.id }
        fun moved(id: String) = when {
            id.endsWith("_services_none") -> id.removeSuffix("_services_none") + "_docs_services_none"
            id.startsWith("prj-") && id.endsWith("_services") -> id.removeSuffix("_services") + "_docs_services"
            else -> id
        }
        fun walk(o: JsonObject, what: String) {
            val id = o["id"]!!.jsonPrimitive.content
            val kids = o["pages"]?.jsonArray?.map { it.jsonObject }.orEmpty()
            if (what == "Projects" && rows.containsKey(id)) {
                assertEquals("$what area $id label", o["label"]!!.jsonPrimitive.content, rows.getValue(id).label)
                assertEquals("$what area $id projects", Unix2276.arrange(kids.map { it["id"]!!.jsonPrimitive.content }), Unix2276.withoutAdded(rows.getValue(id).pages.map { it.id }))
                kids.forEach { walk(it, what) }
                return
            }
            val p = have[if (what == "Projects") moved(id) else id]
            assertNotNull("$what page $id is gone", p)
            val svcDoc = what == "Projects" && o["label"]!!.jsonPrimitive.content == "Docs" && id.endsWith("_docs") && (id.startsWith("svc_") || id.contains("_svc_")) && have.containsKey(id.removeSuffix("_docs"))
            if (!svcDoc) {
                assertEquals("$what $id label", Notify2436.label(id, Unix2276.label(id, o["label"]!!.jsonPrimitive.content)), p!!.label)
                assertEquals("$what $id icon", Notify2436.icon(id, o["icon"]!!.jsonPrimitive.content), p.icon)
            }
            if (what == "Containers") assertEquals("$what $id children", kids.map { it["id"]!!.jsonPrimitive.content }, p!!.pages.map { it.id })
            else kids.forEach { k -> assertNotNull("$what $id lost its child ${k["id"]!!.jsonPrimitive.content}", have[moved(k["id"]!!.jsonPrimitive.content)]) }
            kids.forEach { walk(it, what) }
        }
        before["containers"]!!.jsonObject["pages"]!!.jsonArray.forEach { walk(it.jsonObject, "Containers") }
        before["projects"]!!.jsonObject["pages"]!!.jsonArray.forEach { walk(it.jsonObject, "Projects") }
    }

    @Test
    fun `old Containers ids resolve into the hidden Containers section, Topology is its own section`() {
        assertEquals(Target("containers"), C3Nav.resolve(nav, aliases, "containers"))
        assertEquals(Target("topology"), C3Nav.resolve(nav, aliases, "topology"))
        before["containers"]!!.jsonObject["pages"]!!.jsonArray.forEach { p ->
            val id = p.jsonObject["id"]!!.jsonPrimitive.content
            assertEquals("old id $id", "containers", C3Nav.resolve(nav, aliases, id)?.section)
            assertEquals("old id ${id}_table", "containers", C3Nav.resolve(nav, aliases, "${id}_table")?.section)
        }
        before["aliases"]!!.jsonObject["pages"]!!.jsonObject.forEach { (old, tgt) ->
            val got = C3Nav.resolve(nav, aliases, old)
            assertNotNull("alias $old resolves", got)
            // a Containers target is the hidden containers section (#2219), same page id; the other sections' aliases may have moved on with their own redesigns
            if (tgt.jsonPrimitive.content.startsWith("containers/")) assertEquals("alias $old", tgt.jsonPrimitive.content, got!!.section + (got.page?.let { "/$it" } ?: ""))
        }
    }

    @Test
    fun `Topology has one row per category, each starting with All, and every page in exactly one row`() {
        val s = nav.section("topology")!!
        assertEquals(SecondRowMode.ManyRows, s.rows)
        assertEquals(listOf("Network", "Routing", "Infra", "Apps by Proj", "Apps by Host", "Services", "Project services"), s.groups.map { it.label })
        s.groups.forEach { g ->
            assertEquals("${g.id} starts with All", "All", g.pages.first().label)
            assertEquals("${g.id} has one All", 1, g.pages.count { it.label == "All" })
        }
        assertEquals(listOf("All", "Hub", "Mesh WG WS CF1", "Routes", "Security"), s.groups[0].pages.map { it.label })
        assertEquals(listOf("All", "Public", "Private", "DNS", "Caddy"), s.groups[1].pages.map { it.label })
        val named = s.groups.flatMap { g -> g.pages.map { it.id } }
        assertEquals(s.pages.map { it.id }.sorted(), named.sorted())
        assertEquals(named.size, named.toSet().size)
        val hosts = nav.section("containers")!!.groups[1].pages.map { it.id.removePrefix("vm-") }.filter { it != "all" }
        assertEquals("one Topology map per Apps by Host page", hosts, s.groups[4].pages.drop(1).map { it.id.removePrefix("topo_host_") })
    }
}
