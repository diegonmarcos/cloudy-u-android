package com.diegonmarcos.superapp.accountpage

import com.diegonmarcos.superapp.uikit.KitState

/**
 * Cloud Account page: the pure rules of what the Connect and Sync views draw (no android.*, JVM-tested).
 *
 * Declared here, in source, because they are what the page keeps of the retired Cloud Account app's two sections
 * (ac_cloud-account build.json ui.sections connect | sync): the caption of each link to Cloud Me, its target, and the line
 * shown when Cloud Me is absent. test-account-page-parity.sh pins every one of them against the old app's own declaration.
 */
object AccountPageModel {
    /** The declared pages of the profile page (build.json: profile.tabs): one per old Account section, then the credential Profile (#2140). */
    const val PAGE_CONNECT = "profile-connect"
    const val PAGE_SYNC = "profile-sync"
    /** #2140 P3 the third page: the SAME credential Profile every app shows (libs:bottomnav AppProfileView), for this app: the user, the credentials shared with it, when synced, valid / expired / missing. */
    const val PAGE_PROFILE = "profile-credentials"

    const val CONNECT_CAPTION = "Open Cloud Me > Profile > Connect"
    const val SYNC_CAPTION = "Open Cloud Me > Profile > Sync"
    /** #2159 the page the account OPEN door lands on (Setup > Apps > Account). */
    const val ACCOUNT_TARGET = "page:config/profile"
    const val CONNECT_TARGET = "page:me-profile/connect"
    const val SYNC_TARGET = "page:me-profile/sync"
    const val MISSING = "Cloud Me is not installed"
    const val CLOUD_ME_ACTIVITY = ".MainActivity"
    const val CLOUD_ME_EXTRA = "shortcut_action"

    /** Provider / row status word (Cloud Me's) -> the kit's state shape. Unknown words read as idle, never as ok. */
    fun stateOf(status: String): KitState = when (status.trim().lowercase().replace('_', '-')) {
        "connected", "ok", "signed-in", "ready", "synced", "in-sync", "proved", "active", "verified", "none" -> KitState.OK
        "needs-ui", "pending", "expired", "stale", "drift", "needs-signin", "needs-sign-in", "partial", "warn", "warning", "behind", "dry-run", "newer-on-device", "missing" -> KitState.WARN
        "error", "failed", "revoked", "denied", "broken", "bad", "conflict" -> KitState.BAD
        "not-connected" -> KitState.IDLE
        "running", "syncing", "busy", "connecting" -> KitState.BUSY
        else -> KitState.IDLE
    }

    /** `sign-in` / `signIn` / `sign_in` -> `Sign in`. */
    fun actionLabel(action: String): String {
        if (action.any { it.isUpperCase() } && !Regex("[a-z][A-Z]").containsMatchIn(action)) return action   // Cloud Me's own words ("Re-scan", "Sign in")
        val words = action.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('-', ' ').replace('_', ' ').trim().lowercase()
        return words.replaceFirstChar { it.uppercase() }
    }

    fun providerSecondary(kind: String, reason: String, ids: List<String>): String =
        listOf(kind, reason, if (ids.isEmpty()) "" else ids.joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · ")

    fun identitySecondary(i: AccountIpc.Identity): String =
        listOf(i.provider, i.id, if (i.provedBy.isBlank()) "" else "proved by ${i.provedBy}", i.evidence).filter { it.isNotBlank() }.joinToString(" · ")

    fun sideLine(name: String, s: AccountIpc.SyncSide): String =
        "$name ${s.count}" + (if (s.state.isNotBlank()) " · ${s.state}" else "") + (if (s.lastSync.isNotBlank()) " · last ${s.lastSync}" else " · never synced")

    /** The worse of two sides, for the app row's single pill. */
    fun worst(a: KitState, b: KitState): KitState = listOf(KitState.BAD, KitState.WARN, KitState.BUSY, KitState.IDLE, KitState.OK).first { it == a || it == b }

    private fun at(ms: Long): String = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(ms))

    /** The "as of" line every view shows: Cloud Me's own stamp, and when the numbers are the cache's, when they were taken. */
    fun asOfLine(asOf: String, fromCache: Boolean, cachedAtMs: Long): String =
        (if (asOf.isNotBlank()) "as of $asOf" else "as of unknown") + if (fromCache) " (cached, read ${at(cachedAtMs)})" else ""

    /** The banner of a view: state and sentence. A stale answer says why the refresh failed, in Cloud Me's own words. */
    fun banner(asOf: String, fromCache: Boolean, cachedAtMs: Long, stale: AccountIpc.Failure?): Pair<String, KitState> {
        val base = asOfLine(asOf, fromCache, cachedAtMs)
        return if (stale == null) base to (if (fromCache) KitState.IDLE else KitState.OK)
        else "$base: refresh failed, ${stale.reason}" to KitState.WARN
    }
}
