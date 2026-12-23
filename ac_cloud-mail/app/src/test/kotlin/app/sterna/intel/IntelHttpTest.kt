package app.sterna.intel

import com.diegonmarcos.superapp.fleetendpoints.EndpointPolicy
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import com.diegonmarcos.superapp.fleetendpoints.FleetBearers
import com.diegonmarcos.superapp.fleetendpoints.MeshProbe
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * #2214 M9-M11 the Intelligence transport keeps the fleet rule as decided on #2214: mesh reads carry NO bearer (neither
 * X-Fleet-Authorization nor Authorization), every request on the public leg carries `Authorization: Bearer` (the edge strips
 * X-Fleet-Authorization before the upstream), and a write (Refile, a budget cap) never goes to the mesh host.
 */
class IntelHttpTest {
    private val mesh = MockWebServer().apply { start() }
    private val pub = MockWebServer().apply { start() }
    private var meshUp = true

    @After fun stop() { mesh.shutdown(); pub.shutdown() }

    private val publicBase get() = "http://localhost:${pub.port}/cloudy-apps-communication-mcp"

    private fun rig(token: String? = "tok-test"): Triple<IntelHttp, EndpointRouter, FleetBearers> {
        val bearers = FleetBearers().apply { if (token != null) set("localhost", token) }
        val router = EndpointRouter(probe = MeshProbe { _, _, _ -> meshUp }, requireHttpsPublic = false, log = {})
        router.set(publicBase, "http://127.0.0.1:${mesh.port}", EndpointPolicy.MESH_FIRST)
        return Triple(IntelHttp(router, bearers), router, bearers)
    }

    private fun ok(body: String = "{}") = MockResponse().setResponseCode(200).setBody(body)

    @Test fun `a mesh read carries no bearer at all`() {
        val (http) = rig()
        mesh.enqueue(ok("""{"service":"cloud-mail-intel-api"}"""))
        val r = http.get("$publicBase/v1/intel/status")
        assertEquals(200, r.code)
        val req = mesh.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/v1/intel/status", req.path)
        assertNull("no Authorization on the mesh", req.getHeader("Authorization"))
        assertNull("no X-Fleet-Authorization on the mesh", req.getHeader("X-Fleet-Authorization"))
        assertEquals(0, pub.requestCount)
    }

    @Test fun `the public read leg carries Authorization Bearer`() {
        meshUp = false
        val (http) = rig()
        pub.enqueue(ok())
        http.get("$publicBase/v1/intel/status")
        val req = pub.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/cloudy-apps-communication-mcp/v1/intel/status", req.path)
        assertEquals("Bearer tok-test", req.getHeader("Authorization"))
        assertEquals(0, mesh.requestCount)
    }

    @Test fun `a write goes to the public origin with Authorization even when the mesh is up`() {
        meshUp = true
        val (http) = rig()
        pub.enqueue(ok("""{"ok":true}"""))
        val r = http.write("POST", "$publicBase/v1/intel/feedback", """{"email_id":"e1","keyword":"${'$'}c3s_1a1"}""")
        assertEquals(200, r.code)
        val req = pub.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", req.method)
        assertEquals("Bearer tok-test", req.getHeader("Authorization"))
        assertEquals(0, mesh.requestCount)
    }

    @Test fun `a write addressed to the mesh host is refused before anything is sent`() {
        val (http) = rig()
        try {
            http.write("POST", "http://127.0.0.1:${mesh.port}/v1/intel/feedback", "{}")
            fail("a write to the mesh host must be refused")
        } catch (e: IntelHttp.WriteRefused) {
            assertTrue(e.message!!.contains("public origin only"))
        }
        assertEquals(0, mesh.requestCount)
        assertEquals(0, pub.requestCount)
    }

    @Test fun `a write without a fleet bearer is refused before anything is sent`() {
        val (http) = rig(token = null)
        try {
            http.write("PUT", "$publicBase/v1/admin/budgets", "{}")
            fail("a write without a bearer must be refused")
        } catch (e: IntelHttp.WriteRefused) {
            assertTrue(e.message!!.contains("no fleet bearer"))
        }
        assertEquals(0, pub.requestCount)
    }

    @Test fun `an admin read is public only and never goes token-free over the mesh`() {
        meshUp = true
        val (http) = rig()
        pub.enqueue(ok("""{"global":{"cap":{"daily_usd":0,"monthly_usd":0},"spent_today_usd":0,"spent_month_usd":0}}"""))
        http.getAdmin("$publicBase/v1/admin/budgets")
        assertEquals("Bearer tok-test", pub.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("Authorization"))
        assertEquals(0, mesh.requestCount)
    }

    @Test fun `the bearer never appears in a reply or a refusal`() {
        val (http) = rig(token = "secret-bearer-value")
        meshUp = false
        pub.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"type":"unauthorized"}}"""))
        val r = http.get("$publicBase/v1/intel/status")
        assertTrue(!r.toString().contains("secret-bearer-value"))
        val refused = runCatching { http.write("POST", "http://127.0.0.1:${mesh.port}/x", "{}") }.exceptionOrNull()!!
        assertTrue(!refused.message.orEmpty().contains("secret-bearer-value"))
    }

    // -- M11: budget write round trip against a fake gateway ------------------------------------------------------

    @Test fun `a budget cap round trips through the gateway admin plane`() = runTest {
        meshUp = true
        val (http) = rig()
        val repo = IntelRepository(http, intelBase = { publicBase }, gatewayBase = { publicBase })
        pub.enqueue(ok(REPORT.replace("\"daily_usd\": 0, \"monthly_usd\": 0", "\"daily_usd\": 0, \"monthly_usd\": 1.0")))
        val r = repo.setBudget("services", "mail-smart-folders", Cap(0.0, 1.0))
        val req = pub.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PUT", req.method)
        assertEquals("/cloudy-apps-communication-mcp/v1/admin/budgets", req.path)
        assertEquals("Bearer tok-test", req.getHeader("Authorization"))
        val sent = JSONObject(req.body.readUtf8())
        assertEquals(1.0, sent.getJSONObject("services").getJSONObject("mail-smart-folders").getDouble("monthly_usd"), 0.0)
        assertEquals(setOf("services"), sent.keys().asSequence().toSet())
        val b = (r as IntelRepository.Result.Ok).value
        assertEquals(Cap(0.0, 1.0), b.services.first { it.scope == "mail-smart-folders" }.cap)
        assertEquals(0, mesh.requestCount)
    }

    @Test fun `a refused cap is not sent`() = runTest {
        val (http) = rig()
        val repo = IntelRepository(http, intelBase = { publicBase }, gatewayBase = { publicBase })
        val r = repo.setBudget("services", "mail-smart-folders", Cap(-1.0, null))
        assertTrue(r is IntelRepository.Result.Failed)
        assertEquals(0, pub.requestCount)
    }

    @Test fun `refile sends one keyword on the public origin`() = runTest {
        val (http) = rig()
        val repo = IntelRepository(http, intelBase = { publicBase }, gatewayBase = { publicBase })
        pub.enqueue(ok("""{"written":true}"""))
        repo.refile("e1", IntelFolder("1A1", "1A1 Finance", "sender", "\$c3s_1a1", "sender-group", null))
        val req = pub.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/cloudy-apps-communication-mcp/v1/intel/feedback", req.path)
        val body = JSONObject(req.body.readUtf8())
        assertEquals(setOf("email_id", "keyword"), body.keys().asSequence().toSet())
        assertEquals("\$c3s_1a1", body.getString("keyword"))
        assertEquals(0, mesh.requestCount)
    }

    private companion object {
        val REPORT = """{"global": {"cap": {"daily_usd": 0, "monthly_usd": 0}, "spent_today_usd": 0, "spent_month_usd": 0},
            "services": {"mail-smart-folders": {"cap": {"daily_usd": 0, "monthly_usd": 0}, "spent_today_usd": 0, "spent_month_usd": 0}},
            "models": {}}"""
    }
}
