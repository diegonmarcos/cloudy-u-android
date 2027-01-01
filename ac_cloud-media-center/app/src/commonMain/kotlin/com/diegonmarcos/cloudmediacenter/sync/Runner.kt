package com.diegonmarcos.cloudmediacenter.sync

import com.diegonmarcos.cloudmediacenter.pages.encodeComponent
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/* Metadata only: titles, artists, ISRC, covers, links. No audio or video is fetched and no DRM is touched. */

private const val SPOTIFY = "https://api.spotify.com/v1"
private const val YOUTUBE = "https://www.googleapis.com/youtube/v3"
private const val DEEZER = "https://api.deezer.com"

/** An actor run answers only when it is done. */
private const val RUN_MS = 300_000

/** What a run needs from the app: its http, its secrets and the Apify choices. */
class SyncDeps(
    val http: FleetHttpEngine,
    val secret: (String) -> String,
    val backend: Backend,
    val selfUrl: String = "",
    val cfRest: Boolean = false,
    val cfWorkerUrl: String = "",
)

fun fillInput(input: JsonElement, ref: String): JsonElement = when (input) {
    is JsonObject -> JsonObject(input.mapValues { fillInput(it.value, ref) })
    is JsonArray -> JsonArray(input.map { fillInput(it, ref) })
    is JsonPrimitive -> if (input.isString) JsonPrimitive(input.content.replace("{ref}", ref)) else input
}

private suspend fun SyncDeps.text(request: FleetRequest): String {
    val reply = http.send(request)
    if (!reply.ok) error("HTTP ${reply.code} ${request.url.substringBefore('?')}")
    return reply.body
}

private suspend fun SyncDeps.json(request: FleetRequest): JsonElement = Json.parseToJsonElement(text(request))

private suspend fun SyncDeps.get(url: String, token: String? = null) = json(FleetRequest(url, bearer = token))

private suspend fun SyncDeps.cloudflare(e: Effective, token: String): List<JsonElement> {
    fun answer(markdown: String) = listOf(
        buildJsonObject {
            put("url", e.ref)
            put("markdown", markdown)
        },
    )
    if (!cfRest) {
        val worker = cfWorkerUrl.trim().trimEnd('/')
        if (!worker.startsWith("https://")) error("no Worker URL (Configs > Apify)")
        return answer(text(FleetRequest("$worker/?url=${encodeComponent(e.ref)}", bearer = token, timeoutMs = RUN_MS)))
    }
    val account = secret(CF_ACCOUNT).trim()
    if (!account.matches(Regex("^[0-9a-fA-F]{32}$"))) error("no Cloudflare account id (Configs > Apify)")
    val body = buildJsonObject { put("url", e.ref) }.toString()
    val url = "${backend.api}/accounts/$account/browser-rendering/markdown"
    val r = json(FleetRequest(url, "POST", bearer = token, body = body, contentType = "application/json", timeoutMs = RUN_MS))
    if (r.str("success") != "true") error(r.list("errors").firstOrNull().str("message").ifEmpty { "Cloudflare refused the request" })
    return answer(r.str("result"))
}

private suspend fun SyncDeps.apify(e: Effective): List<SyncPlaylist> {
    val token = secret(if (backend.cloudflare && cfRest) CF_REST_TOKEN else backend.tokenKey)
    if (token.isEmpty()) error("no ${backend.label} token (Configs > Apify)")
    if (backend.cloudflare) return mapApify(e, cloudflare(e, token))
    val url = apiBase(backend, selfUrl) + "/acts/" + e.actor.replace("/", "~") + "/run-sync-get-dataset-items?format=json&clean=true"
    val request = FleetRequest(
        url, "POST", bearer = token, body = fillInput(e.source.input, e.ref).toString(), contentType = "application/json",
        timeoutMs = RUN_MS,
    )
    return mapApify(e, json(request).list())
}

private fun SyncPlaylist.serviceId() = id.substringAfter(':')

private suspend fun SyncDeps.direct(e: Effective): List<SyncPlaylist> {
    if (e.source.api == "deezer") {
        return deezerPlaylists(get("$DEEZER/user/${encodeComponent(e.ref)}/playlists?limit=100")).map { p ->
            p.copy(items = deezerTracks(get("$DEEZER/playlist/${p.serviceId()}/tracks?limit=200")))
        }
    }
    val token = secret(e.source.tokenKey)
    if (token.isEmpty()) error("no ${e.source.label} token (Configs > ${if (e.source.area == "music") "Music" else "Video"} > Direct)")
    if (e.source.api == "spotify") {
        val fields = "items(track(id,name,is_local,duration_ms,external_ids,external_urls,artists(name),album(name,images)))"
        return spotifyPlaylists(get("$SPOTIFY/me/playlists?limit=50", token)).map { p ->
            p.copy(items = spotifyTracks(get("$SPOTIFY/playlists/${p.serviceId()}/tracks?limit=100&fields=$fields", token)))
        }
    }
    return youtubePlaylists(get("$YOUTUBE/playlists?part=snippet,contentDetails&mine=true&maxResults=50", token)).map { p ->
        val page = get("$YOUTUBE/playlistItems?part=snippet,contentDetails&maxResults=50&playlistId=${p.serviceId()}", token)
        val ids = page.list("items").map(::youtubeVideoId).filter { it.isNotEmpty() }.joinToString(",")
        val videos = if (ids.isEmpty()) emptyList() else get("$YOUTUBE/videos?part=contentDetails&id=$ids", token).list("items")
        p.copy(items = youtubeItems(page, videos.associate { it.str("id") to isoMs(it.str("contentDetails.duration")) }))
    }
}

/** Every enabled source; one that fails never stops the others. */
suspend fun syncAll(
    decl: MediaSources,
    choices: Map<String, SourceChoice>,
    deps: SyncDeps,
    local: List<SyncTrack>,
    now: Long,
): SyncLibrary {
    val report = mutableListOf<Report>()
    val all = mutableListOf<SyncPlaylist>()
    decl.sources.map { effective(it, choices) }.filter { it.blocked().isEmpty() }.forEach { e ->
        try {
            val found = if (e.method == "apify") deps.apify(e) else deps.direct(e)
            all += if (e.source.area == "music" && local.isNotEmpty()) found.map { matchPlaylist(it, local) } else found
            report += Report(e.id, true, found.size)
        } catch (t: kotlin.coroutines.cancellation.CancellationException) {
            throw t
        } catch (t: Throwable) {
            report += Report(e.id, false, error = t.message.orEmpty())
        }
    }
    return SyncLibrary(now, all, report)
}
