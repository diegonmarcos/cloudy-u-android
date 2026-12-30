package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVER = "https://m.example.org"

/** #2498 the session Cloud Me hands over: taken when asked for, an expired token renewed once and kept, a password session left alone. */
class MatrixSessionTest {
    private class Server : FleetHttpEngine {
        val seen = mutableListOf<FleetRequest>()
        override suspend fun send(request: FleetRequest): FleetReply {
            seen += request
            return when {
                request.url == "$SERVER/token" -> FleetReply(200, """{"access_token":"access2","refresh_token":"r2"}""")
                request.bearer != "access2" -> FleetReply(401, """{"error":"expired"}""")
                else -> FleetReply(200, """{"next_batch":"n"}""")
            }
        }
    }

    private class Door(var waiting: MatrixSession? = null) : SignInDoor {
        var opened = 0
        var looks = 0
        override fun open(): String? {
            opened++
            return null
        }

        override suspend fun take(): MatrixSession? {
            looks++
            return waiting.also { waiting = null }
        }
    }

    @Test fun `an expired token is refreshed once and the new pair is kept`() = runBlocking {
        val server = Server()
        val kept = mutableListOf<MatrixSession>()
        val session = MatrixSession(SERVER, "@me:example.org", "access1", "r1", "c1", "$SERVER/token")
        val matrix = Matrix(server, session) { kept += it }
        matrix.sync()
        assertEquals(listOf("access2" to "r2"), kept.map { it.token to it.refresh })
        val exchange = server.seen.single { it.url == "$SERVER/token" }.body.orEmpty()
        assertEquals("grant_type=refresh_token&refresh_token=r1&client_id=c1", exchange)
    }

    @Test fun `a password session is not refreshed`() = runBlocking {
        val server = Server()
        val failed = runCatching { Matrix(server, MatrixSession(SERVER, "@me:example.org", "old")).sync() }.exceptionOrNull()
        assertEquals(401, (failed as ApiError).code)
        assertTrue(server.seen.none { it.url == "$SERVER/token" })
    }

    @Test fun `the session is looked for once unasked, and again after a sign-in was asked for`() = runBlocking {
        val door = Door()
        val platform = FixtureAppPlatform()
        val model = Inbox(platform, emptyList(), signIn = door)
        model.takeSignIn()
        model.takeSignIn()
        assertEquals(1, door.looks)
        assertTrue(model.signInMatrix())
        assertEquals(1, door.opened)
        model.takeSignIn()
        assertNull(model.matrix)
        door.waiting = MatrixSession(SERVER, "@me:example.org", "access2", "r2", "c1", "$SERVER/token")
        model.takeSignIn()
        assertEquals("@me:example.org", model.matrix?.session?.userId)
        assertEquals("r2", platform.secure("accounts").getString("matrix.refresh"))
        assertNull(platform.secure("accounts").getString("matrix.asked"))
    }
}
