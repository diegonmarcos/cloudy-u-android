package com.diegonmarcos.superapp.fleetendpoints

import org.json.JSONObject

/**
 * #1693 THE ONE PLACE THAT SIGNS IN. Every other fleet app keeps its sign-in row, but the row opens the owner at
 * that provider's page ([ownerTarget]) and shows the state the owner reports over the fleet IPC ([METHOD]); the
 * credential itself is read through the granted routes that already exist (`secret`, `drive_credentials`, …),
 * never typed or started anywhere else. 1_cicd's sign-in-owner-guard holds the fleet to it.
 *
 * #2091 THE OWNER IS CLOUD ME ([OWNER_PACKAGE]): it hosts the sign-in pages and runs the sign-ins, holds the
 * sessions and the credential stores. Cloud Account is the DOOR: its provider (this wire, unchanged: every grant a
 * fleet app holds still names Cloud Account) answers from Cloud Me, and its own sign-in pages link to Cloud Me
 * ([OPEN_EXTRA] carries the target page of Cloud Me).
 *
 * Wire: `content://<account package>.accountdata`, method [METHOD], `arg` = provider id (`github`, `gitea`,
 * `authelia`, `google`, `vault`, …). Answer: [KEY_OK] and [KEY_JSON] = {"v":1,"provider","state","line","at"}.
 * State only: no token, no identity secret ever rides this method, so it needs no grant beyond the fleet's
 * signature permission. Pure over org.json, so both ends and the JVM tests share the rules.
 */
object SignInContract {
    const val VERSION = 1
    /** The DOOR: whose provider answers this wire (grants and callers name it). */
    const val ACCOUNT_PACKAGE = FleetEndpointsContract.ACCOUNT_PACKAGE
    /** #2091 THE OWNER: the app that starts every sign-in and holds the sessions (Cloud Me). */
    const val OWNER_PACKAGE = "com.diegonmarcos.cloudme"
    const val OWNER_ACTIVITY = "$OWNER_PACKAGE.MainActivity"
    /** The extra Cloud Me's launcher intent takes: a target of its own grammar (`page:<section>/<page>`). */
    const val OPEN_EXTRA = "shortcut_action"
    const val OWNER_PAGE_PROVIDERS = "page:me-profile/connect"
    const val OWNER_PAGE_SIGN_IN = "page:me-profile/connect-signin-way"
    const val OWNER_PAGE_SETTINGS = "page:me-profile/connect-signin-settings"
    /** Cloud Account's Connect > Import configs: Cloud Me's Profile > Sync > Import configs (a detail view of the Sync tab). */
    const val OWNER_PAGE_IMPORT = "page:me-profile/sync-import-configs"
    const val AUTHORITY = FleetEndpointsContract.AUTHORITY
    const val METHOD = "sign_in_status"
    const val KEY_OK = "ok"
    const val KEY_ERROR = "error"
    const val KEY_JSON = "sign_in_json"

    /**
     * #1693 THE SESSION METHOD: a short-lived Authelia session Cloud Account holds, for the rung of an app that must present
     * it (Drive's Cloud git). Unlike [METHOD] this carries a credential, so it answers ONLY a caller holding the fleet's
     * signature permission, the cookie rides the answer and nothing else (never a log, never a store), and it is
     * refreshed by Cloud Account. `arg` = provider id ([PROVIDER_AUTHELIA]). Answer: [KEY_OK] and [KEY_SESSION_JSON] =
     * {"v":1,"provider","state","header","cookie","expires_at"(epoch ms),"line"}.
     */
    const val METHOD_SESSION = "session"
    const val KEY_SESSION_JSON = "session_json"

    /** Cloud Account's OPEN intent and the place its sign-in pages live (MainActivity: connect > signin, connect > hub). */
    const val ACTION_OPEN = "$ACCOUNT_PACKAGE.OPEN"
    const val EXTRA_SECTION = "section"
    const val EXTRA_PAGE = "page"
    const val EXTRA_PROVIDER = "provider"
    const val SECTION = "connect"
    const val PAGE_SIGN_IN = "signin"
    const val PAGE_PROVIDERS = "hub"
    /** The provider names Cloud Account's pages and state answer to; an app names a provider through these, never a literal. */
    const val PROVIDER_GITHUB = "github"
    const val PROVIDER_AUTHELIA = "authelia"

    enum class State(val wire: String) {
        SIGNED_IN("signed_in"), SIGNED_OUT("signed_out"),
        /** Cloud Account is not installed, refused, or answered something unreadable: [Status.line] says which. */
        UNKNOWN("unknown");
        companion object { fun of(s: String?) = values().firstOrNull { it.wire == s } ?: UNKNOWN }
    }

    data class Status(val provider: String, val state: State, val line: String, val at: String = "") {
        val signedIn: Boolean get() = state == State.SIGNED_IN
        fun json(): JSONObject = JSONObject().put("v", VERSION).put("provider", provider).put("state", state.wire)
            .put("line", line).put("at", at)
    }

    /** The extras of the intent that opens Cloud Account at [provider]'s sign-in page. */
    fun openIntentExtras(provider: String): Map<String, String> = mapOf(
        EXTRA_SECTION to SECTION,
        EXTRA_PAGE to if (provider == "github" || provider == "gitea" || provider == "vault" || provider == "credentials") PAGE_SIGN_IN else PAGE_PROVIDERS,
        EXTRA_PROVIDER to provider,
    )

    /** The page of Cloud Me that holds [provider]'s sign-in (the same split [openIntentExtras] makes for Cloud Account's old pages). */
    fun ownerTarget(provider: String): String =
        if (provider == "github" || provider == "gitea" || provider == "vault" || provider == "credentials") OWNER_PAGE_SIGN_IN else OWNER_PAGE_PROVIDERS

    /** Cloud Account's old sign-in place (section, page) as the page of Cloud Me that took it over; null = not a sign-in page. */
    fun ownerTarget(section: String?, page: String?): String? = when {
        section != SECTION -> null
        page == "import-configs" -> OWNER_PAGE_IMPORT
        page == PAGE_SIGN_IN -> OWNER_PAGE_SIGN_IN
        page == PAGE_PROVIDERS -> OWNER_PAGE_PROVIDERS
        page == "settings" -> OWNER_PAGE_SETTINGS
        else -> null
    }

    /**
     * #2091 step 4 every other id of Cloud Account's pre-reduction tree (`<section>` for a section's first page, `<section>/<page>` for a page or a
     * container's first page; the ids HubNav.resolve returns) as the Cloud Me page that took it over: one per row of Cloud Me's `ui.account_parity`
     * (test-account-forward-2091.sh proves each target exists). An id not here (Account's own Configs, an unknown id) is not forwarded.
     */
    val OWNER_FORWARD: Map<String, String> = mapOf(
        "vault" to "page:id/acct-ids",
        "vault/ids" to "page:id/acct-ids",
        "vault/cards" to "page:id/acct-cards",
        "vault/secrets" to "page:secrets/acct-providers",
        "vault/providers" to "page:secrets/acct-providers",
        "vault/keys" to "page:secrets/acct-keys",
        "vault/tokens" to "page:secrets/acct-tokens",
        "vault/grants" to "page:secrets/acct-grants",
        "vault/import" to "page:secrets/acct-import",
        "vault/entries" to "page:secrets/acct-entries",
        "vault/autocomplete" to "page:id/acct-autocomplete-personal",
        "vault/personal" to "page:id/acct-autocomplete-personal",
        "vault/sites" to "page:id/acct-autocomplete-sites",
        "vault/snippets" to "page:id/acct-autocomplete-snippets",
        "config" to "page:declarative/cfg-cloud-apps",
        "config/android" to "page:declarative/cfg-cloud-apps",
        "config/cloud-apps" to "page:declarative/cfg-cloud-apps",
        "config/phone-apps" to "page:declarative/cfg-phone-apps",
        "config/runbook" to "page:declarative/cfg-runbook",
        "config/desktop" to "page:declarative/cfg-desktop",
        "config/c3" to "page:declarative/cfg-infra",
        "config/infra" to "page:declarative/cfg-infra",
        "config/containers" to "page:declarative/cfg-containers",
        "config/repos" to "page:me-profile/connect-repos",
        "connect" to "page:me-profile/sync-health-connections",
        "connect/status" to "page:me-profile/sync-health-connections",
        "connect/connections" to "page:me-profile/sync-health-connections",
        "connect/apps" to "page:me-profile/sync-health-apps",
        "connect/endpoints" to "page:me-profile/sync-health-endpoints",
        "connect/auth" to "page:me-profile/connect",
        "connect/hub" to "page:me-profile/connect",
        "connect/signin" to "page:me-profile/connect-signin-way",
        "connect/import-configs" to "page:me-profile/sync-import-configs",
        "connect/settings" to "page:me-profile/connect-signin-settings",
        "connect/fleetsetup" to "page:declarative/devices-setup",
        "connect/services" to "page:declarative/devices-setup",
        "connect/drive" to "page:me-profile/connect-drive-setup",
        "connect/push" to "page:me-profile/sync-push",
        "connect/perms" to "page:declarative/devices-setup",
        "connect/adb-shell" to "page:declarative/devices-setup",
        "devices" to "page:declarative/devices-mesh",
        "devices/mesh" to "page:declarative/devices-mesh",
        "devices/peer-control" to "page:declarative/devices-peer-control",
        "devices/backup" to "page:declarative/devices-backup",
        "devices/databases" to "page:declarative/devices-backup",
        "devices/bundle" to "page:declarative/devices-backup",
        "devices/me" to "page:declarative/devices-backup",
        "devices/files" to "page:me-profile/sync-drift-files",
        "devices/working" to "page:me-profile/sync-drift-working",
        "devices/diff" to "page:me-profile/sync-drift-diff",
        "activity" to "page:me-profile/sync-activity",
        "activity/activity" to "page:me-profile/sync-activity",
        "activity/fleetdata" to "page:me-profile/sync-fleetdata"
    )

    /** [section]/[page] (resolved, null page = the section) of Cloud Account's old tree as the Cloud Me page that took it over; null = not forwarded. */
    fun forwardTarget(section: String?, page: String?): String? = OWNER_FORWARD[if (page.isNullOrEmpty()) section.orEmpty() else "$section/$page"]

    /** Reads an answer; anything unreadable is [State.UNKNOWN] with the reason, never an exception. */
    fun parse(provider: String, ok: Boolean, json: String?, error: String?): Status {
        if (!ok) return Status(provider, State.UNKNOWN, "Cloud Account refused: ${error.orEmpty().ifBlank { "no reason given" }}")
        val o = runCatching { JSONObject(json ?: "") }.getOrNull()
            ?: return Status(provider, State.UNKNOWN, "Cloud Account answered something that is not a sign-in status")
        if (o.optInt("v", 0) > VERSION) return Status(provider, State.UNKNOWN, "Cloud Account speaks a newer sign-in status (v${o.optInt("v")}): update this app")
        return Status(provider, State.of(o.optString("state")), o.optString("line"), o.optString("at"))
    }

    /** What an app shows when the owner is not there to ask. */
    fun missing(provider: String) = Status(provider, State.UNKNOWN, "Cloud Me is not installed: install it to sign in")

    /** What the `session` method answers. [cookie] is a credential: use it, never print or keep it past [expiresAtMs]. */
    data class Session(val provider: String, val state: State, val header: String, val cookie: String, val expiresAtMs: Long, val line: String) {
        fun usable(nowMs: Long): Boolean = state == State.SIGNED_IN && cookie.isNotBlank() && expiresAtMs > nowMs
        /** Never carries the cookie: this is the only form a log or a screen may show. */
        override fun toString(): String = "Session(provider=$provider, state=${state.wire}, expiresAtMs=$expiresAtMs, line=$line)"
        fun json(): JSONObject = JSONObject().put("v", VERSION).put("provider", provider).put("state", state.wire)
            .put("header", header).put("cookie", cookie).put("expires_at", expiresAtMs).put("line", line)
    }

    fun noSession(provider: String, state: State, line: String) = Session(provider, state, "Cookie", "", 0L, line)

    /** Reads a `session` answer; anything unreadable or expired is no session with the reason, never an exception. */
    fun parseSession(provider: String, ok: Boolean, json: String?, error: String?, nowMs: Long): Session {
        if (!ok) return noSession(provider, State.UNKNOWN, "Cloud Account refused: ${error.orEmpty().ifBlank { "no reason given" }}")
        val o = runCatching { JSONObject(json ?: "") }.getOrNull()
            ?: return noSession(provider, State.UNKNOWN, "Cloud Account answered something that is not a session")
        if (o.optInt("v", 0) > VERSION) return noSession(provider, State.UNKNOWN, "Cloud Account speaks a newer session answer (v${o.optInt("v")}): update this app")
        val s = Session(provider, State.of(o.optString("state")), o.optString("header").ifBlank { "Cookie" }, o.optString("cookie"), o.optLong("expires_at", 0L), o.optString("line"))
        return if (s.state == State.SIGNED_IN && !s.usable(nowMs)) noSession(provider, State.SIGNED_OUT, "the session Cloud Account held has expired: sign in again in Cloud Account") else s
    }
}
