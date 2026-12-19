package app.sterna.core.data.account

import app.sterna.core.jmap.BasicAuth
import app.sterna.core.jmap.GatewayCookieInterceptor
import com.diegonmarcos.superapp.fleetendpoints.EndpointPolicy
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouteInterceptor
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import com.diegonmarcos.superapp.fleetendpoints.FleetBearerInterceptor
import com.diegonmarcos.superapp.fleetendpoints.FleetBearers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Base64

/**
 * #2203 on the PUBLIC route a request reaches the edge gate with BOTH credentials (the account's own login in Authorization, the fleet
 * bearer in X-Fleet-Authorization) and on the MESH route with the account's alone, for every call the JMAP client makes: the session GET,
 * the /jmap/ POST and the event stream. A sync that publishes no bearer keeps the one already stored.
 */
class PublicRouteCredentials2203Test {
    private lateinit var pub: MockWebServer
    private lateinit var mesh: MockWebServer
    private var meshUp = true
    private val fleet = "fleet-bearer-for-the-gate" // gitleaks:allow (a made-up marker)
    private val router = EndpointRouter(probe = { _, _, _ -> meshUp }, requireHttpsPublic = false)
    private val bearers = FleetBearers()
    private val own = BasicAuth("no-reply@x.test", "app-password").authorizationHeader()

    // the production chain of JmapClient: route, fleet bearer on the public origin, gateway credentials
    private val http = OkHttpClient.Builder()
        .addInterceptor(EndpointRouteInterceptor(router))
        .addNetworkInterceptor(FleetBearerInterceptor(router, bearers))
        .addNetworkInterceptor(GatewayCookieInterceptor())
        .build()

    @Before fun up() {
        pub = MockWebServer().also { it.start() }; mesh = MockWebServer().also { it.start() }
        router.set("http://127.0.0.1:${pub.port}", "http://localhost:${mesh.port}", EndpointPolicy.MESH_FIRST)
        bearers.set("127.0.0.1", fleet)
    }

    @After fun down() { runCatching { pub.shutdown() }; runCatching { mesh.shutdown() } }

    private fun calls(): Map<String, Request> {
        val base = "http://127.0.0.1:${pub.port}"
        return mapOf(
            "session GET" to Request.Builder().url("$base/.well-known/jmap").header("Authorization", own).header("Accept", "application/json").get().build(),
            "api POST" to Request.Builder().url("$base/jmap/").header("Authorization", own).post("{}".toRequestBody("application/json".toMediaType())).build(),
            "event stream" to Request.Builder().url("$base/jmap/eventsource/?types=*").header("Authorization", own).header("Accept", "text/event-stream").get().build(),
        )
    }

    @Test fun `on the public route every call carries the account login and the fleet bearer`() {
        meshUp = false
        for ((name, req) in calls()) {
            pub.enqueue(MockResponse().setBody("{}"))
            http.newCall(req).execute().close()
            val r = pub.takeRequest()
            assertEquals("$name: the account login", own, r.getHeader("Authorization"))
            assertEquals("$name: the gate's bearer", "Bearer $fleet", r.getHeader("X-Fleet-Authorization"))
        }
        assertEquals(0, mesh.requestCount)
    }

    @Test fun `on the mesh route every call carries the account login and no fleet bearer`() {
        meshUp = true
        for ((name, req) in calls()) {
            mesh.enqueue(MockResponse().setBody("{}"))
            http.newCall(req).execute().close()
            val r = mesh.takeRequest()
            assertEquals("$name: the account login", own, r.getHeader("Authorization"))
            assertNull("$name: the mesh needs no gate bearer", r.getHeader("X-Fleet-Authorization"))
        }
        assertEquals(0, pub.requestCount)
    }

    @Test fun `without a bearer the public request reaches the gate with none - the failure this test pins`() {
        meshUp = false
        bearers.set("127.0.0.1", null)
        pub.enqueue(MockResponse().setBody("{}"))
        http.newCall(calls().getValue("session GET")).execute().close()
        assertNull(pub.takeRequest().getHeader("X-Fleet-Authorization"))
    }

    // -- the sync that must not erase the bearer ---------------------------------------------------------------------

    private class Disk : FleetEndpointStore.Blobs {
        val map = linkedMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }
    private fun seal(id: String, plain: String) = Base64.getEncoder().encodeToString((id + "|" + plain).toByteArray().reversedArray())
    private fun open(id: String, raw: String): String? = String(Base64.getDecoder().decode(raw).reversedArray()).removePrefix("$id|")

    @Test fun `a sync that publishes no bearer keeps the stored one, so the public route still passes the gate`() {
        val store = FleetEndpointStore(Disk(), ::seal, ::open)
        val r = EndpointRouter(probe = { _, _, _ -> true }); val b = FleetBearers()
        val w = FleetEndpointWiring(store, r, b)
        val accounts = listOf(StoredAccount(id = "a", server = "https://jmap.example.org", username = "no-reply@x.test"))
        val entry = listOf(PublishedEndpoint("no-reply@x.test", "https://stalwart.mesh.diegonmarcos.com:2443", "https://jmap.example.org", EndpointPolicy.MESH_FIRST))
        w.applySync(accounts, entry, fleet, 1L)
        assertEquals(fleet, b.forHost("jmap.example.org"))
        w.applySync(accounts, entry, "", 2L)
        assertEquals("the bearer survives a sync that grants none", fleet, b.forHost("jmap.example.org"))
        assertNotNull(store.get("a"))
        assertEquals(fleet, store.get("a")!!.bearer)
        w.applySync(accounts, entry, "rotated", 3L)
        assertEquals("a newly published bearer replaces it", "rotated", b.forHost("jmap.example.org"))
    }
}
