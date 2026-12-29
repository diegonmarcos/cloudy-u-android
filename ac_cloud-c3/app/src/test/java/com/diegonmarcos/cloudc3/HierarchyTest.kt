package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * #1495 hierarchy parity, app side: the app tree the phone builds (libs:bottomnav NavDecl over ui.sections) must be the tree of
 * data/c3_hierarchy.json, the declaration cloudy-c3-api and cloudy-c3-mcp are generated against. The route and tool side is
 * asserted in cloudy-u-containers (cloudy-c3-api and cloudy-c3-mcp hierarchy tests); test/test_c3_hierarchy.py keeps the file fresh.
 */
@RunWith(RobolectricTestRunner::class)
class HierarchyTest {

    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }

    private val ui: JsonObject by lazy { Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject }
    private val hierarchy: JsonObject by lazy { Json.parseToJsonElement(File(appDir(), "data/c3_hierarchy.json").readText()).jsonObject }

    private fun nav(): NavDecl = NavDecl.parse(
        JSONArray(ui["sections"]!!.toString()),
        ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content },
        ui["default_section"]!!.jsonPrimitive.content,
    )

    /** The leaf ids of a page list, a nested page with its parent's `<parent>_` prefix dropped. */
    /** #2047 to any depth, as gen_c3_hierarchy.py names them: a nested leaf is its id minus "<parent>_". */
    private fun leaves(pages: List<NavPage>, parent: String? = null): List<String> = pages.flatMap { p ->
        if (p.pages.isEmpty() || p.id in viewsOnly) listOf(if (parent == null) p.id else p.id.removePrefix(parent + "_")) else leaves(p.pages, p.id)
    }

    /** #2248 pages whose second-row pages are views of their own data, no nodes of the tree (gen_c3_hierarchy.split_sections): Health > Infra and Network. Adding an id to this set needs a new owner/Fable decision. */
    private val viewsOnly: Set<String> by lazy {
        fun find(e: kotlinx.serialization.json.JsonElement): List<String> = when (e) {
            is JsonObject -> listOfNotNull(e["id"]?.jsonPrimitive?.content?.takeIf { e.containsKey("views_only") }) + e.values.flatMap(::find)
            is JsonArray -> e.flatMap(::find)
            else -> emptyList()
        }
        find(ui["sections"]!!).toSet().also { assertEquals(setOf("ops_health_infra", "ops_health_network"), it) }
    }

    private fun hierLeaves(nodes: JsonArray): List<String> = nodes.flatMap { n ->
        val kids = n.jsonObject["children"]?.jsonArray
        if (kids == null) listOf(n.jsonObject["id"]!!.jsonPrimitive.content) else hierLeaves(kids)
    }

    @Test
    fun `the hierarchy has the sections of the app in the app's order`() {
        // #2171 the API tree keeps /containers: the hierarchy splits the Projects section into Projects (Docs) and Containers (Apps), see gen_c3_hierarchy.split_sections
        val declared = ui["sections"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }.flatMap { listOf(it) }
        assertEquals(declared, hierarchy["sections"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals(ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content }, hierarchy["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    /** #2171 the pages a hierarchy section stands for: Projects = its Docs row, Containers = the Apps pages (a category page's projects hoisted, its `_all` view dropped). */
    private fun appPagesOf(nav: NavDecl, id: String): List<NavPage> {
        // #2219 the Apps pages are the hidden `containers` section's own pages
        return when (id) {
            "projects" -> nav.section("projects")!!.pages
            "containers" -> nav.section("containers")!!.pages.flatMap { p -> if (p.id.startsWith("cat-")) p.pages.filterNot { it.id.endsWith("_all") } else listOf(p) }
            else -> nav.section(id)!!.pages
        }
    }

    @Test
    fun `every section of the hierarchy has exactly the leaf pages the app nav builds`() {
        val nav = nav()
        hierarchy["sections"]!!.jsonArray.map { it.jsonObject }.forEach { s ->
            val id = s["id"]!!.jsonPrimitive.content
            // #2472 an app_only page (Configs > Source) is a device setting with no API route or MCP tool: no node of the hierarchy
            val appOnly = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == id }["pages"]?.jsonArray.orEmpty()
                .map { it.jsonObject }.filter { it["app_only"] != null }.map { it["id"]!!.jsonPrimitive.content }.toSet()
            val app = leaves(appPagesOf(nav, id).filterNot { it.id in appOnly })
            val hier = s["children"]?.jsonArray?.let { hierLeaves(it) } ?: emptyList()
            assertEquals("section $id: app leaf pages vs hierarchy leaves", app.sorted(), hier.sorted())
        }
    }

    @Test
    fun `the new categories are declared pages with a catalog map`() {
        val ops = Json.parseToJsonElement(File(appDir(), "data/ops_maps.json").readText()).jsonObject["maps"]!!.jsonObject
        val nav = nav()
        listOf("network" to "net_security", "configs" to "plugins")
            .forEach { (sec, page) ->
                val ids = nav.section(sec)!!.allPages().map { it.id }
                assertTrue("$page is not declared in $sec", page in ids)
                assertTrue("maps.hier_$page is missing from data/ops_maps.json (run data/gen_c3_hierarchy.py)", "hier_$page" in ops)
            }
    }

    @Test
    fun `the Containers filters and projects of the hierarchy are the declared ones`() {
        val cp = Json.parseToJsonElement(File(appDir(), "data/container_projects.json").readText()).jsonObject
        val c = hierarchy["containers"]!!.jsonObject
        assertEquals(cp["kinds"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }, c["filters"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals(cp["projects"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }, c["projects"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
    }

    @Test
    fun `a catalog map reads its rows with no derived source`() {
        val decl = Json.parseToJsonElement(File(appDir(), "data/ops_maps.json").readText()).jsonObject
        val secs = com.diegonmarcos.cloudc3.pages.OpsMaps.rows(decl, "hier_net_security")
        assertEquals(listOf("cloudy-c3-api routes", "cloudy-c3-mcp tools"), secs.map { it.title })
        assertTrue(secs.flatMap { it.rows }.any { it.name == "/security/*" && it.note.startsWith("also /network/home/net/security/") })  // #2047 Security moved with Topo to Network > VPN
        assertTrue(secs[1].rows.any { it.name.startsWith("c3_network ") })
    }
}
