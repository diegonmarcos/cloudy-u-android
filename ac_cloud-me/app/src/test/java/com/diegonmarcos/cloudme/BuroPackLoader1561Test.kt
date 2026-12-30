package com.diegonmarcos.cloudme

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement

/**
 * #1561 the live Buro loader on SYNTHETIC packs built the way buro-pack/bake-buro-pack.py builds them (dataset + _meta tables,
 * manifest {id, schemaVersion, sha256, sigAlg, encrypted}, base64 ed25519 over the served bytes, the x25519-hkdf-aes256gcm envelope).
 * A fake [BuroTransport] stands in for GitHub; the signature, hash, cache, sealing and access paths are the real code.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BuroPackLoader1561Test {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val signer: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val other: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private fun spki(k: KeyPair) = Base64.encodeToString(k.public.encoded, Base64.NO_WRAP)
    private val configsJson = """{"version":3,"hosts":[{"id":"a","name":"alpha"}]}"""

    @Before fun clean() {
        File(ctx.filesDir, "buro-packs").deleteRecursively()
        // #2172 the repo names are read from build.json ui.cloud_me_repos (the app reads the asset)
        CloudMeRepos.install(CloudMeRepos.parse(JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("cloud_me_repos").toString()))
    }

    private fun sqlite(datasets: Map<String, String>, schema: Int = 1): ByteArray {
        val f = File.createTempFile("pk-", ".sqlite", ctx.cacheDir); f.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(f, null)
        db.execSQL("CREATE TABLE dataset(name TEXT PRIMARY KEY, json TEXT, sha256 TEXT)")
        db.execSQL("CREATE TABLE _meta(k TEXT PRIMARY KEY, v TEXT)")
        datasets.forEach { (n, j) -> db.execSQL("INSERT INTO dataset VALUES(?,?,?)", arrayOf(n, j, BuroPacks.sha256B64(j.toByteArray()))) }
        db.execSQL("INSERT INTO _meta VALUES('schemaVersion', ?)", arrayOf(schema.toString()))
        db.close()
        return f.readBytes().also { f.delete() }
    }

    private fun sign(k: KeyPair, b: ByteArray) = Signature.getInstance("Ed25519").run { initSign(k.private); update(b); Base64.encodeToString(sign(), Base64.NO_WRAP) }

    private fun bundle(id: String, served: ByteArray, key: KeyPair = signer, schema: Int = 1, encrypted: Boolean = false, sha: String = BuroPacks.sha256B64(served)) =
        BuroBundle(served, sign(key, served), JSONObject().put("id", id).put("schemaVersion", schema).put("encrypted", encrypted).put("sha256", sha).put("sigAlg", "ed25519").toString().toByteArray())

    private fun loader(t: BuroTransport, token: String? = "tok", dk: DeviceKey? = null) = BuroPackLoader(spki(signer), { token }, t, { dk })
    private fun serving(b: BuroBundle) = BuroTransport { _, _, _ -> b }
    private fun failing(e: IOException) = BuroTransport { _, _, _ -> throw e }

    @Test fun validPackIsReadAndCached() {
        val s = loader(serving(bundle("me-configs", sqlite(mapOf("configs" to configsJson))))).load(ctx, "me-configs")
        assertTrue(s.toString(), s is BuroState.Ready)
        s as BuroState.Ready
        assertEquals(configsJson, s.json); assertFalse(s.fromCache); assertEquals(setOf("configs"), s.datasets.keys)
        assertTrue(File(ctx.filesDir, "buro-packs/me-configs/me-configs.pack").isFile)
    }

    @Test fun repoRouting() {
        var seen = ""
        loader(BuroTransport { repo, _, _ -> seen = repo; throw BuroNotPublishedException() }).load(ctx, "me-configs")
        assertEquals("cloud-me-pvt-configs", seen)
        assertEquals("cloud-me-pvt-vault", BuroPacks.repoOf("me-secrets")); assertEquals("cloud-me-pvt-vault", BuroPacks.repoOf("me-iddd"))
        assertEquals("cloud-me-pvt-data", BuroPacks.repoOf("me-financial")); assertNull(BuroPacks.repoOf("nope"))
    }

    @Test fun multiDatasetPackIsAnObjectOfDatasets() {
        val s = loader(serving(bundle("me-iddd", sqlite(mapOf("cards" to "[1]", "ids" to """{"a":1}"""))))).load(ctx, "me-iddd") as BuroState.Ready
        val o = JSONObject(s.json)
        assertEquals(1, o.getJSONArray("cards").getInt(0)); assertEquals(1, o.getJSONObject("ids").getInt("a"))
    }

    @Test fun wrongKeyTamperedBytesAndManifestMismatchAreRefusedAndNeverCached() {
        val good = sqlite(mapOf("configs" to configsJson))
        val cases = listOf(
            "wrong key" to bundle("me-configs", good, key = other),
            "other pack" to bundle("me-secrets", good),
            "sha" to bundle("me-configs", good, sha = "AAAA"),
        )
        for ((n, b) in cases) {
            val s = loader(serving(b)).load(ctx, "me-configs")
            assertTrue("$n: $s", s is BuroState.Error)
            assertFalse("$n cached", File(ctx.filesDir, "buro-packs/me-configs").exists())
        }
        val b = bundle("me-configs", good); val t = b.pack.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        val tampered = BuroBundle(t, b.sigB64, JSONObject(String(b.manifest)).put("sha256", BuroPacks.sha256B64(t)).toString().toByteArray())
        assertTrue(loader(serving(tampered)).load(ctx, "me-configs") is BuroState.Error)
    }

    @Test fun badPackBytesAreAnErrorNotACrash() {
        val junk = "not a sqlite file".toByteArray()
        assertTrue(loader(serving(bundle("me-configs", junk))).load(ctx, "me-configs") is BuroState.Error)
    }

    @Test fun lastKnownGoodShowsWhenOfflineSignedOutOrServedBad() {
        val good = bundle("me-configs", sqlite(mapOf("configs" to configsJson)))
        assertTrue(loader(serving(good)).load(ctx, "me-configs") is BuroState.Ready)
        for (s in listOf(
            loader(failing(IOException("offline"))).load(ctx, "me-configs"),
            loader(serving(good), token = null).load(ctx, "me-configs"),
            loader(serving(bundle("me-configs", sqlite(mapOf("configs" to "{}")), key = other))).load(ctx, "me-configs"),
            loader(failing(BuroHttpException(500))).load(ctx, "me-configs"),
        )) { assertTrue(s.toString(), s is BuroState.Ready && s.fromCache && s.json == configsJson) }
        // a cached copy that no longer verifies (tampered at rest) is not shown
        File(ctx.filesDir, "buro-packs/me-configs/me-configs.pack").appendBytes(byteArrayOf(1))
        assertTrue(loader(failing(IOException("offline"))).load(ctx, "me-configs") is BuroState.Error)
    }

    @Test fun signedOutAndAccessStates() {
        assertEquals(BuroState.SignedOut, loader(serving(bundle("me-configs", sqlite(mapOf("c" to "{}")))), token = null).load(ctx, "me-configs"))
        assertTrue(loader(failing(BuroHttpException(404))).load(ctx, "me-configs") is BuroState.NoAccess)
        assertTrue(loader(failing(BuroHttpException(403))).load(ctx, "me-configs") is BuroState.NoAccess)
        assertTrue(loader(failing(BuroNotPublishedException())).load(ctx, "me-configs") is BuroState.Error)
        assertTrue(loader(failing(IOException("offline"))).load(ctx, "me-configs") is BuroState.Error)
        assertEquals(BuroState.Error("unknown Buro pack zzz"), loader(failing(IOException())).load(ctx, "zzz"))
    }

    @Test fun aSchemaNewerThanTheBuildIsRefusedNotMisread() {
        val s = loader(serving(bundle("me-configs", sqlite(mapOf("c" to "{}"), schema = 2), schema = 2))).load(ctx, "me-configs")
        assertTrue(s.toString(), s is BuroState.Error && s.message.contains("update Cloud Me"))
    }

    @Test fun noPinnedKeyIsAnErrorNotAnAcceptAll() {
        val s = BuroPackLoader("", { "tok" }, serving(bundle("me-configs", sqlite(mapOf("c" to "{}"))))).load(ctx, "me-configs")
        assertTrue(s is BuroState.Error)
    }

    @Test fun thePinnedKeyOfThisBuildIsAnEd25519PublicKey() {
        val k = BuildConfig.BURO_PACK_VERIFY_KEY
        assertTrue("build.json buro.pack_verify_key must be wired", k.isNotBlank())
        val pub = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(Base64.decode(k, Base64.NO_WRAP)))
        assertEquals("Ed25519", (pub as java.security.interfaces.EdECKey).params.name)   // the JDK names the algorithm EdDSA; the curve is what pins Ed25519
    }

    // ---- me-secrets: sealed to a device key, as encrypt_to_devices writes it ----
    private fun raw(pub: java.security.PublicKey): ByteArray = pub.encoded.copyOfRange(pub.encoded.size - 32, pub.encoded.size)

    private fun seal(plain: ByteArray, recipientRaw: List<ByteArray>): ByteArray {
        val rnd = SecureRandom()
        val ck = ByteArray(32).also { rnd.nextBytes(it) }; val nonce = ByteArray(12).also { rnd.nextBytes(it) }
        val ct = BuroEnvelope.aead(Cipher.ENCRYPT_MODE, ck, nonce, plain)
        val wrapped = org.json.JSONArray()
        for (r in recipientRaw) {
            val eph = KeyPairGenerator.getInstance("X25519").generateKeyPair()
            val shared = KeyAgreement.getInstance("XDH").apply { init(eph.private); doPhase(BuroEnvelope.publicKey(r), true) }.generateSecret()
            val wn = ByteArray(12).also { rnd.nextBytes(it) }
            wrapped.put(JSONObject().put("eph", Base64.encodeToString(raw(eph.public), Base64.NO_WRAP)).put("nonce", Base64.encodeToString(wn, Base64.NO_WRAP))
                .put("ct", Base64.encodeToString(BuroEnvelope.aead(Cipher.ENCRYPT_MODE, BuroEnvelope.hkdf(shared, "buro-pack-wrap".toByteArray()), wn, ck), Base64.NO_WRAP)))
        }
        return JSONObject().put("v", 1).put("alg", "x25519-hkdf-aes256gcm").put("nonce", Base64.encodeToString(nonce, Base64.NO_WRAP))
            .put("ct", Base64.encodeToString(ct, Base64.NO_WRAP)).put("recipients", wrapped).toString().toByteArray()
    }

    @Test fun aSealedPackStaysClosedUntilThePhoneHoldsItsKeyThenOpensOnlyForTheRightKey() {
        val phone = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        val stranger = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        val secrets = """{"items":[{"name":"x"}]}"""
        val served = seal(sqlite(mapOf("vaultwarden" to secrets)), listOf(raw(stranger.public), raw(phone.public)))
        val b = bundle("me-secrets", served, encrypted = true)
        // no key published yet: nothing is shown, and the ciphertext is what is (not) cached
        assertTrue(loader(serving(b)).load(ctx, "me-secrets") is BuroState.NoAccess)
        val ok = loader(serving(b), dk = BuroEnvelope.deviceKeyOf(phone.private)).load(ctx, "me-secrets")
        assertTrue(ok.toString(), ok is BuroState.Ready && ok.json == secrets)
        val third = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        assertTrue(loader(serving(b), dk = BuroEnvelope.deviceKeyOf(third.private)).load(ctx, "me-secrets") is BuroState.NoAccess)
        // at rest only the sealed bytes exist
        assertFalse(String(File(ctx.filesDir, "buro-packs/me-secrets/me-secrets.pack").readBytes()).contains("vaultwarden"))
    }

    @Test fun envelopeRejectsGarbageAndUnknownVersions() {
        val k = KeyPairGenerator.getInstance("X25519").generateKeyPair()
        assertNull(BuroEnvelope.open("nope".toByteArray(), BuroEnvelope.deviceKeyOf(k.private)))
        assertNull(BuroEnvelope.open("""{"v":2,"alg":"x25519-hkdf-aes256gcm","recipients":[]}""".toByteArray(), BuroEnvelope.deviceKeyOf(k.private)))
        assertNotNull(BuroEnvelope.publicKey(raw(k.public)))
    }

    // ---- the phone's own key (a software pair stands in for the Android Keystore) ----
    private class SoftStore(private val refuse: Boolean = false) : BuroDeviceKey.Store {
        var made = 0
        private var pair: KeyPair? = null
        override val provider: String? = null
        override fun get() = pair
        override fun generate(): KeyPair {
            check(!refuse) { "no keystore" }
            made++
            return KeyPairGenerator.getInstance("X25519").generateKeyPair().also { pair = it }
        }
    }

    @Test fun thePublishedPublicKeyIsTheOneASealedPackOpensFor() {
        BuroData.deviceKey = null; BuroData.devicePublicKey = null
        try {
            assertNull(BuroDeviceKey.install(SoftStore(refuse = true)))
            assertNull(BuroData.deviceKey)
            assertEquals("no_key", BuroDeviceKey.answer().getString("error"))
            val store = SoftStore()
            val public = BuroDeviceKey.install(store)!!
            assertEquals(public, BuroDeviceKey.install(store)); assertEquals(1, store.made)
            val recipient = Base64.decode(public, Base64.NO_WRAP)
            assertEquals(32, recipient.size)
            assertEquals(public, BuroDeviceKey.answer().getString("publicKey"))
            val secrets = """{"items":[]}"""
            val b = bundle("me-secrets", seal(sqlite(mapOf("vaultwarden" to secrets)), listOf(recipient)), encrypted = true)
            val s = loader(serving(b), dk = BuroData.deviceKey).load(ctx, "me-secrets")
            assertTrue(s.toString(), s is BuroState.Ready && s.json == secrets)
        } finally { BuroData.deviceKey = null; BuroData.devicePublicKey = null }
    }
}
