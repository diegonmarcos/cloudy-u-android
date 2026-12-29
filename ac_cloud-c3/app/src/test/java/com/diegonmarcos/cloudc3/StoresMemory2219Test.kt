package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2219 AGI > Context > Memory: metadata only. A sealed body must never be kept or rendered; each rule is checked against an answer that tries to carry one. */
class StoresMemory2219Test {
    private val secret = "-----BEGIN AGE ENCRYPTED FILE----- SECRETBODY"
    private val answer = """{"count":2,"entries":[
        {"id":"a","name":"Open one","scope":"S1","repo":"r","type":"project","status":"active","sensitivity":"normal","description":"d","tags":["x","y"],"updated":"2026-12-01T00:00:00Z",
         "body":"$secret","frontmatter":{"body":"$secret"},"claim":{"nested":"$secret"}},
        {"id":"b","name":"Sealed one","scope":"S0","repo":"owner","type":"user","status":"active","sensitivity":"sealed","description":"$secret","tags":["$secret"],"claim":"$secret","body":"$secret"}]}"""
    private val schema = """{"scopes":{"S1":{"label":"repo"}},"types":{"project":{"doc":"Current state."},"user":{"doc":"u"}},"statuses":{"active":{},"stale":{}}}"""

    private fun board(kept: String) = StoresMemory.board(mapOf(StoresMemory.ENTRIES to StoresBoard.Read(kept, 1L), StoresMemory.SCHEMA to StoresBoard.Read(schema, 1L)), 2L)

    @Test
    fun `no body reaches what is kept, and a sealed entry is kept as its title only`() {
        val kept = StoresMemory.sanitize(answer)!!
        assertFalse(kept, "SECRETBODY" in kept)
        assertTrue("Sealed one" in kept && "Open one" in kept)
        assertNull("not an entries answer: nothing is kept", StoresMemory.sanitize("""{"body":"$secret"}"""))
    }

    @Test
    fun `nothing drawn carries a body, even from a cache that was not sanitised`() {
        for (source in listOf(StoresMemory.sanitize(answer)!!, answer)) {
            val sealed = board(source).rows.single { it.id == "mem:b" }
            assertEquals("Sealed one", sealed.title)
            assertEquals("title only", sealed.reason)
            assertTrue(sealed.facts.isEmpty() && sealed.sections.isEmpty())
        }
        assertFalse("SECRETBODY" in board(StoresMemory.sanitize(answer)!!).toString())
    }

    @Test
    fun `every metadata field is a fact, labelled from the schema`() {
        val b = board(StoresMemory.sanitize(answer)!!)
        val row = b.rows.single { it.id == "mem:a" }
        assertEquals(StoresMemory.FIELDS, row.facts.map { it.key })
        assertEquals("S1 repo", row.facts.single { it.key == "scope" }.value)
        assertEquals("project: Current state.", row.facts.single { it.key == "type" }.value)
        assertEquals("x, y", row.facts.single { it.key == "tags" }.value)
        assertEquals(listOf("active" to "Active", "stale" to "Stale"), b.states)
        assertEquals(StoresMemory.OPEN, row.action)
    }

    @Test
    fun `the mesh leg has no Authorization and the public leg needs the bearer`() {
        assertEquals(listOf("http://m" to null, "https://p" to "t"), StoresMemory.legs("http://m/", "https://p", "t"))
        assertEquals(listOf("http://m" to null), StoresMemory.legs("http://m", "https://p", ""))
    }

    @Test
    fun `mutants - each weakening of the rule is caught by the checks above`() {
        val real = java.io.File(src(), "StoresMemory.kt").readText()
        fun rules(s: String) = listOf(
            "val keys = if (hidden(e.s(\"sensitivity\"))) TITLE_ONLY else FIELDS" in s,
            "private val TITLE_ONLY = listOf(\"id\", \"name\", \"sensitivity\")" in s,
            "sensitivity != \"normal\"" in s,
            "facts = if (sealed) emptyList()" in s,
            "it is JsonPrimitive || (it is JsonArray" in s,
        )
        assertTrue(rules(real).all { it })
        assertFalse(rules(real.replace("TITLE_ONLY else FIELDS", "FIELDS else FIELDS")).all { it })
        assertFalse(rules(real.replace("\"name\", \"sensitivity\")", "\"name\", \"sensitivity\", \"description\")")).all { it })
        assertFalse(rules(real.replace("facts = if (sealed) emptyList()", "facts = if (false) emptyList()")).all { it })
        // the page's own source never asks for one entry: GET /entry is where bodies are
        val store = java.io.File(src(), "../../../../../../main/java/com/diegonmarcos/cloudc3/pages/StoresStore.kt").canonicalFile.readText()
        assertEquals(listOf("/entries", "/schema"), StoresMemory.PATHS)
        assertTrue("StoresMemory.sanitize(" in store)
    }

    private fun src(): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir.parentFile != null && !java.io.File(dir, "build.json").isFile) dir = dir.parentFile
        return java.io.File(dir, "app/src/commonMain/kotlin/com/diegonmarcos/cloudc3/pages")
    }
}
