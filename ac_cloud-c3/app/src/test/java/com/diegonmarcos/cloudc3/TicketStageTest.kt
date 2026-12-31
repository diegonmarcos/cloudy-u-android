package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.StoresTickets
import com.diegonmarcos.cloudc3.pages.TicketStage
import com.diegonmarcos.cloudc3.pages.thumbPaths
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #2490 the shared Stage write and thumbnail list: the same requests, commit message and notes the APK's StoresStore made before the move. */
class TicketStageTest {
    private val doc = """{"id":"4","subject":"x","status":"pending","metadata":{"stage":"designing"}}"""
    private val answer = """{"sha":"abc123","encoding":"base64","content":"${Base64.getEncoder().encodeToString(doc.encodeToByteArray())}"}"""
    private val at = "2027-01-15T00:00:00Z"

    private class Call(val method: String, val url: String, val body: String?)

    private fun run(id: String = "4", read: Int = 200, write: Int = 200): Pair<TicketStage.Outcome, List<Call>> {
        val calls = ArrayList<Call>()
        val out = TicketStage.switch(id, "tasks/s/4.json", "compiling", at, null) { m, u, b ->
            calls += Call(m, u, b)
            if (m == "GET") TicketStage.Reply(read, answer) else TicketStage.Reply(write, "{}")
        }
        return out to calls
    }

    @Test
    fun `a switch reads the ticket file and commits its new stage over the same sha`() {
        val (out, calls) = run()
        assertEquals("#4 switched to compiling", out.note)
        assertEquals(listOf("GET", "PUT"), calls.map { it.method })
        assertEquals(TicketStage.url("tasks/s/4.json"), calls[0].url)
        assertEquals(calls[0].url, calls[1].url)
        val put = Json.parseToJsonElement(calls[1].body!!).jsonObject
        assertEquals("#4 stage compiling (switched in Cloud C3)", put.getValue("message").jsonPrimitive.content)
        assertEquals("abc123", put.getValue("sha").jsonPrimitive.content)
        assertEquals(StoresTickets.switched(doc, "4", "compiling", at), Base64.getDecoder().decode(put.getValue("content").jsonPrimitive.content).decodeToString())
        assertEquals(StoresTickets.withSwitch(null, "4", "compiling", at), out.switched)
    }

    @Test
    fun `a failed read, another ticket and a failed write each say why and record no switch`() {
        val (noRead, one) = run(read = 404)
        assertEquals("stage not switched: GitHub HTTP 404 reading tasks/s/4.json", noRead.note)
        assertEquals(1, one.size)
        val (other, two) = run(id = "5")
        assertEquals("stage not switched: tasks/s/4.json is not ticket #5", other.note)
        assertEquals(1, two.size)
        val (noWrite, _) = run(write = 409)
        assertEquals("stage not switched: GitHub HTTP 409 writing tasks/s/4.json", noWrite.note)
        listOf(noRead, other, noWrite).forEach { assertNull(it.switched) }
    }

    @Test
    fun `images and html mocks get a thumbnail, other assets do not`() {
        assertEquals(listOf("a/1/shot.png", "a/1/mock.html"), thumbPaths(mapOf("assets" to "a/1/shot.png\na/1/notes.txt\na/1/mock.html")))
        assertEquals(emptyList<String>(), thumbPaths(emptyMap()))
    }
}
