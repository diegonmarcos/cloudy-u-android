package com.diegonmarcos.superapp.fleetconfigs

import kotlin.concurrent.Volatile
import com.diegonmarcos.superapp.bottomnav.NavContext

/** One entry of the release notes: a commit that changed this app's folder. */
public data class ReleaseNote(val sha: String, val date: String, val title: String)

/** What the app's Cloud Store release holds now: the build commit of the published APK, and the recent notes. */
public data class ReleaseState(val latestSha: String, val latestDate: String, val notes: List<ReleaseNote>, val error: String) {
    /** True when the published APK is the build installed here (shas compared on the shorter one's length). */
    public fun upToDate(installed: String): Boolean =
        latestSha.isNotBlank() && installed.isNotBlank() && installed != "local" &&
            latestSha.startsWith(installed.take(minOf(installed.length, latestSha.length)))
}

/**
 * Configs ▸ General ▸ Update and About ▸ Changelog read the same two public facts, the way Cloud Store does: the `.source`
 * sidecar (read by BuiltFrom, the one reader) CI publishes next to every APK on the rolling release (`<apk sha256> <commit sha>`, so the latest build's commit),
 * and the commits that touched the app's folder (the release notes). Plain HTTPS (the platform twins: Android's resolver, the browser's
 * fetch); one fetch per process unless the user asks again.
 */
public object FleetReleases {
    @Volatile private var cached: ReleaseState? = null

    public fun cached(): ReleaseState? = cached

    /**
     * #2216 the published build and the release notes, fetched off the main thread by the platform (Android: the blocking reads on the IO
     * dispatcher; the browser: fetch). One fetch per process unless [force].
     */
    public suspend fun load(decl: FleetConfigsDecl, force: Boolean = false): ReleaseState {
        if (!force) cached?.let { return it }
        val u = decl.update
        val asset = u.asset(platformSupportedAbis())
        var err = ""
        val latest = if (asset.isBlank()) { err = "This app declares no release asset."; "" } else
            platformReleaseCommit("https://github.com/${u.repo}/releases/download/${u.tag}/$asset")
                ?: run { err = "Could not read the release's source commit."; "" }
        val notes = if (u.appDir.isBlank()) emptyList() else runCatching {
            parseNotes(platformHttpGet("https://api.github.com/repos/${u.repo}/commits?path=${u.appDir}&per_page=10"))
        }.getOrElse { if (err.isEmpty()) err = "Could not load the release notes: ${it.message ?: it::class.simpleName}"; emptyList() }
        val date = notes.firstOrNull { latest.isNotBlank() && it.sha.startsWith(latest.take(12)) }?.date.orEmpty()
        return ReleaseState(latest, date, notes, err).also { cached = it }
    }

    public fun parseNotes(json: String): List<ReleaseNote> {
        val a = jsonArray(json)
        return a.indices.mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val c = o.optJSONObject("commit") ?: return@mapNotNull null
            val title = c.optString("message").lineSequence().firstOrNull().orEmpty().trim()
            val date = c.optJSONObject("committer")?.optString("date").orEmpty().take(10)
            ReleaseNote(o.optString("sha").take(12), date, title)
        }.filter { it.title.isNotBlank() }
    }

    /** Update: Cloud Store's Phone page (installed apps and their updates); its release page when the Store is not installed. */
    public fun openStore(ctx: NavContext, decl: FleetConfigsDecl): Boolean = platformOpenStore(ctx, decl)
}
