package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Reply
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2327 The address chain of every ticket read: git-proxy-api on the mesh (no token), then its public route with the fleet bearer, then the GitHub contents API with the
 * GH_TOKEN_REPO Cloud Store keeps. Each attempt that fails is kept with its real reason; a token is only handed to the request of its own source and is never part of
 * a reason. An ETag is sent back only to the source that gave it. Pure: [Env.get] is the platform's HTTP, TicketSourcesTest runs the chain.
 */
object TicketSources {
    const val MESH = "mesh"
    const val PUBLIC = "public"
    const val GITHUB = "GitHub"

    /** The container of data/routes.json whose public_url is the bearer route of git-proxy-api. */
    const val PUBLIC_CONTAINER = "cloudy-drive-git-proxy-api"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    class Env(
        val meshBase: String?,
        val publicBase: String?,
        /** The fleet bearer, "" when this app holds none. */
        val bearer: suspend () -> String,
        /** GH_TOKEN_REPO from Cloud Store: (token, why there is none). */
        val ghToken: suspend () -> Pair<String, String>,
        val get: suspend (url: String, bearer: String?, accept: String, ifNoneMatch: String?) -> C3Reply,
    )

    /** One read: the body (the kept one after a 304), the source that answered and its ETag; [tried] is one "source: reason" line per source that did not. */
    data class Got(val body: String?, val source: String, val etag: String, val tried: List<String>)

    /** The host of the declared public route; the git-proxy paths already carry its `/git` prefix. */
    fun publicBase(routes: List<RoutesTableModel.Row>): String? =
        routes.firstOrNull { it.container == PUBLIC_CONTAINER }?.publicUrl?.substringBefore('/')?.takeIf { it.isNotBlank() }?.let { "https://$it" }

    /** `/git/repos/o/r/contents?path=p` as GitHub's own contents path. */
    fun githubUrl(path: String) = "https://api.github.com" + path.removePrefix("/git").replace("/contents?path=", "/contents/")

    /** The answer in the one shape the parsers read (GitHub lists a directory as an array); null when it is no contents answer (a sign-in page, an error body). */
    fun contentsAnswer(body: String): String? = when (val e = runCatching { json.parseToJsonElement(body) }.getOrNull()) {
        is JsonArray -> buildJsonObject { put("type", JsonPrimitive("dir")); put("entries", e) }.toString()
        is JsonObject -> body.takeIf { "encoding" in e || "entries" in e }
        else -> null
    }

    private fun why(source: String, r: C3Reply): String = when {
        r.code == -1 && "UnknownHost" in r.body -> "unreachable (${r.body}: this phone's DNS did not resolve the name" + (if (source == MESH) ", only the mesh DNS answers it)" else ")")
        r.code == -1 -> "unreachable (${r.body})"
        r.code in 200..299 -> "unreadable answer"
        source == PUBLIC && (r.code == 401 || r.code == 403) -> "HTTP ${r.code} (the fleet bearer was refused)"
        else -> "HTTP ${r.code}"
    }

    /** [path] is the git-proxy `contents` route; [kept] is the copy already held (body, its source and ETag). */
    suspend fun read(env: Env, path: String, keptBody: String?, keptSource: String, keptEtag: String): Got {
        val tried = mutableListOf<String>()
        suspend fun ask(source: String, url: String, bearer: String?, accept: String): Got? {
            val etag = keptEtag.takeIf { it.isNotBlank() && keptSource == source && keptBody != null }
            val r = env.get(url, bearer, accept, etag)
            if (r.code == 304 && etag != null) return Got(keptBody, source, etag, tried)
            val body = if (r.code in 200..299) contentsAnswer(r.body) else null
            if (body != null) return Got(body, source, r.headers["etag"].orEmpty(), tried)
            tried += "$source: ${why(source, r)}"
            return null
        }
        if (env.meshBase == null) tried += "$MESH: git-proxy-api is not declared in the fleet endpoints"
        else ask(MESH, env.meshBase + GitProxy.direct(path), null, "application/json")?.let { return it }
        val bearer = if (env.publicBase == null) "" else env.bearer()
        when {
            env.publicBase == null -> tried += "$PUBLIC: no public route is declared"
            bearer.isBlank() -> tried += "$PUBLIC: no fleet bearer (sign in to Dagu, or give this app the fleet.bearer grant)"
            else -> ask(PUBLIC, env.publicBase + path, bearer, "application/json")?.let { return it }
        }
        val (token, none) = env.ghToken()
        if (token.isBlank()) tried += "$GITHUB: $none"
        else ask(GITHUB, githubUrl(path), token, "application/vnd.github+json")?.let { return it }
        return Got(null, "", "", tried)
    }
}
