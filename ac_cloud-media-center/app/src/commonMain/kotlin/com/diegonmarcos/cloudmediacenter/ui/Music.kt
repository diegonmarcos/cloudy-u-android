package com.diegonmarcos.cloudmediacenter.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudmediacenter.pages.ALBUM_SEP
import com.diegonmarcos.cloudmediacenter.pages.ArtistMeta
import com.diegonmarcos.cloudmediacenter.pages.Block
import com.diegonmarcos.cloudmediacenter.pages.FolderRow
import com.diegonmarcos.cloudmediacenter.pages.GenreStream
import com.diegonmarcos.cloudmediacenter.pages.ITEM_TYPES
import com.diegonmarcos.cloudmediacenter.pages.Library
import com.diegonmarcos.cloudmediacenter.pages.MUSIC_SORTS
import com.diegonmarcos.cloudmediacenter.pages.MUSIC_VIEWS
import com.diegonmarcos.cloudmediacenter.pages.MusicData
import com.diegonmarcos.cloudmediacenter.pages.MusicStore
import com.diegonmarcos.cloudmediacenter.pages.describe
import com.diegonmarcos.cloudmediacenter.pages.encodeComponent
import com.diegonmarcos.cloudmediacenter.pages.folderRows
import com.diegonmarcos.cloudmediacenter.pages.matches
import com.diegonmarcos.cloudmediacenter.pages.plural
import com.diegonmarcos.cloudmediacenter.pages.trackRows
import com.diegonmarcos.fleet.platform.FleetClock
import kotlin.math.roundToInt

private val ICONS = mapOf("folder" to "📁", "playlist" to "♫", "artist" to "👤", "album" to "◍")

/** What is open over the music views: an artist or an album. */
data class Opened(val type: String, val ref: String)

/** The one dialog of the folders view. */
sealed class Ask {
    data class Menu(val type: String, val ref: String) : Ask()
    data class Move(val type: String, val ref: String) : Ask()
    data class Name(val rename: String) : Ask()
    data class Delete(val id: String) : Ask()
    object Add : Ask()
}

/** Cards | Folders | Chart, and the Folders view's state. */
class MusicModel(
    val data: MusicData,
    val library: Library,
    val store: MusicStore,
    val save: (MusicStore) -> Unit,
)

@Composable
fun MusicViews(view: String, choose: (String) -> Unit) {
    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MUSIC_VIEWS.forEach { (id, label) -> FilterChip(id == view, { choose(id) }, { Text(label) }) }
    }
}

/** An artist's or album's tracks. */
fun openedBlocks(m: MusicModel, opened: Opened): List<Block> {
    val info = m.library.describe(opened.type, opened.ref)
    val tracks = (if (opened.type == "artist") m.library.artists else m.library.albums)[opened.ref].orEmpty()
    return listOf(
        Block.Back("‹ Back"),
        Block.Link("Open on TIDAL ↗", m.data.search + encodeComponent(opened.ref.replace(ALBUM_SEP, " "))),
        Block.Heading("${info.name} · ${info.sub}"),
        Block.Tracks(trackRows(m.data, tracks, album = true)),
    )
}

/** "genre · year (kind)" of an artist, when known. */
fun artistLine(meta: ArtistMeta?, stream: GenreStream?, name: String): String {
    val v = meta?.artists?.get(name) as? kotlinx.serialization.json.JsonArray ?: return ""
    val parts = v.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() }
    val band = stream?.bands?.firstOrNull { it.id == parts.getOrElse(0) { "" } }?.label.orEmpty()
    val year = parts.getOrElse(1) { "0" }
    val born = if (year == "0") "" else "$year (${parts.getOrElse(2) { "" }})"
    return listOf(band, born).filter { it.isNotEmpty() }.joinToString(" · ")
}

@Composable
fun FoldersView(m: MusicModel, folder: String, q: String, enter: (String) -> Unit, open: (String, String) -> Unit, ask: (Ask) -> Unit) {
    val here = if (m.store.folder(folder) != null) folder else ""
    val crumbs = generateSequence(m.store.folder(here)) { m.store.folder(it.parent) }.toList().reversed()
    val rows = folderRows(m.store, m.library, here, q)
    Column {
        Row {
            TextButton(onClick = { enter("") }) { Text("Your library") }
            crumbs.forEach { f -> TextButton(onClick = { enter(f.id) }) { Text("› ${f.name}") } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { ask(Ask.Name("")) }) { Text("＋ Folder") }
            TextButton(onClick = { ask(Ask.Add) }) { Text("＋ Add") }
            val sort = MUSIC_SORTS.indexOfFirst { it.first == m.store.sort }.coerceAtLeast(0)
            TextButton(onClick = { m.save(m.store.copy(sort = MUSIC_SORTS[(sort + 1) % MUSIC_SORTS.size].first)) }) {
                Text("Sort: ${MUSIC_SORTS[sort].second}")
            }
        }
        if (rows.isEmpty()) Text(if (q.isNotEmpty()) "Nothing matches." else "This folder is empty. Add playlists, artists or albums.")
        LazyColumn(Modifier.weight(1f)) {
            items(rows) { row -> FolderLine(row, { open(row.type, row.ref) }, { ask(Ask.Menu(row.type, row.ref)) }) }
        }
    }
}

@Composable
private fun FolderLine(row: FolderRow, tap: () -> Unit, more: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = tap), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(ICONS.getValue(row.type), Modifier.padding(top = 12.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text((if (row.pinned) "📌 " else "") + row.name, maxLines = 1)
            Text("${ITEM_TYPES[row.type] ?: "Folder"} · ${row.sub}", color = dim(), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = more) { Text("⋯") }
    }
}

@Composable
fun FolderDialog(m: MusicModel, ask: Ask, folder: String, next: (Ask?) -> Unit, leave: () -> Unit) {
    val close = { next(null) }
    var typed by remember(ask) { mutableStateOf(if (ask is Ask.Name) m.store.folder(ask.rename)?.name.orEmpty() else "") }
    fun done(store: MusicStore?) {
        if (store != null) {
            m.save(store)
            close()
        }
    }
    val title = when (ask) {
        is Ask.Menu -> m.store.folder(ask.ref)?.name ?: m.library.describe(ask.type, ask.ref).name
        is Ask.Move -> "Move to"
        is Ask.Name -> if (ask.rename.isEmpty()) "New folder" else "Rename folder"
        is Ask.Delete -> "Delete “${m.store.folder(ask.id)?.name.orEmpty()}”?"
        Ask.Add -> "Add to ${m.store.folder(folder)?.name ?: "Your library"}"
    }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = {
            when (ask) {
                is Ask.Name -> TextButton(onClick = {
                    val now = FleetClock.nowMs()
                    done(if (ask.rename.isEmpty()) m.store.createFolder(typed, folder, now)?.first else m.store.renameFolder(ask.rename, typed))
                }) { Text("Save") }
                is Ask.Delete -> TextButton(onClick = {
                    if (folder == ask.id) leave()
                    done(m.store.deleteFolder(ask.id))
                }) { Text("Delete folder") }
                else -> Unit
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        title = { Text(title) },
        text = {
            when (ask) {
                is Ask.Name -> OutlinedTextField(typed, { typed = it }, placeholder = { Text("Folder name") })
                is Ask.Delete -> Text("Its playlists, artists, albums and folders move up one level; nothing leaves your library.")
                is Ask.Menu -> Column {
                    val isFolder = ask.type == "folder"
                    val filed = m.store.item(ask.type, ask.ref)
                    val pinned = if (isFolder) m.store.folder(ask.ref)?.pinned == true else filed?.pinned == true
                    Option(if (pinned) "Unpin" else "📌 Pin") { done(m.store.togglePin(ask.type, ask.ref, FleetClock.nowMs())) }
                    Option("Move to…") { next(Ask.Move(ask.type, ask.ref)) }
                    if (isFolder) {
                        Option("Rename") { next(Ask.Name(ask.ref)) }
                        Option("Delete folder") { next(Ask.Delete(ask.ref)) }
                    } else if (filed != null) {
                        Option("Remove from folders") { done(m.store.removeItem(ask.type, ask.ref)) }
                    }
                }
                is Ask.Move -> {
                    val targets = m.store.folders
                        .filter { ask.type != "folder" || !m.store.inside(it.id, ask.ref) }
                        .map { f ->
                            f.id to generateSequence(f) { m.store.folder(it.parent) }.toList().reversed().joinToString(" / ") { it.name }
                        }
                        .sortedBy { it.second.lowercase() }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(listOf("" to "Your library (top)") + targets) { (id, path) ->
                            Option(path) {
                                done(
                                    if (ask.type == "folder") m.store.moveFolder(ask.ref, id)
                                    else m.store.putItem(ask.type, ask.ref, id, FleetClock.nowMs()),
                                )
                            }
                        }
                    }
                }
                Ask.Add -> Column {
                    OutlinedTextField(typed, { typed = it }, placeholder = { Text("Search playlists, artists, albums") })
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(candidates(m, folder, typed)) { (type, ref) ->
                            val d = m.library.describe(type, ref)
                            Option("${ICONS.getValue(type)} ${d.name} · ${d.sub}") {
                                done(m.store.putItem(type, ref, folder, FleetClock.nowMs()))
                            }
                        }
                    }
                }
            }
        },
    )
}

private const val PER_TYPE = 30

private fun candidates(m: MusicModel, folder: String, q: String): List<Pair<String, String>> =
    listOf("playlist" to m.library.playlists.keys, "artist" to m.library.artists.keys, "album" to m.library.albums.keys)
        .flatMap { (type, refs) ->
            refs.asSequence().filter { ref ->
                val filed = m.store.item(type, ref)
                val d = m.library.describe(type, ref)
                (filed == null || filed.folder != folder) && matches(q, d.name + " " + d.sub)
            }.take(PER_TYPE).map { type to it }.toList()
        }

@Composable
private fun Option(label: String, tap: () -> Unit) {
    Text(label, Modifier.fillMaxWidth().clickable(onClick = tap).padding(vertical = 10.dp))
}

/** "3 artists" under a chart's +N tag. */
fun artistCount(n: Int): String = plural(n, "artist")

fun percent(share: Pair<Double, Double>): Int = ((share.second - share.first) * 100).roundToInt()
