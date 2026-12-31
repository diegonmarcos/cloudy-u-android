package com.diegonmarcos.clouddrive.runtime

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.sync.line
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 every page of the app is accounted for on the web, and the web's Configs ▸ Fsync list carries the fields of the APK's. */
class WebCoverageTest {

    private val root = File(System.getProperty("user.dir")!!).let { if (File(it, "build.json").isFile) it else it.parentFile }
    private val buildJson = Json.parseToJsonElement(File(root, "build.json").readText()).jsonObject
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    @Test fun `every declared page is drawn from shared code or needs the phone with a reason`() {
        val pages = buildJson.getValue("ui").jsonObject.getValue("sections").jsonArray.map { it.jsonObject }.flatMap { s ->
            val id = s.text("id")
            val leaves = s["pages"]?.jsonArray?.map { it.jsonObject.text("id") }.orEmpty()
            if (leaves.isEmpty()) listOf(id to "") else leaves.map { id to it }
        }
        val unavailable = buildJson.getValue("web").jsonObject.getValue("unavailable").jsonArray.map { it.jsonObject }
        unavailable.forEach { assertTrue("no seam or reason in $it", it.text("seam").isNotBlank() && it.text("reason").isNotBlank()) }
        val needs = unavailable.map { it.text("page") }
        assertEquals("a page declared twice", needs.size, needs.toSet().size)
        val (drawn, rest) = pages.partition { (s, p) -> "$s/$p" in WebCoverage.drawn }
        assertEquals("a drawn key that names no page", WebCoverage.drawn, drawn.map { (s, p) -> "$s/$p" }.toSet())
        assertEquals(needs.toSet(), rest.map { (s, p) -> p.ifEmpty { s } }.toSet())
        assertTrue("a page both drawn and unavailable", drawn.none { (s, p) -> p.ifEmpty { s } in needs })
    }

    @Test fun `the fsync servers are the declared connections of the declared kinds, every row field kept`() {
        val text = File(root, "data/drive-connections.json").readText()
        val sync = buildJson.getValue("ui").jsonObject.getValue("sync").jsonObject.getValue("config_fsync")
        val kinds = Declarations.parseFsyncKinds("""{"config_fsync":$sync}""")
        assertTrue(kinds.isNotEmpty())
        val source = Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }.filter { it.text("kind") in kinds }
        val rows = RuntimeLists.fsyncServers(Declarations.parseConnections(text), kinds).map { it.line() }
        assertEquals(source.size, rows.size)
        source.zip(rows).forEach { (s, r) ->
            fun f(key: String) = s[key]?.jsonPrimitive?.content.orEmpty()
            assertEquals(listOf(f("name"), f("kind"), f("endpoint"), f("status"), f("reason"), f("notes")), listOf(r.name, r.kind, r.endpoint, r.status, r.reason, r.notes))
        }
    }
}
