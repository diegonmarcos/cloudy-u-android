package com.diegonmarcos.cloudaccount

import com.diegonmarcos.superapp.profile.MatrixOAuthSessions
import java.net.URLDecoder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val SERVER = "https://m.example.org"
private const val PKG = "org.example.me"

/** #2498 the Matrix sign-in Cloud Me runs: what is registered and asked, what is refused, and that the session leaves once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MatrixOAuthSessionsTest {
    private val sent = mutableListOf<Pair<String, String?>>()
    private var now = 1_000L

    @Before fun server() {
        MatrixOAuthSessions.reset()
        MatrixOAuthSessions.clock = { now }
        MatrixOAuthSessions.http = MatrixOAuthSessions.Http { _, url, _, body, _ ->
            sent += url to body
            when (url) {
                "$SERVER/_matrix/client/v1/auth_metadata" -> 200 to
                    """{"authorization_endpoint":"$SERVER/auth","token_endpoint":"$SERVER/token","registration_endpoint":"$SERVER/reg","revocation_endpoint":"$SERVER/rev"}"""
                "$SERVER/reg" -> 201 to """{"client_id":"c1"}"""
                "$SERVER/token" -> 200 to """{"access_token":"a1","refresh_token":"r1"}"""
                else -> 200 to """{"user_id":"@me:example.org"}"""
            }
        }
    }

    private fun asked(): Map<String, String> = MatrixOAuthSessions.begin(SERVER, PKG).getOrThrow().substringAfter('?').split('&')
        .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    @Test fun `a native client is registered on the own scheme and the session leaves once`() {
        val asked = asked()
        val registered = JSONObject(sent.single { it.first == "$SERVER/reg" }.second!!)
        assertEquals("$PKG:/oauth", registered.getJSONArray("redirect_uris").getString(0))
        assertEquals("https://example.org/", registered.getString("client_uri"))
        assertEquals("none", registered.getString("token_endpoint_auth_method"))
        assertEquals("S256", asked["code_challenge_method"])
        assertEquals("", MatrixOAuthSessions.take())
        assertEquals("@me:example.org", MatrixOAuthSessions.finish("$PKG:/oauth?code=abc&state=${asked["state"]}").getOrThrow())
        assertTrue("code_verifier=" in sent.single { it.first == "$SERVER/token" }.second!!)
        val session = JSONObject(MatrixOAuthSessions.take())
        assertEquals(SERVER, session.getString("server"))
        assertEquals("a1", session.getString("access_token"))
        assertEquals("r1", session.getString("refresh_token"))
        assertEquals("$SERVER/rev", session.getString("revocation_endpoint"))
        assertEquals("", MatrixOAuthSessions.take())
    }

    @Test fun `another state is refused and an old session is not handed out`() {
        val asked = asked()
        assertTrue(MatrixOAuthSessions.finish("$PKG:/oauth?code=abc&state=wrong").isFailure)
        assertTrue(sent.none { it.first == "$SERVER/token" })
        assertTrue(MatrixOAuthSessions.finish("$PKG:/oauth?code=abc&state=${asked["state"]}").isSuccess)
        now += 700_000L
        assertEquals("", MatrixOAuthSessions.take())
    }
}
