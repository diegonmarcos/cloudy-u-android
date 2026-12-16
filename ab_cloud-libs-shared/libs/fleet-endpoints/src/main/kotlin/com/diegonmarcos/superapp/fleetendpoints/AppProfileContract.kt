package com.diegonmarcos.superapp.fleetendpoints

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * THE APP PROFILE CONTRACT: what an app's Settings > Profile, Cloud Account's Connect / Sync and Cloud Me's Profile show about the
 * credentials Cloud Account holds. METADATA ONLY: a value never appears here, only a [fingerprint] (the first 8 hex of its SHA-256).
 * Wire: `content://<account package>.accountdata`, method [METHOD] answers [KEY_JSON] ([Profile] json) for the CALLING package
 * (the entries it is declared for: [AppCredentialsContract.CATALOG] `packages`); method [METHOD_ALL] (Cloud Account itself, Cloud Me)
 * answers every entry with the apps that received it. Pure over org.json, so the apps, Cloud Account and the JVM suite share it.
 */
object AppProfileContract {
    const val METHOD = "app_profile"
    const val METHOD_ALL = "app_profile_all"
    const val KEY_JSON = "profile_json"

    /** valid: filed and not past its expiry; expired: filed, expiry passed; missing: declared for the app but nothing filed (or never handed to it). */
    enum class State(val word: String) { VALID("valid"), EXPIRED("expired"), MISSING("missing") }

    /** The drift kinds between what is declared and what an app holds. */
    enum class Drift(val word: String) { MISSING("missing"), STALE("stale"), EXTRA("extra"), EXPIRED("expired") }

    /** One credential's metadata. No field holds a secret; [fingerprint] is "" when nothing is filed. */
    data class Cred(
        val id: String, val label: String, val kind: String, val scope: String, val audience: String, val issuer: String,
        val createdMs: Long, val expiresMs: Long, val lastUsedMs: Long, val lastSyncedMs: Long,
        val receivers: List<String>, val fingerprint: String, val state: State, val note: String = "",
    ) {
        override fun toString() = "Cred(id=$id, fp=$fingerprint, state=${state.word})"
    }

    data class Profile(
        val user: String, val email: String, val accounts: List<String>, val services: List<String>,
        val creds: List<Cred>, val syncedMs: Long, val declared: List<String> = emptyList(),
    )

    /** First 8 hex of the SHA-256 of [value]; "" for a blank value. A fingerprint, never reversible to the value in practice at this length. */
    fun fingerprint(value: String): String =
        if (value.isBlank()) "" else MessageDigest.getInstance("SHA-256").digest(value.trim().toByteArray()).take(4).joinToString("") { "%02x".format(it) }

    fun state(filed: Boolean, expiresMs: Long, now: Long): State = when {
        !filed -> State.MISSING
        expiresMs in 1 until now -> State.EXPIRED
        else -> State.VALID
    }

    /** Static description of a catalogue id: kind, scope, audience, issuer. Honest about over-scope: the classic token says so. */
    data class Describe(val kind: String, val scope: String, val audience: String, val issuer: String)

    fun describe(id: String): Describe = raw(id).let { it.copy(audience = it.audience.ifBlank { id.substringBefore('.') }, issuer = it.issuer.ifBlank { "owner (Cloud Account)" }) }

    private fun raw(id: String): Describe = when {
        id == "git.github_token" -> Describe("token", "classic personal access token, repo scope (over-scoped, key audit #2122)", "api.github.com", "github.com")
        id == GITHUB_STORE_ID -> Describe("token", "fine-grained, read only: contents, actions, metadata", "api.github.com", "github.com")
        id == "git.deploy_key" || id == "git.ssh_key" -> Describe("key", "git over ssh, private cloud-me repos", "git (ssh)", "cloud-me vault")
        id.startsWith("git.host.") || id.startsWith("git.repo.") -> Describe("token", "git over https, one host or repository", id.substringAfter("git.").substringAfter('.'), "self-hosted git")
        id.startsWith("git.ssh.") -> Describe("key", "passphrase of a repository ssh key", id.substringAfterLast('.'), "cloud-me vault")
        id.startsWith("mail.") -> Describe("token", "mailbox", id.substringAfterLast('.').ifBlank { "mail" }, "mail provider")
        id.startsWith("music.") -> Describe("token", "music service sign-in", id.split('.').getOrElse(1) { "music" }, id.split('.').getOrElse(1) { "music" })
        id.startsWith("mattermost.") -> Describe("password", "chat sign-in", "mattermost", "mattermost")
        id.startsWith("fleet.") || id.startsWith("dagu.") || id.startsWith("mesh.") -> Describe("token", "fleet bearer", "fleet edge", "c3 fleet vault")
        id.startsWith("ntfy.") -> Describe("topic", "push wake topic", "ntfy", "c3 fleet vault")
        else -> Describe("secret", "app credential", id.substringBefore('.'), "owner (Cloud Account)")
    }

    /** The scoped GitHub read credential Cloud Store's Repos, Commits and Actions take; the classic token is never handed to it. */
    const val GITHUB_STORE_ID = "git.github_store_token"
    const val MISSING_SCOPED = "missing: owner must mint a scoped token (fine-grained, read only)"

    // ── drift ────────────────────────────────────────────────────────────

    /** What an app holds for a credential: the fingerprint last handed to it ("" = nothing yet) and when. */
    data class Held(val fingerprint: String, val atMs: Long)

    data class DriftRow(val app: String, val id: String, val kind: Drift, val detail: String)

    /**
     * Drift for one app: [declared] ids (catalogue packages), [vault] = the current fingerprint per id and its expiry (absent / "" = not filed),
     * [held] = what the app was last handed. missing: declared, nothing filed OR filed and never handed over; stale: handed a fingerprint that is
     * not the current one; extra: handed something it is no longer declared for; expired: the filed value is past its expiry.
     */
    fun drift(app: String, declared: Set<String>, vault: Map<String, Pair<String, Long>>, held: Map<String, Held>, now: Long): List<DriftRow> = buildList {
        for (id in declared.sorted()) {
            val (fp, exp) = vault[id] ?: ("" to 0L)
            val h = held[id]
            when {
                fp.isBlank() -> add(DriftRow(app, id, Drift.MISSING, "nothing filed in Cloud Account"))
                exp in 1 until now -> add(DriftRow(app, id, Drift.EXPIRED, "expired; the app holds ${h?.fingerprint?.ifBlank { "nothing" } ?: "nothing"}"))
                h == null || h.fingerprint.isBlank() -> add(DriftRow(app, id, Drift.MISSING, "filed ($fp) but not synced to the app yet"))
                h.fingerprint != fp -> add(DriftRow(app, id, Drift.STALE, "app holds ${h.fingerprint}, vault has $fp"))
            }
        }
        for ((id, h) in held.toSortedMap()) if (id !in declared && h.fingerprint.isNotBlank()) add(DriftRow(app, id, Drift.EXTRA, "app holds ${h.fingerprint} but is not declared for it"))
    }

    // ── json ─────────────────────────────────────────────────────────────

    fun toJson(p: Profile): String = JSONObject().apply {
        put("user", p.user); put("email", p.email); put("synced_ms", p.syncedMs)
        put("accounts", JSONArray(p.accounts)); put("services", JSONArray(p.services)); put("declared", JSONArray(p.declared))
        put("creds", JSONArray(p.creds.map { c -> JSONObject().apply {
            put("id", c.id); put("label", c.label); put("kind", c.kind); put("scope", c.scope); put("audience", c.audience); put("issuer", c.issuer)
            put("created_ms", c.createdMs); put("expires_ms", c.expiresMs); put("last_used_ms", c.lastUsedMs); put("last_synced_ms", c.lastSyncedMs)
            put("receivers", JSONArray(c.receivers)); put("fingerprint", c.fingerprint); put("state", c.state.word); put("note", c.note)
        } }))
    }.toString()

    fun parse(text: String?): Profile? {
        val o = runCatching { JSONObject(text ?: return null) }.getOrNull() ?: return null
        fun strs(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
        val cs = o.optJSONArray("creds") ?: JSONArray()
        val creds = (0 until cs.length()).mapNotNull { cs.optJSONObject(it) }.map { c ->
            Cred(c.optString("id"), c.optString("label"), c.optString("kind"), c.optString("scope"), c.optString("audience"), c.optString("issuer"),
                c.optLong("created_ms"), c.optLong("expires_ms"), c.optLong("last_used_ms"), c.optLong("last_synced_ms"),
                strs(c.optJSONArray("receivers")), c.optString("fingerprint"),
                State.values().firstOrNull { it.word == c.optString("state") } ?: State.MISSING, c.optString("note"))
        }
        return Profile(o.optString("user"), o.optString("email"), strs(o.optJSONArray("accounts")), strs(o.optJSONArray("services")), creds, o.optLong("synced_ms"), strs(o.optJSONArray("declared")))
    }

    /** Test seam for the no-secret rule: true when [json] carries none of [secrets] as a substring. */
    fun carriesNone(json: String, secrets: List<String>) = secrets.filter { it.length >= 4 }.none { json.contains(it) }
}
