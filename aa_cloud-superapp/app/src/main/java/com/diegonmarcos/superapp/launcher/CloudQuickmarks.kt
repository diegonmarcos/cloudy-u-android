package com.diegonmarcos.superapp.launcher

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #2329 Cloud ▸ Apps ▸ Quickmarks: every app tile the block declares (build.json sections[cloud].tile_groups, installed or not)
 * is a Quickmark until the user taps its star. The only state is the set of removed tile keys, in
 * filesDir/launcher/cloud-quickmarks.json; [isQuickmark] is the one predicate the page, the stars and the Removed list read.
 * Phone ▸ Apps' Quickmarks ([com.diegonmarcos.superapp.apps.Quickmarks], quickmarks.json) is a separate list and is not touched.
 */
internal object CloudQuickmarks {
    /** A bumped counter the page and the folder sheets read, so a change shows at once. */
    val changes = mutableIntStateOf(0)

    // ── pure ─────────────────────────────────────────────────────────────────────────────────────────────────────────

    /** A tile is one Quickmark: several tiles may open the same app at different pages (the Me and C3 rows). */
    fun key(tile: Sections.AggTile): String = tile.target.ifBlank { tile.id }

    /** A tile that opens apps only (a folder counts when everything in it does). Pages, web links, bots, separators and coming-soon
     *  placeholders are not: they carry no star. */
    fun isApp(tile: Sections.AggTile): Boolean = !tile.separator && tile.destinations.let { d ->
        d.isNotEmpty() && d.all { it.target.startsWith("extapp:") || it.target.startsWith("app://") }
    }

    fun isQuickmark(removed: Set<String>, key: String): Boolean = key !in removed

    fun remove(removed: Set<String>, key: String): Set<String> = removed + key

    fun restore(removed: Set<String>, keys: Collection<String>): Set<String> = removed - keys.toSet()

    /** The declared [groups] minus the removed app tiles. A separator left with no tile on one side goes, a group with no tile left goes. */
    fun layout(groups: List<Sections.TileGroup>, removed: Set<String>): List<Sections.TileGroup> = groups.mapNotNull { g ->
        val kept = g.tiles.filterNot { isApp(it) && !isQuickmark(removed, key(it)) }
        if (kept.size == g.tiles.size) return@mapNotNull g
        val tidy = mutableListOf<Sections.AggTile>()
        for (t in kept) if (!t.separator || tidy.lastOrNull()?.separator == false) tidy += t
        if (tidy.lastOrNull()?.separator == true) tidy.removeAt(tidy.lastIndex)
        if (tidy.isEmpty()) null else g.copy(tiles = tidy)
    }

    /** The removed app tiles that are still declared, in declaration order. */
    fun removedTiles(groups: List<Sections.TileGroup>, removed: Set<String>): List<Sections.AggTile> =
        groups.flatMap { it.tiles }.filter { isApp(it) && !isQuickmark(removed, key(it)) }

    /** The packages a tile's target can open: the fork's, else the app's hub / alt / install ids. */
    fun packagesOf(target: String, app: (String) -> Sections.ExternalApp?): Set<String> {
        if (target.startsWith("app://")) return setOf(target.removePrefix("app://").substringBefore('#').substringBefore('/'))
        if (!target.startsWith("extapp:")) return emptySet()
        val parts = target.removePrefix("extapp:").substringBefore(StackAnchors.FRAGMENT).split("/", limit = 2)
        val a = app(parts[0]) ?: return emptySet()
        val fork = parts.getOrNull(1)?.let { a.forks[it] }
        return if (fork != null) setOf(fork) else setOf(a.hubPackage, a.altPackage, a.installPackage).filter { it.isNotBlank() }.toSet()
    }

    fun serialize(removed: Set<String>): String = JSONObject().put("removed", JSONArray(removed.toList())).toString()

    fun parse(json: String?): Set<String> {
        val a = runCatching { JSONObject(json ?: "{}").optJSONArray("removed") }.getOrNull() ?: return emptySet()
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toCollection(LinkedHashSet())
    }

    // ── files ────────────────────────────────────────────────────────────────────────────────────────────────────────

    private fun file(ctx: Context) = File(File(ctx.filesDir, "launcher").apply { mkdirs() }, "cloud-quickmarks.json")

    @Synchronized fun load(ctx: Context): Set<String> = runCatching { parse(file(ctx).takeIf { it.isFile }?.readText()) }.getOrDefault(emptySet())

    @Synchronized fun save(ctx: Context, removed: Set<String>) {
        runCatching {
            val f = file(ctx)
            val tmp = File(f.path + ".tmp")
            tmp.writeText(serialize(removed))
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            changes.intValue++
        }
    }

    /** The removed tile keys that open [pkg] (the All Apps tile of [pkg] shows the outline star for them). */
    fun removedKeysFor(pkg: String, groups: List<Sections.TileGroup>, removed: Set<String>): List<String> =
        removedTiles(groups, removed).filter { t -> t.destinations.any { pkg in packagesOf(it.target, Sections::externalApp) } }.map(::key)

    // ── drawing ──────────────────────────────────────────────────────────────────────────────────────────────────────

    /** A star cell is wider than a tile and starts lower, so the 48 dp star sits on the icon's corner and leaves its centre to the launch. */
    val CELL_WIDTH = 80.dp
    val HEADROOM = 24.dp

    fun starTag(tile: Sections.AggTile) = "cloudqm:star:${key(tile)}"

    /** [content] (the tile) with its star: filled = a Quickmark (tap removes), outline = removed (tap restores); null = no star. */
    @Composable
    fun StarCell(tile: Sections.AggTile, filled: Boolean?, onStar: () -> Unit, content: @Composable () -> Unit) {
        Box(Modifier.width(CELL_WIDTH)) {
            Box(Modifier.padding(top = HEADROOM)) { content() }
            if (filled != null) Star(filled, tile.label, Modifier.align(Alignment.TopEnd).testTag(starTag(tile)), onStar)
        }
    }

    @Composable
    fun Star(filled: Boolean, label: String, modifier: Modifier, onTap: () -> Unit) {
        val desc = if (filled) "Remove $label from Quickmarks" else "Add $label to Quickmarks"
        Box(modifier.size(48.dp).clickable(role = Role.Button, onClick = onTap).semantics { contentDescription = desc }) {
            Text(if (filled) "★" else "☆", color = colorResource(R.color.star_silver), fontSize = 16.sp,
                modifier = Modifier.offset(x = 10.dp, y = 20.dp))
        }
    }
}
