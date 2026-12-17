package com.diegonmarcos.cloudaccount

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.profile.AccountModel
import com.diegonmarcos.superapp.profile.AccountStore
import com.diegonmarcos.superapp.profile.BundleSeal
import com.diegonmarcos.superapp.profile.ConnectWays
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * #2097 the vault now emits the profile bundle SEALED (cloud-vault Shared/configs/emit.py seal): the phone opens it with a credential it
 * already holds. Proves: the vector emit.py produced opens here (the two sides agree byte for byte), a Kotlin seal round-trips, every
 * kind of damage is refused, no plaintext is in the sealed text, the plaintext policy (transition flag) and the whole landing through
 * [AccountModel.landBundle]. Fixture values only.
 */
@RunWith(RobolectricTestRunner::class)
class BundleSealTest {
    private val pass = "fixture-bearer-2097"
    private val mesh = "fixture-mesh-token-0123456789"
    private lateinit var ctx: Context

    /** emit.py's own output for salt=bytes(0..15), iv=bytes(0..11), this passphrase and the document below (vault test-emit-check.sh pins the same). */
    private val vector = """{"kind":"cloud-vault-bundle","v":1,"kdf":"pbkdf2-hmac-sha256","iter":200000,"salt":"AAECAwQFBgcICQoLDA0ODw==","iv":"AAECAwQFBgcICQoL","ct":"oePdYKHbPdx7MFsJYv3Ad0U7z3KcP6rZ50Ppdc8jzz5HztApYae0dLbsZVHRBTbF2ibrDUUayven8nv+5myJ2cr2kYGIuCFz2z0y4+aotraVigGv8up0GvrfiEuwgoxnstwEbt/WgkRyalxGkjoT7qDqsE4folGage3Thr/nGiL8Bmdgk44AMdNdU36tAHD3N+GWWYLjlAise75EzmzliLVhPhDCpJyc2MTQQMAUElYeqUol3BtRJPkQv/83tgIUsnosKnWanT2y0xDUwf7Ufup3JUOFbF2iYne+uA+fRv0118Aqo+1i13ZFxDvBTuXpPGqYhekP8pGYZb0nlrk8GkfYpK0pV7G3+BU8lDcrow49lOeCzrrueDbQ+rk9ifBxW0iJiEHtMvmgjul+q3WQu9W691Ab6FbMOAi+pi3W8WzOAqagjwzpNRYQku+7nmlOyd1bm5VBOKJFwmm09H1KmVHnpQ54TL4AfNfFIiMP"}"""
    private fun doc() = JSONObject().put("schema_version", 1)
        .put("fleet", JSONObject().put("mesh_token", mesh))
        .put("delivery", JSONObject().put("appcred", JSONObject().put("fleet.bearer", pass)))
        .put("_generated", JSONObject().put("emitter", "Shared/configs/emit.py").put("tree_sha256", "0".repeat(64)).put("inputs", JSONObject()))

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("seal_test", Context.MODE_PRIVATE).edit().clear().commit()
        ConfigsPrefs.factory = { it.getSharedPreferences("seal_test", Context.MODE_PRIVATE) }
        val dir = File(ctx.filesDir, "account_test_seal").also { it.deleteRecursively() }
        AccountVault.storeSource = { AccountStore(dir, AccountStore.PlainIo) }
        AccountModel.sealRefusal = ""
        // the landing writes S through the model: a plain store in the test, the keystore one is the phone's
        AccountModel.install(AccountModel(ctx, AccountStore(File(ctx.filesDir, "account_model_seal").also { it.deleteRecursively() }, AccountStore.PlainIo)))
    }
    @After fun tearDown() { ConfigsPrefs.factory = null; AccountModel.install(null) }

    private fun opened(r: BundleSeal.Result) = (r as BundleSeal.Result.Open).body

    @Test fun `the vector emit_py produced opens here, to the same document`() {
        val got = JSONObject(BundleSeal.decrypt(JSONObject(vector), pass)!!)
        assertEquals(mesh, got.getJSONObject("fleet").getString("mesh_token"))
        assertEquals(1, got.getInt("schema_version"))
        assertEquals(pass, got.getJSONObject("delivery").getJSONObject("appcred").getString("fleet.bearer"))
        // and the Kotlin sealer makes the very same bytes for the same salt, iv and plaintext text
        val again = BundleSeal.seal(BundleSeal.decrypt(JSONObject(vector), pass)!!, pass, ByteArray(16) { it.toByte() }, ByteArray(12) { it.toByte() })
        assertEquals(JSONObject(vector).getString("ct"), again.getString("ct"))
    }

    /** local.py's own output for salt=bytes(0..15), iv=bytes(0..11), this passphrase and [localDoc] (vault test-local-check.sh pins the same ct). */
    private val localVectorCt = "ocuiLebcP5YkfUF0cvHeYQ5ugXLqPbfVzxCmItssz3kJzMhsfsTgMfLsKFKUAjbz3WnwAERWlfWptDD1+njJidG5ztLCpWUsgGhs/uaptLWRjweo+uNmIOrPxVeKkpx15olYN5mDwA1gYEwNqCoD/rD44Q5f8RPP1f/ZlvTdCjLsFndwgcpAdJRICT7yQSCgdfGaVJG30EHsWvwR2T6w0/c0Zw3ArpWb2LPcQMJWADhHqw0prRkQZMkCrrNo5BhCp2xhdjyN8j+o00vUyvLQb7wod0PZJQeFf2Sp/xbNWO8HfYnzSg9DY4+e8XQggWfR"
    private fun localDoc() = JSONObject()
        .put("_meta", JSONObject().put("file", "L").put("source", "edited on this phone").put("sha256", "0".repeat(64)).put("at", "2026-12-14T00:00:00+00:00"))
        .put("body", JSONObject().put("about", JSONObject().put("profile", JSONObject().put("name", "fixture"))))
    private fun localVector() = JSONObject().put("kind", BundleSeal.KIND_LOCAL).put("v", 1).put("kdf", "pbkdf2-hmac-sha256").put("iter", 200000)
        .put("salt", "AAECAwQFBgcICQoLDA0ODw==").put("iv", "AAECAwQFBgcICQoL").put("ct", localVectorCt)

    @Test fun `the sealed upload - local_py's vector opens here, the Kotlin seal makes the same bytes, and an L is never an S`() {
        val text = BundleSeal.decrypt(localVector(), pass, BundleSeal.KIND_LOCAL)!!
        val got = JSONObject(text)
        assertEquals("L", got.getJSONObject("_meta").getString("file"))
        assertEquals("fixture", got.getJSONObject("body").getJSONObject("about").getJSONObject("profile").getString("name"))
        val again = BundleSeal.seal(text, pass, ByteArray(16) { it.toByte() }, ByteArray(12) { it.toByte() }, kind = BundleSeal.KIND_LOCAL)
        assertEquals(localVectorCt, again.getString("ct"))
        // headers are bound: an L does not open as an S, an S does not open as an L
        assertNull(BundleSeal.decrypt(localVector(), pass))
        assertNull(BundleSeal.decrypt(localVector().put("kind", BundleSeal.KIND), pass))
        assertNull(BundleSeal.decrypt(JSONObject(vector), pass, BundleSeal.KIND_LOCAL))
        assertNull(BundleSeal.decrypt(localVector(), "not-the-bearer", BundleSeal.KIND_LOCAL))
    }

    @Test fun `sealLocal carries only the L meta in the clear, random salt and iv, and round-trips`() {
        val d = localDoc().put("apps", JSONObject().put("mail", JSONObject().put("status", "reachable")))
        val a = BundleSeal.sealLocal(d, pass); val b = BundleSeal.sealLocal(d, pass)
        assertEquals(setOf("kind", "v", "kdf", "iter", "salt", "iv", "ct", "meta"), a.keys().asSequence().toSet())
        assertEquals(setOf("file", "source", "sha256", "at"), a.getJSONObject("meta").keys().asSequence().toSet())
        assertEquals("L", a.getJSONObject("meta").getString("file"))
        assertFalse("fresh salt per seal", a.getString("salt") == b.getString("salt"))
        assertFalse("fresh iv per seal", a.getString("iv") == b.getString("iv"))
        assertFalse(a.toString().contains("fixture")); assertFalse(a.toString().contains(pass))
        assertEquals(d.toString(), BundleSeal.decrypt(a, pass, BundleSeal.KIND_LOCAL))
    }

    @Test fun `the sealing passphrase is the filed fleet bearer first, then the Authelia bearer, none when nothing is held`() {
        assertNull(BundleSeal.sealingPassphrase(ctx))
        assertNull(ConfigsPrefs(ctx).setAutheliaCredential("owner@example.org", "the-authelia-bearer"))
        assertEquals("the-authelia-bearer", BundleSeal.sealingPassphrase(ctx))
        assertTrue(com.diegonmarcos.superapp.profile.AppCredentialsStore.put(AccountVault(ctx), "fleet.bearer", pass))
        assertEquals(pass, BundleSeal.sealingPassphrase(ctx))
        assertNull(BundleSeal.sealingPassphrase(null))
    }

    @Test fun `a Kotlin seal round-trips and the sealed text holds no plaintext value`() {
        val text = BundleSeal.seal(doc().toString(), pass, ByteArray(16) { 7 }, ByteArray(12) { 9 }).toString()
        assertFalse(text.contains(mesh)); assertFalse(text.contains(pass)); assertFalse(text.contains("schema_version"))
        assertEquals(mesh, JSONObject(BundleSeal.decrypt(JSONObject(text), pass)!!).getJSONObject("fleet").getString("mesh_token"))
    }

    @Test fun `planted defects are refused - wrong passphrase, tampered ciphertext, tampered header, weak cost, foreign kind`() {
        val env = JSONObject(vector)
        assertNull(BundleSeal.decrypt(env, "not-the-bearer"))
        val ct = env.getString("ct"); val flipped = (if (ct[10] == 'A') 'B' else 'A')
        assertNull(BundleSeal.decrypt(JSONObject(vector).put("ct", ct.replaceRange(10, 11, flipped.toString())), pass))
        assertNull(BundleSeal.decrypt(JSONObject(vector).put("v", 2), pass))
        assertNull(BundleSeal.decrypt(JSONObject(vector).put("iter", 1_000), pass))
        assertNull(BundleSeal.decrypt(JSONObject(vector).put("kind", "cloud-account-bundle"), pass))
        assertNull(BundleSeal.decrypt(JSONObject(vector).put("iv", "AAAAAAAAAAAAAAAA"), pass))
    }

    @Test fun `open tries the held credentials in order and keeps the server wrapper's schema`() {
        val wrapped = JSONObject().put("schema", JSONObject().put("sections", org.json.JSONArray())).put(BundleSeal.WRAPPER, JSONObject(vector))
        assertTrue(BundleSeal.isSealed(wrapped))
        val body = opened(BundleSeal.open(wrapped, "authelia_web", listOf("an-old-bearer", pass)))
        assertNotNull(body.optJSONObject("schema")); assertEquals(mesh, body.getJSONObject("bundle").getJSONObject("fleet").getString("mesh_token"))
        // the bare file (forge route) opens to the bare document
        assertEquals(1, opened(BundleSeal.open(JSONObject(vector), "github_pat", listOf(pass))).getInt("schema_version"))
        // nothing held, or nothing that opens it: refused, and the sentence names no value
        for (held in listOf(emptyList(), listOf("an-old-bearer"))) {
            val r = BundleSeal.open(JSONObject(vector), "github_pat", held) as BundleSeal.Result.Refused
            assertFalse(r.why.contains(pass)); assertFalse(r.why.contains(mesh))
        }
    }

    @Test fun `the plaintext policy - a vault route refuses the clear text, only the owner's local routes land it`() {
        val plain = doc()
        // the policy as shipped (the switch is done)
        assertFalse(BundleSeal.ACCEPT_PLAINTEXT_FROM_VAULT)
        assertTrue(BundleSeal.open(plain, "github_pat", emptyList()) is BundleSeal.Result.Refused)
        // the transition value stays expressible and tested: with the flag true a vault route lands plaintext again
        assertTrue(BundleSeal.open(plain, "github_pat", emptyList(), acceptPlainFromVault = true) is BundleSeal.Result.Open)
        // the policy spelled out: a vault route refuses plaintext, a local route still lands it
        assertTrue(BundleSeal.open(plain, "github_pat", emptyList(), acceptPlainFromVault = false) is BundleSeal.Result.Refused)
        assertTrue(BundleSeal.open(plain, "authelia_web", emptyList(), acceptPlainFromVault = false) is BundleSeal.Result.Refused)
        for (via in BundleSeal.LOCAL_VIAS) assertTrue(via, BundleSeal.open(plain, via, emptyList(), acceptPlainFromVault = false) is BundleSeal.Result.Open)
        assertTrue(ConnectWays.VAULT_FILE in BundleSeal.LOCAL_VIAS)
    }

    @Test fun `the whole landing opens a sealed bundle with the stored Authelia bearer and refuses without it`() {
        val sealed = BundleSeal.seal(doc().toString(), pass, ByteArray(16) { 3 }, ByteArray(12) { 4 })
        // no bearer held yet: nothing lands, the reason is said, no value in it
        assertEquals(AccountModel.SEALED_REFUSED, AccountModel.landBundle(ctx, JSONObject(sealed.toString()), "github_pat"))
        assertTrue(AccountModel.sealRefusal.isNotBlank()); assertFalse(AccountModel.sealRefusal.contains(pass))
        // a wrong bearer: refused too
        assertNull(ConfigsPrefs(ctx).setAutheliaCredential("owner@example.org", "a-different-bearer-0000"))
        assertEquals(AccountModel.SEALED_REFUSED, AccountModel.landBundle(ctx, JSONObject(sealed.toString()), "github_pat"))
        // the bearer the vault sealed with: lands, schema gate passed
        assertNull(ConfigsPrefs(ctx).setAutheliaCredential("owner@example.org", pass))
        assertNull(AccountModel.landBundle(ctx, JSONObject(sealed.toString()), "github_pat"))
        // a plaintext body from a vault route is refused now, from the owner's own file import it still lands
        assertEquals(AccountModel.SEALED_REFUSED, AccountModel.landBundle(ctx, doc(), "github_pat"))
        assertNull(AccountModel.landBundle(ctx, doc(), ConnectWays.VAULT_FILE))
    }
}
