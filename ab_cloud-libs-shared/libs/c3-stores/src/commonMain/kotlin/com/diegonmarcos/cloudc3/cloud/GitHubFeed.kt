package com.diegonmarcos.cloudc3.cloud
/* #648 MOVED from aa_cloud-superapp with the c3 pages. #2207 stage B: this file is the pure half (types, parsers, ago), shared with the wasm page; the network half is GitHubFeedLoad. */

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Instant

/**
 * Tiny GitHub REST API client. Unauthenticated, JSON parsed via org.json.
 * Used by the AggregatorStackFragment "repos" and "gha_runs" panel kinds.
 *
 * Cache is a SharedPreferences blob per "<owner>/<repo>/<kind>" key.
 *
 * BUDGET: the anonymous quota is 60 requests per hour PER IP, shared by
 * every panel and every repo. The repos panel alone now carries the whole
 * cloud + front family, and gha_runs carries three more, so one cold page
 * open costs about a dozen requests — at the old 60s TTL that exhausted
 * the hour's quota in five page opens and GitHub started answering 403.
 * Hence the cache TTL (GitHubFeedLoad) is fifteen minutes: a page re-opened inside that window
 * costs zero requests, which is the common case for a page the user taps
 * in and out of. Callers additionally stagger their fan-out so a cold
 * open is a trickle rather than a simultaneous burst.
 *
 * FAILURE IS NEVER SILENT: an exhausted quota and a genuinely empty repo
 * are different facts and must never render the same. Every call returns
 * a [Feed] carrying both the items and the [Status] that produced them,
 * so the UI can say "rate limited" when that is what happened instead of
 * shrugging and printing "no commits".
 *
 * Returns simple data classes (Commit / Run) instead of leaking JSON
 * objects to the UI layer.
 */
object GitHubFeed {
    /** Why a feed looks the way it does. [OK] means GitHub answered (an
     *  empty item list then genuinely means "nothing to show").
     *  [RATE_LIMITED] means the 60/h anonymous quota is spent.
     *  [UNREACHABLE] covers everything else — no network, DNS, 404, 5xx. */
    enum class Status { OK, RATE_LIMITED, UNREACHABLE }

    /** Items plus the reason they are what they are. When [status] is not
     *  [Status.OK] but [items] is non-empty, these are STALE cached items
     *  being shown rather than nothing — the panel says so. */
    data class Feed<T>(val items: List<T>, val status: Status)

    /** Per-request delay used by callers to stagger a fan-out across the
     *  repo list instead of firing every repo at GitHub at once. */
    const val STAGGER_MS = 120L

    data class Commit(
        val sha: String,
        val message: String,
        val author: String,
        val htmlUrl: String,
        val tsMillis: Long,
    )

    data class Run(
        val name: String,
        val displayTitle: String,
        val status: String,
        val conclusion: String,
        val htmlUrl: String,
        val tsMillis: Long,
        /** Workflow file name (".github/workflows/ship.yml" → "ship.yml").
         *  GitHub's dispatch endpoint is addressed by this file name, so it
         *  is what lets a row offer a re-run trigger. Empty when the run
         *  payload carried no path. */
        val workflowFile: String = "",
    )

    /** One GitHub release (#1942): tag, its assets (name + size), and when it was published. */
    data class Release(
        val tag: String,
        val assets: List<Asset>,
        val tsMillis: Long,
        val htmlUrl: String,
    ) {
        data class Asset(val name: String, val size: Long, val updatedMillis: Long)
    }

    /** #1983 one workflow's runs as GitHub's own JSON text (null when unreadable; [status] says why). */
    class RawFeed(val body: String?, val status: Status)

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.str(k: String, fallback: String = ""): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: fallback

    private fun JsonObject.num(k: String): Long = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toDoubleOrNull()?.toLong() ?: 0L

    private fun array(body: String): List<JsonObject> = (json.parseToJsonElement(body) as JsonArray).map { it as JsonObject }

    fun parseReleases(body: String): List<Release> = array(body).map { o ->
        Release(
            tag       = o.str("tag_name"),
            assets    = ((o["assets"] as? JsonArray) ?: JsonArray(emptyList())).map { it as JsonObject }.map { x ->
                Release.Asset(x.str("name"), x.num("size"), parseIso8601(x.str("updated_at")))
            },
            tsMillis  = parseIso8601(o.str("published_at", o.str("created_at"))),
            htmlUrl   = o.str("html_url"),
        )
    }

    fun parseCommits(body: String): List<Commit> = array(body).map { o ->
        val c = o["commit"] as JsonObject
        val a = c["author"] as? JsonObject
        Commit(
            sha       = o.str("sha").take(7),
            message   = c.str("message").lineSequence().firstOrNull().orEmpty(),
            author    = a?.str("name").orEmpty(),
            htmlUrl   = o.str("html_url"),
            tsMillis  = parseIso8601(a?.str("date").orEmpty()),
        )
    }

    /** The runs of GitHub's `actions/runs` answer (`{"workflow_runs":[...]}`); an answer without the array is no runs. */
    fun parseRuns(body: String): List<Run> {
        val arr = ((json.parseToJsonElement(body) as JsonObject)["workflow_runs"] as? JsonArray) ?: return emptyList()
        // #2307 a red push run on a commit main has moved past reads "superseded" (the Workflows board's rule).
        val gh = com.diegonmarcos.cloudc3.pages.StoresBoard.parseGhRuns(body).orEmpty()
        val head = com.diegonmarcos.cloudc3.pages.StoresBoard.headSha(gh)
        val old = gh.filter { com.diegonmarcos.cloudc3.pages.StoresBoard.superseded(it, head) && it.conclusion != "cancelled" }.map { it.url }.toSet()
        return arr.map { it as JsonObject }.map { o ->
            Run(
                name          = o.str("name"),
                displayTitle  = o.str("display_title").lineSequence().firstOrNull().orEmpty(),
                status        = o.str("status"),
                conclusion    = if (o.str("html_url") in old) "superseded" else o.str("conclusion"),
                htmlUrl       = o.str("html_url"),
                tsMillis      = parseIso8601(o.str("created_at")),
                workflowFile  = o.str("path").substringAfterLast('/'),
            )
        }
    }

    private fun parseIso8601(s: String): Long = runCatching { Instant.parse(s).toEpochMilliseconds() }.getOrDefault(0L)

    /** Format a millis-ago value as a compact "<x>m ago / <x>h ago / …" hint. */
    fun ago(ms: Long): String = when {
        ms < 60_000     -> "just now"
        ms < 3_600_000  -> "${ms / 60_000}m ago"
        ms < 86_400_000 -> "${ms / 3_600_000}h ago"
        else            -> "${ms / 86_400_000}d ago"
    }
}
