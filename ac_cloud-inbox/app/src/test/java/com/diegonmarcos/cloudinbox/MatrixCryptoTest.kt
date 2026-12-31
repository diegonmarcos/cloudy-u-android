package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.MemoryKvStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVER = "https://m.example.org"
private const val API = "$SERVER/_matrix/client/v3"
private const val MINE = "key-mine"

/**
 * #2498 what this app does around the crypto library: the order of the calls, the addresses, and that nothing leaves in clear.
 * The library itself is replaced: its native code runs on a phone only.
 */
class MatrixCryptoTest {
    private class Engine : CryptoEngine {
        val log = mutableListOf<String>()
        val pending = mutableListOf(CryptoRequest("u1", CryptoRequest.Kind.KEYS_UPLOAD, """{"device_keys":{}}"""))
        var saved: RecoveryKey? = null
        var imported = ""
        var readable = true

        override suspend fun receive(toDevice: String, changed: List<String>, left: List<String>, keyCounts: Map<String, Int>, fallbackKeys: List<String>?, nextBatch: String) {
            log += "receive $toDevice $changed $keyCounts $nextBatch"
        }

        override suspend fun requests() = pending.toList()
        override suspend fun sent(request: CryptoRequest, response: String) {
            pending.remove(request)
            log += "sent ${request.kind}"
        }

        override suspend fun track(users: List<String>) {
            log += "track $users"
            pending += CryptoRequest("q1", CryptoRequest.Kind.KEYS_QUERY, users = users)
        }

        override suspend fun missingSessions(users: List<String>) = CryptoRequest("c1", CryptoRequest.Kind.KEYS_CLAIM, """{"@b:h":{"D":"signed_curve25519"}}""")
        override suspend fun shareRoomKey(room: String, users: List<String>, rotationMs: Long, rotationMessages: Long, history: String) =
            listOf(CryptoRequest("t1", CryptoRequest.Kind.TO_DEVICE, """{"@b:h":{"D":{}}}""", type = "m.room.encrypted"))

        override suspend fun encrypt(room: String, type: String, content: String) = """{"algorithm":"m.megolm.v1.aes-sha2","ciphertext":"sealed"}"""
        override suspend fun decrypt(room: String, event: String) =
            if (readable) """{"type":"m.room.message","content":{"msgtype":"m.text","body":"in clear"}}""" else null

        override suspend fun savedBackup() = saved
        override suspend fun newRecoveryKey() = MINE
        override suspend fun publicKey(key: String) = if (key.startsWith("key-")) "public-$key" else null
        override suspend fun sign(message: String) = """{"@me:h":{"ed25519:D1":"signature"}}"""
        override suspend fun enableBackup(key: RecoveryKey) {
            saved = key
            log += "enable ${key.version}"
        }

        override suspend fun disableBackup() = Unit
        override suspend fun backupRequest(): CryptoRequest? = null
        override suspend fun keyCounts() = 2L to 3L
        override suspend fun openBackup(key: String, ephemeral: String, mac: String, ciphertext: String) =
            if (key == "key-theirs") """{"algorithm":"m.megolm.v1.aes-sha2","session_key":"$ciphertext"}""" else null

        override suspend fun importBackup(keys: String, version: String): Long {
            imported = keys
            return 1
        }
    }

    private class Door(val engine: Engine) : CryptoDoor {
        val opened = mutableListOf<String>()
        val forgotten = mutableListOf<String>()
        override fun open(userId: String, deviceId: String): CryptoEngine {
            opened += "$userId $deviceId"
            return engine
        }

        override fun forget(userId: String, deviceId: String) {
            forgotten += deviceId
        }
    }

    private class Server(var backup: String? = null) : FleetHttpEngine {
        val seen = mutableListOf<FleetRequest>()
        val calls get() = seen.map { it.method + " " + it.url.removePrefix(API).substringBefore('?') }
        override suspend fun send(request: FleetRequest): FleetReply {
            seen += request
            val path = request.url.removePrefix(API).substringBefore('?')
            return when {
                path == "/account/whoami" -> FleetReply(200, """{"user_id":"@me:h","device_id":"D1"}""")
                path == "/sync" -> FleetReply(200, SYNC)
                path == "/room_keys/version" && request.method == "GET" ->
                    backup?.let { FleetReply(200, it) } ?: FleetReply(404, """{"error":"no backup"}""")
                path == "/room_keys/version" -> FleetReply(200, """{"version":"7"}""")
                path == "/room_keys/keys" -> FleetReply(200, """{"rooms":{"!r:h":{"sessions":{"s1":{"session_data":{"ciphertext":"c","mac":"m","ephemeral":"e"}}}}}}""")
                path.endsWith("/members") -> FleetReply(
                    200,
                    """{"chunk":[{"state_key":"@me:h","content":{"membership":"join"}},{"state_key":"@b:h","content":{"membership":"invite"}},
                    {"state_key":"@gone:h","content":{"membership":"leave"}}]}""",
                )
                else -> FleetReply(200, "{}")
            }
        }
    }

    private fun matrix(server: Server, engine: Engine?, kept: MemoryKvStore = MemoryKvStore(), renewed: (MatrixSession) -> Unit = {}) =
        Matrix(server, MatrixSession(SERVER, "@me:h", "t"), engine?.let { Door(it) }, kept, renewed)

    @Test fun `keys are taken before the rooms, asked for and uploaded, and a timeline is read`() = runBlocking {
        val server = Server()
        val engine = Engine()
        val sessions = mutableListOf<MatrixSession>()
        val m = matrix(server, engine) { sessions += it }
        m.sync()
        assertEquals("D1", sessions.single().device)
        assertEquals("""receive {"events":[{"type":"m.room.encrypted"}]} [] {signed_curve25519=40} n1""", engine.log.first())
        assertTrue("POST /keys/upload" in server.calls)
        assertEquals("in clear", m.conversations(emptyList()).single().preview)
    }

    @Test fun `an encrypted room gets the room key first and never the clear text`() = runBlocking {
        val server = Server()
        val engine = Engine()
        val m = matrix(server, engine)
        m.sync()
        server.seen.clear()
        m.send("!r:h", "a secret")
        assertEquals(
            listOf("GET /rooms/%21r%3Ah/members", "POST /keys/query", "POST /keys/claim", "PUT /sendToDevice/m.room.encrypted/t1"),
            server.calls.dropLast(1),
        )
        assertTrue("track [@me:h, @b:h]" in engine.log)
        assertTrue(server.calls.last().startsWith("PUT /rooms/%21r%3Ah/send/m.room.encrypted/"))
        assertTrue(server.seen.none { "a secret" in it.body.orEmpty() })
        assertEquals("""{"messages":{"@b:h":{"D":{}}}}""", server.seen.first { "sendToDevice" in it.url }.body)
    }

    @Test fun `call signalling is sealed in an encrypted room, and read from the sync of a direct one`() = runBlocking {
        val server = Server()
        val m = matrix(server, Engine())
        m.sync()
        server.seen.clear()
        m.sendEvent("!r:h", "m.call.invite", """{"call_id":"c1","offer":{"sdp":"v=0 10.0.0.9"}}""")
        assertTrue(server.calls.last().startsWith("PUT /rooms/%21r%3Ah/send/m.room.encrypted/"))
        assertTrue(server.seen.none { "10.0.0.9" in it.body.orEmpty() })
        m.apply(
            parseJson(
                """{"next_batch":"n2","rooms":{"join":{"!d:h":{"summary":{"m.joined_member_count":2},"timeline":{"events":[
                {"type":"m.call.invite","event_id":"i1","sender":"@b:h","unsigned":{"age":250},"content":{"call_id":"c2"}}]}}}}}""",
            ),
        )
        val got = m.callEvents().single()
        assertEquals(listOf("!d:h", "m.call.invite", "c2"), listOf(got.room, got.type, got.content["call_id"].str))
        assertEquals(250L to false, got.age to got.mine)
    }

    @Test fun `without the library an encrypted room is neither read nor written`() = runBlocking {
        val server = Server()
        val m = matrix(server, null)
        m.sync()
        assertEquals("Encrypted message (this app cannot decrypt it)", m.conversations(emptyList()).single().preview)
        assertTrue(runCatching { m.send("!r:h", "a secret") }.exceptionOrNull() is ApiError)
        assertTrue(server.seen.none { "/send/" in it.url })
    }

    @Test fun `a later start asks whose devices changed since the last one`() = runBlocking {
        val server = Server()
        val kept = MemoryKvStore().apply { putString("synced", "n0") }
        matrix(server, Engine(), kept).sync()
        assertTrue(server.seen.any { it.url == "$API/keys/changes?from=n0&to=n1" })
        assertEquals("n1", kept.getString("synced"))
    }

    @Test fun `an account without a backup gets one, signed`() = runBlocking {
        val server = Server()
        val engine = Engine()
        val m = matrix(server, engine)
        m.sync()
        val made = server.seen.single { it.method == "POST" && it.url == "$API/room_keys/version" }.body.orEmpty()
        assertEquals("public-$MINE", parseJson(made)["auth_data"]["public_key"].str)
        assertEquals("signature", parseJson(made)["auth_data"]["signatures"]["@me:h"]["ed25519:D1"].str)
        assertEquals(RecoveryKey(MINE, "7"), engine.saved)
        assertEquals(Backup.On(2, 3), m.backup)
    }

    @Test fun `another device's backup is left alone until its recovery key is given`() = runBlocking {
        val server = Server("""{"version":"3","algorithm":"m.megolm_backup.v1.curve25519-aes-sha2","auth_data":{"public_key":"public-key-theirs"}}""")
        val engine = Engine()
        val m = matrix(server, engine)
        m.sync()
        assertEquals(Backup.Locked, m.backup)
        assertNull(engine.saved)
        assertTrue(server.seen.none { it.method == "POST" && "room_keys" in it.url })
        assertTrue(runCatching { m.restoreKeys("key-other") }.exceptionOrNull() is ApiError)
        assertEquals("", engine.imported)
        assertEquals(1, m.restoreKeys("key-theirs"))
        val key = parseJson(engine.imported).arr.single()
        assertEquals("!r:h" to "s1", key["room_id"].str to key["session_id"].str)
        assertEquals(RecoveryKey("key-theirs", "3"), engine.saved)
    }

    private companion object {
        const val SYNC = """{"next_batch":"n1","to_device":{"events":[{"type":"m.room.encrypted"}]},"device_one_time_keys_count":{"signed_curve25519":40},
            "rooms":{"join":{"!r:h":{"state":{"events":[{"type":"m.room.encryption","state_key":"","content":{"algorithm":"m.megolm.v1.aes-sha2"}}]},
            "timeline":{"events":[{"type":"m.room.encrypted","event_id":"e1","sender":"@b:h","origin_server_ts":5,"content":{"ciphertext":"x"}}]}}}}}"""
    }
}
