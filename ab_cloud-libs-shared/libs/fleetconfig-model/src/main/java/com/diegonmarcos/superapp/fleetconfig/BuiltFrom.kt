package com.diegonmarcos.superapp.fleetconfig

/**
 * #820 THE one reader of "which commit was this APK built from".
 *
 * Two places carry it, both written by CI from the same checkout:
 *  - AVAILABLE: the release's `<asset>.source` sidecar (cloud-android-publish-gate.sh
 *    `stamp`): line 1 = source-identity digest, line 2 = the 40-hex commit (#817).
 *    A legacy one-line sidecar predates line 2 and names no commit.
 *  - INSTALLED: the versionName every app's build.gradle bakes as
 *    "<version> (sha-<8 hex>)" from GITHUB_SHA / `git rev-parse` — the same
 *    declaration that bakes BuildConfig.GIT_SHORT_SHA, which each app's About shows.
 *
 * Anything that does not parse is "unknown" — never a guess.
 */
object BuiltFrom {
    const val UNKNOWN = "unknown"
    private const val SHORT = 8
    private val FULL = Regex("^[0-9a-f]{40}$")
    private val IN_VERSION = Regex("""\(sha-([0-9a-f]{7,40})\)""")

    /** Line 2 of a `.source` sidecar, lower-cased, when it is 40 hex; else null. */
    fun commitFromSidecar(text: String?): String? {
        val line2 = text?.lines()?.getOrNull(1)?.trim()?.lowercase() ?: return null
        return line2.takeIf { FULL.matches(it) }
    }

    private val COMPILE = Regex("""^compile_seconds=(\d{1,9})$""")

    /** #2121 line 3 of a `.source` sidecar (`compile_seconds=N`, stamped by the publish gate from the Actions run start): N, else null. */
    fun compileSecondsFromSidecar(text: String?): Long? =
        text?.lines()?.drop(2)?.firstNotNullOfOrNull { COMPILE.find(it.trim())?.groupValues?.get(1)?.toLongOrNull() }

    /** "Compiling time" text for [seconds]: "754 s" becomes "12 min 34 s"; "—" when the build recorded none. */
    fun compileTime(seconds: Long?): String = when {
        seconds == null || seconds < 0 -> "—"
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min ${seconds % 60} s"
        else -> "${seconds / 3600} h ${seconds % 3600 / 60} min ${seconds % 60} s"
    }

    /** The sha a build baked into its versionName, or null. */
    fun shaFromVersionName(versionName: String?): String? =
        versionName?.let { IN_VERSION.find(it.lowercase())?.groupValues?.get(1) }

    /** Short form for display; [UNKNOWN] for null/blank. */
    fun short(sha: String?): String =
        sha?.trim()?.takeIf { it.isNotEmpty() }?.take(SHORT) ?: UNKNOWN

    /** True only when both are known and one is a prefix of the other. */
    fun same(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        val x = a.lowercase(); val y = b.lowercase()
        return x.startsWith(y) || y.startsWith(x)
    }

    private val GH_REPO = Regex("""^https://github\.com/([^/]+/[^/]+)/""")

    /** Commit page for a known sha in the repo [releaseUrl] lives in, else null. */
    fun commitUrl(releaseUrl: String, sha: String?): String? {
        if (sha.isNullOrBlank()) return null
        val repo = GH_REPO.find(releaseUrl)?.groupValues?.get(1) ?: return null
        return "https://github.com/$repo/commit/$sha"
    }

    /** What the `.source` sidecar of a release asset says. */
    data class Sidecar(val commit: String?, val compileSeconds: Long?)

    /** Network: GET `<assetUrl>.source` (the release asset's URL) and read line 2 (commit) and line 3 (compile seconds). Null on any failure. */
    fun fetchReleaseSidecar(assetUrl: String): Sidecar? = runCatching {
        if (assetUrl.isBlank()) return null
        val c = java.net.URL("$assetUrl.source").openConnection() as java.net.HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        val body = if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        c.disconnect()
        if (body == null) null else Sidecar(commitFromSidecar(body), compileSecondsFromSidecar(body))
    }.getOrNull()

    /** Network: GET `<assetUrl>.source` (the release asset's URL) and read line 2. Null on any failure. */
    fun fetchReleaseCommit(assetUrl: String): String? = fetchReleaseSidecar(assetUrl)?.commit
}
