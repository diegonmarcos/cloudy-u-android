package com.diegonmarcos.cloudinbox

import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetFiles
import com.diegonmarcos.fleet.platform.MemoryFiles
import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.PickedFile
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVER = "https://m.example.org"
private const val API = "$SERVER/_matrix/client/v3"
private const val RECOVERY = "made-key"
private val SIGNING_KEYS = SIGNING_SECRETS.associateWith { "private-of-$it" }

/**
 * #2498 cross-signing, secret storage, verification and attachments around the crypto library: the order of the calls and what
 * reaches the server. The signing and the emoji are the library's and run on a phone only; the secret and file formats are real.
 */
class TrustTest {
    private class Engine : CryptoEngine, TrustEngine {
        val log = mutableListOf<String>()
        var held = false
        var made = 0
        val derived = mutableListOf<Int>()
        private fun derive(salt: String, rounds: Int): ByteArray? = null.also { if (salt.isNotEmpty()) derived += rounds }
        var imported = emptyMap<String, String>()
        var going: Verification? = null
        override val trust: TrustEngine get() = this

        override suspend fun receive(toDevice: String, changed: List<String>, left: List<String>, keyCounts: Map<String, Int>, fallbackKeys: List<String>?, nextBatch: String) = Unit
        override suspend fun requests() = emptyList<CryptoRequest>()
        override suspend fun sent(request: CryptoRequest, response: String) {
            log += "sent ${request.kind}"
        }

        override suspend fun track(users: List<String>) = Unit
        override suspend fun missingSessions(users: List<String>): CryptoRequest? = null
        override suspend fun shareRoomKey(room: String, users: List<String>, rotationMs: Long, rotationMessages: Long, history: String) = emptyList<CryptoRequest>()
        override suspend fun encrypt(room: String, type: String, content: String) = """{"ciphertext":"sealed"}"""
        override suspend fun decrypt(room: String, event: String): String? = null
        override suspend fun savedBackup() = RecoveryKey("backup-key", "1")
        override suspend fun newRecoveryKey() = if (made++ == 0) RECOVERY else "next-key"
        override suspend fun publicKey(key: String) = if (key == "backup-key") "public" else "another"
        override suspend fun sign(message: String) = "{}"
        override suspend fun enableBackup(key: RecoveryKey) = Unit
        override suspend fun disableBackup() = Unit
        override suspend fun backupRequest(): CryptoRequest? = null
        override suspend fun keyCounts() = 0L to 0L
        override suspend fun openBackup(key: String, ephemeral: String, mac: String, ciphertext: String): String? = null
        override suspend fun importBackup(keys: String, version: String) = 0L

        override suspend fun signing() = SigningState(held, held, held)
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun bootstrap() = SigningUpload(
            null, """{"master_key":{"usage":["master"]}}""",
            CryptoRequest("s", CryptoRequest.Kind.SIGNATURE_UPLOAD, "{}"),
        ).also {
            gate?.await()
            held = true
            log += "bootstrap"
        }

        override suspend fun signingSecrets() = SIGNING_KEYS
        override suspend fun importSigningSecrets(secrets: Map<String, String>) {
            imported = secrets
            held = true
        }

        override suspend fun signOwnDevice() = listOf(CryptoRequest("o", CryptoRequest.Kind.SIGNATURE_UPLOAD, "{}")).also { log += "signed own device" }
        override suspend fun keyBytes(text: String, salt: String, rounds: Int) = derive(salt, rounds) ?: if (text.endsWith("-key")) MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()) else null
        override suspend fun backupSecret(recoveryKey: String) = "base64-of-$recoveryKey"
        override suspend fun backupKey(secret: String) = secret.removePrefix("base64-of-")
        override suspend fun isVerified(user: String) = held
        override suspend fun roomRequest(user: String) = """{"msgtype":"m.key.verification.request","to":"$user"}"""
        override suspend fun roomRequestSent(user: String, room: String, eventId: String) {
            log += "asked $user in $room as $eventId"
        }

        override suspend fun requestOwn(): CryptoRequest? = null
        override suspend fun roomEvent(room: String, event: String) {
            log += "room event $room"
        }

        override suspend fun verifications(user: String) = listOfNotNull(going?.takeIf { it.user == user })
        override suspend fun accept(v: Verification) = emptyList<CryptoRequest>().also { log += "accept" }
        override suspend fun startComparison(v: Verification) = emptyList<CryptoRequest>().also { log += "start" }
        override suspend fun acceptComparison(v: Verification) = emptyList<CryptoRequest>().also { log += "accept comparison" }
        override suspend fun confirm(v: Verification) = emptyList<CryptoRequest>().also { log += "confirm" }
        override suspend fun cancel(v: Verification) = emptyList<CryptoRequest>().also { log += "cancel" }
    }

    private class Door(val engine: Engine) : CryptoDoor {
        override val cipher: MatrixCipher = SpecCipher()
        override fun open(userId: String, deviceId: String): CryptoEngine = engine
        override fun forget(userId: String, deviceId: String) = Unit
    }

    private class Server : FleetHttpEngine {
        val seen = mutableListOf<FleetRequest>()
        val data = mutableMapOf<String, String>()
        var published = false
        var asksSignIn = false
        var fails: (String) -> Boolean = { false }
        fun writes() = seen.filter { it.method == "PUT" || "device_signing" in it.url || "signatures" in it.url }
        override suspend fun send(request: FleetRequest): FleetReply {
            seen += request
            val path = URLDecoder.decode(request.url.removePrefix(API).substringBefore('?'), "UTF-8")
            val body = request.body.orEmpty()
            return when {
                request.method == "PUT" && fails(path) -> FleetReply(500, """{"error":"the server broke"}""")
                "/account_data/" in path -> {
                    val type = path.substringAfter("/account_data/")
                    if (request.method == "PUT") FleetReply(200, "{}").also { data[type] = body }
                    else data[type]?.let { FleetReply(200, it) } ?: FleetReply(404, """{"error":"none"}""")
                }
                path == "/keys/query" -> FleetReply(200, if (published) """{"master_keys":{"@me:h":{}}}""" else "{}")
                path == "/keys/device_signing/upload" ->
                    if (asksSignIn) FleetReply(401, """{"session":"u1","params":{"m.oauth":{"url":"https://m.example.org/account"}}}""")
                    else FleetReply(200, "{}").also { published = true }
                path == "/sync" -> FleetReply(200, """{"next_batch":"n1"}""")
                path == "/room_keys/version" -> FleetReply(200, """{"version":"1","algorithm":"m.megolm_backup.v1.curve25519-aes-sha2","auth_data":{"public_key":"public"}}""")
                path == "/room_keys/keys" -> FleetReply(200, """{"rooms":{}}""")
                path.endsWith("/state/m.room.encryption") -> FleetReply(404, """{"error":"none"}""")
                else -> FleetReply(200, """{"event_id":"${'$'}e9"}""")
            }
        }
    }

    private val server = Server()
    private val engine = Engine()
    private val matrix = Matrix(server, MatrixSession(SERVER, "@me:h", "t", device = "D1"), Door(engine), MemoryKvStore())
    private suspend fun trust() = matrix.trust()!!

    @Test fun `cross-signing is published by the session and its keys leave only sealed`() = runBlocking {
        val trust = trust()
        assertEquals(Signing.NONE, trust.signing())
        val key = trust.newKey()
        assertEquals(RECOVERY, key)
        assertTrue("a key that is only shown reached the server", server.writes().isEmpty())
        assertEquals("", trust.setUp(key, "backup-key"))
        assertEquals(Signing.HERE, trust.signing())
        assertTrue(server.data.keys.containsAll(SIGNING_SECRETS + BACKUP_SECRET + "m.secret_storage.default_key"))
        val clear = SIGNING_KEYS.values + "base64-of-backup-key" + RECOVERY
        assertTrue(server.seen.none { r -> clear.any { it in r.body.orEmpty() } })
    }

    @Test fun `a server that wants a sign-in is refused, with no password sent and nothing stored`() = runBlocking {
        server.asksSignIn = true
        val refused = runCatching { trust().setUp(RECOVERY, "backup-key") }.exceptionOrNull() as ApiError
        assertEquals(MatrixTrust.SIGN_IN_ASKED + " https://m.example.org/account", refused.message)
        assertEquals(1, server.seen.count { "device_signing" in it.url })
        assertTrue(server.seen.none { "password" in it.body.orEmpty() })
        assertTrue(server.data.isEmpty())
    }

    @Test fun `the recovery key opens the stored secrets on another device, a wrong one does not`() = runBlocking {
        trust().setUp(RECOVERY, "backup-key")
        engine.held = false
        engine.log.clear()
        assertEquals(Signing.ELSEWHERE, trust().signing())
        val wrong = runCatching { trust().unlock("a-wrong-key") }.exceptionOrNull() as ApiError
        assertEquals("that key does not open this account's secret storage", wrong.message)
        assertTrue(engine.imported.isEmpty())
        assertEquals("This device is now verified by your account. 0 room keys restored.", trust().unlock(RECOVERY))
        assertEquals(SIGNING_KEYS, engine.imported)
        assertTrue("signed own device" in engine.log)
    }

    private fun puts() = server.seen.filter { it.method == "PUT" && "/account_data/" in it.url }
        .map { URLDecoder.decode(it.url.substringAfter("/account_data/"), "UTF-8") }

    private fun defaultKey() = parseJson(server.data.getValue("m.secret_storage.default_key"))["key"].str
    private fun keysOf(secret: String) = parseJson(server.data.getValue(secret))["encrypted"].obj.keys

    @Test fun `the new key is made the default only once every secret is stored under it`() = runBlocking {
        trust().setUp(RECOVERY, "backup-key")
        assertEquals("m.secret_storage.default_key", puts().last())
        assertTrue(puts().containsAll(SIGNING_SECRETS + BACKUP_SECRET))
    }

    @Test fun `a setup that stops after publishing is finished with the same signing keys`() = runBlocking {
        server.fails = { it.endsWith("m.cross_signing.self_signing") }
        assertTrue(runCatching { trust().setUp(RECOVERY, "backup-key") }.exceptionOrNull() is ApiError)
        assertTrue("a half-filled secret storage became the default", "m.secret_storage.default_key" !in server.data)
        assertEquals(Signing.UNSTORED, trust().signing())
        server.fails = { false }
        trust().setUp("next-key", "backup-key")
        assertEquals("the published keys were replaced", 1, engine.log.count { it == "bootstrap" })
        assertEquals(1, server.seen.count { "device_signing" in it.url })
        assertEquals(Signing.HERE, trust().signing())
        engine.held = false
        assertEquals("This device is now verified by your account. 0 room keys restored.", trust().unlock("next-key"))
    }

    @Test fun `published signing keys this device does not hold are never replaced`() = runBlocking {
        server.published = true
        val refused = runCatching { trust().setUp(RECOVERY, null) }.exceptionOrNull() as ApiError
        assertTrue(refused.message!!.contains("verify with another device"))
        assertTrue("bootstrap" !in engine.log)
        assertTrue(server.data.isEmpty())
    }

    @Test fun `a new recovery key replaces the old one, which then opens nothing`() = runBlocking {
        trust().setUp(RECOVERY, "backup-key")
        val old = defaultKey()
        trust().setUp("next-key", "backup-key", replace = true)
        val now = defaultKey()
        assertTrue(old != now)
        (SIGNING_SECRETS + BACKUP_SECRET).forEach { assertEquals(it, setOf(now), keysOf(it)) }
        assertEquals(1, engine.log.count { it == "bootstrap" })
        engine.held = false
        assertTrue(runCatching { trust().unlock(RECOVERY) }.exceptionOrNull() is ApiError)
        assertTrue(engine.imported.isEmpty())
        trust().unlock("next-key")
        assertEquals(SIGNING_KEYS, engine.imported)
    }

    @Test fun `a new recovery key that cannot be stored leaves the old one working`() = runBlocking {
        trust().setUp(RECOVERY, "backup-key")
        val old = defaultKey()
        server.fails = { it.endsWith("m.cross_signing.user_signing") }
        assertTrue(runCatching { trust().setUp("next-key", "backup-key", replace = true) }.isFailure)
        assertEquals(old, defaultKey())
        engine.held = false
        trust().unlock(RECOVERY)
        assertEquals(SIGNING_KEYS, engine.imported)
    }

    @Test fun `a backup key that is not the server's is not stored, and the unlock says no room keys came`() = runBlocking {
        val left = trust().setUp(RECOVERY, "stale-key")
        assertEquals("This device's backup key is not the server backup's, so it was not stored.", left)
        assertTrue(BACKUP_SECRET !in server.data)
        engine.held = false
        assertEquals(
            "This device is now verified by your account. Room keys were not restored: secret storage holds no backup key.",
            trust().unlock(RECOVERY),
        )
    }

    @Test fun `the backup key typed in place of the recovery key restores the room keys alone`() = runBlocking {
        trust().setUp(RECOVERY, "backup-key")
        engine.held = false
        assertEquals(
            "That is the key backup's key, not the account's recovery key: 0 room keys restored, this device is not verified.",
            trust().unlock("backup-key"),
        )
        assertTrue(engine.imported.isEmpty())
    }

    @Test fun `a setup goes on when whoever asked for it is gone`() = runBlocking {
        val kept = mapOf("secure:accounts" to mapOf("matrix.server" to SERVER, "matrix.user" to "@me:h", "matrix.token" to "t", "matrix.device" to "D1"))
        val platform = object : AppPlatform by FixtureAppPlatform(emptyMap(), kvInitial = kept) {
            override val http: FleetHttpEngine = server
        }
        val lasting = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val model = Inbox(platform, emptyList(), keys = Door(engine), lasting = lasting)
        val gate = CompletableDeferred<Unit>()
        engine.gate = gate
        val screen = launch(Dispatchers.Unconfined) { model.setUpSigning(RECOVERY).join() }
        assertTrue(model.settingUp)
        screen.cancel()
        gate.complete(Unit)
        lasting.coroutineContext.job.children.forEach { it.join() }
        assertTrue(!model.settingUp)
        assertTrue(model.setUpSaid, model.setUpSaid.startsWith("Cross-signing is set up."))
    }

    @Test fun `the new key is confirmed by its last four characters`() {
        assertTrue(confirmsKey("EsTx abcd WXYZ", " wxyz".uppercase()))
        assertTrue(confirmsKey("EsTx abcd WXYZ", "WX YZ"))
        assertTrue(!confirmsKey("EsTx abcd WXYZ", "wxyz"))
        assertTrue(!confirmsKey("EsTx abcd WXYZ", ""))
        assertTrue(!confirmsKey("", ""))
    }

    private suspend fun refusedAfter(change: (Map<String, JsonElement>) -> Map<String, JsonElement>): String {
        trust().setUp(RECOVERY, "backup-key")
        val type = "m.secret_storage.key." + defaultKey()
        server.data[type] = JsonObject(change(parseJson(server.data.getValue(type)).obj)).toString()
        engine.held = false
        val refused = runCatching { trust().unlock("a-wrong-key") }.exceptionOrNull() as ApiError
        assertTrue(engine.imported.isEmpty())
        val before = server.writes().size
        assertTrue(runCatching { trust().setUp(RECOVERY, "backup-key") }.isFailure)
        assertEquals("something was written under a key nothing checked", before, server.writes().size)
        return refused.message!!
    }

    @Test fun `a key description without its check opens nothing`() = runBlocking {
        for (field in listOf("iv", "mac")) {
            server.data.clear()
            server.published = false
            assertTrue(field, refusedAfter { it - field }.contains("no check"))
        }
    }

    @Test fun `a security phrase is derived only as it is specified, and within bounds`() = runBlocking {
        fun phrase(algorithm: String = "m.pbkdf2", rounds: Long = 500_000, bits: Int = 256) =
            parseJson(json("algorithm" to algorithm, "salt" to "s", "iterations" to rounds, "bits" to bits))
        val bad = listOf(phrase(algorithm = "m.scrypt"), phrase(bits = 128), phrase(rounds = 0), phrase(rounds = MAX_ROUNDS + 1), phrase(rounds = 1L shl 33))
        for (p in bad) {
            server.data.clear()
            server.published = false
            engine.made = 0
            assertTrue(refusedAfter { it + ("passphrase" to p) }.contains("does not accept"))
        }
        assertTrue("a refused description was computed", engine.derived.isEmpty())
        val type = "m.secret_storage.key." + defaultKey()
        server.data[type] = JsonObject(parseJson(server.data.getValue(type)).obj + ("passphrase" to phrase())).toString()
        assertTrue(runCatching { trust().unlock("a-wrong-key") }.isFailure)
        assertEquals(listOf(500_000), engine.derived)
    }

    @Test fun `the name a sender gave a file cannot leave the folder it is saved in`() = runBlocking {
        assertEquals("passwd", baseName("../../etc/passwd"))
        assertEquals("evil.sh", baseName("/data/x/evil.sh"))
        assertEquals("evil.exe", baseName("C:\\temp\\evil.exe"))
        assertEquals("ab.txt", baseName("a\u0000b\n.txt"))
        assertEquals("attachment", baseName(".."))
        assertEquals("attachment", baseName("photos/"))
        assertEquals(".env", baseName(".env"))
        assertTrue(baseName("a".repeat(500) + ".jpg").let { it.length <= 120 && it.endsWith(".jpg") })
    }

    @Test fun `a file that cannot be saved is said, not thrown`() = runBlocking {
        val kept = mapOf("secure:accounts" to mapOf("matrix.server" to SERVER, "matrix.user" to "@me:h", "matrix.token" to "t", "matrix.device" to "D1"))
        val names = mutableListOf<String>()
        val platform = object : AppPlatform by FixtureAppPlatform(emptyMap(), kvInitial = kept) {
            override val http: FleetHttpEngine = server
            override val files: FleetFiles = object : FleetFiles by MemoryFiles() {
                override suspend fun export(file: PickedFile): Boolean {
                    names += file.name
                    throw IllegalArgumentException("path leaves the app's files")
                }
            }
        }
        val model = Inbox(platform, emptyList(), bytes = { _, _, _, _ -> byteArrayOf(1) }, keys = Door(engine))
        model.download(Attachment("mxc://h/abc", "../../x.txt", "text/plain"), "")
        assertEquals(listOf("x.txt"), names)
        assertEquals("x.txt could not be saved (IllegalArgumentException)", model.problem)
    }

    @Test fun `asking a person goes into the room, and a request we made starts the comparison by itself`() = runBlocking {
        val trust = trust()
        trust.verifyUser("@b:h", "!d:h")
        assertTrue("asked @b:h in !d:h as \$e9" in engine.log)
        engine.going = Verification("f", "@b:h", VerifyPhase.READY, weStarted = true)
        assertEquals(VerifyPhase.READY, trust.verification()?.phase)
        engine.going = Verification("f", "@b:h", VerifyPhase.COMPARE, weStarted = true, emoji = listOf(0, 63))
        val shown = trust.verification()!!
        assertEquals(listOf("🐶 Dog", "📌 Pin"), shown.emoji.map { SAS_EMOJI[it] })
        trust.confirm(shown)
        assertEquals(listOf("start", "confirm"), engine.log.takeLast(2))
        engine.going = null
        assertEquals(VerifyPhase.DONE, trust.verification()?.phase)
        trust.dismiss()
        assertEquals(null, trust.verification())
    }

    @Test fun `a sync that fails stays on screen after the look for a verification`() = runBlocking {
        val account = mapOf("matrix.server" to SERVER, "matrix.user" to "@me:h", "matrix.token" to "t", "matrix.device" to "D1")
        val platform = FixtureAppPlatform(emptyMap(), kvInitial = mapOf("secure:accounts" to account))
        val model = Inbox(platform, emptyList(), keys = Door(engine))
        model.refresh()
        assertTrue("the failed sync is not shown", model.problem.isNotEmpty())
    }

    @Test fun `an attachment of an encrypted room is uploaded as ciphertext and opens again`() = runBlocking {
        matrix.sync()
        matrix.apply(parseJson("""{"next_batch":"n2","rooms":{"join":{"!r:h":{"state":{"events":[{"type":"m.room.encryption","state_key":"","content":{}}]}}}}}"""))
        var uploaded = ByteArray(0)
        var address = ""
        matrix.bytes = { url, _, body, _ ->
            if (body != null) {
                address = url
                uploaded = body
                """{"content_uri":"mxc://h/abc"}""".encodeToByteArray()
            } else {
                uploaded
            }
        }
        val photo = "a private photo".encodeToByteArray()
        matrix.sendFile("!r:h", PickedFile("holiday.jpg", "image/jpeg", photo))
        assertEquals("the name is not told to the server", "$SERVER/_matrix/media/v3/upload", address)
        assertTrue(!uploaded.contentEquals(photo))
        assertTrue(server.seen.none { "holiday" in it.body.orEmpty() })
        val sealed = SpecCipher().sealFile(photo)
        uploaded = sealed.bytes
        val info = json(
            "v" to "v2", "url" to "mxc://h/abc", "iv" to sealed.iv, "hashes" to mapOf("sha256" to sealed.sha256),
            "key" to mapOf("alg" to "A256CTR", "k" to sealed.key),
        )
        assertArrayEquals(photo, matrix.attachment(Attachment("mxc://h/abc", "holiday.jpg", "image/jpeg"), info).bytes)
        for (other in listOf(info.replace("\"v2\"", "\"v1\""), info.replace("A256CTR", "A128CTR"))) {
            val refused = runCatching { matrix.attachment(Attachment("mxc://h/abc", "x", ""), other) }.exceptionOrNull() as ApiError
            assertTrue(refused.message!!.contains("does not know"))
        }
        uploaded = Base64.getDecoder().decode("AAAA")
        assertTrue(runCatching { matrix.attachment(Attachment("mxc://h/abc", "x", ""), info) }.exceptionOrNull() is ApiError)
    }
}
