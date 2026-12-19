package app.sterna.core.jmap

import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import com.diegonmarcos.superapp.fleetendpoints.FleetBearerInterceptor
import com.diegonmarcos.superapp.fleetendpoints.FleetBearers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Base64

/** #2203 a JMAP request carries the account's own credential, never the fleet bearer, and never none. */
class MailRequestCredential2203Test {
    private lateinit var server: MockWebServer

    @Before fun up() { server = MockWebServer(); server.start(); GatewayFleetTokens.set("127.0.0.1", null) }
    @After fun down() { server.shutdown(); GatewayFleetTokens.set("127.0.0.1", null) }

    private fun jwt(payload: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return enc.encodeToString("""{"alg":"RS256","kid":"main"}""".toByteArray()) + "." + enc.encodeToString(payload.toByteArray()) + ".sig"
    }

    private val fleetJwt get() = jwt("""{"iss":"https://auth.diegonmarcos.com","client_id":"cloud-admin","sub":"x"}""")

    private fun refusedBeforeTheWire(auth: JmapAuth): JmapException = try {
        auth.authorizationHeader(); fail("a header was built"); throw IllegalStateException()
    } catch (e: JmapException) { e }

    @Test fun `an empty credential is refused while the request is built, as a 401 so recovery runs`() {
        assertEquals(401, refusedBeforeTheWire(BearerAuth("")).httpCode)
        assertEquals(401, refusedBeforeTheWire(BearerAuth("   ")).httpCode)
        assertEquals(401, refusedBeforeTheWire(BasicAuth("me@x.test", "")).httpCode)
        assertEquals(401, refusedBeforeTheWire(BasicAuth("", "pw")).httpCode)
    }

    @Test fun `the fleet gate JWT is never a mailbox Authorization, an ordinary token is`() {
        assertEquals(401, refusedBeforeTheWire(BearerAuth(fleetJwt)).httpCode)
        assertEquals(401, refusedBeforeTheWire(BearerAuth(jwt("""{"client_id":"cloud-admin"}"""))).httpCode)
        assertTrue(FleetBearerGuard.isFleetToken(fleetJwt))
        assertFalse(FleetBearerGuard.isFleetToken("stalwart-opaque-token"))
        assertFalse(FleetBearerGuard.isFleetToken(jwt("""{"iss":"https://mail.example.test"}""")))
        assertEquals("Bearer stalwart-opaque-token", BearerAuth("stalwart-opaque-token").authorizationHeader())
        assertTrue(BasicAuth("me@x.test", "pw").authorizationHeader().startsWith("Basic "))
    }

    @Test fun `on a gated host the account credential stays in Authorization and the fleet token rides its own header`() {
        GatewayFleetTokens.set("127.0.0.1", "fleet-tok")
        val http = OkHttpClient.Builder().addNetworkInterceptor(GatewayCookieInterceptor()).build()
        server.enqueue(MockResponse().setBody("{}"))
        val own = BasicAuth("me@x.test", "pw").authorizationHeader()
        http.newCall(Request.Builder().url(server.url("/jmap/session")).header("Authorization", own).build()).execute().close()
        val r = server.takeRequest()
        assertEquals(own, r.getHeader("Authorization"))
        assertEquals("Bearer fleet-tok", r.getHeader("X-Fleet-Authorization"))
    }

    @Test fun `the fleet bearer interceptor never touches Authorization, on a mesh or an unregistered host`() {
        val bearers = FleetBearers()
        val http = OkHttpClient.Builder().addNetworkInterceptor(FleetBearerInterceptor(EndpointRouter(requireHttpsPublic = false), bearers)).build()
        server.enqueue(MockResponse().setBody("{}"))
        val own = BearerAuth("account-token").authorizationHeader()
        http.newCall(Request.Builder().url(server.url("/jmap/session")).header("Authorization", own).build()).execute().close()
        val r = server.takeRequest()
        assertEquals(own, r.getHeader("Authorization"))
        assertNull(r.getHeader("X-Fleet-Authorization"))
    }
}
