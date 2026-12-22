package com.diegonmarcos.cloudsuperintel.specialists

import com.diegonmarcos.superapp.aiengine.AiEngine
import com.diegonmarcos.superapp.aiengine.AiRoute
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2217 A4 libs:ai-engine AiRoute, each rule of plan 8.4 against a fake gateway (mesh and public) and a fake Cloud SI
 * binder that runs the REAL on-device specialists: the roads in order, what falls through, the two refusals that must
 * NOT fall through (blocked_pii, a 4xx about the request), and the typed refusals at the end.
 */
class AiRouteTest {
    private val ok = """{"task":"nlp/lang-detect","result":{"lang":"spa"},"route_taken":"gateway:local","latency_ms":1,"cost_usd":0.0,"request_id":"g"}"""
    private fun err(type: String) = """{"error":{"type":"$type","message":"$type here"}}"""

    /** A fake gateway: per base URL, a scripted answer or a transport failure; it records every call. */
    private class Gw(val answers: Map<String, () -> Pair<Int, String>>) : AiRoute.Http {
        val calls = ArrayList<Pair<String, Map<String, String>>>()
        override fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String> {
            calls += url to headers
            val a = answers.entries.firstOrNull { url.startsWith(it.key) }?.value ?: throw java.net.ConnectException("refused")
            return a()
        }
    }

    private val experts = LocalExperts(LocalExperts.Bundle.parse(File("../test/fixtures/c3ml/device-bundle.json").readText()))

    /** A fake Cloud SI: the real SpecialistsCore.route over the real specialists, with declared states. */
    private class Si(val states: Map<String, String>, val ex: LocalExperts?) : AiRoute.Local {
        var calls = 0
        override fun specialists() = states.map { (task, st) -> AiEngine.SpecialistInfo(LocalExperts.TASKS.getValue(task), task, "tiny", task, st) }
        override fun route(requestJson: String): String { calls++; return SpecialistsCore.route(requestJson, ex, "si") }
    }

    private val mesh = "http://c3-ml-routing-api.mesh.example:4190"
    private val pub = "https://example.org/ai/ml"
    private val es = JSONObject().put("text", "Su pedido ha sido enviado y llegará mañana por la tarde a su domicilio.")

    private fun route(gw: Gw, si: Si?, bearer: String? = "tok", task: String = "nlp/lang-detect", payload: JSONObject = es) =
        AiRoute(mesh, pub, { bearer }, "si-engine", gw, si).route(task, payload)

    @Test fun theMeshAnswersFirst() {
        val gw = Gw(mapOf(mesh to { 200 to ok }))
        val a = route(gw, Si(mapOf("nlp/lang-detect" to "ready"), experts))
        assertTrue(a is AiRoute.Answer.Ok); assertEquals("gateway:local", a.routeTaken)
        assertEquals(1, gw.calls.size)
        assertEquals("si-engine", gw.calls[0].second["X-C3-Service"])
        assertTrue("no bearer on the mesh", "Authorization" !in gw.calls[0].second)
    }

    @Test fun aDownMeshFallsToThePublicAddressWithTheBearer() {
        val gw = Gw(mapOf(pub to { 200 to ok }))
        val a = route(gw, null)
        assertTrue(a is AiRoute.Answer.Ok)
        assertEquals(listOf("$mesh/v1/route", "$pub/v1/route"), gw.calls.map { it.first })
        assertEquals("Bearer tok", gw.calls[1].second["Authorization"])
    }

    @Test fun eachFallThroughTypeMovesOnAndTheDeviceAnswers() {
        for (t in listOf("switched_off", "over_budget", "lane_busy", "no_key", "auth_unavailable", "expert_not_installed")) {
            val gw = Gw(mapOf(mesh to { 503 to err(t) }, pub to { 503 to err(t) }))
            val si = Si(mapOf("nlp/lang-detect" to "ready"), experts)
            val a = route(gw, si)
            assertTrue("$t: $a", a is AiRoute.Answer.Ok)
            assertEquals("$t falls to the device", "device:si", a.routeTaken)
            assertEquals("spa", JSONObject((a as AiRoute.Answer.Ok).result).getString("lang"))
            assertEquals(2, gw.calls.size); assertEquals(1, si.calls)
        }
        // A 5xx with no typed body and a transport failure also move on.
        val gw = Gw(mapOf(mesh to { 502 to "<html>bad gateway</html>" }))
        assertEquals("device:si", route(gw, Si(mapOf("nlp/lang-detect" to "ready"), experts), bearer = null).routeTaken)
    }

    @Test fun blockedPiiAndRequestErrorsDoNotFallThrough() {
        for ((code, t) in listOf(422 to "blocked_pii", 400 to "bad_request", 400 to "unknown_service", 400 to "unknown_task")) {
            val gw = Gw(mapOf(mesh to { code to err(t) }, pub to { 200 to ok }))
            val si = Si(mapOf("nlp/lang-detect" to "ready"), experts)
            val a = route(gw, si)
            assertTrue("$t: $a", a is AiRoute.Answer.Refused)
            assertEquals(t, (a as AiRoute.Answer.Refused).type)
            assertEquals("$t is not retried anywhere", 1, gw.calls.size); assertEquals(0, si.calls)
        }
        // A 4xx without a typed body is still about the request: refused, not retried.
        val gw = Gw(mapOf(mesh to { 404 to "nope" }, pub to { 200 to ok }))
        assertEquals("http_404", (route(gw, null) as AiRoute.Answer.Refused).type)
        assertEquals(1, gw.calls.size)
    }

    @Test fun theDeviceRefusalIsTheDevicesAndBlockedPiiStaysBlocked() {
        val gw = Gw(emptyMap())
        val a = route(gw, Si(mapOf("nlp/pii-redact" to "ready"), experts), task = "nlp/pii-redact", payload = JSONObject().put("text", "ana@example.com").put("policy", "block"))
        assertEquals("blocked_pii", (a as AiRoute.Answer.Refused).type)
        assertEquals("device:si", a.routeTaken)
    }

    @Test fun theTypedRefusalsAtTheEnd() {
        // The specialist exists on the phone but is not installed: NOT_INSTALLED with its id, the binder is not called.
        val si = Si(mapOf("nlp/prompt-guard" to "not_installed"), null)
        val a = route(Gw(emptyMap()), si, task = "nlp/prompt-guard", payload = JSONObject().put("text", "x"))
        assertEquals(AiRoute.NOT_INSTALLED, (a as AiRoute.Answer.Refused).type)
        assertEquals("prompt-guard", a.expert); assertEquals(0, si.calls)
        // No specialist for the task, or no Cloud SI at all: NO_ROUTE naming what was tried.
        val n = route(Gw(emptyMap()), Si(emptyMap(), experts), task = "vision/ocr", payload = JSONObject())
        assertEquals(AiRoute.NO_ROUTE, (n as AiRoute.Answer.Refused).type)
        assertTrue(n.message, n.message.contains("gateway:mesh") && n.message.contains("gateway:public"))
        assertEquals(AiRoute.NO_ROUTE, (AiRoute("", "", { null }, "si-engine", Gw(emptyMap()), null).route("nlp/lang-detect", es) as AiRoute.Answer.Refused).type)
    }

    @Test fun noBearerNoPublicStep() {
        val gw = Gw(mapOf(pub to { 200 to ok }))
        route(gw, null, bearer = null)
        assertEquals(listOf("$mesh/v1/route"), gw.calls.map { it.first })
    }
}
