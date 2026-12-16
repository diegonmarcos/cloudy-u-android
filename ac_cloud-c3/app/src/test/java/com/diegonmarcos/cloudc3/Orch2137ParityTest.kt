package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.cloudc3.pages.GhReleasesViewer
import com.diegonmarcos.cloudc3.pages.ModeStore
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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2137 field parity: the Orch section became Stores (rule 16, REORGANISE = new display, no field lost). The fixture test/fixtures/orch-2137-before.json
 * is the Orch declaration as main had it BEFORE the rename (captured from main, never regenerated): the section and its groups and pages, its Home rows,
 * its aliases, the data/orch_flow.json pipeline, its hierarchy nodes and route/tool map entries. Every one is still there under the renamed id (orch_x -> stores_x),
 * with the same label, icon, datasets, group, order, flow stage, lane, route and tool pattern; every old id still resolves; each property is proven red by a mutation.
 */
class Orch2137ParityTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private fun read(p: String) = Json.parseToJsonElement(File(appDir(), p).readText())
    private val before by lazy { read("test/fixtures/orch-2137-before.json").jsonObject }
    private val ui by lazy { read("build.json").jsonObject["ui"]!!.jsonObject }
    private fun String.ren(): String = if (this == "orch") "stores" else if (startsWith("orch_")) "stores_" + removePrefix("orch_") else if (startsWith("orch/")) "stores/" + removePrefix("orch/").split("/").joinToString("/") { it.ren() } else this
    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content
    private fun JsonObject.ids(k: String) = this[k]!!.jsonArray.map { it.jsonPrimitive.content.ren() }
    private val aliases by lazy { Declarations.parseAliases(ui["aliases"]!!.toString()) }
    private fun navOf(sections: String) = NavDecl.parse(sections, ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
    private val nav by lazy { navOf(ui["sections"]!!.toString()) }

    private fun storesOf(sections: JsonArray): JsonObject? = sections.map { it.jsonObject }.firstOrNull { it.s("id") == "stores" }

    /** Every field of the old Orch section that is not in [sec] (the new Stores section), as text; empty = nothing lost. */
    private fun lostFields(sec: JsonObject?): List<String> {
        if (sec == null) return listOf("the stores section is gone")
        val old = before["section"]!!.jsonObject
        val out = mutableListOf<String>()
        if (sec.s("label") != "Stores") out += "section label is ${sec.s("label")}"
        for ((k, v) in old) if (k !in setOf("id", "label", "_doc", "pages", "groups") && sec[k] != v) out += "section field $k changed"
        if (sec.s("_doc").isNullOrBlank()) out += "section _doc lost"
        val newPages = sec["pages"]!!.jsonArray.map { it.jsonObject }.associateBy { it.s("id")!! }
        for (op in old["pages"]!!.jsonArray.map { it.jsonObject }) {
            val id = op.s("id")!!.ren()
            val np = newPages[id] ?: run { out += "page $id is gone"; null } ?: continue
            for ((k, v) in op) when (k) {
                "id" -> Unit
                "_doc" -> if (np.s("_doc").isNullOrBlank()) out += "$id _doc lost"
                else -> if (np[k] != v) out += "$id field $k: $v became ${np[k]}"
            }
        }
        // the old groups are kept whole and in order (the new Progress group is added before them)
        val newGroups = sec["groups"]!!.jsonArray.map { it.jsonObject }
        for (og in old["groups"]!!.jsonArray.map { it.jsonObject }) {
            val ng = newGroups.firstOrNull { it.s("id") == og.s("id") } ?: run { out += "group ${og.s("id")} is gone"; null } ?: continue
            if (ng.s("label") != og.s("label") || ng.s("icon") != og.s("icon")) out += "group ${og.s("id")} label or icon changed"
            if (ng.ids("pages") != og.ids("pages")) out += "group ${og.s("id")} pages ${ng.ids("pages")} != ${og.ids("pages")}"
        }
        val order = newGroups.mapNotNull { it.s("id") }.filter { it in old["groups"]!!.jsonArray.map { g -> g.jsonObject.s("id") } }
        if (order != old["groups"]!!.jsonArray.map { it.jsonObject.s("id")!! }) out += "group order changed: $order"
        return out
    }

    @Test
    fun `nothing of the Orch section is lost - every page, group, label, icon, dataset and field is declared under its stores id`() {
        assertEquals(emptyList<String>(), lostFields(storesOf(ui["sections"]!!.jsonArray)))
    }

    @Test
    fun `the old Orch ids all still resolve to the renamed place (section, every page, every alias)`() {
        assertEquals(Target("stores"), C3Nav.resolve(nav, aliases, "orch"))
        for (p in before["section"]!!.jsonObject["pages"]!!.jsonArray.map { it.jsonObject.s("id")!! })
            assertEquals("$p", Target("stores", p.ren()), C3Nav.resolve(nav, aliases, p))
        for ((k, v) in before["alias_pages"]!!.jsonObject) {
            val want = v.jsonPrimitive.content.ren()
            val got = C3Nav.resolve(nav, aliases, k)
            assertEquals("alias $k", want.substringAfter('/'), got?.page ?: got?.section)
        }
        // a deep link written the old way (the launcher shortcut page:c3/<id>) and the old tree id
        assertEquals(Target("stores", "stores_dagu"), C3Nav.resolve(nav, aliases, "orch_dagu"))
        assertEquals(Target("stores", "stores_home"), C3Nav.resolve(nav, aliases, "orch_flow"))
    }

    @Test
    fun `Home rows, the pipeline flow and the lanes keep every declared stage, open target and pipeline`() {
        val home = ui["home"]!!.jsonObject
        assertEquals(before["home_section_rows"]!!.jsonPrimitive.content.ren(), home["section_rows"]!!.jsonObject["stores"]!!.jsonPrimitive.content.ren())
        for ((k, v) in before["home_pages"]!!.jsonObject) assertEquals("home row $k", v.jsonPrimitive.content.ren(), home["pages"]!!.jsonObject[k.ren()]?.jsonPrimitive?.content?.ren())
        val flowOld = before["orch_flow"]!!.jsonObject
        val flowNew = read("data/orch_flow.json").jsonObject
        assertEquals(flowOld["stages"]!!.jsonArray.map { it.jsonObject.s("id") }, flowNew["stages"]!!.jsonArray.map { it.jsonObject.s("id") })
        for ((i, st) in flowOld["stages"]!!.jsonArray.withIndex()) {
            val n = flowNew["stages"]!!.jsonArray[i].jsonObject
            assertEquals(st.jsonObject.s("label"), n.s("label")); assertEquals(st.jsonObject["from"], n["from"])
            assertEquals(st.jsonObject.s("open")!!.ren(), n.s("open"))
        }
        assertEquals(flowOld["pipelines"], flowNew["pipelines"])
        for (k in flowOld.keys - setOf("stages", "pipelines", "_doc")) assertEquals("flow field $k", flowOld[k], flowNew[k])
        assertTrue("the flow doc is kept", !flowNew["_doc"]?.jsonPrimitive?.content.isNullOrBlank())
    }

    private fun leaves(n: JsonObject, prefix: String, out: MutableMap<String, JsonObject>) {
        val p = prefix + n.s("id")
        val kids = n["children"]?.jsonArray
        if (kids == null) out[p] = n else kids.forEach { leaves(it.jsonObject, "$p/", out) }
    }

    @Test
    fun `the hierarchy (MCP catalogue tree) and the route and tool map keep every Orch node, label, route and tool pattern under stores`() {
        val oldLeaves = mutableMapOf<String, JsonObject>().also { leaves(before["hierarchy"]!!.jsonObject, "", it) }
        val h = read("data/c3_hierarchy.json").jsonObject["sections"]!!.jsonArray.map { it.jsonObject }.first { it.s("id") == "stores" }
        val newLeaves = mutableMapOf<String, JsonObject>().also { leaves(h, "", it) }
        assertEquals("the section label", "Stores", h.s("label"))
        for ((path, o) in oldLeaves) {
            val n = newLeaves[path.ren()] ?: error("hierarchy node $path (${path.ren()}) is gone")
            assertEquals("$path label", o.s("label"), n.s("label")); assertEquals("$path api", o["api"], n["api"]); assertEquals("$path mcp", o["mcp"], n["mcp"])
        }
        val map = read("data/c3_hierarchy_map.json").jsonObject["nodes"]!!.jsonObject
        for ((path, v) in before["map"]!!.jsonObject) assertEquals("map $path", v, map[path.ren()])
        assertEquals("only the #2137 progress pages and the #2149 factory floor are new", setOf("stores/factory/stores_factory", "stores/factory/stores_registry", "stores/factory/stores_matrix", "stores/factory/stores_artifact", "stores/factory/stores_host/catalog", "stores/factory/stores_host/installed", "stores/factory/stores_host/history", "stores/progress/stores_builds", "stores/progress/stores_installs"), newLeaves.keys - oldLeaves.keys.map { it.ren() }.toSet())
        assertEquals(listOf("/ship/progress"), newLeaves["stores/progress/stores_builds"]!!["api"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `every old Orch page still has its fragment - the dispatch maps each stores id to the class Orch used`() {
        val src = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages/TabFragments.kt").readText()
        val body = src.substringAfter("class StoresFragment").substringBefore("\n}\n")
        val want = mapOf("stores_home" to "OrchHomeFragment", "stores_workflows" to "OrchWorkflowsFragment", "stores_deploys" to "OrchDeploysFragment", "stores_agents" to "AgentsFragment",
            "stores_dagu" to "DaguFragment", "stores_gh_releases" to "GhReleasesViewerFragment", "stores_ghcr" to "OrchRegistryFragment", "stores_builds" to "StoresBuildsFragment", "stores_installs" to "StoresInstallsFragment")
        for ((id, cls) in want) assertTrue("$id -> $cls", Regex(""""$id"\s*->\s*$cls\.""").containsMatchIn(body) || Regex(""""$id"\s*->\s*$cls\(""").containsMatchIn(body))
        assertTrue("the shell dispatches the stores tab", File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/MainActivity.kt").readText().contains(""""stores" -> StoresFragment()"""))
    }

    @Test
    fun `the remembered GH Releases mode moves from the old page id to the new one, once`() {
        class Fake(val m: MutableMap<String, String> = mutableMapOf()) : ModeStore { override fun get(page: String, default: String) = m[page] ?: default; override fun set(page: String, mode: String) { m[page] = mode } }
        val f = Fake(mutableMapOf("orch_gh_releases" to "graph"))
        assertEquals("graph", GhReleasesViewer.migrate(f)); assertEquals("graph", f.m["stores_gh_releases"])
        f.m["stores_gh_releases"] = "table"; assertEquals("the new key wins afterwards", "table", GhReleasesViewer.migrate(f))
        assertEquals("table", GhReleasesViewer.migrate(Fake()))
    }

    @Test
    fun `mutation - dropping a page, a group, a dataset or relabelling turns the parity red`() {
        val secs = ui["sections"]!!.jsonArray
        val sec = storesOf(secs)!!
        fun mutate(f: (MutableMap<String, JsonElement>) -> Unit): JsonObject = JsonObject(sec.toMutableMap().also(f))
        val pages = sec["pages"]!!.jsonArray
        assertTrue("page dropped", lostFields(mutate { it["pages"] = JsonArray(pages.filter { p -> p.jsonObject.s("id") != "stores_ghcr" }) }).any { it.contains("stores_ghcr is gone") })
        assertTrue("label changed", lostFields(mutate { it["pages"] = JsonArray(pages.map { p -> if (p.jsonObject.s("id") == "stores_dagu") JsonObject(p.jsonObject + ("label" to JsonPrimitive("Dag"))) else p }) }).any { it.contains("stores_dagu field label") })
        assertTrue("dataset dropped", lostFields(mutate { it["pages"] = JsonArray(pages.map { p -> if (p.jsonObject.s("id") == "stores_workflows") JsonObject(p.jsonObject + ("datasets" to JsonArray(emptyList()))) else p }) }).any { it.contains("datasets") })
        assertTrue("group dropped", lostFields(mutate { it["groups"] = JsonArray(sec["groups"]!!.jsonArray.filter { g -> g.jsonObject.s("id") != "registries" }) }).any { it.contains("group registries is gone") })
        assertTrue("section gone", lostFields(null).isNotEmpty())
        assertTrue("label still Orch", lostFields(mutate { it["label"] = JsonPrimitive("Orch") }).any { it.contains("section label") })
    }
}
