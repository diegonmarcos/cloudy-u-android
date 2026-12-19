package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * #2201 the Stores GitHub reads (commits, every release with every asset, runs) go through git-proxy-api over its declared mesh URL
 * (data/api_providers.json fleet_endpoints id git-proxy-api; the mesh needs no token), never anonymous api.github.com first. The service answers a
 * PROJECTION of GitHub's bodies; this object maps each projection back to the GitHub shape the board parsers already read (StoresPipeline,
 * StoresBoard), so the pages are unchanged. GitProxyParityTest holds what every mapped field carries. A commit author's login is not in the projection (the author name is);
 * a releases answer without asset digests (the projection of an older service) is not used and GitHub is read instead.
 */
object GitProxy {
    const val SERVICE_ID = "git-proxy-api"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** A GitHub API path this service can answer, as its route and the page to cut (per_page, page); null when it has no route for it (commit detail, workflow lists, one workflow's runs). */
    data class Call(val path: String, val kind: String, val perPage: Int, val page: Int)

    private val COMMITS = Regex("^/repos/([^/]+)/([^/?]+)/commits\\?per_page=(\\d+)(?:&page=(\\d+))?$")
    private val RELEASES = Regex("^/repos/([^/]+)/([^/?]+)/releases\\?per_page=(\\d+)(?:&page=(\\d+))?$")
    private val RUNS = Regex("^/repos/([^/]+)/([^/?]+)/actions/runs\\?per_page=(\\d+)$")

    /** Which route answers one GitHub path. A commit list is read to depth per_page x page and cut; releases come whole and are cut; runs take per_page. */
    fun route(githubPath: String): Call? {
        COMMITS.matchEntire(githubPath)?.let { m ->
            val n = m.groupValues[3].toInt(); val p = m.groupValues[4].ifBlank { "1" }.toInt()
            return Call("/git/repos/${m.groupValues[1]}/${m.groupValues[2]}/commits?depth=${n * p}", "commits", n, p)
        }
        RELEASES.matchEntire(githubPath)?.let { m ->
            return Call("/git/repos/${m.groupValues[1]}/${m.groupValues[2]}/releases", "releases", m.groupValues[3].toInt(), m.groupValues[4].ifBlank { "1" }.toInt())
        }
        RUNS.matchEntire(githubPath)?.let { m ->
            return Call("/git/repos/${m.groupValues[1]}/${m.groupValues[2]}/runs?per_page=${minOf(m.groupValues[3].toInt(), 50)}", "runs", m.groupValues[3].toInt(), 1)
        }
        return null
    }

    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.a(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun JsonObject.copy(b: kotlinx.serialization.json.JsonObjectBuilder, vararg keys: String) { keys.forEach { k -> this[k]?.let { b.put(k, it) } } }

    /** The GitHub-shaped body of one answer, cut to the page; null when the answer is not what the route returns. */
    fun asGithub(call: Call, body: String): String? = runCatching {
        val o = json.parseToJsonElement(body) as JsonObject
        when (call.kind) {
            "commits" -> {
                val all = o.a("commits")
                val cut = all.drop((call.page - 1) * call.perPage).take(call.perPage)
                buildJsonArray { cut.forEach { c -> add(buildJsonObject {
                    put("sha", c.s("sha")); put("html_url", c.s("html_url"))
                    put("commit", buildJsonObject { put("message", c.s("message")); put("author", buildJsonObject { put("name", c.s("author")); put("date", c.s("date")) }) })
                }) } }.toString()
            }
            "releases" -> {
                // the board reads each asset's digest and each release's notes: an answer from a service version whose projection carries no digest on any asset is not used (GitHub is read instead)
                val assets = o.a("releases").flatMap { it.a("assets") }
                if (assets.isNotEmpty() && assets.none { it.containsKey("digest") }) return@runCatching null
                val cut = o.a("releases").drop((call.page - 1) * call.perPage).take(call.perPage)
                buildJsonArray { cut.forEach { r -> add(buildJsonObject {
                    r.copy(this, "tag_name", "name", "draft", "prerelease", "target_commitish", "created_at", "published_at", "html_url", "id", "body")
                    put("assets", buildJsonArray { r.a("assets").forEach { x -> add(buildJsonObject {
                        x.copy(this, "id", "name", "size", "content_type", "state", "download_count", "created_at", "updated_at", "browser_download_url", "digest")
                    }) } })
                }) } }.toString()
            }
            "runs" -> buildJsonObject {
                put("workflow_runs", buildJsonArray { o.a("runs").forEach { r -> add(buildJsonObject {
                    r.copy(this, "name", "display_title", "status", "conclusion", "created_at", "html_url", "path", "id", "run_number", "run_attempt", "workflow_id", "head_sha", "head_branch", "event", "updated_at")
                    r["started_at"]?.let { put("run_started_at", it) }
                }) } })
            }.toString()
            else -> null
        }
    }.getOrNull()

    /** The mesh base URL of the service in the declared fleet endpoints, no trailing slash; null when it is not declared. */
    fun meshBase(decl: FleetEndpoints.Decl): String? = decl.services.firstOrNull { it.id == SERVICE_ID }?.meshUrl?.trimEnd('/')
}
