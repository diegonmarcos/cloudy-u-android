package com.diegonmarcos.superapp.profile

import android.content.Context
import android.net.Uri
import android.os.Bundle
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * #2091 P3 CLOUD ME OWNS THE CREDENTIAL STORES. The stores (App credentials, provider tokens, fleet keys: the connections blob; and the per-app
 * grants) move from Cloud Account to Cloud Me in ONE verified pass over the fleet IPC, both ends fleet-signed (the CONSTELLATION_DATA check of
 * [AccountData.Provider.call] AND the caller's package here, AND the revocable grant [GRANT]):
 *
 *   1. Cloud Me asks Cloud Account for [METHOD_EXPORT] with a random salt: Account answers its connections and grants plus a MANIFEST, one line
 *      per entry, each a salted fingerprint (never a value);
 *   2. Cloud Me [take]s the payload into its own vault (a value Cloud Me already holds and that differs is KEPT, nothing is overwritten; grants are
 *      a union, so none is lost), then VERIFIES: every manifest line is present with the same fingerprint (or is a kept local value), the counts match;
 *   3. only a verified take is confirmed to Cloud Account ([METHOD_HANDOVER], the digest of the manifest): Account recomputes the digest over its
 *      own copy and, when it agrees, switches to read-through ([VaultOwnerRouting]): its reads and writes go to Cloud Me from then on. Its own
 *      copy is KEPT as the safety net, never erased. Every grantee keeps its package and its grant: they still ask Cloud Account.
 *
 * No value is ever logged, put in a [Report], an exception or the manifest (fingerprints are salted per run). [Audit] is the guard that proves it.
 */
object VaultMigration {
    const val ME_PACKAGE = "com.diegonmarcos.cloudme"
    /** #2159 the SuperApp takes the same export once (the doors move to it); it does NOT make Cloud Account read through to anything. */
    const val DOOR_PACKAGE = com.diegonmarcos.superapp.fleetendpoints.AccountDoors.NEW_PACKAGE
    private val TAKERS = setOf(ME_PACKAGE, DOOR_PACKAGE)
    /** The revocable grant that lets Cloud Me take the export (seeded for it in AccountVault.DEFAULT_GRANTS_BY_VERSION). */
    const val GRANT = "vault.migrate"
    const val METHOD_EXPORT = "vault_export"
    const val METHOD_HANDOVER = "vault_handover"
    const val KEY_PAYLOAD = "payload"
    /** #2159 the export says whether Cloud Account already reads through to Cloud Me (then the SuperApp's door does too). */
    const val KEY_HANDED_OVER = "handed_over"
    private const val TAG = "VaultMigration"
    private const val VERSION = 1

    /** The one line sink; a value never goes through it (see [Audit]). The JVM suite swaps it to capture. */
    @Volatile var log: (String) -> Unit = { android.util.Log.i(TAG, it) }

    // ── fingerprints and the manifest ────────────────────────────────────

    fun sha256(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** The text a leaf is fingerprinted as, typed so that "1" and 1 differ. */
    fun canon(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null:"
        is String -> "s:$v"
        is Boolean -> "b:$v"
        is Number -> "n:$v"
        else -> "a:$v"
    }

    /** Every leaf of [o] (a nested object is walked, an array is one leaf) as dotted path to its [canon] text. */
    fun leaves(o: JSONObject, prefix: String = ""): List<Pair<String, String>> = o.keys().asSequence().toList().sorted().flatMap { k ->
        val v = o.opt(k)
        if (v is JSONObject) leaves(v, "$prefix$k.") else listOf("$prefix$k" to canon(v))
    }

    fun fp(salt: String, path: String, canon: String): String = sha256("$salt\u0000$path\u0000$canon").take(24)

    /** (package, pattern) pairs of a grants document. */
    fun grantPairs(g: JSONObject): List<Pair<String, String>> = g.keys().asSequence().toList().sorted().flatMap { p ->
        val a = g.optJSONArray(p) ?: JSONArray()
        (0 until a.length()).map { p to a.optString(it) }
    }

    /** The manifest: `c|<path>|<fp>` per connection leaf, `g|<package>|<pattern>` per grant. Sorted; no value is in it. */
    fun manifest(connections: JSONObject, grants: JSONObject, salt: String): List<String> =
        (leaves(connections).map { (p, c) -> "c|$p|${fp(salt, p, c)}" } + grantPairs(grants).map { (p, k) -> "g|$p|$k" }).sorted()

    fun digest(lines: List<String>): String = sha256(lines.joinToString("\n"))

    data class Counts(val credentials: Int, val grants: Int, val grantees: Int) {
        fun json(): JSONObject = JSONObject().put("credentials", credentials).put("grants", grants).put("grantees", grantees)
        override fun toString() = "$credentials credentials, $grants grants for $grantees apps"
    }
    fun counts(connections: JSONObject, grants: JSONObject) = Counts(leaves(connections).size, grantPairs(grants).size, grants.length())

    // ── the export (Cloud Account's side) ────────────────────────────────

    /** The payload Cloud Account answers [METHOD_EXPORT] with: its own copy, the seed version and the manifest for [salt]. */
    fun export(connections: JSONObject, grants: JSONObject, seeded: Int, salt: String): JSONObject = JSONObject()
        .put("v", VERSION).put("salt", salt).put("seeded", seeded)
        .put("connections", connections).put("grants", grants)
        .put("manifest", JSONArray(manifest(connections, grants, salt)))
        .put("counts", counts(connections, grants).json())

    // ── the take (Cloud Me's side) ───────────────────────────────────────

    /** What a take answers: counts and the ids of what is wrong, never a value. */
    data class Report(
        val ok: Boolean, val counts: Counts?, val copied: Int, val identical: Int, val kept: List<String>,
        val missing: List<String>, val mismatched: List<String>, val why: String = "", val digest: String = "",
    ) {
        val line: String get() = if (ok) "taken: $counts; $copied copied, $identical already held, ${kept.size} kept local" else "refused: $why" +
            (if (missing.isNotEmpty()) "; missing ${missing.take(5)}" else "") + (if (mismatched.isNotEmpty()) "; differ ${mismatched.take(5)}" else "")
    }

    /** How the two connection blobs merge; replaceable only by the planted-defect tests. */
    fun interface Merge { fun merge(dest: JSONObject, src: JSONObject, kept: MutableList<String>, prefix: String): JSONObject }

    /** The merge: every src leaf lands unless the destination holds a DIFFERENT non-blank value (kept, never overwritten). */
    val DEEP = Merge { dest, src, kept, prefix -> deep(dest, src, kept, prefix) }

    private fun deep(dest: JSONObject, src: JSONObject, kept: MutableList<String>, prefix: String): JSONObject {
        for (k in src.keys().asSequence().toList()) {
            val sv = src.opt(k)
            val dv = dest.opt(k)
            when {
                sv is JSONObject -> dest.put(k, deep((dv as? JSONObject) ?: JSONObject(), sv, kept, "$prefix$k."))
                dv == null || dv == JSONObject.NULL || (dv is String && dv.isBlank()) -> dest.put(k, sv)
                canon(dv) == canon(sv) -> Unit
                else -> kept += "$prefix$k"
            }
        }
        return dest
    }

    /** The grants union: a (package, pattern) pair in either side stays. */
    fun unionGrants(dest: JSONObject, src: JSONObject): JSONObject {
        for ((p, k) in grantPairs(src)) {
            val a = dest.optJSONArray(p) ?: JSONArray().also { dest.put(p, it) }
            if ((0 until a.length()).none { a.optString(it) == k }) a.put(k)
        }
        return dest
    }

    /**
     * Takes [payload] into [into], then verifies it against the payload's own manifest. A dropped entry, a lost grant or a changed value turns the
     * report red (ok = false) and NOTHING is confirmed to Cloud Account. Idempotent: running it again takes only what is missing.
     */
    fun take(into: AccountVault, payload: JSONObject, merge: Merge = DEEP, grantsMerge: (JSONObject, JSONObject) -> JSONObject = ::unionGrants): Report {
        val salt = payload.optString("salt")
        val srcConn = payload.optJSONObject("connections") ?: return Report(false, null, 0, 0, emptyList(), emptyList(), emptyList(), "no connections in the export")
        val srcGrants = payload.optJSONObject("grants") ?: JSONObject()
        val lines = payload.optJSONArray("manifest")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        if (salt.isBlank() || lines.isEmpty() && (srcConn.length() > 0 || srcGrants.length() > 0)) return Report(false, null, 0, 0, emptyList(), emptyList(), emptyList(), "the export carries no manifest")
        // the export must agree with its own manifest before anything is written: an export that dropped an entry on the way is refused here
        val own = manifest(srcConn, srcGrants, salt)
        if (own != lines) return Report(false, null, 0, 0, emptyList(), (lines - own.toSet()).map(::idOf), (own - lines.toSet()).map(::idOf), "the export does not match its manifest")

        val kept = ArrayList<String>()
        val before = leaves(into.localConnections()).associate { it }
        val merged = merge.merge(into.localConnections(), srcConn, kept, "")
        val mergedGrants = grantsMerge(into.localGrants(), srcGrants)
        into.putLocal(merged, mergedGrants)
        into.adoptSeeded(payload.optInt("seeded", 0))

        // verify against what the destination now READS BACK (not against what was meant to be written)
        val dest = leaves(into.localConnections()).associate { it }
        val destGrants = grantPairs(into.localGrants()).toSet()
        val missing = ArrayList<String>(); val mismatched = ArrayList<String>()
        var identical = 0
        for (line in lines) {
            val parts = line.split('|', limit = 3)
            when (parts[0]) {
                "c" -> {
                    val c = dest[parts[1]]
                    when {
                        c == null -> missing += parts[1]
                        fp(salt, parts[1], c) == parts[2] -> if (before[parts[1]] == c) identical++
                        parts[1] in kept -> Unit
                        else -> mismatched += parts[1]
                    }
                }
                "g" -> { val g = line.split('|', limit = 3); if ((g[1] to g[2]) !in destGrants) missing += "grant ${g[1]} ${g[2]}" }
            }
        }
        val c = payload.optJSONObject("counts")
        val want = if (c == null) null else Counts(c.optInt("credentials"), c.optInt("grants"), c.optInt("grantees"))
        val have = counts(into.localConnections(), into.localGrants())
        val countsOk = want == null || (have.credentials >= want.credentials && have.grants >= want.grants && have.grantees >= want.grantees)
        val copied = lines.count { it.startsWith("c|") } - identical - kept.size - missing.count { !it.startsWith("grant ") } - mismatched.size
        val ok = missing.isEmpty() && mismatched.isEmpty() && countsOk
        val rep = Report(ok, want ?: have, copied.coerceAtLeast(0), identical, kept, missing, mismatched,
            if (ok) "" else if (!countsOk) "the counts do not match ($have, expected $want)" else "entries lost on the way", digest(lines))
        log(rep.line)
        return rep
    }

    private fun idOf(line: String): String {
        val p = line.split('|', limit = 3)
        return if (p[0] == "g") "grant ${p[1]} ${p.getOrElse(2) { "" }}" else p.getOrElse(1) { line }
    }

    // ── the confirmation (Cloud Account's side) ──────────────────────────

    /** Does Cloud Account's own copy still produce [digest] for [salt]? A changed store (the owner typed meanwhile) answers false: retry. */
    fun confirms(connections: JSONObject, grants: JSONObject, salt: String, digest: String): Boolean =
        salt.isNotBlank() && digest.isNotBlank() && digest(manifest(connections, grants, salt)) == digest

    /** Cloud Account's answer to [METHOD_EXPORT]: only Cloud Me, only with the revocable [GRANT]. */
    fun serveExport(ctx: Context, caller: String, salt: String?): Bundle {
        if (caller !in TAKERS) return refuse("only Cloud Me or the SuperApp takes the export")
        val vault = AccountVault(ctx)
        if (!vault.grants.allow(caller, GRANT)) return refuse("no grant for $caller")
        if (salt.isNullOrBlank() || salt.length < 16) return refuse("no salt")
        return runCatching {
            Bundle().apply {
                putBoolean(AccountData.KEY_OK, true)
                putString(KEY_PAYLOAD, export(vault.localConnections(), vault.localGrants(), vault.seededVersion(), salt)
                    .put(KEY_HANDED_OVER, VaultOwnerRouting.handedOver(ctx)).toString())
            }
        }.getOrElse { refuse(it.javaClass.simpleName) }
    }

    /** Cloud Account's answer to [METHOD_HANDOVER] (`arg` = `{"salt","digest"}`): verified, then it reads through to Cloud Me. */
    fun serveHandover(ctx: Context, caller: String, arg: String?): Bundle {
        if (caller != ME_PACKAGE) return refuse("only Cloud Me confirms")
        val vault = AccountVault(ctx)
        if (!vault.grants.allow(caller, GRANT)) return refuse("no grant for $caller")
        val a = runCatching { JSONObject(arg.orEmpty()) }.getOrNull() ?: return refuse("bad confirmation")
        if (!confirms(vault.localConnections(), vault.localGrants(), a.optString("salt"), a.optString("digest"))) return refuse("Cloud Account's store changed since the export; migrate again")
        VaultOwnerRouting.markHandedOver(ctx, a.optString("digest"))
        log("handed over: Cloud Account now reads through to Cloud Me")
        return Bundle().apply { putBoolean(AccountData.KEY_OK, true) }
    }

    private fun refuse(why: String) = Bundle().apply { putBoolean(AccountData.KEY_OK, false); putString(AccountData.KEY_ERROR, why) }

    // ── the runner (Cloud Me's side) ─────────────────────────────────────

    private const val FILE = "vault_migration"

    /** What Cloud Me remembers (plain prefs, no value): done, when, the counts and the digest. */
    data class State(val done: Boolean, val at: String, val counts: String, val digest: String, val last: String)
    fun state(ctx: Context): State = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).let {
        State(it.getBoolean("done", false), it.getString("at", "") ?: "", it.getString("counts", "") ?: "", it.getString("digest", "") ?: "", it.getString("last", "") ?: "")
    }

    /** The IPC seam (Cloud Account's accountdata provider); the JVM suite swaps it for the provider object. */
    fun interface Link { fun call(method: String, arg: String?): Bundle? }
    fun accountLink(ctx: Context) = Link { m, a -> runCatching { ctx.contentResolver.call(Uri.parse("content://${AccountData.AUTHORITY}"), m, a, null) }.getOrNull() }
    /** #2159 the SuperApp's link to the OLD door only (it is the one being migrated from). */
    fun oldDoorLink(ctx: Context) = accountLink(ctx)

    /**
     * The pass, run by Cloud Me at start (background): export, take, verify, confirm. Safe to repeat: it merges only what is missing and re-confirms,
     * which also brings in what Cloud Account wrote while Cloud Me was unreachable. Returns the one-line outcome (no value in it).
     */
    fun run(ctx: Context, link: Link = accountLink(ctx), vault: AccountVault = AccountVault(ctx), salt: String = newSalt()): String {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        fun say(s: String): String { sp.edit().putString("last", s).apply(); log(s); return s }
        val exp = link.call(METHOD_EXPORT, salt) ?: return say("Cloud Account did not answer (not installed, or an older build)")
        if (!exp.getBoolean(AccountData.KEY_OK)) return say("Cloud Account refused the export: " + exp.getString(AccountData.KEY_ERROR).orEmpty())
        val payload = runCatching { JSONObject(exp.getString(KEY_PAYLOAD).orEmpty()) }.getOrNull() ?: return say("the export was not a document")
        val rep = take(vault, payload)
        if (!rep.ok) return say(rep.line)
        val conf = link.call(METHOD_HANDOVER, JSONObject().put("salt", salt).put("digest", rep.digest).toString())
        if (conf == null || !conf.getBoolean(AccountData.KEY_OK))
            return say("verified, but Cloud Account did not confirm: " + (conf?.getString(AccountData.KEY_ERROR) ?: "no answer") + " (retried at the next start)")
        sp.edit().putBoolean("done", true).putString("at", java.time.Instant.now().toString()).putString("counts", rep.counts.toString()).putString("digest", rep.digest).apply()
        return say("done: " + rep.line)
    }

    fun newSalt(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    // ── the guard ────────────────────────────────────────────────────────

    /** The log audit: every line that holds a secret [values] entry (a value of 6+ characters; shorter ones are not searched, they would match anything). */
    object Audit {
        fun leaks(lines: List<String>, values: Collection<String>): List<String> =
            lines.filter { l -> values.any { v -> v.length >= 6 && l.contains(v) } }
        /** Every string leaf of a document, as the values an audit searches for. */
        fun valuesOf(o: JSONObject): List<String> = leaves(o).map { it.second }.filter { it.startsWith("s:") }.map { it.drop(2) }
    }
}

/**
 * #2091 P3 Where the stores live now. After a verified migration Cloud Account (and only Cloud Account) READS THROUGH to Cloud Me: the connections
 * blob and the grants document come from Cloud Me's provider ([VaultStoreProvider]) and every write goes there too; its own copy is kept as the
 * safety net and answers when Cloud Me is unreachable. Grantee packages and grants are unchanged, so every app keeps asking Cloud Account.
 */
object VaultOwnerRouting {
    const val WHAT_JSON = "json"
    const val WHAT_GRANTS = "grants"
    private const val FILE = "vault_owner"
    private const val K_HANDED = "handed_over"
    private const val K_DIGEST = "digest"

    /** The package that reads through (Cloud Account); a seam for the JVM suite. */
    @Volatile var readerPackage: String = AccountData.PKG
    /** How Cloud Account reaches Cloud Me; a seam for the JVM suite. */
    @Volatile var remoteFactory: (Context) -> Remote? = { RemoteVault(it) }

    interface Remote {
        /** The document, or null when Cloud Me did not answer (the local copy answers instead). */
        fun read(what: String): String?
        /** True when Cloud Me took the write. */
        fun write(what: String, value: String): Boolean
    }

    fun handedOver(ctx: Context): Boolean = ctx.packageName == readerPackage && ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(K_HANDED, false)
    fun markHandedOver(ctx: Context, digest: String) { ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(K_HANDED, true).putString(K_DIGEST, digest).apply() }
    /** Test and support seam: back to the local stores. */
    fun clear(ctx: Context) { ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply() }

    fun backend(ctx: Context): Remote? = if (handedOver(ctx)) remoteFactory(ctx) else null

    /** The IPC remote: Cloud Me's `vaultstore` provider, answers cached for a few seconds so a page does not call per field. */
    class RemoteVault(private val ctx: Context) : Remote {
        override fun read(what: String): String? {
            val now = System.currentTimeMillis()
            cache[what]?.let { (at, v) -> if (now - at < TTL_MS) return v }
            val r = runCatching { ctx.contentResolver.call(Uri.parse("content://${VaultStoreProvider.AUTHORITY}"), VaultStoreProvider.METHOD_READ, what, null) }.getOrNull()
            if (r == null || !r.getBoolean(AccountData.KEY_OK)) return null
            return r.getString(AccountData.KEY_VALUE).also { cache[what] = now to it.orEmpty() }
        }
        override fun write(what: String, value: String): Boolean {
            cache.remove(what)
            val r = runCatching { ctx.contentResolver.call(Uri.parse("content://${VaultStoreProvider.AUTHORITY}"), VaultStoreProvider.METHOD_WRITE, what, Bundle().apply { putString(AccountData.KEY_VALUE, value) }) }.getOrNull()
            return r?.getBoolean(AccountData.KEY_OK) == true
        }
        companion object {
            private const val TTL_MS = 3_000L
            private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()
        }
    }
}

/**
 * #2091 P3 Cloud Me's side of the read-through: `<package>.vaultstore`, exported behind the fleet's signature permission (re-checked in call(), the
 * framework does not check call()) and answering ONLY Cloud Account. It reads and writes the two stores this app owns; no other app can reach
 * them through it (they ask Cloud Account, which asks here with its own identity).
 */
class VaultStoreProvider : android.content.ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return err("no context")
        if (android.os.Binder.getCallingUid() != android.os.Process.myUid() &&
            ctx.checkCallingPermission(com.diegonmarcos.superapp.core.FleetConfig.PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return err("caller is not a fleet app")
        val who = AccountData.callerResolver(ctx)
        if (who !in com.diegonmarcos.superapp.fleetendpoints.AccountDoors.PACKAGES && who != ctx.packageName) return err("only the account door reads through")
        val prefs = ConfigsPrefs(ctx)
        return when (method) {
            METHOD_READ -> when (arg) {
                VaultOwnerRouting.WHAT_JSON -> ok(prefs.localJson)
                VaultOwnerRouting.WHAT_GRANTS -> ok(prefs.localText(ConfigsPrefs.K_GRANTS))
                else -> err("unknown store")
            }
            METHOD_WRITE -> {
                val v = extras?.getString(AccountData.KEY_VALUE) ?: return err("no value")
                if (runCatching { JSONObject(v.ifBlank { "{}" }) }.isFailure) return err("not a document")
                when (arg) {
                    VaultOwnerRouting.WHAT_JSON -> { prefs.putLocalJson(v); ok("") }
                    VaultOwnerRouting.WHAT_GRANTS -> { prefs.putLocalText(ConfigsPrefs.K_GRANTS, v); ok("") }
                    else -> err("unknown store")
                }
            }
            // #2091 the sign-in state and the live session Cloud Me holds as the sign-in owner: Cloud Account relays them to the fleet (its provider is the wire the grants name)
            METHOD_SIGNIN_STATUS -> ok(SignInOwner.local(ctx, arg?.trim().orEmpty()).json().toString())
            METHOD_SESSION -> ok(SessionLease.answer(arg?.trim().orEmpty(), true, SessionProbe.probe()).json().toString())
            // #2498 the Matrix session Cloud Me signed in, handed to the door once
            METHOD_MATRIX_SESSION -> ok(MatrixOAuthSessions.take())
            else -> err("unknown method")
        }
    }

    private fun ok(v: String) = Bundle().apply { putBoolean(AccountData.KEY_OK, true); putString(AccountData.KEY_VALUE, v) }
    private fun err(why: String) = Bundle().apply { putBoolean(AccountData.KEY_OK, false); putString(AccountData.KEY_ERROR, why) }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): android.database.Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: android.content.ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "${VaultMigration.ME_PACKAGE}.vaultstore"
        const val METHOD_READ = "vault_read"
        const val METHOD_WRITE = "vault_write"
        const val METHOD_SIGNIN_STATUS = "signin_status"
        const val METHOD_SESSION = "signin_session"
        const val METHOD_MATRIX_SESSION = "matrix_session"
    }
}
