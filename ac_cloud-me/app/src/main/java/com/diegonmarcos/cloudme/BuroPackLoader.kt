package com.diegonmarcos.cloudme

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.diegonmarcos.superapp.fleetdata.Ed25519Check
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * #1561 THE live Buro loader (github-login-direct). Each cloud-me-pvt-* repo's bake workflow publishes a per-domain, ed25519-signed
 * SQLite pack as a PRIVATE release asset (`<id>.pack`, `<id>.pack.sig`, `<id>.manifest.json` on the newest `buro-packs-*` release).
 * This reads them with the sign-in Cloud Me already holds (#2091: the gh engine's token, else the credential filed as git.github_token):
 * no GitHub App, no client id, no org secret. Access is gated entirely by GitHub.
 *
 * Trust: the pack is accepted only when (1) the manifest names this pack and carries the sha256 of the served bytes, and (2) the detached
 * ed25519 signature over the SERVED bytes verifies against the key pinned in this build ([BuildConfig.BURO_PACK_VERIFY_KEY], minted in CI by
 * the vault's buro-signing-keygen, SPKI DER base64). A pack that fails either is never opened, never cached, never shown. The last verified
 * copy is kept under filesDir/buro-packs and is re-verified on every read (last-known-good: offline, signed out or a failed fetch show it,
 * flagged `fromCache`).
 *
 * me-secrets is sealed to the phone's own X25519 public key(s) ([BuroEnvelope]); [BuroDeviceKey] makes and publishes this phone's one,
 * and an encrypted pack answers [BuroState.NoAccess] until it was baked for that key. No key is ever generated off-device for it.
 * Nothing here logs a token, a signature body or a dataset value.
 */
class BuroPackLoader(
    private val verifyKeySpkiB64: String,
    private val token: (Context) -> String?,
    private val transport: BuroTransport = GitHubReleaseTransport,
    private val deviceKey: () -> DeviceKey? = { BuroData.deviceKey },
) : BuroSource {

    override fun load(ctx: Context, pack: String): BuroState {
        CloudMeRepos.load(ctx)
        val repo = BuroPacks.repoOf(pack) ?: return BuroState.Error("unknown Buro pack $pack")
        if (verifyKeySpkiB64.isBlank()) return BuroState.Error("this build pins no pack verify key (build.json buro.pack_verify_key)")
        val dir = File(ctx.filesDir, "buro-packs/$pack")
        val tok = token(ctx)?.takeIf { it.isNotBlank() }
        val cached = { reason: BuroState? -> readCache(ctx, dir, pack)?.let { open(ctx, pack, it, fromCache = true) } ?: reason ?: BuroState.SignedOut }
        if (tok == null) return cached(null)
        val bundle = try {
            transport.fetch(repo, pack, tok)
        } catch (e: BuroHttpException) {
            val reason = when (e.status) {
                401, 403, 404 -> BuroState.NoAccess("This GitHub login cannot read $repo (HTTP ${e.status}). Sign in with the owner's account or ask for read access.")
                else -> BuroState.Error("GitHub answered HTTP ${e.status} for $pack")
            }
            return readCache(ctx, dir, pack)?.let { open(ctx, pack, it, fromCache = true) } ?: reason
        } catch (e: BuroNotPublishedException) {
            return readCache(ctx, dir, pack)?.let { open(ctx, pack, it, fromCache = true) } ?: BuroState.Error("$pack is not published yet in $repo (no buro-packs release with ${pack}.pack)")
        } catch (e: IOException) {
            return cached(BuroState.Error("offline: ${e.javaClass.simpleName}"))
        }
        val verdict = BuroPacks.verify(pack, bundle, verifyKeySpkiB64)
        if (verdict != null) {
            // a fetched pack that does not verify is refused; the verified last-known-good (if any) still shows
            return readCache(ctx, dir, pack)?.let { open(ctx, pack, it, fromCache = true) } ?: BuroState.Error(verdict)
        }
        val ready = open(ctx, pack, bundle, fromCache = false)
        if (ready is BuroState.Ready) writeCache(dir, bundle)
        return ready
    }

    /** Opens an already verified bundle: decrypt when sealed, then read the datasets. */
    private fun open(ctx: Context, pack: String, bundle: BuroBundle, fromCache: Boolean): BuroState {
        if (fromCache) BuroPacks.verify(pack, bundle, verifyKeySpkiB64)?.let { return BuroState.Error("offline copy rejected: $it") }
        val manifest = JSONObject(String(bundle.manifest, Charsets.UTF_8))
        var sqlite = bundle.pack
        if (manifest.optBoolean("encrypted", false)) {
            val key = deviceKey() ?: return BuroState.NoAccess("$pack is sealed to this phone's own key, and this phone holds none (needs Android 13). Nothing is shown.")
            sqlite = BuroEnvelope.open(bundle.pack, key) ?: return BuroState.NoAccess("$pack is sealed to another device's key." + (BuroData.devicePublicKey?.let { " This phone's public key: $it" } ?: ""))
        }
        val supported = BuroPacks.SUPPORTED_SCHEMA
        val schema = manifest.optInt("schemaVersion", 0)
        if (schema < 1 || schema > supported) return BuroState.Error("$pack has schema $schema, this build reads up to $supported: update Cloud Me")
        val datasets = runCatching { BuroPacks.readDatasets(ctx, sqlite, schema) }.getOrElse { return BuroState.Error("$pack is not a readable pack: ${it.message}") }
        if (datasets.isEmpty()) return BuroState.Error("$pack holds no dataset")
        return BuroState.Ready(BuroPacks.combine(datasets), fromCache, datasets)
    }

    private fun readCache(ctx: Context, dir: File, pack: String): BuroBundle? = runCatching {
        val p = File(dir, "$pack.pack"); val s = File(dir, "$pack.pack.sig"); val m = File(dir, "$pack.manifest.json")
        if (p.isFile && s.isFile && m.isFile) BuroBundle(p.readBytes(), s.readText(), m.readBytes()) else null
    }.getOrNull()

    private fun writeCache(dir: File, b: BuroBundle) {
        runCatching {
            dir.mkdirs()
            val id = JSONObject(String(b.manifest, Charsets.UTF_8)).getString("id")
            // pack last: a half-written trio never reads as complete (readCache needs all three and re-verifies)
            File(dir, "$id.manifest.json").writeBytes(b.manifest)
            File(dir, "$id.pack.sig").writeText(b.sigB64)
            File(dir, "$id.pack").writeBytes(b.pack)
        }
    }
}

/** The three assets of one pack: the served bytes, the base64 detached signature, the manifest JSON. */
class BuroBundle(val pack: ByteArray, val sigB64: String, val manifest: ByteArray)

class BuroHttpException(val status: Int) : IOException("HTTP $status")
class BuroNotPublishedException : IOException("no published pack")

fun interface BuroTransport {
    /** Fetches the newest published bundle of [pack] from [repo] with [token]. Throws [BuroHttpException], [BuroNotPublishedException] or an IOException. */
    fun fetch(repo: String, pack: String, token: String): BuroBundle
}

object BuroPacks {
    const val OWNER = "diegonmarcos"
    const val RELEASE_PREFIX = "buro-packs-"
    /** The highest pack schemaVersion this build reads (the bake tooling writes `schemaVersion` in packs.json). */
    const val SUPPORTED_SCHEMA = 1

    /** #2172 each pack belongs to one Cloud Me ROLE; the repo NAME is read from build.json ui.cloud_me_repos (CloudMeRepos), never typed here. Buro's packs are still baked in the data repo today. */
    private val ROLE_OF = mapOf(
        "me-configs" to "configs",
        "me-secrets" to "vault",
        "me-iddd" to "vault",
        "me-financial" to "data",
        "me-portfolio" to "data",
        "me-events" to "data",
    )
    fun roleOf(pack: String): String? = ROLE_OF[pack]
    fun repoOf(pack: String): String? = ROLE_OF[pack]?.let { r -> CloudMeRepos.installed?.let { d -> CloudMeRepos.role(d, r)?.repo } }

    /** The `json` of a pack's datasets as the app reads it: the one dataset's text, or an object of datasets. */
    fun combine(datasets: Map<String, String>): String =
        if (datasets.size == 1) datasets.values.first() else JSONObject().also { o -> datasets.forEach { (k, v) -> o.put(k, org.json.JSONTokener(v).nextValue()) } }.toString()

    fun sha256B64(b: ByteArray): String = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(b), Base64.NO_WRAP)

    /** Null when the bundle is acceptable, else the reason it is refused. */
    fun verify(pack: String, b: BuroBundle, verifyKeySpkiB64: String): String? {
        val m = runCatching { JSONObject(String(b.manifest, Charsets.UTF_8)) }.getOrNull() ?: return "manifest is not JSON"
        if (m.optString("id") != pack) return "manifest names ${m.optString("id")}, not $pack"
        if (m.optString("sigAlg") != "ed25519") return "unsupported signature algorithm ${m.optString("sigAlg")}"
        if (m.optString("sha256") != sha256B64(b.pack)) return "served bytes do not match the manifest sha256"
        return when (Ed25519Check.verify(verifyKeySpkiB64, b.pack, b.sigB64.trim())) {
            Ed25519Check.Verdict.Valid -> null
            Ed25519Check.Verdict.Invalid -> "signature does not verify against the pinned key"
            Ed25519Check.Verdict.Unsupported -> "this Android cannot verify ed25519 signatures (needs Android 13)"
            Ed25519Check.Verdict.NoKey -> "no signature or no pinned key"
        }
    }

    /** Reads `dataset(name, json, sha256)` of the pack; each row's sha256 must match its text, and `_meta.schemaVersion` must match the manifest's. */
    fun readDatasets(ctx: Context, sqlite: ByteArray, manifestSchema: Int): Map<String, String> {
        val tmp = File.createTempFile("buro", ".sqlite", ctx.codeCacheDir)
        try {
            tmp.writeBytes(sqlite)
            val db = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY)
            try {
                db.rawQuery("SELECT v FROM _meta WHERE k='schemaVersion'", null).use { c ->
                    if (!c.moveToFirst() || c.getString(0).toIntOrNull() != manifestSchema) throw IOException("schemaVersion differs from the manifest")
                }
                val out = LinkedHashMap<String, String>()
                db.rawQuery("SELECT name, json, sha256 FROM dataset ORDER BY name", null).use { c ->
                    while (c.moveToNext()) {
                        val text = c.getString(1)
                        if (sha256B64(text.toByteArray(Charsets.UTF_8)) != c.getString(2)) throw IOException("dataset ${c.getString(0)} fails its sha256")
                        out[c.getString(0)] = text
                    }
                }
                return out
            } finally { db.close() }
        } finally { tmp.delete() }
    }
}

/** A device-held X25519 private key. The key never leaves it: it only answers the key agreement. */
fun interface DeviceKey {
    /** The X25519 shared secret with the ephemeral raw public key [ephRaw] (32 bytes), or null when this key cannot agree. */
    fun agree(ephRaw: ByteArray): ByteArray?
}

/**
 * The me-secrets envelope written by buro-pack/bake-buro-pack.py `encrypt_to_devices`:
 * {"v":1,"alg":"x25519-hkdf-aes256gcm","nonce","ct","recipients":[{"eph","nonce","ct"}]}; each recipient entry wraps the 32-byte
 * content key with HKDF-SHA256(shared secret, info "buro-pack-wrap") + AES-256-GCM. Returns the SQLite bytes, or null when no
 * recipient entry opens with [key].
 */
object BuroEnvelope {
    private val SPKI_PREFIX = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x6e, 0x03, 0x21, 0x00)

    fun open(envelope: ByteArray, key: DeviceKey): ByteArray? {
        val e = runCatching { JSONObject(String(envelope, Charsets.UTF_8)) }.getOrNull() ?: return null
        if (e.optInt("v") != 1 || e.optString("alg") != "x25519-hkdf-aes256gcm") return null
        val recipients = e.optJSONArray("recipients") ?: return null
        for (i in 0 until recipients.length()) {
            val r = recipients.getJSONObject(i)
            val contentKey = runCatching {
                val shared = key.agree(Base64.decode(r.getString("eph"), Base64.NO_WRAP)) ?: return@runCatching null
                aead(Cipher.DECRYPT_MODE, hkdf(shared, "buro-pack-wrap".toByteArray()), Base64.decode(r.getString("nonce"), Base64.NO_WRAP), Base64.decode(r.getString("ct"), Base64.NO_WRAP))
            }.getOrNull() ?: continue
            return runCatching { aead(Cipher.DECRYPT_MODE, contentKey, Base64.decode(e.getString("nonce"), Base64.NO_WRAP), Base64.decode(e.getString("ct"), Base64.NO_WRAP)) }.getOrNull()
        }
        return null
    }

    /** HKDF-SHA256, salt none (a zero block), one output block of 32 bytes. */
    fun hkdf(ikm: ByteArray, info: ByteArray): ByteArray {
        val extract = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(ByteArray(32), "HmacSHA256")) }.doFinal(ikm)
        return Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(extract, "HmacSHA256")) }.doFinal(info + byteArrayOf(1))
    }

    fun aead(mode: Int, key: ByteArray, nonce: ByteArray, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)) }.doFinal(data)

    /** The raw 32-byte X25519 public key as a JCA PublicKey (SPKI wrapper), for a [DeviceKey] built on `KeyAgreement("XDH")`. */
    fun publicKey(raw: ByteArray) = KeyFactory.getInstance("XDH").generatePublic(X509EncodedKeySpec(SPKI_PREFIX + raw))

    /** A [DeviceKey] over a JCA private key (a Keystore handle works too). */
    fun deviceKeyOf(priv: java.security.PrivateKey, provider: String? = null) = DeviceKey { eph ->
        runCatching { (if (provider == null) KeyAgreement.getInstance("XDH") else KeyAgreement.getInstance("XDH", provider)).apply { init(priv); doPhase(publicKey(eph), true) }.generateSecret() }.getOrNull()
    }
}

/** The GitHub REST transport: newest `buro-packs-*` release of the repo, then its three assets, read with the owner's own token. */
object GitHubReleaseTransport : BuroTransport {
    private const val API = "https://api.github.com"

    override fun fetch(repo: String, pack: String, token: String): BuroBundle {
        val list = JSONArrayOf(get("$API/repos/${BuroPacks.OWNER}/$repo/releases?per_page=20", token, "application/vnd.github+json"))
        for (i in 0 until list.length()) {
            val rel = list.getJSONObject(i)
            if (rel.optBoolean("draft") || !rel.optString("tag_name").startsWith(BuroPacks.RELEASE_PREFIX)) continue
            val assets = rel.optJSONArray("assets") ?: continue
            val ids = HashMap<String, Long>()
            for (j in 0 until assets.length()) assets.getJSONObject(j).let { ids[it.getString("name")] = it.getLong("id") }
            val p = ids["$pack.pack"] ?: continue
            val s = ids["$pack.pack.sig"] ?: continue
            val m = ids["$pack.manifest.json"] ?: continue
            fun asset(id: Long) = get("$API/repos/${BuroPacks.OWNER}/$repo/releases/assets/$id", token, "application/octet-stream")
            return BuroBundle(asset(p), String(asset(s), Charsets.UTF_8), asset(m))
        }
        throw BuroNotPublishedException()
    }

    private fun JSONArrayOf(b: ByteArray) = org.json.JSONArray(String(b, Charsets.UTF_8))

    /** One GET. A release asset answers 302 to a signed storage URL that must NOT receive the Authorization header, so redirects are followed by hand. */
    private fun get(url: String, token: String?, accept: String, hops: Int = 0): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.setRequestProperty("Accept", accept)
            if (token != null) {
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            }
            val code = c.responseCode
            if (code in 301..303 || code == 307 || code == 308) {
                val to = c.getHeaderField("Location") ?: throw BuroHttpException(code)
                if (hops >= 3 || !to.startsWith("https://")) throw BuroHttpException(code)
                return get(to, null, accept, hops + 1)
            }
            if (code !in 200..299) throw BuroHttpException(code)
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }
}
