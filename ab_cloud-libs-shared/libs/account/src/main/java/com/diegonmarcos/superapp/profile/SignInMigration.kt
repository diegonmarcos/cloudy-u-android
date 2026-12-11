package com.diegonmarcos.superapp.profile

import android.content.Context
import android.os.Bundle
import com.diegonmarcos.cloudlib.auth.ProviderStatus
import com.diegonmarcos.cloudlib.auth.SignIn
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.settings.ConfigsPrefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2091 CLOUD ME BECOMES THE SIGN-IN OWNER, AND NO SESSION IS LOST. [VaultMigration] already carries the stores that hold the credentials (forge
 * tokens, the Authelia bearer, App credentials, the last vault fetch: the connections blob, and the grants). What a sign-in leaves BESIDE them is
 * carried here, in one verified pass over the same fleet IPC and behind the same gates (fleet signature, Cloud Me's package, the revocable grant
 * [VaultMigration.GRANT]):
 *
 *   - the identity each provider family signed in as (`auth_identity.<family>`, what the providers page shows as "signed in as ...");
 *   - the live Authelia session lease (the portal cookie with ITS expiry: [SessionLease.adopt] never grants a fresh TTL and never adopts a dead one).
 *
 * Cloud Account's export carries a MANIFEST (salted fingerprints, never a value); Cloud Me takes (a differing value it already holds is KEPT, nothing is
 * overwritten), then VERIFIES against what it reads back. Cloud Account's own copy is kept untouched, so it also answers when Cloud Me is not
 * reachable ([SignInOwner.session]). Idempotent: run again, it takes only what is missing. No value is logged or put in a [Report].
 */
object SignInMigration {
    const val METHOD_EXPORT = "signin_export"
    private const val VERSION = 1
    private const val FILE = "signin_migration"
    private const val TAG = "SignInMigration"

    /** The one line sink; a value never goes through it ([VaultMigration.Audit] proves it). The JVM suite swaps it to capture. */
    @Volatile var log: (String) -> Unit = { android.util.Log.i(TAG, it) }

    /** The provider families the identities are filed under: the declared sign-in providers (libs:auth), not a list restated here. */
    fun families(): List<String> = ProviderStatus.families(SignIn.providers).keys.sorted()

    fun key(family: String) = "auth_identity.$family"

    data class Lease(val cookie: String, val expiresAtMs: Long)

    private fun leaseCanon(l: Lease) = VaultMigration.canon(l.cookie + "\u0000" + l.expiresAtMs)

    /** `i|<family>|<fp>` per identity, `l|lease|<fp>` for a live lease. Sorted; no value is in it. */
    fun manifest(identities: Map<String, String>, lease: Lease?, salt: String): List<String> =
        (identities.filterValues { it.isNotBlank() }.map { (f, v) -> "i|$f|${VaultMigration.fp(salt, "identity.$f", VaultMigration.canon(v))}" } +
            listOfNotNull(lease?.let { "l|lease|${VaultMigration.fp(salt, "lease", leaseCanon(it))}" })).sorted()

    /** The payload Cloud Account answers [METHOD_EXPORT] with. */
    fun export(identities: Map<String, String>, lease: Lease?, salt: String): JSONObject {
        val ids = identities.filterValues { it.isNotBlank() }
        return JSONObject().put("v", VERSION).put("salt", salt)
            .put("identities", JSONObject().also { o -> ids.toSortedMap().forEach { (f, v) -> o.put(f, v) } })
            .also { o -> lease?.let { o.put("lease", JSONObject().put("cookie", it.cookie).put("expires_at", it.expiresAtMs)) } }
            .put("manifest", JSONArray(manifest(ids, lease, salt)))
            .put("counts", JSONObject().put("identities", ids.size).put("lease", if (lease != null) 1 else 0))
    }

    /** Cloud Account's answer to [METHOD_EXPORT]: only Cloud Me, only with the revocable grant. */
    fun serveExport(ctx: Context, caller: String, salt: String?): Bundle {
        fun refuse(why: String) = Bundle().apply { putBoolean(AccountData.KEY_OK, false); putString(AccountData.KEY_ERROR, why) }
        if (caller != VaultMigration.ME_PACKAGE) return refuse("only Cloud Me takes the sessions")
        if (!AccountVault(ctx).grants.allow(caller, VaultMigration.GRANT)) return refuse("no grant for $caller")
        if (salt.isNullOrBlank() || salt.length < 16) return refuse("no salt")
        return runCatching {
            val prefs = ConfigsPrefs(ctx)
            val ids = families().associateWith { prefs.localText(key(it)) }
            val lease = SessionLease.snapshot()?.let { Lease(it.first, it.second) }
            Bundle().apply { putBoolean(AccountData.KEY_OK, true); putString(VaultMigration.KEY_PAYLOAD, export(ids, lease, salt).toString()) }
        }.getOrElse { refuse(it.javaClass.simpleName) }
    }

    /** What a take answers: counts and the ids of what is wrong, never a value. */
    data class Report(
        val ok: Boolean, val identities: Int, val copied: Int, val identical: Int, val kept: List<String>,
        val missing: List<String>, val mismatched: List<String>, val lease: String, val why: String = "",
    ) {
        val line: String get() = if (ok) "taken: $identities identities ($copied copied, $identical already held, ${kept.size} kept local), lease $lease"
        else "refused: $why" + (if (missing.isNotEmpty()) "; missing ${missing.take(5)}" else "") + (if (mismatched.isNotEmpty()) "; differ ${mismatched.take(5)}" else "")
    }

    /** How a lease is taken and what the destination holds; replaceable only by the planted-defect tests. */
    fun interface Adopt { fun adopt(cookie: String, expiresAtMs: Long): Boolean }
    private val REAL_ADOPT = Adopt { c, e -> SessionLease.adopt(c, e) }

    /**
     * Takes [payload] into the store behind [read]/[write] and the lease holder, then verifies against the payload's own manifest, reading back what the
     * destination now holds. A dropped identity, a lost lease or a changed value turns the report red. [adopt] is the seam the planted defects replace.
     */
    fun take(read: (String) -> String, write: (String, String) -> Unit, payload: JSONObject, adopt: Adopt = REAL_ADOPT): Report {
        fun red(why: String, missing: List<String> = emptyList(), mism: List<String> = emptyList()) = Report(false, 0, 0, 0, emptyList(), missing, mism, "none", why)
        val salt = payload.optString("salt")
        val src = payload.optJSONObject("identities") ?: return red("no identities in the export")
        val ids = src.keys().asSequence().associateWith { src.optString(it) }
        val lo = payload.optJSONObject("lease")
        val lease = lo?.let { Lease(it.optString("cookie"), it.optLong("expires_at")) }
        val lines = payload.optJSONArray("manifest")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        if (salt.isBlank() || lines.isEmpty() && (ids.isNotEmpty() || lease != null)) return red("the export carries no manifest")
        val own = manifest(ids, lease, salt)
        if (own != lines) return red("the export does not match its manifest", (lines - own.toSet()).map(::idOf), (own - lines.toSet()).map(::idOf))

        val kept = ArrayList<String>(); var copied = 0; var identical = 0
        for ((f, v) in ids) {
            val cur = read(key(f))
            when {
                cur.isBlank() -> { write(key(f), v); copied++ }
                cur == v -> identical++
                else -> kept += f
            }
        }
        val now = SessionLease.clock()
        val expired = lease != null && lease.expiresAtMs <= now
        if (lease != null && !expired) adopt.adopt(lease.cookie, lease.expiresAtMs)

        // verify against what the destination READS BACK
        val missing = ArrayList<String>(); val mismatched = ArrayList<String>()
        for (line in lines) {
            val p = line.split('|', limit = 3)
            when (p[0]) {
                "i" -> {
                    val c = read(key(p[1]))
                    when {
                        c.isBlank() -> missing += p[1]
                        VaultMigration.fp(salt, "identity.${p[1]}", VaultMigration.canon(c)) == p[2] -> Unit
                        p[1] in kept -> Unit
                        else -> mismatched += p[1]
                    }
                }
                "l" -> if (!expired) {
                    val h = SessionLease.snapshot()
                    when {
                        h == null -> missing += "lease"
                        lease != null && h.second >= lease.expiresAtMs -> Unit   // held: the offered one, or a longer one Cloud Me already had
                        else -> mismatched += "lease"
                    }
                }
            }
        }
        val ok = missing.isEmpty() && mismatched.isEmpty()
        val leaseWord = when { lease == null -> "none offered"; expired -> "had expired (not carried)"; ok -> "carried"; else -> "lost" }
        val rep = Report(ok, ids.size, copied, identical, kept, missing, mismatched, leaseWord, if (ok) "" else "sessions lost on the way")
        log(rep.line)
        return rep
    }

    private fun idOf(line: String): String = line.split('|', limit = 3).let { if (it.size > 1) (if (it[0] == "l") "lease" else it[1]) else line }

    // ── the runner (Cloud Me's side) ─────────────────────────────────────

    /** What Cloud Me remembers (plain prefs, no value): done, when, the last line. */
    data class State(val done: Boolean, val at: String, val last: String)
    fun state(ctx: Context): State = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).let {
        State(it.getBoolean("done", false), it.getString("at", "") ?: "", it.getString("last", "") ?: "")
    }

    /**
     * The pass, run by Cloud Me at start (background), after [VaultMigration.run]: export, take, verify. Safe to repeat. Returns the one-line outcome.
     * A lease Cloud Account did not hold yet is not an error: the identities are carried and `done` is only set by a fully verified take.
     */
    fun run(ctx: Context, link: VaultMigration.Link = VaultMigration.accountLink(ctx), salt: String = VaultMigration.newSalt(),
            prefs: ConfigsPrefs = ConfigsPrefs(ctx)): String {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        fun say(s: String): String { sp.edit().putString("last", s).apply(); log(s); return s }
        val exp = link.call(METHOD_EXPORT, salt) ?: return say("Cloud Account did not answer (not installed, or an older build)")
        if (!exp.getBoolean(AccountData.KEY_OK)) return say("Cloud Account refused the sessions: " + exp.getString(AccountData.KEY_ERROR).orEmpty())
        val payload = runCatching { JSONObject(exp.getString(VaultMigration.KEY_PAYLOAD).orEmpty()) }.getOrNull() ?: return say("the export was not a document")
        val rep = take({ prefs.localText(it) }, { k, v -> prefs.putLocalText(k, v) }, payload)
        if (!rep.ok) return say(rep.line)
        sp.edit().putBoolean("done", true).putString("at", java.time.Instant.now().toString()).apply()
        return say("done: " + rep.line)
    }
}
