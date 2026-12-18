package com.diegonmarcos.cloudbrowser.provider

/**
 * #2174 THE WEB SIGN-IN METADATA DOOR, the contract (no Android in it, a plain JVM test holds it). Cloud Me's Connect > Web Services table reads, through
 * [WebAuthMetaProvider] (`content://<applicationId>.webauth/cookies`), WHEN each cookie of this browser's WebView store was created, last used and expires:
 * host, name (a name says what kind of sign-in it is, "session" or "token"), the three times and whether it is persistent.
 *
 * NEVER A VALUE: [SQL] names its columns, and `value` and `encrypted_value` are not among them, so a cookie's content is not read into this process's
 * answer, a log or a cache. Read-only, signature-guarded ([PERMISSION], re-checked in the provider). An incognito session keeps no cookie file.
 */
object WebAuthMeta {
    const val PERMISSION = "com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"
    const val AUTHORITY_SUFFIX = "webauth"
    const val PATH_COOKIES = "cookies"

    const val COL_HOST = "host"
    const val COL_NAME = "name"
    const val COL_CREATED = "created"
    const val COL_LAST_USED = "last_used"
    const val COL_EXPIRES = "expires"
    const val COL_PERSISTENT = "persistent"
    /** Empty on a cookie row; on the ONE row of a store that cannot be read, the exact reason. */
    const val COL_NOTE = "note"
    val COLUMNS = arrayOf(COL_HOST, COL_NAME, COL_CREATED, COL_LAST_USED, COL_EXPIRES, COL_PERSISTENT, COL_NOTE)

    /** The only statement this door runs: metadata columns only. */
    const val SQL = "SELECT host_key, name, creation_utc, last_access_utc, expires_utc, is_persistent FROM cookies"

    /** Chromium stores microseconds since 1601-01-01; 0 means "none" (a session cookie has no expiry). Epoch ms, 0 = none. */
    fun chromeMs(us: Long): Long = if (us <= 0L) 0L else (us / 1000L - 11_644_473_600_000L).coerceAtLeast(0L)

    fun allowed(callingUid: Int, myUid: Int, callerHoldsPermission: Boolean): Boolean = callingUid == myUid || callerHoldsPermission

    /** The cookie files of a WebView data directory: every `Cookies` file under it (the default profile and named profiles), at most [MAX_FILES]. */
    fun cookieFiles(root: java.io.File): List<java.io.File> =
        root.walkTopDown().maxDepth(5).filter { it.isFile && it.name == "Cookies" }.take(MAX_FILES).toList()

    const val MAX_FILES = 8
}
