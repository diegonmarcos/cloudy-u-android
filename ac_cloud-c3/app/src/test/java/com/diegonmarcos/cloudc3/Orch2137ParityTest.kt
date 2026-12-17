package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.superapp.bottomnav.NavDecl
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2137 field parity, kept through the #2168 redesign: the Orch section became Stores (rule 16). The fixture test/fixtures/orch-2137-before.json is the Orch declaration as
 * main had it BEFORE the rename (captured from main, never regenerated). #2168 deleted the pages Apps, Home and Agents by owner order and merged Dagu into Workflows, so an old
 * PAGE is no longer declared under its own id: what must hold is that EVERY old id (section, page, alias) still resolves to a declared place, that the Home row source is kept,
 * and that every route and tool pattern the old hierarchy nodes owned is still owned by some Stores node. Each property is proven red by a mutation.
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
    private val aliases by lazy { Declarations.parseAliases(ui["aliases"]!!.toString()) }
    private val nav by lazy { NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content) }

    /** The old ids that do not resolve to a declared page of the nav (empty = every old id still opens somewhere real). */
    private fun unresolved(al: Declarations.Aliases): List<String> {
        val ids = before["section"]!!.jsonObject["pages"]!!.jsonArray.map { it.jsonObject.s("id")!! } + before["alias_pages"]!!.jsonObject.keys + listOf("orch")
        return ids.filter { id ->
            val t = C3Nav.resolve(nav, al, id)
            t == null || (t.page != null && nav.section(t.section)?.allPages()?.none { it.id == t.page } != false)
        }
    }

    @Test
    fun `every old Orch id still resolves to a declared place`() {
        assertEquals(emptyList<String>(), unresolved(aliases))
        assertEquals(Target("stores"), C3Nav.resolve(nav, aliases, "orch"))
        assertEquals(Target("stores", "stores_workflows"), C3Nav.resolve(nav, aliases, "orch_dagu"))
        assertEquals(Target("stores", "stores_workflows"), C3Nav.resolve(nav, aliases, "orch_flow"))
    }

    @Test
    fun `the Home row source of the Stores section is kept`() {
        val home = ui["home"]!!.jsonObject
        assertEquals(before["home_section_rows"]!!.jsonPrimitive.content.ren(), home["section_rows"]!!.jsonObject["stores"]!!.jsonPrimitive.content.ren())
    }

    private fun patterns(n: JsonObject, k: String): List<String> = n[k]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
    private fun leaves(n: JsonObject, out: MutableList<JsonObject>) {
        val kids = n["children"]?.jsonArray
        if (kids == null) out += n else kids.forEach { leaves(it.jsonObject, out) }
    }

    @Test
    fun `every route and tool pattern of the old Orch hierarchy nodes is still owned by a Stores node`() {
        val old = mutableListOf<JsonObject>().also { leaves(before["hierarchy"]!!.jsonObject, it) }
        val h = read("data/c3_hierarchy.json").jsonObject["sections"]!!.jsonArray.map { it.jsonObject }.first { it.s("id") == "stores" }
        val now = mutableListOf<JsonObject>().also { leaves(h, it) }
        val ownedApi = now.flatMap { patterns(it, "api") }.toSet()
        val ownedMcp = now.flatMap { patterns(it, "mcp") }.toSet()
        for (o in old) {
            for (a in patterns(o, "api")) assertTrue("route $a of ${o.s("id")} is no longer owned", a in ownedApi)
            for (m in patterns(o, "mcp")) assertTrue("tool $m of ${o.s("id")} is no longer owned", m in ownedMcp)
        }
        assertEquals(listOf("/ship/progress"), now.first { it.s("id") == "stores_builds" }["api"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun `mutation - dropping an alias or a page turns the parity red`() {
        assertEquals(emptyList<String>(), unresolved(aliases))
        val a = ui["aliases"]!!.jsonObject
        val pages = JsonObject(a["pages"]!!.jsonObject.filterKeys { it != "orch_dagu" })
        val mutated = Declarations.parseAliases(JsonObject(a + ("pages" to pages)).toString())
        assertTrue("orch_dagu unresolved without its alias", "orch_dagu" in unresolved(mutated))
        assertNull(C3Nav.resolve(nav, mutated, "orch_dagu"))
        assertNotNull(C3Nav.resolve(nav, aliases, "orch_dagu"))
    }
}
