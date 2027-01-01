package com.diegonmarcos.cloudmediacenter.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/* service JSON -> playlists */

private fun playlist(
    source: String,
    area: String,
    id: String,
    title: String,
    owner: String = "",
    count: Int? = null,
    url: String = "",
    image: String = "",
    kind: String = "playlist",
    items: List<SyncTrack> = emptyList(),
) = SyncPlaylist("$source:$id", source, area, kind, title.ifEmpty { "Untitled" }, owner, count ?: items.size, url, image, items)

private fun JsonElement?.firstImage(path: String): String = list(path).firstOrNull().str("url")

fun spotifyPlaylists(j: JsonElement?): List<SyncPlaylist> = j.list("items").filterIsInstance<JsonObject>().map { p ->
    playlist(
        "spotify", "music", p.str("id"), p.str("name"), p.str("owner.display_name"), p.number("tracks.total").toInt(),
        p.str("external_urls.spotify"), p.firstImage("images"),
    )
}

fun spotifyTracks(j: JsonElement?): List<SyncTrack> = j.list("items").mapNotNull { it.at("track") as? JsonObject }
    .filter { it.str("id").isNotEmpty() && it.str("is_local") != "true" }
    .map { t ->
        SyncTrack(
            t.str("name"), t.list("artists").joinToString(", ") { it.str("name") }, t.str("album.name"),
            Match.isrc(t.str("external_ids.isrc")), t.number("duration_ms"), t.str("external_urls.spotify"), t.firstImage("album.images"),
        )
    }

private val ISO = Regex("^PT(?:([0-9]+)H)?(?:([0-9]+)M)?(?:([0-9]+)S)?$")

fun isoMs(iso: String): Long {
    val m = ISO.matchEntire(iso) ?: return 0
    fun part(i: Int) = m.groupValues[i].toLongOrNull() ?: 0
    return (part(1) * 3600 + part(2) * 60 + part(3)) * 1000
}

private fun ytThumb(s: JsonElement?) = s.pick("thumbnails.medium.url", "thumbnails.default.url", "thumbnails.high.url")

fun youtubePlaylists(j: JsonElement?): List<SyncPlaylist> = j.list("items").filter { it.str("id").isNotEmpty() }.map { p ->
    val s = p.at("snippet")
    playlist(
        "youtube", "video", p.str("id"), s.str("title"), s.str("channelTitle"), p.number("contentDetails.itemCount").toInt(),
        "https://www.youtube.com/playlist?list=" + p.str("id"), ytThumb(s),
    )
}

fun youtubeVideoId(item: JsonElement?): String = item.pick("contentDetails.videoId", "snippet.resourceId.videoId")

fun youtubeItems(j: JsonElement?, durations: Map<String, Long>): List<SyncTrack> = j.list("items").mapNotNull { e ->
    val s = e.at("snippet")
    val id = youtubeVideoId(e)
    if (id.isEmpty() || s.str("title") == "Private video" || s.str("title") == "Deleted video") return@mapNotNull null
    SyncTrack(
        s.str("title"), s.pick("videoOwnerChannelTitle", "channelTitle").removeSuffix(" - Topic"), durationMs = durations[id] ?: 0,
        url = "https://www.youtube.com/watch?v=$id", image = ytThumb(s),
    )
}

fun deezerPlaylists(j: JsonElement?): List<SyncPlaylist> = j.list("data").filter { it.str("id").isNotEmpty() }.map { p ->
    playlist(
        "deezer", "music", p.str("id"), p.str("title"), p.str("creator.name"), p.number("nb_tracks").toInt(), p.str("link"),
        p.pick("picture_medium", "picture"),
    )
}

fun deezerTracks(j: JsonElement?): List<SyncTrack> = j.list("data").filter { it.str("id").isNotEmpty() }.map { t ->
    SyncTrack(
        t.str("title"), t.str("artist.name"), isrc = Match.isrc(t.str("isrc")), durationMs = t.number("duration") * 1000,
        url = t.str("link"), image = t.pick("album.cover_medium", "album.cover"),
    )
}

private val PINTEREST = Regex("^https?://(www\\.)?pinterest\\.[a-z.]+/")

/** Pin items grouped by board, or board items as they come. The field names differ per actor, so each is tried in turn. */
fun pinterest(items: List<JsonElement>): List<SyncPlaylist> {
    val boards = LinkedHashMap<String, SyncPlaylist>()
    items.filterIsInstance<JsonObject>().forEach { it ->
        val counted = it.at("pin_count") != null || it.at("pinCount") != null
        val isBoard = it.str("type") == "board" || (counted && it.at("images") == null && it.at("imageUrl") == null)
        val name = if (isBoard) it.pick("name", "title") else it.pick("board.name", "boardName", "board_name", "board.title")
        if (name.isEmpty()) return@forEach
        val url = if (isBoard) it.pick("url") else it.pick("board.url", "boardUrl", "board_url")
        val id = (if (isBoard) it.pick("id") else it.str("board.id")).ifEmpty { url.ifEmpty { name } }.replace(PINTEREST, "").removeSuffix("/")
        var b = boards[id] ?: playlist(
            "pinterest", "images", id, name, it.pick("owner.username", "board.owner.username", "owner", "username"), 0, url, kind = "board",
        )
        if (isBoard) {
            val n = it.pick("pin_count", "pinCount").toDoubleOrNull()?.toInt()
            boards[id] = b.copy(count = n ?: b.count, image = b.image.ifEmpty { it.pick("cover", "image", "imageUrl", "images.orig.url") })
            return@forEach
        }
        val image = it.pick("images.orig.url", "images.736x.url", "imageUrl", "image", "image_url")
        val pin = it.pick("url", "link").ifEmpty { if (it.str("id").isEmpty()) "" else "https://www.pinterest.com/pin/" + it.str("id") + "/" }
        b = b.copy(items = b.items + SyncTrack(it.pick("title", "grid_title", "description").ifEmpty { "Pin" }, url = pin, image = image))
        boards[id] = b.copy(image = b.image.ifEmpty { image })
    }
    return boards.values.map { if (it.count < it.items.size) it.copy(count = it.items.size) else it }
}

private fun artists(o: JsonElement): String {
    val v = listOf("artist", "artistName", "author", "user.username", "channelName", "artists")
        .mapNotNull { o.at(it) }.firstOrNull { it is JsonArray || it.str().isNotEmpty() }
    val all = if (v is JsonArray) v.toList() else listOfNotNull(v)
    return all.joinToString(", ") { if (it is JsonPrimitive) it.str() else it.str("name") }
}

private fun apifyTrack(o: JsonElement) = SyncTrack(
    title = o.pick("title", "name", "trackName"),
    artist = artists(o),
    isrc = Match.isrc(o.pick("isrc", "external_ids.isrc")),
    durationMs = o.number("durationMs").takeIf { it > 0 } ?: o.number("duration_ms").takeIf { it > 0 }
        ?: (o.number("duration").takeIf { it > 0 } ?: o.number("durationSeconds")) * 1000,
    url = o.pick("url", "link", "permalink_url"),
    image = o.pick("image", "imageUrl", "artwork_url", "thumbnailUrl", "cover"),
)

/** One item per track carrying its playlist, or one item per playlist with `tracks`. */
fun apifyTracks(source: String, area: String, items: List<JsonElement>): List<SyncPlaylist> {
    val by = LinkedHashMap<String, SyncPlaylist>()
    fun add(id: String, title: String, url: String, owner: String, image: String, tracks: List<SyncTrack>) {
        val p = by[id] ?: playlist(source, area, id, title, owner, 0, url, image)
        by[id] = p.copy(items = p.items + tracks)
    }
    items.filterIsInstance<JsonObject>().forEach { it ->
        val tracks = it.at("tracks")
        if (tracks is JsonArray) {
            add(
                it.pick("id", "url", "title", "name"), it.pick("title", "name"), it.pick("url"), it.pick("owner", "author", "user.username"),
                it.pick("image", "artwork_url", "imageUrl"), tracks.map(::apifyTrack),
            )
        } else {
            val name = it.pick("playlist.title", "playlist.name", "playlistName", "playlist")
            if (name.isEmpty()) return@forEach
            add(
                it.pick("playlist.id", "playlistId", "playlist.url", "playlistUrl").ifEmpty { name }, name,
                it.pick("playlist.url", "playlistUrl"), it.pick("playlist.owner", "playlistOwner"), it.pick("image", "imageUrl"),
                listOf(apifyTrack(it)),
            )
        }
    }
    return by.values.map { p ->
        val kept = p.items.filter { it.title.isNotEmpty() }
        p.copy(items = kept, count = kept.size)
    }
}

fun mapApify(e: Effective, items: List<JsonElement>): List<SyncPlaylist> =
    if (e.source.kind == "board") pinterest(items) else apifyTracks(e.id, e.source.area, items)
