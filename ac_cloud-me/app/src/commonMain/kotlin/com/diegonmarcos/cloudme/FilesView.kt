package com.diegonmarcos.cloudme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject

/** Where the tree is read from: the APK's assets. The records are private, so the web build has none and packs none. */
interface FileSource {
    /** The names directly under [path]; empty for a file and for an empty folder. */
    fun list(path: String): List<String>
    fun text(path: String): String
}

/** The files fragment of a page: the folder it opens on, which names come first, and the words for them. */
internal class FilesDecl(val root: String, private val order: List<String>, private val labels: Map<String, String>) {
    fun label(name: String): String {
        val bare = name.substringBeforeLast('.')
        return labels[bare] ?: bare.replace('_', ' ').replace('-', ' ').replaceFirstChar { it.uppercase() }
    }

    /** Names inside [p] in the declared order then by name, or null when [p] is a file: an empty listing of a name with a suffix. */
    fun entries(source: FileSource, p: String): List<String>? {
        val names = source.list(p)
        if (names.isEmpty() && p.substringAfterLast('/').contains('.')) return null
        return names.sortedWith(compareBy<String>({ rank(it) }, { it.lowercase() }))
    }

    private fun rank(name: String): Int = order.indexOf(name.substringBeforeLast('.')).let { if (it < 0) order.size else it }

    /** The records below [p], so a folder's row says how much is in it. */
    fun leaves(source: FileSource, p: String): Int = entries(source, p)?.sumOf { leaves(source, "$p/$it") } ?: 1

    /** The line above the tree for the folder [path] below [root]. */
    fun crumb(path: String): String = (listOf(label(root.substringAfterLast('/'))) + path.split('/').filter { it.isNotEmpty() }.map { label(it) })
        .joinToString("  ›  ")
        .let { if (path.isEmpty()) it else "↑  $it" }

    companion object {
        fun parent(path: String): String = path.substringBeforeLast('/', "")

        fun of(block: JsonObject) = FilesDecl(
            block.str("root"),
            block.list("order").map { it.text },
            (block["labels"] as? JsonObject)?.mapValues { it.value.text }.orEmpty(),
        )
    }
}

/**
 * A folder of records, browsed in place: folders with their record counts, then a file's own text. [path] is the folder below the
 * declared root ("" is the root); the host keeps it, so that its Back climbs the tree.
 */
@Composable
internal fun FilesView(decl: FilesDecl, source: FileSource, path: String, onPath: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        Text(
            decl.crumb(path), color = MeColors.textDim, fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth()
                .clickable { if (path.isNotEmpty()) onPath(FilesDecl.parent(path)) }
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 2.dp),
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 28.dp),
        ) {
            val full = if (path.isEmpty()) decl.root else "${decl.root}/$path"
            val entries = decl.entries(source, full)
            when {
                entries == null -> FileCard(source, full)
                entries.isEmpty() -> FilesCard { Note("Empty folder", "Nothing is filed under this path yet.") }
                else -> entries.forEach { name ->
                    val child = if (path.isEmpty()) name else "$path/$name"
                    EntryRow(decl, source, "$full/$name", decl.label(name)) { onPath(child) }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(decl: FilesDecl, source: FileSource, full: String, label: String, onOpen: () -> Unit) {
    val isDir = decl.entries(source, full) != null
    val count = if (isDir) decl.leaves(source, full) else 0
    FilesCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (isDir) MeGlyphs.Folder else MeGlyphs.Code, null, Modifier.padding(end = 12.dp).size(22.dp), tint = MeColors.primary)
            Text(label, color = MeColors.text, fontSize = 15.sp,
                fontWeight = if (isDir) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
            Text(if (isDir) "$count" else "file", color = MeColors.textDim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun FileCard(source: FileSource, p: String) {
    val body = remember(p) { runCatching { source.text(p) }.getOrElse { "Could not read this file." } }
    FilesCard {
        Text(p.substringAfterLast('/'), color = MeColors.text, fontSize = 15.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        Text(body, color = MeColors.textDim, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Note(title: String, body: String) {
    Text(title, color = MeColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    Text(body, color = MeColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun FilesCard(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(shape).background(MeColors.surface)
            .border(1.dp, MeColors.outline, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) { content() }
}
