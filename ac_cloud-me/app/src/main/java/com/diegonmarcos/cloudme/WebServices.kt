package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset

/**
 * #2174 Cloud Me > Profile > Connect > Web Services, the pure half (JVM-tested in WebServices2174Test): every web sign-in found on the phone, active AND expired, as rows
 * of METADATA. A [Row] has no field that could hold a cookie or token value, and nothing in this file or [WebServicesScan] logs; the only thing kept between scans is
 * the ledger ([encode]/[decode]) of those same rows, so a sign-in a browser has purged still shows, as Expired, instead of vanishing.
 *
 * A store that cannot be read is a row too ([State.UNREADABLE], the exact reason in [Row.note]): never skipped, never a proxy status. A store that was read and holds no
 * sign-in is a row ([State.NONE]) so an empty answer is never mistaken for a missing one.
 */
object WebServices {
    enum class State(val word: String) { ACTIVE("Active"), EXPIRED("Expired"), UNREADABLE("Unreadable"), NONE("None") }

    const val SESSION_COOKIE = "session cookie"
    const val OAUTH = "OAuth token"
    const val REFRESH = "refresh token"
    const val ACCOUNT = "account"
    const val PASSKEY = "passkey"
    const val STORE = "cookie store"

    /** One line of the table. Times are epoch ms, null = unknown or none. */
    data class Row(
        val source: String, val domain: String, val kind: String,
        val firstSeen: Long?, val lastUsed: Long?, val expiry: Long?, val state: State,
        val note: String = "",
    ) { val key: String get() = "$source|$domain|$kind" }

    /** What a browser's cookie store says about ONE cookie. [name] only says what kind of sign-in it is and is dropped by [fromCookies]; there is no value here. */
    data class Cookie(val host: String, val name: String, val created: Long, val lastUsed: Long, val expires: Long, val persistent: Boolean)

    /** The ONLY statement run on a cookie file: metadata columns, never `value` or `encrypted_value`. */
    const val SQL = "SELECT host_key, name, creation_utc, last_access_utc, expires_utc, is_persistent FROM cookies"

    /** Chromium time (microseconds since 1601) to epoch ms; 0 = none. */
    fun chromeMs(us: Long): Long = if (us <= 0L) 0L else (us / 1000L - 11_644_473_600_000L).coerceAtLeast(0L)

    /** Active unless an expiry is known and has passed; a session cookie has no expiry, so it is Active while the browser keeps it. */
    fun classify(expiry: Long?, now: Long): State = if (expiry != null && expiry > 0L && expiry <= now) State.EXPIRED else State.ACTIVE

    private val REFRESH_NAME = Regex("refresh", RegexOption.IGNORE_CASE)
    private val OAUTH_NAME = Regex("oauth|access[_-]?token|id[_-]?token|bearer|jwt", RegexOption.IGNORE_CASE)
    private val AUTH_NAME = Regex("sess|sid$|^sid|auth|login|logged|token|sso|^c_user$|^xs$|remember|identity", RegexOption.IGNORE_CASE)

    /** The auth kind a cookie NAME says it is, or null when the cookie is not a sign-in (a preference, a tracker). */
    fun kindOf(name: String): String? {
        val n = name.removePrefix("__Secure-").removePrefix("__Host-")
        return when {
            REFRESH_NAME.containsMatchIn(n) -> REFRESH
            OAUTH_NAME.containsMatchIn(n) -> OAUTH
            AUTH_NAME.containsMatchIn(n) -> SESSION_COOKIE
            else -> null
        }
    }

    fun domainOf(host: String): String = host.trim().trimStart('.').lowercase()

    /** One row per site and auth kind from a store's cookies. Session cookies (no expiry) are Active; the row's expiry is the latest of the persistent ones. */
    fun fromCookies(source: String, cookies: List<Cookie>, now: Long): List<Row> =
        cookies.mapNotNull { c -> kindOf(c.name)?.let { k -> Triple(domainOf(c.host), k, c) } }
            .filter { it.first.isNotEmpty() }
            .groupBy { it.first to it.second }
            .map { (key, members) ->
                val cs = members.map { it.third }
                val session = cs.any { !it.persistent || it.expires <= 0L }
                val expiry = if (session) null else cs.maxOf { it.expires }
                Row(source, key.first, key.second,
                    cs.map { it.created }.filter { it > 0L }.minOrNull(), cs.map { it.lastUsed }.filter { it > 0L }.maxOrNull(),
                    expiry, classify(expiry, now))
            }

    /** One stored OAuth credential of the fleet (path is a vault path; the value is never carried). */
    data class Grant(val provider: String, val refresh: Boolean, val expiresAt: Long?)

    /** The OAuth grants fleet apps recorded: one row per provider and kind; Active while one of them has no expiry or a future one. */
    fun fromGrants(source: String, grants: List<Grant>, now: Long): List<Row> =
        grants.groupBy { it.provider to it.refresh }.map { (key, gs) ->
            val expiry = if (gs.any { it.expiresAt == null }) null else gs.maxOf { it.expiresAt!! }
            Row(source, key.first, if (key.second) REFRESH else OAUTH, null, null, expiry, classify(expiry, now))
        }

    /** Android accounts: one row each; an account has no expiry Android shows, so it is Active while it is on the phone. */
    fun fromAccounts(source: String, accounts: List<Pair<String, String>>): List<Row> =
        accounts.map { (type, name) -> Row(source, "$type · $name", ACCOUNT, null, null, null, State.ACTIVE) }

    fun unreadable(source: String, domain: String, kind: String, reason: String): Row =
        Row(source, domain, kind, null, null, null, State.UNREADABLE, reason)

    fun none(source: String, kind: String, why: String): Row = Row(source, "—", kind, null, null, null, State.NONE, why)

    // ── other installed browsers ─────────────────────────────────────────

    data class BrowserSpec(val label: String, val pkg: String)
    val BROWSERS = listOf(
        BrowserSpec("Chrome", "com.android.chrome"), BrowserSpec("Samsung Internet", "com.sec.android.app.sbrowser"),
        BrowserSpec("Firefox", "org.mozilla.firefox"), BrowserSpec("Brave", "com.brave.browser"), BrowserSpec("Edge", "com.microsoft.emmx"),
    )

    /** An installed browser as the package manager reports it. */
    data class Install(val version: String, val debuggable: Boolean)

    /**
     * Another browser's cookie store: always a row, with the exact reason. Its cookies sit in that app's private data folder; Android lets only that app open it, and the
     * device shell the fleet reaches (the Cloud C3 Webserver broker, uid 2000) is refused it as well, `run-as` working on debuggable builds only.
     */
    fun browserRow(b: BrowserSpec, install: Install?): Row =
        if (install == null) unreadable(b.label, "—", STORE, "${b.label} (${b.pkg}) is not installed on this phone, so there is no store to read")
        else unreadable(b.label, "—", STORE,
            "${b.label} ${install.version} is installed; its cookies are in its private data folder (/data/data/${b.pkg}), which Android lets only ${b.label} open: " +
                "Cloud Me cannot read it, the device shell Cloud Me reaches through the Cloud C3 Webserver broker (uid 2000) is refused it as well" +
                (if (install.debuggable) ", and Cloud Me's shell entry has no run-as rule although this build is debuggable" else ", and run-as only opens debuggable builds, which this one is not") +
                ", and ${b.label} offers no export door")

    const val PASSKEY_REASON = "Android's Credential Manager (passkeys and saved passwords) has no list call for an app: a passkey is only offered to the site that asks for it, so Cloud Me cannot list them"
    const val ACCOUNTS_HIDDEN = "Android 8+ shows an app only the accounts its own authenticator owns or that their owner made visible; Cloud Me does not hold GET_ACCOUNTS, so the other apps' accounts are not listed"

    // ── the ledger: rows kept between scans ──────────────────────────────

    /**
     * What a scan found now, merged with the ledger. A sign-in seen before and no longer in a store that WAS read stays, as Expired ("no longer in the store"); a store that
     * could not be read this time leaves its earlier rows as they were (re-classified by their expiry). Nothing is ever dropped. Order: Active, Expired, then the notes.
     */
    fun merge(ledger: List<Row>, found: List<Row>, readable: Set<String>, now: Long): List<Row> {
        val real = found.filter { it.state == State.ACTIVE || it.state == State.EXPIRED }
        val notes = found.filter { it.state == State.UNREADABLE || it.state == State.NONE }
        val prev = ledger.associateBy { it.key }
        val cur = real.map { r ->
            val p = prev[r.key]
            r.copy(firstSeen = listOfNotNull(p?.firstSeen, r.firstSeen).minOrNull() ?: now, lastUsed = r.lastUsed ?: p?.lastUsed, note = "", state = classify(r.expiry, now))
        }
        val seen = cur.map { it.key }.toSet()
        val kept = ledger.filter { it.key !in seen && (it.state == State.ACTIVE || it.state == State.EXPIRED) }.map { p ->
            if (p.source in readable) p.copy(state = State.EXPIRED, note = "no longer in the store")
            else p.copy(state = if (p.note.isNotEmpty()) State.EXPIRED else classify(p.expiry, now))
        }
        return (cur + kept).sortedWith(compareBy({ it.state.ordinal }, { it.source }, { it.domain })) + notes
    }

    /** The ledger as JSON: metadata fields only. */
    fun encode(rows: List<Row>): String = JSONArray().also { a ->
        rows.filter { it.state == State.ACTIVE || it.state == State.EXPIRED }.forEach { r ->
            a.put(JSONObject().put("source", r.source).put("domain", r.domain).put("kind", r.kind).put("first", r.firstSeen ?: JSONObject.NULL)
                .put("last", r.lastUsed ?: JSONObject.NULL).put("expiry", r.expiry ?: JSONObject.NULL).put("state", r.state.name).put("note", r.note))
        }
    }.toString()

    fun decode(json: String): List<Row> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val st = runCatching { State.valueOf(o.optString("state")) }.getOrNull() ?: return@mapNotNull null
            Row(o.optString("source"), o.optString("domain"), o.optString("kind"), o.optLong("first", -1L).takeIf { it >= 0 && !o.isNull("first") },
                o.optLong("last", -1L).takeIf { it >= 0 && !o.isNull("last") }, o.optLong("expiry", -1L).takeIf { it >= 0 && !o.isNull("expiry") }, st, o.optString("note"))
        }
    }.getOrDefault(emptyList())

    /** A time for a cell: the UTC date, or "—". */
    fun day(ms: Long?): String = if (ms == null || ms <= 0L) "—" else Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()

    /** The table's columns of one row on one line: source, auth kind, first seen, last used, expiry (the domain is the title, the state the tag). */
    fun line(r: Row): String =
        if (r.state == State.UNREADABLE || r.state == State.NONE) r.source + " · " + r.kind + " · " + r.note
        else r.source + " · " + r.kind + " · first " + day(r.firstSeen) + " · last " + day(r.lastUsed) + " · " + (if (r.expiry == null) "session / no expiry" else "expires " + day(r.expiry))
}
