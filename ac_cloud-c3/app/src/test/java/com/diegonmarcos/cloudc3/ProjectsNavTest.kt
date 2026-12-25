package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.ReadmeViews
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
 * #2047 Projects (was Services): its top rows are Cloud Me > Proj from the one source (ac_cloud-me/build.json, read here, never retyped),
 * every project has README | Docs | Services, every service Docs | Containers (Table | Graphic), Cloudy's services are the former Services
 * pages (same ids, labels, rows), Mail carries Mail-Topo (the former Ops > Mail, same ids), every page's `kind` has a body, and the README
 * viewer follows Cloud Me's #1932 rules. Each property is proven red by a mutation.
 */
class ProjectsNavTest {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private fun read(f: File) = Json.parseToJsonElement(f.readText())
    private val ui by lazy { read(File(appDir(), "build.json")).jsonObject["ui"]!!.jsonObject }
    private val me by lazy { read(File(appDir(), "../ac_cloud-me/build.json")).jsonObject["ui"]!!.jsonObject }
    private val nav by lazy {
        NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    }
    private val aliases by lazy { Declarations.parseAliases(ui["aliases"]!!.toString()) }
    private val projects by lazy { nav.section("projects")!! }
    /** #2171 the Docs row of Projects (the generated Cloud Me > Proj pages); the Apps pages are the former Containers. */
    /** #2219 the Docs rows are Home (Home | Repos) and one row per area, an area holding its projects: read here as the page shape each area had. */
    private val docs by lazy {
        projects.groups.filter { !it.id.startsWith("apps_") }.flatMap { g ->
            if (g.id == "home") g.pages.filter { it.id != "prj-table" } else listOf(com.diegonmarcos.superapp.bottomnav.NavPage(g.id, g.label, g.icon, pages = g.pages))
        }
    }
    private fun flat(p: com.diegonmarcos.superapp.bottomnav.NavPage): List<com.diegonmarcos.superapp.bottomnav.NavPage> = listOf(p) + p.pages.flatMap { flat(it) }
    private val index by lazy { ProjectsNav.index(ui["sections"]!!.jsonArray) }
    private fun id(o: JsonObject) = o["id"]!!.jsonPrimitive.content
    private fun label(o: JsonObject) = o["label"]!!.jsonPrimitive.content

    /** (prefixed id, label) of the two top rows of a Proj-shaped tree. */
    private fun rows(pages: List<JsonObject>, map: (String) -> String): List<Pair<String, String>> =
        pages.flatMap { p -> listOf(map(id(p)) to label(p)) + (p["pages"] as? JsonArray).orEmpty().map { it.jsonObject }.map { map(id(it)) to label(it) } }

    private fun cloudMeRows(): List<Pair<String, String>> {
        // #2048 Proj is the Projects row of Cloud Me > Lnktree (group projects): its pj-* pages, in the row's order
        val lt = me["sections"]!!.jsonArray.map { it.jsonObject }.first { id(it) == "lnktree" }
        val byId = lt["pages"]!!.jsonArray.map { it.jsonObject }.associateBy { id(it) }
        val proj = lt["groups"]!!.jsonArray.map { it.jsonObject }.first { id(it) == "projects" }["pages"]!!.jsonArray.map { it.jsonPrimitive.content }
            .filter { it.startsWith("pj-") }.map { AreaOverrides.apply(byId.getValue(it)) }
        return rows(proj) { "prj-" + it.removePrefix("pj-") }
    }

    private fun c3Rows(p: List<NavPage>): List<Pair<String, String>> =
        p.flatMap { g -> listOf(g.id to g.label) + if (g.pages.any { it.id.endsWith("_docs") }) emptyList() else g.pages.map { it.id to it.label } }

    @Test
    fun `the Projects top rows are Cloud Me Proj, read from its build json, same order, labels and emoji`() {
        assertEquals("projects", nav.bottomNav[2])
        assertEquals("Projects", projects.label)
        assertEquals(cloudMeRows(), c3Rows(docs))
        assertTrue(cloudMeRows().size > 30)
        // mutation: one project relabelled in the C3 copy -> red
        val mutated = docs.map { g -> g.copy(pages = g.pages.map { if (it.id == "prj-unix-cloudy") it.copy(label = "Cloudy") else it }) }
        assertFalse(cloudMeRows() == c3Rows(mutated))
    }

    @Test
    fun `every project is Docs plus its services listed directly, the Docs holding README, Declaration, Topology, Table and the declaration of each service`() {
        val leaves = docs.flatMap { it.pages }.filter { p -> p.pages.any { it.id.endsWith("_docs") } }
        assertEquals(cloudMeRows().count { it.first.count { c -> c == '-' } >= 2 }, leaves.size)
        leaves.forEach { l ->
            val d = l.pages.first()
            assertEquals(l.id, "${l.id}_docs", d.id)
            assertEquals("Docs", d.label)
            assertEquals(l.id, listOf("${l.id}_readme", "${l.id}_docs_decl", "${l.id}_docs_topology", "${l.id}_docs_table", "${l.id}_docs_services"), d.pages.map { it.id })
            assertEquals(listOf("README", "Declaration", "Topology", "Table", "Services"), d.pages.map { it.label })
            val svc = d.pages.last().pages
            assertTrue("${l.id} Docs > Services is empty", svc.isNotEmpty())
            // a service of the row keeps only its Containers; its Docs is under Docs > Services
            // #2270 a service that only opens another tab (APKs, Stores, Obsv) is one link page
            l.pages.drop(1).filter { s -> s.pages.map { it.id } == listOf(s.id + "_link") }.forEach { s -> assertEquals(s.id, "link", ProjectsNav.str(index[s.id + "_link"], "kind")) }
            // #2436 Obsv opens its tab and carries Notify, declared under it
            l.pages.drop(1).filter { it.id == "svc_obsv" }.forEach { s -> assertEquals(listOf("svc_obsv_link", Notify2436.ID), s.pages.map { it.id }) }
            l.pages.drop(1).filter { s -> s.id != "svc_obsv" && s.pages.map { it.id } != listOf(s.id + "_link") }.forEach { s ->
                assertEquals(s.id, listOf("Containers"), s.pages.filter { it.label != "Open the Network tab" }.map { it.label })
                assertEquals(listOf("Table", "Graphic"), s.pages.first { it.label == "Containers" }.pages.map { it.label })
                assertTrue("${s.id}'s Docs sits under Docs > Services", svc.any { it.id == s.id + "_docs" })
            }
            svc.filter { !it.id.endsWith("_none") && l.pages.drop(1).none { r -> r.id + "_docs" == it.id } }.forEach { s ->
                assertEquals(s.id, "Docs", s.pages.first().label)
            }
        }
    }

    @Test
    fun `Cloudy is Docs | Network | AGI | Stores | Obsv, its former Services pages stay under Docs and Mail carries Mail-Topo`() {
        val cloudy = projects.allPages().first { it.id == "prj-unix-cloudy" }
        assertEquals(listOf("prj-unix-cloudy_docs", "svc_network", "svc_agi", "svc_stores", "svc_obsv"), cloudy.pages.map { it.id })
        assertEquals(listOf("Docs", "Network", "AGI", "Stores", "Obsv"), cloudy.pages.map { it.label })
        val svc = projects.allPages().first { it.id == "prj-unix-cloudy_docs_services" }.pages
        assertEquals(listOf("svc_drive", "svc_mail", "svc_chat", "svc_analytics", "svc_others", "svc_dns", "svc_c3", "svc_network_docs", "svc_agi_docs"), svc.map { it.id })
        assertEquals(listOf("Drive", "Mail", "Chat", "Analytics", "Others", "DNS & Caddy", "C3", "Network", "AGI"), svc.map { it.label })
        // field parity: each former page's Table is the same navViewTable over its own nav_views entry
        svc.filter { it.id != "svc_network_docs" && it.id != "svc_agi_docs" }.forEach { s ->
            assertEquals(s.id, s.id, ProjectsNav.str(index["${s.id}_containers_table"], "nav_view"))
            assertEquals("svc_table", ProjectsNav.str(index["${s.id}_containers_table"], "kind"))
        }
        assertEquals("page:network/vpn", ProjectsNav.str(index["svc_network_link"], "link"))
        assertEquals("page:stores", ProjectsNav.str(index["svc_stores_link"], "link"))
        assertEquals("page:ops", ProjectsNav.str(index["svc_obsv_link"], "link"))
        listOf("prj-unix-superapp", "prj-unix-cloudme").forEach { p -> assertEquals(p + "_apks", projects.allPages().first { it.id == p }.pages[1].id) }
        val mail = svc.first { it.id == "svc_mail" }.pages.first { it.id == "mail" }
        assertEquals("Mail-Topo", mail.label)
        assertEquals(listOf("mail_tables", "mail_topology_inbound", "mail_topology_outbound"), mail.pages.map { it.id })
        assertEquals(listOf("Tables", "Topology-Inbound", "Topology-Outbound"), mail.pages.map { it.label })
        assertFalse("Mail left Obsv", nav.section("ops")!!.allPages().any { it.id.startsWith("mail") })
    }

    @Test
    fun `old ids resolve into Projects`() {
        assertEquals(Target("projects"), C3Nav.resolve(nav, aliases, "services"))
        listOf("svc_drive", "svc_network", "mail", "mail_tables", "mail_topology_outbound", "mail_map").forEach { assertEquals(it, "projects", C3Nav.resolve(nav, aliases, it)?.section) }
    }

    @Test
    fun `every generated leaf page names a kind the Projects tab has a body for`() {
        val kinds = docs.flatMap { flat(it) }.filter { it.pages.isEmpty() }.map { it.id to ProjectsNav.str(index[it.id], "kind") }
        kinds.forEach { (id, k) -> assertTrue("$id has kind '$k' with no body", k in ProjectsNav.KINDS) }
        assertTrue("mutation: an unknown kind must be red", "nope" !in ProjectsNav.KINDS)
        val src = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages/ProjectsPages.kt").src().readText()
        ProjectsNav.KINDS.forEach { k -> assertTrue("ProjectsFragment has no arm for $k", Regex("\"$k\"[^\\n]*->").containsMatchIn(src)) }
    }

    @Test
    fun `each README is Cloud Me's page file entry and the viewer follows Cloud Me's RepoViews`() {
        val leaves = docs.flatMap { it.pages }.filter { p -> p.pages.any { it.id.endsWith("_docs") } }
        var withRepo = 0
        leaves.forEach { l ->
            val group = docs.first { g -> g.pages.contains(l) }.id.replace("prj-", "pj-")
            val f = File(appDir(), "../ac_cloud-me/data/ui/lnktree/$group/${l.id.replace("prj-", "pj-")}.json")
            val readme = ProjectsNav.obj(index["${l.id}_readme"], "readme")
            if (f.isFile) {
                val b = read(f).jsonArray.first().jsonObject
                assertEquals(l.id, b["url"]?.jsonPrimitive?.content.orEmpty(), ProjectsNav.str(readme, "url"))
                assertEquals(l.id, b["repo"]?.jsonPrimitive?.content.orEmpty(), ProjectsNav.str(readme, "repo"))
                if (ReadmeViews.entry(ProjectsNav.str(readme, "url"), ProjectsNav.str(readme, "repo"), ProjectsNav.strs(readme, "views")) != null) withRepo++
            }
        }
        assertTrue("most projects have a repo README entry ($withRepo)", withRepo >= 20)
        val repoViews = File(appDir(), "../ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/RepoViews.kt").readText()
        // the same tab order and the same derived raw URL as Cloud Me (#1932, #1961)
        assertTrue(repoViews.contains("listOf(View(HTML, \"README.html\"), View(GH, null), View(CANVAS, \"README.canvas\"), View(MD, \"README.md\"), View(SITE, null))"))
        assertEquals(listOf("html", "gh", "canvas", "md", "site"), ReadmeViews.IDS)
        assertTrue(repoViews.contains("https://raw.githubusercontent.com/\$owner/\$repo/\$branch/\${path(file)}"))
        val ref = ReadmeViews.parse("https://github.com/o/r/tree/main/sub/dir")!!
        assertEquals("https://raw.githubusercontent.com/o/r/main/sub/dir/README.md", ref.rawUrl("README.md"))
        assertNotNull(ReadmeViews.parse("https://github.com/diegonmarcos/cloudy-___"))
        assertEquals(null, ReadmeViews.parse("https://diegonmarcos.github.io/galaxy/"))
        assertEquals(listOf("html", "gh", "md"), ReadmeViews.declared(listOf("md", "gh", "html", "nope")))
    }
}
