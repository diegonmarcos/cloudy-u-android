package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVER = "https://m.example.org"

/** #2498 the browser sign-in: what is registered, what is asked, what is refused, and that an expired token is renewed once. */
class MatrixSignInTest {
    private class Server : FleetHttpEngine {
        val seen = mutableListOf<FleetRequest>()
        var live = "access1"
        override suspend fun send(request: FleetRequest): FleetReply {
            seen += request
            val path = request.url.removePrefix(SERVER).substringBefore('?')
            return when {
                path == "/_matrix/client/v1/auth_metadata" -> FleetReply(
                    200,
                    """{"registration_endpoint":"$SERVER/reg","authorization_endpoint":"$SERVER/auth","token_endpoint":"$SERVER/token","revocation_endpoint":"$SERVER/revoke"}""",
                )
                path == "/reg" -> FleetReply(201, """{"client_id":"c1"}""")
                path == "/token" -> {
                    val renewal = "grant_type=refresh_token" in request.body.orEmpty()
                    FleetReply(200, if (renewal) """{"access_token":"access2","refresh_token":"r2"}""" else """{"access_token":"access1","refresh_token":"r1"}""")
                }
                request.bearer != live -> FleetReply(401, """{"error":"expired"}""")
                path == "/_matrix/client/v3/account/whoami" -> FleetReply(200, """{"user_id":"@me:example.org"}""")
                else -> FleetReply(200, """{"next_batch":"n"}""")
            }
        }
    }

    private class Browser(private val state: String? = null) : SignInDoor {
        override val redirect = "org.example.app:/oauth"
        override val clientUri = "https://example.org/"
        var opened = ""
        private var n = 0
        override fun random() = "random" + (n++) + "x".repeat(40)
        override fun challenge(verifier: String) = "challenge-of-$verifier"
        override suspend fun authorize(url: String): String {
            opened = url
            return "$redirect?code=the%20code&state=" + (state ?: redirectValues(url).getValue("state"))
        }
    }

    @Test fun `signing in registers a public native client and exchanges the code with its verifier`() = runBlocking {
        val server = Server()
        val browser = Browser()
        val s = matrixSignIn(server, SERVER, browser)
        assertEquals(listOf("@me:example.org", "access1", "r1", "c1"), listOf(s.userId, s.token, s.refresh, s.client))
        val registered = parseJson(server.seen.single { it.url == "$SERVER/reg" }.body.orEmpty())
        assertEquals("native", registered["application_type"].str)
        assertEquals("none", registered["token_endpoint_auth_method"].str)
        assertEquals(listOf(browser.redirect), registered["redirect_uris"].arr.map { it.str })
        val asked = redirectValues(browser.opened)
        assertEquals("S256", asked["code_challenge_method"])
        assertTrue(asked.getValue("scope").startsWith("urn:matrix:client:api:* urn:matrix:client:device:"))
        val exchange = server.seen.single { it.url == "$SERVER/token" }.body.orEmpty()
        assertTrue(exchange, "code=the%20code" in exchange)
        assertTrue(exchange, "code_verifier=random0" in exchange)
        assertEquals("challenge-of-random0" + "x".repeat(40), asked["code_challenge"])
    }

    @Test fun `an answer with another state is refused before any token is asked`() = runBlocking {
        val server = Server()
        val refused = runCatching { matrixSignIn(server, SERVER, Browser(state = "other")) }.exceptionOrNull()
        assertTrue(refused is ApiError)
        assertTrue(server.seen.none { it.url == "$SERVER/token" })
    }

    @Test fun `an expired token is refreshed once and the new pair is kept`() = runBlocking {
        val server = Server()
        val kept = mutableListOf<MatrixSession>()
        val matrix = Matrix(server, matrixSignIn(server, SERVER, Browser())) { kept += it }
        server.live = "access2"
        matrix.sync()
        assertEquals(listOf("access2" to "r2"), kept.map { it.token to it.refresh })
        assertEquals("access2", matrix.session.token)
    }

    @Test fun `a password session is not refreshed`() = runBlocking {
        val server = Server()
        val failed = runCatching { Matrix(server, MatrixSession(SERVER, "@me:example.org", "old")).sync() }.exceptionOrNull()
        assertEquals(401, (failed as ApiError).code)
        assertTrue(server.seen.none { it.url == "$SERVER/token" })
    }
}
