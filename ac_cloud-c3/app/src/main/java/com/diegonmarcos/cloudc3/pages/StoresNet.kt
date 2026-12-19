package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.Declarations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2151 the anonymous reads of the Stores pages that no c3 API route serves: GitHub commits, commit detail (files and diff stats) and releases of the infra and
 * containers repos (60 requests per hour per IP anonymous, so each answer is cached in memory for [TTL_MS] and a failure keeps the last answer and names the reason),
 * and the GHCR registry (pull token, tags, manifest digest, size, created). No credential of any kind is held here.
 */
object StoresNet {
    const val OWNER = "diegonmarcos"
    const val TTL_MS = 300_000L
    private const val UA = "Cloud-C3"

    data class Reply(val code: Int, val body: String, val headers: Map<String, String>)

    /** One GET; code -1 = unreachable (the exception's class is the body). Never throws. */
    fun get(url: String, bearer: String? = null, accept: String? = null): Reply {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 6_000; c.readTimeout = 8_000
            c.setRequestProperty("User-Agent", UA)
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
            if (accept != null) c.setRequestProperty("Accept", accept)
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            Reply(code, text, c.headerFields.entries.filter { it.key != null }.associate { it.key!!.lowercase() to it.value.firstOrNull().orEmpty() })
        } catch (t: Throwable) {
            Reply(-1, t.javaClass.simpleName, emptyMap())
        } finally { c.disconnect() }
    }

    fun whyFailed(r: Reply): String = when {
        r.code == -1 -> "unreachable (${r.body})"
        r.code == 403 || r.code == 429 -> "GitHub's anonymous rate limit (60 requests per hour) is spent"
        else -> "HTTP ${r.code}"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    private fun JsonObject.a(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    // ── GitHub: commits, releases ─────────────────────────────────────────

    private val cache = HashMap<String, Pair<Long, String>>()

    /** A GitHub API body: from the cache inside the TTL, else read; null body + the reason when it cannot be read and nothing is cached. */
    private fun github(path: String, force: Boolean): Pair<String?, String> {
        val key = path
        cache[key]?.let { if (!force && com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() - it.first < TTL_MS) return it.second to "" }
        // #2201 git-proxy-api first, over its declared mesh URL (no token on the mesh); api.github.com only when the proxy cannot answer
        var proxyWhy = ""
        val call = GitProxy.route(path)
        val base = call?.let { GitProxy.meshBase(Declarations.fleetEndpoints) }
        if (call != null && base != null) {
            val p = get(base + call.path, accept = "application/json")
            val mapped = if (p.code in 200..299) GitProxy.asGithub(call, p.body) else null
            if (mapped != null) { cache[key] = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() to mapped; return mapped to "" }
            proxyWhy = "git-proxy-api: " + (if (p.code in 200..299) "unreadable answer" else gitProxyWhy(p)) + "; "
        }
        val r = get("https://api.github.com$path", accept = "application/vnd.github+json")
        if (r.code in 200..299) { cache[key] = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() to r.body; return r.body to "" }
        return cache[key]?.second to proxyWhy + whyFailed(r) + (if (cache[key] != null) ", showing the last answer" else "")
    }

    private fun gitProxyWhy(r: Reply): String = if (r.code == -1) "unreachable (${r.body})" else "HTTP ${r.code}"

    /** #2201 one git-proxy-api read over the declared mesh URL (no token): the body (null when none) and the reason ("" when read). Used by the CI queues, which have no direct GitHub fallback. */
    suspend fun gitProxyText(path: String): Pair<String?, String> = withContext(Dispatchers.IO) {
        val base = GitProxy.meshBase(Declarations.fleetEndpoints) ?: return@withContext null to "git-proxy-api is not declared in the fleet endpoints"
        val r = get(base + path, accept = "application/json")
        if (r.code in 200..299) r.body to "" else null to "git-proxy-api: " + gitProxyWhy(r)
    }

    /** #2168 one anonymous GitHub read as text for the cache-first store: the body (null when none) and the reason ("" when fresh). */
    suspend fun githubText(path: String, force: Boolean): Pair<String?, String> = withContext(Dispatchers.IO) { github(path, force) }

    /** #2208 every release of a repo, every page (100 a page, newest first, up to [RELEASE_PAGES_MAX] pages), trimmed by [StoresBoard.trimRelease], as one JSON array: the body (null when none) and the reason ("" when whole). */
    suspend fun allReleasesText(repo: String, force: Boolean): Pair<String?, String> = withContext(Dispatchers.IO) {
        val out = mutableListOf<kotlinx.serialization.json.JsonElement>()
        var why = ""
        for (page in 1..RELEASE_PAGES_MAX) {
            val (body, w) = github("/repos/$OWNER/$repo/releases?per_page=${StoresBoard.RELEASE_PAGE}&page=$page", force)
            val arr = body?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }
            if (arr == null) { why = if (body == null) w else "unreadable answer"; break }
            out += arr.map { StoresBoard.trimRelease(it) }
            if (w.isNotBlank()) why = w
            if (arr.size < StoresBoard.RELEASE_PAGE) break
            if (page == RELEASE_PAGES_MAX) why = "more than ${RELEASE_PAGES_MAX * StoresBoard.RELEASE_PAGE} releases: the oldest are not read"
        }
        if (out.isEmpty()) null to why else JsonArray(out).toString() to why
    }

    const val RELEASE_PAGES_MAX = 10

    data class Loaded<T>(val rows: List<T>, val error: String, val at: Long)

    /** The commits of every repo, newest first across them; a repo that cannot be read adds its reason, the others still show. */
    suspend fun commits(repos: List<String> = StoresPipeline.COMMIT_REPOS, perPage: Int = 30, force: Boolean = false): Loaded<StoresPipeline.Commit> = withContext(Dispatchers.IO) {
        val errs = mutableListOf<String>()
        val lists = repos.map { repo ->
            val (body, why) = github("/repos/$OWNER/$repo/commits?per_page=$perPage", force)
            if (why.isNotBlank()) errs += "$repo: $why"
            body?.let { StoresPipeline.parseCommits(repo, it) }.orEmpty()
        }
        Loaded(StoresPipeline.mergeCommits(lists), errs.joinToString("; "), com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs())
    }

    /** The files and diff stats of one commit. */
    suspend fun commitDetail(repo: String, sha: String): Pair<StoresPipeline.CommitDetail?, String> = withContext(Dispatchers.IO) {
        val (body, why) = github("/repos/$OWNER/$repo/commits/$sha", false)
        (body?.let { StoresPipeline.parseCommitDetail(it) }) to (if (body == null) why else if (StoresPipeline.parseCommitDetail(body) == null) "unreadable answer" else "")
    }

    /** The repos whose release assets make the binaries list: the Android APKs, the desktop builds and CLIs, the infra and containers repos. */
    val RELEASE_REPOS = listOf("cloudy-u-android", "cloudy-u-desktop", "cloudy-t-infra", "cloudy-u-containers")

    suspend fun assets(repos: List<String> = RELEASE_REPOS, force: Boolean = false): Loaded<StoresPipeline.AssetIn> = withContext(Dispatchers.IO) {
        val errs = mutableListOf<String>()
        val rows = repos.flatMap { repo ->
            val (body, why) = github("/repos/$OWNER/$repo/releases?per_page=10", force)
            if (why.isNotBlank()) errs += "$repo: $why"
            body?.let { StoresPipeline.parseAssets(repo, it) }.orEmpty()
        }
        Loaded(rows, errs.joinToString("; "), com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs())
    }

    // ── GHCR ──────────────────────────────────────────────────────────────

    /** One tag of a GHCR image: manifest digest, size (config + layers of the first platform), created date. A field the registry did not give is blank / null. */
    data class Tag(val tag: String, val digest: String, val sizeBytes: Long?, val created: String)
    data class Tags(val image: String, val tags: List<Tag>, val total: Int, val error: String)

    private const val GHCR = "https://ghcr.io"
    private const val MANIFEST_ACCEPT = "application/vnd.oci.image.index.v1+json,application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json,application/vnd.docker.distribution.manifest.list.v2+json"

    /** Tag order of the list: `latest` first, then the rest newest-looking first (reverse lexicographic: sha- and version tags). */
    fun orderTags(tags: List<String>): List<String> = (if ("latest" in tags) listOf("latest") else emptyList()) + tags.filter { it != "latest" }.sortedDescending()

    /** All tags of [image] ("diegonmarcos/svc"), up to [limit] with digest, size and created; the rest are counted. Anonymous: a private package answers its reason. */
    suspend fun ghcrTags(image: String, limit: Int = 20): Tags = withContext(Dispatchers.IO) {
        runCatching {
            val token = get("$GHCR/token?service=ghcr.io&scope=repository:$image:pull").takeIf { it.code in 200..299 }?.let { (json.parseToJsonElement(it.body) as? JsonObject)?.s("token") }.orEmpty()
            if (token.isBlank()) return@runCatching Tags(image, emptyList(), 0, "private or unreadable anonymously: no pull token")
            val list = get("$GHCR/v2/$image/tags/list?n=200", token)
            if (list.code !in 200..299) return@runCatching Tags(image, emptyList(), 0, "tags/list: HTTP ${list.code}")
            val all = ((json.parseToJsonElement(list.body) as JsonObject)["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val rows = orderTags(all).take(limit).map { t -> manifestOf(image, t, token) }
            Tags(image, rows, all.size, "")
        }.getOrElse { Tags(image, emptyList(), 0, "failed: ${it.javaClass.simpleName}") }
    }

    private fun manifestOf(image: String, tag: String, token: String): Tag = runCatching {
        val m = get("$GHCR/v2/$image/manifests/$tag", token, MANIFEST_ACCEPT)
        if (m.code !in 200..299) return@runCatching Tag(tag, "", null, "")
        val digest = m.headers["docker-content-digest"].orEmpty()
        var obj = json.parseToJsonElement(m.body) as JsonObject
        obj.a("manifests").firstOrNull()?.let { first ->
            val sub = get("$GHCR/v2/$image/manifests/${first.s("digest")}", token, MANIFEST_ACCEPT)
            if (sub.code in 200..299) obj = json.parseToJsonElement(sub.body) as JsonObject
        }
        val cfg = obj["config"] as? JsonObject
        val size = (obj.a("layers").sumOf { it.l("size") ?: 0L } + (cfg?.l("size") ?: 0L)).takeIf { it > 0 }
        val created = cfg?.s("digest")?.takeIf { it.isNotBlank() }?.let { d -> get("$GHCR/v2/$image/blobs/$d", token) }?.takeIf { it.code in 200..299 }
            ?.let { (json.parseToJsonElement(it.body) as? JsonObject)?.s("created") }.orEmpty().take(19)
        Tag(tag, digest, size, created)
    }.getOrDefault(Tag(tag, "", null, ""))
}

/** What the Stores pages hold between visits: the commit feed, the commit details read, the release assets and the GHCR tags opened; one per process. */
class StoresNetState {
    var commits by mutableStateOf<StoresNet.Loaded<StoresPipeline.Commit>?>(null)
    var assets by mutableStateOf<StoresNet.Loaded<StoresPipeline.AssetIn>?>(null)
    var loading by mutableStateOf(false)
    val details = mutableStateMapOf<String, Pair<StoresPipeline.CommitDetail?, String>>()
    val tags = mutableStateMapOf<String, StoresNet.Tags>()

    suspend fun refreshCommits(force: Boolean = false) {
        if (loading) return
        loading = true
        try { commits = StoresNet.commits(force = force) } finally { loading = false }
    }

    suspend fun refreshAssets(force: Boolean = false) {
        if (loading) return
        loading = true
        try { assets = StoresNet.assets(force = force) } finally { loading = false }
    }

    suspend fun detail(repo: String, sha: String) { if (details["$repo/$sha"] == null) details["$repo/$sha"] = StoresNet.commitDetail(repo, sha) }
    suspend fun tagsOf(image: String) { if (tags[image] == null) tags[image] = StoresNet.ghcrTags(image) }

    companion object { val shared = StoresNetState() }
}
