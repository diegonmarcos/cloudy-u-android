package com.diegonmarcos.cloudbrowser

import com.diegonmarcos.cloudbrowser.webagent.CdpHttp
import com.diegonmarcos.cloudbrowser.webagent.CdpSession
import com.diegonmarcos.cloudbrowser.webagent.Refused
import com.diegonmarcos.cloudbrowser.webagent.TextOnly
import com.diegonmarcos.cloudbrowser.webagent.WebAgentDecl
import com.diegonmarcos.cloudbrowser.webagent.WebGoal
import com.diegonmarcos.cloudbrowser.webagent.WebGuards
import com.diegonmarcos.cloudbrowser.webagent.WebJob
import com.diegonmarcos.cloudbrowser.webagent.WebPrimitives
import com.diegonmarcos.cloudbrowser.webagent.WebTransport
import com.diegonmarcos.superapp.browser.AgentLoop
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** #2261 the WebView engines: the declaration, the guards, the primitives, the goal loop, a text transcript and one page picture to the model, the DevTools client. */
class WebAgentTest {
    private val ui = JSONObject(File("../build.json").readText()).getJSONObject("ui")
    private val decl = WebAgentDecl(ui.getJSONObject("domains").getJSONObject("webview"))
    private val guards = WebGuards(decl.blockedHosts)

    private val picture = "/9j/4AAQ" + "A".repeat(4000)

    private class FakeTransport(private val field: JSONObject = JSONObject(), private val picture: String = "", var url: String = "https://a.example/") : WebTransport {
        val done = mutableListOf<String>()
        override fun eval(body: String): Any? = when {
            body == WebPrimitives.READ -> JSONObject().put("url", url).put("title", "A").put("text", "hello").put("elements", JSONArray()).toString()
            "getBoundingClientRect" in body -> JSONObject(field.toString()).put("x", 1).put("y", 2).toString()
            body == "return location.href" -> url
            body == "return document.title" -> "A"
            else -> true
        }
        override fun tap(x: Double, y: Double) { done += "tap" }
        override fun type(selector: String, text: String) { done += "type $text" }
        override fun navigate(url: String) { done += "go $url"; this.url = url }
        override fun screenshot() = picture
    }

    private fun refused(f: () -> Unit): Boolean = try { f(); false } catch (e: Refused) { true }

    @Test fun twoEnginesOneInProcessOneOverDevTools() {
        assertEquals(listOf("opendive" to "in_process", "webbrain" to "cdp"), decl.engines.map { it.id to it.transport })
        assertEquals(listOf("read", "click", "fill", "navigate", "tabs", "scroll", "screenshot", "run_goal", "status", "stop"), decl.methods)
        assertTrue(decl.vision)
        assertTrue(decl.model.endsWith("/free"))
        assertEquals(listOf("wa_read", "wa_click", "wa_fill", "wa_navigate", "wa_scroll"), decl.tools.map { it.id })
    }

    @Test fun thePhoneItselfIsNeverOpened() {
        listOf("http://localhost:8002/__app__", "http://127.0.0.1/", "http://127.1.2.3/", "http://[::1]:8/", "http://2130706433/", "http://0x7f000001/",
            "http://cloud.app:8003/", "http://x.localhost/", "file:///sdcard/x", "content://a/b", "javascript:alert(1)").forEach {
            assertNotNull(it, guards.refuseUrl(it))
        }
        assertNull(guards.refuseUrl("https://example.org/a?b=1"))
        assertNull(guards.refuseUrl("http://service.mesh.diegonmarcos.com:3000/"))
    }

    @Test fun aClickThatLandsOnThePhoneIsLeft() {
        val t = FakeTransport(url = "http://127.0.0.1:8002/__app__")
        assertTrue(refused { WebPrimitives(t, guards).click(1) })
        assertEquals("go about:blank", t.done.last())
    }

    @Test fun passwordCardAndCodeFieldsAreNeverFilled() {
        listOf(JSONObject().put("type", "password"), JSONObject().put("autocomplete", "cc-number"), JSONObject().put("autocomplete", "one-time-code"),
            JSONObject().put("name", "user_password"), JSONObject().put("id", "cvv")).forEach { field ->
            val t = FakeTransport(field)
            assertTrue(field.toString(), refused { WebPrimitives(t, guards).fill(1, "x", false) })
            assertEquals(emptyList<String>(), t.done)
        }
        val t = FakeTransport(JSONObject().put("name", "q"))
        WebPrimitives(t, guards).fill(1, "kotlin", false)
        assertEquals(listOf("tap", "type kotlin"), t.done)
    }

    private fun turns(vararg t: AgentLoop.ModelTurn): Pair<MutableList<String>, (JSONArray) -> AgentLoop.ModelTurn> {
        val sent = mutableListOf<String>()
        var i = 0
        return sent to { m: JSONArray -> sent += m.toString(); t[i++] }
    }

    @Test fun theGoalLoopObservesActsAndAnswers() {
        val t = FakeTransport(JSONObject().put("name", "q"), picture)
        val job = WebJob("j", "opendive", "search kotlin")
        val (sent, model) = turns(
            AgentLoop.ModelTurn(null, listOf(AgentLoop.Call("1", "wa_fill", JSONObject().put("ref", 1).put("text", "kotlin")))),
            AgentLoop.ModelTurn("done: found", emptyList()))
        WebGoal(decl, WebPrimitives(t, guards)).run(job, "p", 12, model)
        assertEquals(WebJob.DONE, job.state)
        assertEquals("done: found", job.answer)
        assertEquals(listOf("fill 1"), job.steps())
        assertEquals(listOf("tap", "type kotlin"), t.done)
        assertTrue("the first turn carries the page text", "hello" in sent.first())
        assertEquals("each turn carries exactly one page picture, never the earlier ones", listOf(1, 1), sent.map { it.replace("\\/", "/").split("data:image/jpeg;base64,").size - 1 })
    }

    @Test fun withVisionOffNoPictureReachesTheModel() {
        val off = WebAgentDecl(JSONObject(decl.root.toString()).put("vision", false))
        val (sent, model) = turns(AgentLoop.ModelTurn("done", emptyList()))
        WebGoal(off, WebPrimitives(FakeTransport(picture = picture), guards)).run(WebJob("j", "opendive", "g"), "p", 3, model)
        assertTrue(sent.single().let { picture.take(12) !in it.replace("\\/", "/") })
    }

    /** The mutant: a transcript that stores the picture, as an image part or as text, must go red at the transcript door. */
    @Test fun aPictureAttachedToTheTranscriptIsRefused() {
        val part = JSONArray().put(JSONObject().put("role", "user").put("content",
            JSONArray().put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$picture")))))
        assertTrue(refused { TextOnly.check(part) })
        assertTrue(refused { TextOnly.check(JSONArray().put(JSONObject().put("role", "tool").put("content", picture))) })
        assertTrue(refused { TextOnly.check(JSONArray().put(JSONObject().put("role", "user").put("content", "see data:image/png;base64,AAAA"))) })
        assertEquals(1, TextOnly.check(JSONArray().put(JSONObject().put("role", "user").put("content", "plain page text"))).length())
    }

    @Test fun aStoppedGoalCallsNoModel() {
        val job = WebJob("j", "webbrain", "g").also { it.stopped = true }
        WebGoal(decl, WebPrimitives(FakeTransport(), guards)).run(job, "p", 3) { error("the model was called") }
        assertEquals(WebJob.STOPPED, job.state)
    }

    private fun frame(text: String): ByteArray {
        val b = text.toByteArray()
        val head = if (b.size < 126) byteArrayOf(0x81.toByte(), b.size.toByte()) else byteArrayOf(0x81.toByte(), 126, (b.size shr 8).toByte(), b.size.toByte())
        return head + b
    }

    @Test fun theDevToolsClientSpeaksMaskedFramesAndSkipsEvents() {
        val list = """[{"type":"page","webSocketDebuggerUrl":"ws://localhost/devtools/page/1"}]"""
        val http = "HTTP/1.1 200 OK\r\nContent-Length: ${list.length}\r\n\r\n$list"
        assertEquals(1, CdpHttp.targets(ByteArrayInputStream(http.toByteArray()), ByteArrayOutputStream()).length())
        val out = ByteArrayOutputStream()
        val long = "x".repeat(300)
        val s = CdpSession(ByteArrayInputStream(frame("""{"method":"Page.event"}""") + frame("""{"id":1,"result":{"v":"$long"}}""")), out)
        assertEquals(long, s.call("Runtime.evaluate", JSONObject().put("expression", "1")).getString("v"))
        val sent = out.toByteArray()
        assertEquals("final text frame", 0x81, sent[0].toInt() and 0xff)
        assertTrue("client frames are masked", sent[1].toInt() and 0x80 != 0)
        val n = sent[1].toInt() and 0x7f
        val start = if (n == 126) 4 else 2
        val mask = sent.copyOfRange(start, start + 4)
        val payload = sent.copyOfRange(start + 4, sent.size).mapIndexed { k, c -> (c.toInt() xor mask[k % 4].toInt()).toByte() }.toByteArray()
        assertEquals("Runtime.evaluate", JSONObject(String(payload)).getString("method"))
        assertTrue(refused { CdpHttp.upgrade(ByteArrayInputStream("HTTP/1.1 403 Forbidden\r\n\r\n".toByteArray()), ByteArrayOutputStream(), "/devtools/page/1") })
    }
}
