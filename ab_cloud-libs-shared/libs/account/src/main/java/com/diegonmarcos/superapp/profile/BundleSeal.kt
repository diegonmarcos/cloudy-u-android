package com.diegonmarcos.superapp.profile

import android.content.Context
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * #2097 THE decrypt of the vault's profile bundle. cloud-vault emits Shared/configs/profile-secrets.json SEALED (emit.py seal): one JSON
 * envelope `{"kind":"cloud-vault-bundle","v":1,"kdf":"pbkdf2-hmac-sha256","iter","salt","iv","ct","meta":{...}}`, the same primitives as
 * [com.diegonmarcos.superapp.settings.BundleCrypto] (PBKDF2-HMAC-SHA256 -> AES-256-GCM, the "kind|v" header bound as AAD). The phone holds no
 * age identity (VaultFile), so the passphrase is a credential Cloud Account already keeps in its keystore-backed store: the stored Authelia
 * bearer first, then the filed `fleet.bearer` app credential. The server (c3-public-api) passes the envelope through as `{schema, sealed}`.
 * Nothing here logs, returns or puts a passphrase or a plaintext value in a message.
 *
 * FINAL POLICY (the switch is done: the emitter seals, the sealed bundle shipped green): [ACCEPT_PLAINTEXT_FROM_VAULT] is false, so a plaintext
 * body lands only from the owner's own local routes ([LOCAL_VIAS]); a vault route that hands over the clear text is refused.
 *
 * The raw envelope has no root `schema_version` on purpose: an older build that reads the file directly refuses it (unknown schema 0)
 * instead of landing a header as an empty import (#585).
 *
 * The UPLOAD (Account ▸ Drift ▸ Upload L, cloud-vault Shared/configs/profile-local.json) is sealed the same way under its own header
 * [KIND_LOCAL] ("cloud-vault-local|1" as AAD, so an L can never be taken for an S): [sealLocal], keyed by [sealingPassphrase] (the filed
 * fleet.bearer, which is the vault's own value, first). Its `meta` is the L file's `_meta` (file, source, sha256, at), never a value; the
 * vault's local.py opens it with the same bearer (#2097).
 */
object BundleSeal {
    const val KIND = "cloud-vault-bundle"
    const val VERSION = 1
    const val WRAPPER = "sealed"
    /** The phone's sealed upload (profile-local.json): same primitives, its own header. */
    const val KIND_LOCAL = "cloud-vault-local"
    private val LOCAL_META = listOf("file", "source", "sha256", "at")
    private const val KDF = "pbkdf2-hmac-sha256"

    /** False since the emitter was switched (#2097): a plaintext bundle from a vault route (server fetch, forge file) is refused. */
    const val ACCEPT_PLAINTEXT_FROM_VAULT = false

    /** The owner's own routes, whose bodies are plaintext by nature: the decrypted export file, the debug import, Drive's device backup. */
    val LOCAL_VIAS = setOf(ConnectWays.VAULT_FILE, "api:import", "Cloud Drive")

    sealed class Result {
        data class Open(val body: JSONObject) : Result()
        data class Refused(val why: String) : Result()
    }

    /** The envelope inside a body: the body itself, or the server's `{schema, sealed}` wrapper; null when the body is not sealed. */
    fun envelope(body: JSONObject): JSONObject? =
        if (body.optString("kind") == KIND) body else body.optJSONObject(WRAPPER)?.takeIf { it.optString("kind") == KIND }

    fun isSealed(body: JSONObject): Boolean = envelope(body) != null

    /** What a vault bundle may be opened with on this phone, in order, blanks and repeats dropped. */
    fun passphrases(ctx: Context?): List<String> {
        ctx ?: return emptyList()
        val app = ctx.applicationContext
        return listOfNotNull(
            runCatching { ConfigsPrefs(app).autheliaToken }.getOrNull(),
            runCatching { AppCredentialsStore.get(AccountVault(app), "fleet.bearer") }.getOrNull(),
        ).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    /**
     * Sealed -> the plaintext bundle (inside the server's `{schema, bundle}` shape when the body carried a schema); plaintext -> itself when
     * [via] may land it; anything else is refused with a sentence that carries no value.
     */
    fun open(body: JSONObject, via: String, candidates: List<String>, acceptPlainFromVault: Boolean = ACCEPT_PLAINTEXT_FROM_VAULT): Result {
        val env = envelope(body) ?: return if (acceptPlainFromVault || via in LOCAL_VIAS) Result.Open(body)
            else Result.Refused("the bundle arrived unsealed; the vault emits it sealed (#2097)")
        if (candidates.isEmpty()) return Result.Refused("the bundle is sealed and this phone holds no Authelia bearer to open it: connect first")
        val plain = candidates.firstNotNullOfOrNull { decrypt(env, it) }
            ?: return Result.Refused("the bundle is sealed and none of the credentials held on this phone opens it")
        val bundle = runCatching { JSONObject(plain) }.getOrNull() ?: return Result.Refused("the opened bundle is not JSON")
        val schema = body.optJSONObject("schema")
        return Result.Open(if (schema != null) JSONObject().put("schema", schema).put("bundle", bundle) else bundle)
    }

    /**
     * What an upload is sealed with: the filed `fleet.bearer` (the vault's delivery.appcred.fleet.bearer, landed from the bundle, so the
     * vault opens it) first, then the stored Authelia bearer; null when the phone holds neither.
     */
    fun sealingPassphrase(ctx: Context?): String? {
        ctx ?: return null
        val app = ctx.applicationContext
        return listOfNotNull(
            runCatching { AppCredentialsStore.get(AccountVault(app), "fleet.bearer") }.getOrNull(),
            runCatching { ConfigsPrefs(app).autheliaToken }.getOrNull(),
        ).map { it.trim() }.firstOrNull { it.isNotEmpty() }
    }

    /** The sealed upload of the L file [doc] (`{_meta, body, ...}`): the envelope plus `meta` = its `_meta`. [salt]/[iv] for the test vector only. */
    fun sealLocal(doc: JSONObject, pass: String, salt: ByteArray = random(16), iv: ByteArray = random(12)): JSONObject {
        val m = doc.getJSONObject("_meta")
        val meta = JSONObject().apply { LOCAL_META.forEach { put(it, m.optString(it)) } }
        return seal(doc.toString(), pass, salt, iv, kind = KIND_LOCAL).put("meta", meta)
    }

    /** The plaintext, or null on a wrong passphrase, damage, a foreign header or an unreasonable cost. */
    fun decrypt(env: JSONObject, pass: String, kind: String = KIND): String? = try {
        if (env.optString("kind") != kind || env.optInt("v", 0) != VERSION || env.optString("kdf") != KDF) null
        else {
            val iter = env.optInt("iter", 0)
            if (iter < 100_000 || iter > 5_000_000) null
            else {
                val spec = PBEKeySpec(pass.toCharArray(), unb64(env.getString("salt")), iter, 256)
                val key = try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
                val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, unb64(env.getString("iv")))); updateAAD(aad(kind))
                }
                String(c.doFinal(unb64(env.getString("ct"))), Charsets.UTF_8)
            }
        }
    } catch (e: Exception) { null }

    /** The sealer the JVM suite uses for fixtures (the emitter is emit.py; same bytes). */
    fun seal(plain: String, pass: String, salt: ByteArray, iv: ByteArray, iter: Int = 200_000, kind: String = KIND): JSONObject {
        val spec = PBEKeySpec(pass.toCharArray(), salt, iter, 256)
        val key = try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)); updateAAD(aad(kind)) }
        return JSONObject().put("kind", kind).put("v", VERSION).put("kdf", KDF).put("iter", iter)
            .put("salt", b64(salt)).put("iv", b64(iv)).put("ct", b64(c.doFinal(plain.toByteArray(Charsets.UTF_8))))
    }

    private fun aad(kind: String = KIND) = "$kind|$VERSION".toByteArray()
    private fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
}
