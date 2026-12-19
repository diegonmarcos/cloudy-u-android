package com.diegonmarcos.cloudc3.cloud

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2207 stage B: the Android half of [GitHubFeed] (SharedPreferences cache, HttpURLConnection). The types, the parsers and [GitHubFeed.ago]
 * are in GitHubFeed.kt, shared with the wasm page (data/web_shared.json). See there for the budget and the never-silent failure rule.
 */
object GitHubFeedLoad {
    private const val PREFS = "gh_feed_cache"
    private const val TTL_MS = 900_000L
    private const val UA = "Diego-SuperApp/1.0 (+https://diegonmarcos.com)"

    private class Fetched(val body: String?, val status: GitHubFeed.Status)

    /** #1942 the releases of one repo, newest first; the same 15-minute per-repo cache as the other feeds (one request per repo, loaded lazily by the caller). */
    suspend fun releases(ctx: Context, owner: String, repo: String, perPage: Int = 10): GitHubFeed.Feed<GitHubFeed.Release> {
        val res  = fetchCached(ctx, "$owner/$repo/releases",
            "https://api.github.com/repos/$owner/$repo/releases?per_page=$perPage")
        val body = res.body ?: return GitHubFeed.Feed(emptyList(), res.status)
        return GitHubFeed.Feed(runCatching { GitHubFeed.parseReleases(body) }.getOrDefault(emptyList()), res.status)
    }

    suspend fun commits(ctx: Context, owner: String, repo: String, perPage: Int = 5): GitHubFeed.Feed<GitHubFeed.Commit> {
        val key  = "$owner/$repo/commits"
        val res  = fetchCached(ctx, key,
            "https://api.github.com/repos/$owner/$repo/commits?per_page=$perPage")
        val body = res.body ?: return GitHubFeed.Feed(emptyList(), res.status)
        return GitHubFeed.Feed(runCatching { GitHubFeed.parseCommits(body) }.getOrDefault(emptyList()), res.status)
    }

    suspend fun runs(ctx: Context, owner: String, repo: String, perPage: Int = 5): GitHubFeed.Feed<GitHubFeed.Run> {
        val key  = "$owner/$repo/runs"
        val res  = fetchCached(ctx, key,
            "https://api.github.com/repos/$owner/$repo/actions/runs?per_page=$perPage")
        val body = res.body ?: return GitHubFeed.Feed(emptyList(), res.status)
        return GitHubFeed.Feed(runCatching { GitHubFeed.parseRuns(body) }.getOrDefault(emptyList()), res.status)
    }

    /** #1983 one workflow's runs, newest first, as GitHub's own JSON text (null when unreadable; [GitHubFeed.RawFeed.status] says why). Same 15-minute cache, no token. */
    suspend fun workflowRuns(ctx: Context, owner: String, repo: String, file: String, perPage: Int = 10): GitHubFeed.RawFeed {
        val res = fetchCached(ctx, "$owner/$repo/wf/$file",
            "https://api.github.com/repos/$owner/$repo/actions/workflows/$file/runs?per_page=$perPage")
        return GitHubFeed.RawFeed(res.body, res.status)
    }

    /** Read from SharedPreferences if fresh; otherwise fetch + store.
     *
     *  On a failed fetch the stale cached body is still served — a
     *  fifteen-minute-old commit list beats a blank panel — but the
     *  FAILURE status travels with it, so the caller can mark the rows
     *  stale instead of passing them off as current. */
    private suspend fun fetchCached(ctx: Context, key: String, url: String): Fetched {
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val ts  = sp.getLong("$key.ts", 0L)
        if (now - ts < TTL_MS) {
            val cached = sp.getString("$key.body", null)
            if (cached != null) return Fetched(cached, GitHubFeed.Status.OK)
        }
        val fresh = fetch(url)
        if (fresh.body == null) {
            return Fetched(sp.getString("$key.body", null), fresh.status)
        }
        sp.edit()
            .putLong("$key.ts", now)
            .putString("$key.body", fresh.body)
            .apply()
        return fresh
    }

    private suspend fun fetch(url: String): Fetched = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout    = 5_000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                val code = conn.responseCode
                when {
                    code in 200..299 ->
                        Fetched(conn.inputStream.bufferedReader().use { it.readText() }, GitHubFeed.Status.OK)
                    // GitHub reports an exhausted quota as 403 (legacy) or 429
                    // (current) WITH x-ratelimit-remaining: 0. The same codes
                    // without that header mean a real permission refusal, which
                    // is a different problem and must not be mislabelled.
                    (code == 403 || code == 429) &&
                        conn.getHeaderField("x-ratelimit-remaining") == "0" ->
                        Fetched(null, GitHubFeed.Status.RATE_LIMITED)
                    else -> Fetched(null, GitHubFeed.Status.UNREACHABLE)
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { Fetched(null, GitHubFeed.Status.UNREACHABLE) }
    }
}
