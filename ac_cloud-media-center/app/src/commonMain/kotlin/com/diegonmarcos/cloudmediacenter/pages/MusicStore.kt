package com.diegonmarcos.cloudmediacenter.pages

import com.diegonmarcos.cloudmediacenter.sync.SyncLibrary

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/*
 * #2263 Music's folders, the same files/music-library.json the Tauri app wrote, so an update keeps every folder.
 * {version, view, sort, folders:[{id,name,parent,pinned,added}], items:[{type,ref,folder,pinned,added}]}
 */

val MUSIC_VIEWS = listOf("cards" to "Cards", "folders" to "Folders", "chart" to "Chart")
val MUSIC_SORTS = listOf("recent" to "Recently added", "alpha" to "A to Z", "type" to "Type")
val ITEM_TYPES = mapOf("playlist" to "Playlist", "artist" to "Artist", "album" to "Album")

private val STORE_JSON = Json { encodeDefaults = true }

@Serializable
data class Folder(val id: String, val name: String, val parent: String = "", val pinned: Boolean = false, val added: Long = 0)

@Serializable
data class Item(val type: String, val ref: String, val folder: String = "", val pinned: Boolean = false, val added: Long = 0)

@Serializable
data class MusicStore(
    val version: Int = 1,
    val view: String = "cards",
    val sort: String = "recent",
    val folders: List<Folder> = emptyList(),
    val items: List<Item> = emptyList(),
) {
    fun text(): String = STORE_JSON.encodeToString(serializer(), this)

    fun folder(id: String): Folder? = folders.firstOrNull { it.id == id }

    fun item(type: String, ref: String): Item? = items.firstOrNull { it.type == type && it.ref == ref }

    fun inside(id: String, ancestor: String): Boolean =
        generateSequence(folder(id)) { folder(it.parent) }.take(folders.size + 1).any { it.id == ancestor }

    /** The new store and the new folder's id, or null for an empty name. */
    fun createFolder(name: String, parent: String, now: Long): Pair<MusicStore, String>? {
        if (name.isBlank()) return null
        var id = "f" + now.toString(36)
        while (folder(id) != null) id += "x"
        val made = Folder(id, name.trim(), if (folder(parent) != null) parent else "", added = now)
        return copy(folders = folders + made) to id
    }

    fun renameFolder(id: String, name: String): MusicStore? {
        if (folder(id) == null || name.isBlank()) return null
        return copy(folders = folders.map { if (it.id == id) it.copy(name = name.trim()) else it })
    }

    fun moveFolder(id: String, parent: String): MusicStore? {
        if (folder(id) == null || (parent.isNotEmpty() && (folder(parent) == null || inside(parent, id)))) return null
        return copy(folders = folders.map { if (it.id == id) it.copy(parent = parent) else it })
    }

    /** Deleting a folder never deletes what it holds: subfolders and items move up to its parent. */
    fun deleteFolder(id: String): MusicStore {
        val gone = folder(id) ?: return this
        return copy(
            folders = folders.filter { it.id != id }.map { if (it.parent == id) it.copy(parent = gone.parent) else it },
            items = items.map { if (it.folder == id) it.copy(folder = gone.parent) else it },
        )
    }

    fun putItem(type: String, ref: String, into: String, now: Long): MusicStore {
        val target = if (folder(into) != null) into else ""
        return if (item(type, ref) == null) {
            copy(items = items + Item(type, ref, target, added = now))
        } else {
            copy(items = items.map { if (it.type == type && it.ref == ref) it.copy(folder = target) else it })
        }
    }

    fun removeItem(type: String, ref: String): MusicStore = copy(items = items.filter { !(it.type == type && it.ref == ref) })

    fun togglePin(type: String, ref: String, now: Long): MusicStore {
        if (type == "folder") return copy(folders = folders.map { if (it.id == ref) it.copy(pinned = !it.pinned) else it })
        val with = if (item(type, ref) == null) putItem(type, ref, "", now) else this
        return with.copy(items = with.items.map { if (it.type == type && it.ref == ref) it.copy(pinned = !it.pinned) else it })
    }

    companion object {
        private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

        private fun JsonElement?.flag(): Boolean = (this as? JsonPrimitive)?.booleanOrNull == true

        private fun JsonElement?.number(): Long = (this as? JsonPrimitive)?.longOrNull ?: 0L

        private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

        /** Lenient: whatever is stored becomes a valid store; a missing parent or a cycle puts a folder back at the top. */
        fun parse(text: String?): MusicStore {
            val d = text?.let { runCatching { PageJson.parseToJsonElement(it) }.getOrNull() } as? JsonObject ?: return MusicStore()
            val raw = d["folders"].objects()
                .map { Folder(it["id"].text(), it["name"].text(), it["parent"].text(), it["pinned"].flag(), it["added"].number()) }
                .filter { it.id.isNotEmpty() && it.name.isNotEmpty() }
            val parents = raw.associate { it.id to it.parent }.toMutableMap()
            raw.forEach { f ->
                val seen = mutableSetOf<String>()
                var at = f.id
                while (!parents[at].isNullOrEmpty()) {
                    val up = parents.getValue(at)
                    if (up !in parents || !seen.add(up)) {
                        parents[at] = ""
                        break
                    }
                    at = up
                }
            }
            val items = d["items"].objects()
                .map { Item(it["type"].text(), it["ref"].text(), it["folder"].text(), it["pinned"].flag(), it["added"].number()) }
                .filter { it.type in ITEM_TYPES && it.ref.isNotEmpty() }
                .map { if (it.folder in parents) it else it.copy(folder = "") }
            return MusicStore(
                view = d["view"].text().takeIf { v -> MUSIC_VIEWS.any { it.first == v } } ?: "cards",
                sort = d["sort"].text().takeIf { s -> MUSIC_SORTS.any { it.first == s } } ?: "recent",
                folders = raw.map { it.copy(parent = parents.getValue(it.id)) },
                items = items,
            )
        }
    }
}

/* the library the folders and the chart read */

data class LibPlaylist(val name: String, val sub: String, val items: List<List<String>>)

data class Library(
    val playlists: Map<String, LibPlaylist>,
    val artists: Map<String, List<List<String>>>,
    val albums: Map<String, List<List<String>>>,
)

/** An album's ref: artist, a unit separator, album (as the web page stored it). */
const val ALBUM_SEP = "\u001F"

fun library(data: MusicData, synced: SyncLibrary = SyncLibrary()): Library {
    val lists = LinkedHashMap<String, LibPlaylist>()
    val artists = LinkedHashMap<String, MutableList<List<String>>>()
    val albums = LinkedHashMap<String, MutableList<List<String>>>()
    fun add(ref: String, name: String, sub: String, items: List<List<String>>) {
        lists[ref] = LibPlaylist(name, sub, lists[ref]?.items.orEmpty() + items)
        items.forEach { t ->
            val artist = t.getOrElse(1) { "" }
            if (artist.isNotEmpty()) {
                artists.getOrPut(artist) { mutableListOf() }.add(t)
                val album = t.getOrElse(2) { "" }
                if (album.isNotEmpty()) albums.getOrPut(artist + ALBUM_SEP + album) { mutableListOf() }.add(t)
            }
        }
    }
    data.sections.forEach { s -> s.folders.forEach { f -> f.playlists.forEach { add("${f.name}/${it.name}", it.name, f.name, it.items) } } }
    // synced music playlists are part of the library
    synced.playlists.filter { it.area == "music" }.forEach { p ->
        add(p.id, p.title, p.source, p.items.map { listOf(it.title, it.artist, it.album) })
    }
    return Library(lists, artists, albums)
}

data class Described(val name: String, val sub: String)

fun Library.describe(type: String, ref: String): Described {
    if (type == "playlist") {
        val p = playlists[ref] ?: return Described(ref, "no longer in the library")
        return Described(p.name, "${plural(p.items.size, "track")} · ${p.sub}")
    }
    val tracks = plural((if (type == "artist") artists else albums)[ref]?.size ?: 0, "track")
    if (type == "artist") return Described(ref, tracks)
    return Described(ref.substringAfter(ALBUM_SEP), "${ref.substringBefore(ALBUM_SEP)} · $tracks")
}

data class FolderRow(val type: String, val ref: String, val name: String, val sub: String, val pinned: Boolean, val added: Long)

private val ORDER = mapOf("folder" to 0, "playlist" to 1, "artist" to 2, "album" to 3)

fun folderRows(s: MusicStore, lib: Library, folder: String, q: String): List<FolderRow> {
    val rows = mutableListOf<FolderRow>()
    s.folders.forEach { f ->
        if (if (q.isNotEmpty()) matches(q, f.name) else f.parent == folder) {
            val n = s.folders.count { it.parent == f.id } + s.items.count { it.folder == f.id }
            rows += FolderRow("folder", f.id, f.name, plural(n, "item"), f.pinned, f.added)
        }
    }
    fun push(type: String, ref: String, pinned: Boolean, added: Long) {
        val d = lib.describe(type, ref)
        if (q.isEmpty() || matches(q, d.name + " " + d.sub)) rows += FolderRow(type, ref, d.name, d.sub, pinned, added)
    }
    s.items.forEach { if (q.isNotEmpty() || it.folder == folder) push(it.type, it.ref, it.pinned, it.added) }
    // a playlist nobody filed is listed at the top
    if (folder.isEmpty() || q.isNotEmpty()) {
        lib.playlists.keys.forEach { if (s.item("playlist", it) == null) push("playlist", it, false, 0) }
    }
    return rows.sortedWith(
        compareByDescending<FolderRow> { it.pinned }
            .thenBy { it.type != "folder" }
            .thenComparator { a, b ->
                when (s.sort) {
                    "alpha" -> 0
                    "type" -> ORDER.getValue(a.type) - ORDER.getValue(b.type)
                    else -> b.added.compareTo(a.added)
                }
            }
            .thenBy { it.name.lowercase() },
    )
}
