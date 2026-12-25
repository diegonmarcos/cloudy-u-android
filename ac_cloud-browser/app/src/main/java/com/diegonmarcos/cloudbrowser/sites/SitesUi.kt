package com.diegonmarcos.cloudbrowser.sites

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.diegonmarcos.superapp.uikit.KitLauncherFolderPopup
import com.diegonmarcos.superapp.uikit.KitLauncherFolderTile
import com.diegonmarcos.superapp.uikit.KitLauncherRows
import com.diegonmarcos.superapp.uikit.KitLauncherTile
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Icon
import com.diegonmarcos.superapp.uiicons.UiIcons
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudbrowser.offline.SiteOffline
import com.diegonmarcos.cloudlib.web.CachedSite
import com.diegonmarcos.cloudlib.web.CachedSites
import com.diegonmarcos.cloudlib.web.SiteMirrorRunner
import com.diegonmarcos.cloudlib.web.SiteMirrorStore
import com.diegonmarcos.superapp.browser.BrowserConfig
import com.diegonmarcos.superapp.browser.BrowserPermsList
import com.diegonmarcos.superapp.browser.BrowserSitePermissions
import com.diegonmarcos.superapp.uikit.KitDates
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitFileTree
import com.diegonmarcos.superapp.uikit.KitFileTreeInk
import com.diegonmarcos.superapp.uikit.KitSegmented
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreDot
import com.diegonmarcos.superapp.uikit.KitStoreName
import com.diegonmarcos.superapp.uikit.KitStoreQuick
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.KitStoreRowLine
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.superapp.uikit.kitFileTree
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** Work off the main thread whose answer lands in state: [work] runs once per [key] on its own thread. */
@Composable
private fun <T> loaded(initial: T, key: Any?, work: () -> T): State<T> =
    remember(key) { mutableStateOf(initial).also { st -> Thread { st.value = runCatching(work).getOrDefault(initial) }.start() } }

private fun rel(ts: Long) = KitDates.relative(Instant.ofEpochMilli(ts).toString())

// ───────────────────────────── Weby ─────────────────────────────

private sealed interface WebyDialog {
    data class AddBookmark(val path: String) : WebyDialog
    data object AddFolder : WebyDialog
    data class TileMenu(val path: String, val tile: WebyTile) : WebyDialog
    data class RemoveFolder(val path: String) : WebyDialog
}

/** A tile's icon: the site's own picture once fetched (cached on the phone), else a GREY square with the initial. */
@Composable
private fun WebyIcon(tile: WebyTile, sz: androidx.compose.ui.unit.Dp, icons: WebyIconCache, rev: Int, glyphs: Map<String, WebyGlyph> = emptyMap(), preferSite: Boolean = false) {
    // #2402 on the Cloudy tabs a tile with a web address wears that page's favicon; its declared glyph only until (or unless) one arrives
    if (preferSite && tile.url?.startsWith("http") == true) {
        val site = remember(tile.id, tile.url, rev) { mutableStateOf(icons.peek(tile)).also { s -> if (s.value == null) icons.request(tile) { s.value = it } } }
        site.value?.let { bmp ->
            Box(Modifier.size(sz).clip(RoundedCornerShape(sz / 4)).background(Color.White).testTag("weby:favicon:${tile.id}"), contentAlignment = Alignment.Center) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize().padding(sz / 12), contentScale = ContentScale.Fit)
            }
            return
        }
    }
    // #1842 a Cloud web app wears the SuperApp's own icon (its vector drawable's paths, derived at build time), on a white rounded square
    val glyph = tile.icon?.let { glyphs[it] }
    if (glyph != null) { WebyGlyphIcon(glyph, sz, tile.id); return }
    // #2368 a declared catalog icon name (Cloud Me's page icons) draws the fleet's own glyph
    val named = tile.icon?.takeIf { UiIcons.has(it) }
    if (named != null) {
        Box(Modifier.size(sz).clip(RoundedCornerShape(sz / 4)).background(Color.White).testTag("weby:glyph:${tile.id}"), contentAlignment = Alignment.Center) {
            Icon(UiIcons.vector(named), null, Modifier.size(sz * 0.7f), tint = GLYPH_INK)
        }
        return
    }
    val st = remember(tile.id, tile.url, rev) { mutableStateOf(icons.peek(tile)).also { s -> if (s.value == null) icons.request(tile) { s.value = it } } }
    val bmp = st.value
    Box(Modifier.size(sz).clip(RoundedCornerShape(sz / 4)).background(if (bmp == null) Color.Gray else Color.White), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize().padding(sz / 12), contentScale = ContentScale.Fit)
        else Text(WebyIcons.initial(tile.label), color = Color.White, fontSize = KitDensity.display, fontWeight = FontWeight.Bold)
    }
}

/** #1842 a SuperApp icon drawn from its path data: the viewport scaled to the square, ink on a white rounded square. */
@Composable
private fun WebyGlyphIcon(g: WebyGlyph, sz: androidx.compose.ui.unit.Dp, id: String) {
    val paths = remember(g) { g.paths.map { PathParser().parsePathString(it).toPath() } }
    Box(Modifier.size(sz).clip(RoundedCornerShape(sz / 4)).background(Color.White).testTag("weby:glyph:$id"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(sz * 0.7f)) {
            scale(size.width / g.w, size.height / g.h, pivot = Offset.Zero) {
                paths.forEachIndexed { i, path -> drawPath(path, g.fills.getOrNull(i)?.let { c -> runCatching { Color(android.graphics.Color.parseColor(c)) }.getOrNull() } ?: GLYPH_INK) }
            }
        }
    }
}

/** One launcher cell, an app or a folder tile, as the SuperApp's phone grid draws them (shared KitLauncher pieces). */
@Composable
private fun WebyCell(
    cell: WebyLayout.Cell, path: String, modifier: Modifier, icons: WebyIconCache, rev: Int, launchable: Set<String?>, glyphs: Map<String, WebyGlyph>,
    onTile: (WebyTile) -> Unit, onTileLong: (WebyTile) -> Unit, onFolder: (String) -> Unit, onFolderLong: (String) -> Unit,
    dots: Map<String, Boolean>? = null, preferSite: Boolean = false,
) {
    when (cell) {
        is WebyLayout.Cell.App -> Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            KitLauncherTile(cell.tile.label, Modifier.fillMaxWidth().testTag("weby:tile:${cell.tile.id}"), enabled = cell.tile.url != null || cell.tile.pkg in launchable,
                onClick = { onTile(cell.tile) }, onLongClick = { onTileLong(cell.tile) }) { sz ->
                Box {
                    WebyIcon(cell.tile, sz, icons, rev, glyphs, preferSite)
                    // #2368 the reachability dot: green = answered, red = no answer, grey = still asking
                    if (dots != null) Box(Modifier.align(Alignment.TopEnd).size(sz / 5).clip(RoundedCornerShape(sz / 10))
                        .background(when (dots[cell.tile.id]) { true -> KitStoreRow.UP; false -> KitStoreRow.BAD; null -> Color.Gray })
                        .testTag("weby:dot:${cell.tile.id}:${dots[cell.tile.id]}"))
                }
            }
            cell.tile.detail?.let { Text(it, color = LocalKitPalette.current.textSecondary, fontSize = KitDensity.caption, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
        }
        is WebyLayout.Cell.Folder -> {
            val sub = "$path/${cell.folder.title}"
            KitLauncherFolderTile(cell.folder.title, WebyLayout.previewTiles(cell.folder).map { tl -> @Composable { sz: androidx.compose.ui.unit.Dp -> WebyIcon(tl, sz, icons, rev, glyphs, preferSite) } },
                modifier.testTag("weby:foldertile:$sub"), onOpen = { onFolder(sub) }, onLongClick = { onFolderLong(sub) })
        }
    }
}

/**
 * #1493/#1531 Weby: the SuperApp's phone apps as the Android launcher home screen, 8 columns by 8 rows: a titled section per group, its
 * apps then its folders as folder tiles (2x2 / 3x3 preview); a folder opens a popup with its own grid and title. Each icon is the
 * app's website icon (WebyIcons, cached), grey with the initial when there is none. A tap opens the site, a long-press the menu.
 */
@Composable
fun WebyPage(
    decl: SitesDecl, fixed: List<WebyFolder>? = null, down: Set<String> = emptySet(), columns: Int = WebyLayout.COLUMNS,
    dots: Map<String, Boolean>? = null, header: (@Composable () -> Unit)? = null,
    /** #2402 the Cloudy tabs: titled levels, one horizontally scrolling row per group with [ROW_ICONS] in view, favicons first. */
    rows: Boolean = false, onOpen: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val t = remember { decl.texts(decl.weby) }
    val store = remember { WebyStore(ctx, WebySeed.derive(decl.weby)) }
    val icons = remember { WebyIconCache(ctx, decl.weby) }
    var folders by remember { mutableStateOf(store.load()) }
    // #1634 the full Phone-apps catalogue: the SuperApp's folders and every app, derived on each open (never saved), the installed ones read off-thread
    val installed by produceState(emptyList<WebyInstalled>()) { value = withContext(Dispatchers.IO) { WebyInstalledApps.read(ctx) } }
    val catalogue = remember(installed) { WebyCatalogue.derive(decl.weby, installed) }
    val launchable = remember(installed) { installed.map { it.pkg }.toSet<String?>() }
    fun launch(tile: WebyTile): Boolean = tile.url?.let { onOpen(it); true } ?: tile.pkg?.takeIf { it in launchable }?.let { WebyInstalledApps.launch(ctx, it) } ?: false
    var dialog by remember { mutableStateOf<WebyDialog?>(null) }
    var openPath by remember { mutableStateOf<String?>(null) }
    var rev by remember { mutableIntStateOf(0) }
    fun commit(n: List<WebyFolder>) { folders = n; store.save(n) }
    // #1842 Weby splits into Quickmarks (the quick groups and the user's folders, editable) and Bookmarks (all): the browser's bookmarks, every
    // Quickmark and the full Phone-apps catalogue. Cloudy > WebApps draws THIS page over its own, fixed, folders (nothing editable).
    var view by remember { mutableStateOf(WEBY_QUICK) }
    val glyphs = remember { WebyGlyphs.parse(decl.cloudy.optJSONObject("webapps")?.optJSONObject("icons")) }
    val browserMarks = remember(view) { if (fixed == null && view == WEBY_ALL) runCatching { com.diegonmarcos.superapp.browser.BrowserBookmarks(ctx).all() }.getOrDefault(emptyList()).map { Triple(it.url, it.title, it.folder) } else emptyList() }
    val pageFolders: List<WebyFolder> = when {
        fixed != null -> fixed
        view == WEBY_ALL -> WebyBookmarks.all(folders, browserMarks, catalogue)
        else -> folders
    }
    fun editable(path: String) = fixed == null && view == WEBY_QUICK && !WebyCatalogue.isCatalogue(path)
    val sections = WebyOps.flatten(pageFolders)

    val width = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val cellWidth = ((width - 8) / ROW_ICONS).dp
    LazyVerticalGrid(
        GridCells.Fixed(if (rows) 1 else columns), Modifier.fillMaxSize().testTag("weby:grid"),
        contentPadding = PaddingValues(bottom = KitDensity.large),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        if (fixed == null) item(span = { GridItemSpan(maxLineSpan) }) {
            KitSegmented(listOf(WEBY_QUICK to t("view_quickmarks"), WEBY_ALL to t("view_bookmarks")), view, { view = it }, Modifier.padding(KitStoreRow.padH).testTag("weby:views"), tag = "weby_views")
        }
        if (fixed == null && view == WEBY_QUICK) item(span = { GridItemSpan(maxLineSpan) }) {
            KitStoreRowLine(Modifier.testTag("weby:actions")) {
                KitStoreQuick(t("add_bookmark"), KitStoreRow.BLUE_FILL, Modifier.testTag("weby:add_bookmark"), onClick = { dialog = WebyDialog.AddBookmark(WebyOps.flatten(folders).firstOrNull()?.first.orEmpty()) })
                Spacer(Modifier.width(KitStoreRow.gap))
                KitStoreQuick(t("add_folder"), KitStoreRow.AMBER_FILL, Modifier.testTag("weby:add_folder"), onClick = { dialog = WebyDialog.AddFolder })
            }
        }
        if (pageFolders.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { KitStoreRowLine { KitStoreCaption(t("empty"), color = p.textSecondary) } }
        var above = emptyList<String>()
        for (f in pageFolders) {
            val path = f.title
            val derived = !editable(path)
            if (rows) {
                val levels = path.split(LEVEL)
                // the titles above this group that the group before did not already show
                val shared = levels.zip(above).takeWhile { it.first == it.second }.size.coerceAtMost(levels.size - 1)
                for (d in shared until levels.size - 1) item(key = "t:$path:$d", span = { GridItemSpan(maxLineSpan) }) { LevelTitle(levels[d], d) }
                above = levels
                item(key = "h:$path", span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag("weby:folder:$path"), verticalAlignment = Alignment.CenterVertically) {
                        LevelTitle(levels.last(), levels.size - 1, Modifier.weight(1f))
                        KitStoreCaption(WebyLayout.cells(f).size.toString(), color = p.textSecondary)
                    }
                }
                item(key = "r:$path", span = { GridItemSpan(maxLineSpan) }) {
                    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().testTag("weby:row:$path"), contentPadding = PaddingValues(horizontal = 4.dp)) {
                        items(WebyLayout.cells(f), key = { c -> if (c is WebyLayout.Cell.App) "$path|${c.tile.id}" else "$path|f:${(c as WebyLayout.Cell.Folder).folder.title}" }) { c ->
                            WebyCell(c, path, Modifier.width(cellWidth).alpha(if (c is WebyLayout.Cell.App && c.tile.id in down) 0.45f else 1f), icons, rev, launchable, glyphs,
                                onTile = { tile -> launch(tile) }, onTileLong = { tile -> dialog = WebyDialog.TileMenu(path, tile) },
                                onFolder = { openPath = it }, onFolderLong = {}, dots = dots, preferSite = true)
                        }
                    }
                }
                continue
            }
            item(key = "h:$path", span = { GridItemSpan(maxLineSpan) }) {
                KitStoreRowLine(Modifier.testTag("weby:folder:$path")) {
                    KitStoreName(path, Modifier.weight(1f), p.textPrimary)
                    KitStoreCaption(WebyLayout.cells(f).size.toString(), color = p.textSecondary)
                    if (!derived) {
                        Spacer(Modifier.width(KitStoreRow.gap))
                        KitStoreQuick(t("add_short"), KitStoreRow.BLUE_FILL, Modifier.testTag("weby:folder:$path:add"), onClick = { dialog = WebyDialog.AddBookmark(path) })
                        Spacer(Modifier.width(KitStoreRow.gap))
                        KitStoreQuick(t("remove_short"), KitStoreRow.BAD, Modifier.testTag("weby:folder:$path:remove"), onClick = { dialog = WebyDialog.RemoveFolder(path) })
                    }
                }
            }
            items(WebyLayout.cells(f), key = { c -> if (c is WebyLayout.Cell.App) "$path|${c.tile.id}" else "$path|f:${(c as WebyLayout.Cell.Folder).folder.title}" }) { c ->
                WebyCell(c, path, Modifier.fillMaxWidth().alpha(if (c is WebyLayout.Cell.App && c.tile.id in down) 0.45f else 1f), icons, rev, launchable, glyphs,
                    onTile = { tile -> launch(tile) }, onTileLong = { tile -> dialog = WebyDialog.TileMenu(path, tile) },
                    onFolder = { openPath = it }, onFolderLong = { if (editable(it)) dialog = WebyDialog.RemoveFolder(it) }, dots = dots)
            }
        }
    }

    // The folder popup: its own grid and title; a tap on an app closes it and opens the site, a folder inside opens in its place.
    val shown = openPath?.let { op -> sections.firstOrNull { it.first == op } }
    if (shown != null) {
        val (path, f) = shown
        KitLauncherFolderPopup(f.title, onDismiss = { openPath = null }) {
            Column(Modifier.testTag("weby:popup:$path")) {
                KitLauncherRows(WebyLayout.cells(f), WebyLayout.POPUP_COLUMNS) { c, m ->
                    WebyCell(c, path, m, icons, rev, launchable, glyphs,
                        onTile = { tile -> if (launch(tile)) openPath = null }, onTileLong = { tile -> dialog = WebyDialog.TileMenu(path, tile) },
                        onFolder = { openPath = it }, onFolderLong = { if (editable(it)) dialog = WebyDialog.RemoveFolder(it) }, preferSite = rows)
                }
            }
        }
    }

    when (val d = dialog) {
        is WebyDialog.AddBookmark -> {
            var title by remember { mutableStateOf("") }
            var url by remember { mutableStateOf("") }
            var folder by remember { mutableStateOf(d.path) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text(t("add_bookmark")) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(KitDensity.small)) {
                    TextField(title, { title = it }, label = { Text(t("field_title")) }, singleLine = true, modifier = Modifier.testTag("weby:field:title"))
                    TextField(url, { url = it }, label = { Text(t("field_url")) }, singleLine = true, modifier = Modifier.testTag("weby:field:url"))
                    TextField(folder, { folder = it }, label = { Text(t("field_folder")) }, singleLine = true, modifier = Modifier.testTag("weby:field:folder"))
                } },
                confirmButton = { TextButton({ commit(WebyOps.addBookmark(folders, folder, title, url)); dialog = null }, Modifier.testTag("weby:confirm")) { Text(t("ok")) } },
                dismissButton = { TextButton({ dialog = null }) { Text(t("cancel")) } })
        }
        is WebyDialog.AddFolder -> {
            var path by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text(t("add_folder")) },
                text = { TextField(path, { path = it }, label = { Text(t("field_folder")) }, singleLine = true, modifier = Modifier.testTag("weby:field:folder")) },
                confirmButton = { TextButton({ commit(WebyOps.addFolder(folders, path)); dialog = null }, Modifier.testTag("weby:confirm")) { Text(t("ok")) } },
                dismissButton = { TextButton({ dialog = null }) { Text(t("cancel")) } })
        }
        is WebyDialog.TileMenu -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text(d.tile.label) },
            text = { Column {
                d.tile.url?.let { u -> TextButton({ dialog = null; openPath = null; onOpen(u) }, Modifier.testTag("weby:menu:open")) { Text(t("menu_open")) } }
                if (d.tile.pkg in launchable) TextButton({ dialog = null; openPath = null; d.tile.pkg?.let { WebyInstalledApps.launch(ctx, it) } }, Modifier.testTag("weby:menu:launch")) { Text(t("menu_launch")) }
                d.tile.url?.takeIf { it.startsWith("http") }?.let { u -> TextButton({ dialog = null; copyUrl(ctx, u, decl.texts(decl.cloudy)("c3_copied")) }, Modifier.testTag("weby:menu:copy")) { Text(t("menu_copy")) } }
                TextButton({ dialog = null; icons.refresh(d.tile) { rev++ } }, Modifier.testTag("weby:menu:refresh_icon")) { Text(t("menu_refresh_icon")) }
                if (editable(d.path)) TextButton({ commit(WebyOps.removeBookmark(folders, d.path, d.tile.id)); dialog = null }, Modifier.testTag("weby:menu:remove")) { Text(t("menu_remove")) }
            } },
            confirmButton = {}, dismissButton = { TextButton({ dialog = null }) { Text(t("cancel")) } })
        is WebyDialog.RemoveFolder -> AlertDialog(onDismissRequest = { dialog = null }, title = { Text(t("remove_folder")) }, text = { Text(d.path) },
            confirmButton = { TextButton({ commit(WebyOps.removeFolder(folders, d.path)); dialog = null }, Modifier.testTag("weby:confirm")) { Text(t("ok")) } },
            dismissButton = { TextButton({ dialog = null }) { Text(t("cancel")) } })
        null -> Unit
    }
}

/** #2402 a row of a Cloudy tab shows this many icons; the rest scroll into view. */
const val ROW_ICONS = 7
/** The separator of a folder title's levels (section, project, group). */
private const val LEVEL = " › "

/** A level's title: the section largest, then the project, then the group. */
@Composable
private fun LevelTitle(text: String, depth: Int, modifier: Modifier = Modifier) {
    val p = LocalKitPalette.current
    val type = androidx.compose.material3.MaterialTheme.typography
    val style = when (depth) { 0 -> type.headlineSmall; 1 -> type.titleMedium; else -> type.labelMedium }
    Text(text, modifier.padding(horizontal = if (depth == 0) KitStoreRow.padH else 0.dp, vertical = 2.dp).testTag("weby:level:$depth:$text"),
        color = if (depth < 2) p.textPrimary else p.textSecondary, style = style, fontWeight = if (depth == 0) FontWeight.Bold else FontWeight.SemiBold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** #1842 Weby's two views. */
private const val WEBY_QUICK = "quickmarks"
private const val WEBY_ALL = "bookmarks"
private val GLYPH_INK = Color(0xFF1F2937)

// ───────────────────────────── Cloudy ─────────────────────────────

/**
 * #2368 Cloudy: [page] is a ui.sections[cloudy].pages id: `lnktree`, `webapps`, `gh_pages`, `c3_urls` (labelled C3) or `local`. Every
 * tab but Local is Weby's own page over fixed folders (the pure models are in CloudyTabs.kt). Lnktree: Cloud Me's Lnktree, Prof and Pers
 * pages. WebApps: the page SuperApp > Cloud > WebApps embeds. GH Pages: every published site by project. C3: the fleet's containers,
 * Public or Private ([c3Tab]), each with a reachability dot. A tap on a site opens it in the browser.
 */
@Composable
fun CloudyPage(page: String?, decl: SitesDecl, c3Tab: String? = null, onOpen: (String) -> Unit) {
    val c = decl.cloudy
    val t = remember { decl.texts(c) }
    when (page) {
        "lnktree", null -> CloudyLnktreePage(decl, c, t, onOpen)
        "c3_urls" -> C3UrlsPage(decl, c, t, c3Tab, onOpen)
        "gh_pages" -> CloudyGhPagesPage(decl, c, t, onOpen)
        "local" -> CloudyLocalPage(decl, c, t, onOpen)
        else -> CloudyWebAppsPage(decl, c, onOpen)
    }
}

@Composable
private fun CloudyLnktreePage(decl: SitesDecl, c: org.json.JSONObject, t: (String) -> String, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val lnktree = remember { c.optJSONObject("lnktree") ?: org.json.JSONObject() }
    val folders = remember { CloudyLnktree.derive(lnktree) }
    Box(Modifier.fillMaxSize().testTag("cloudy:lnktree")) {
        WebyPage(decl, fixed = folders, rows = true) { url ->
            if (url.startsWith(CloudyLnktree.CLOUD_ME)) openCloudMe(ctx, lnktree, url.removePrefix(CloudyLnktree.CLOUD_ME), t("me_missing")) else onOpen(url)
        }
    }
}

@Composable
private fun CloudyWebAppsPage(decl: SitesDecl, c: org.json.JSONObject, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val cache = remember { CloudyCache(ctx) }
    val webapps = c.optJSONObject("webapps") ?: org.json.JSONObject()
    val wait = c.optInt("fetch_timeout_ms", 0)
    val t = remember { decl.texts(c) }
    val states = remember { mutableStateMapOf<String, Boolean>() }
    // the cloudy-h-webapps-mob repo's generated app-links.json: the web address of each Cloud app, kept on the phone once fetched
    val links by loaded(CloudyWebApps.links(cache.linksJson()), "links") { CloudyWebApps.links(cache.refreshLinks(webapps.optString("links_url"), wait).also { states["src_links"] = it != null } ?: cache.linksJson()) }
    // #2368 the published WebApps page itself (what SuperApp > Cloud > WebApps shows), kept on the phone once read
    val site by loaded(cache.text("webapps_site"), "site") { cache.fetch(webapps.optString("site_data_url"), wait, "webapps_site").also { states["src_webapps"] = it != null } ?: cache.text("webapps_site") }
    val folders = remember(links, site) { CloudyWebSite.folders(site, webapps, CloudyWebApps.webApps(webapps, links)) }
    Box(Modifier.fillMaxSize().testTag("cloudy:webapps")) {
        WebyPage(decl, fixed = folders, down = emptySet(), rows = true, header = { SourceStates(listOf("src_links", "src_webapps"), states, t) }, onOpen = onOpen)
    }
}

@Composable
private fun CloudyGhPagesPage(decl: SitesDecl, c: org.json.JSONObject, t: (String) -> String, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val cache = remember { CloudyCache(ctx) }
    val timeout = c.optInt("timeout_ms", 0)
    val wait = c.optInt("fetch_timeout_ms", 0)
    // #2402 what each runtime source did: absent = still loading, false = not reachable (the kept or baked copy is what shows)
    val states = remember { mutableStateMapOf<String, Boolean>() }
    val site = remember { c.optJSONObject("gh_site") ?: org.json.JSONObject() }
    val seed = remember { Cloudy.seedPages(c) }
    // the published declarations, read at runtime and kept on the phone (never baked)
    val gh by loaded(Cloudy.merge(seed, cache.pagesJson()), "gh") { Cloudy.merge(seed, cache.refresh(c.optString("pages_url"), wait).also { states["src_pages"] = it != null } ?: cache.pagesJson()) }
    val topology by loaded(cache.topologyJson(), "topology") { cache.refreshTopology(site.optString("topology_url"), wait).also { states["src_topology"] = it != null } ?: cache.topologyJson() }
    val repos by loaded(cache.text("repos_pages"), "repos") { cache.fetch(site.optString("repos_pages_url"), wait, "repos_pages").also { states["src_repos"] = it != null } ?: cache.text("repos_pages") }
    val catalogue by loaded(cache.text("pages_catalogue"), "catalogue") { cache.fetch(site.optString("catalogue_url"), wait, "pages_catalogue").also { states["src_catalogue"] = it != null } ?: cache.text("pages_catalogue") }
    val folders = remember(gh, topology, repos, catalogue) { CloudyGhPages.folders(site, topology, repos, gh, catalogue) }
    val tiles = remember(folders) { folders.flatMap { it.tiles } }
    val dots = reachability(tiles, private_ = false, timeout = timeout * 4)
    Box(Modifier.fillMaxSize().testTag("cloudy:gh_pages")) {
        WebyPage(decl, fixed = folders, dots = dots, rows = true, header = {
            Column {
                KitStoreRowLine(Modifier.testTag("cloudy:gh:total")) { KitStoreCaption("${tiles.size} ${t("sites_total")} · ${folders.size}", color = LocalKitPalette.current.textSecondary) }
                SourceStates(listOf("src_catalogue", "src_pages", "src_topology", "src_repos"), states, t)
            }
        }, onOpen = onOpen)
    }
}

/** #2402 one line per runtime source that is still loading or could not be reached; nothing once all answered. */
@Composable
fun SourceStates(sources: List<String>, states: Map<String, Boolean>, t: (String) -> String) {
    Column {
        sources.forEach { s ->
            val ok = states[s]
            if (ok != true) KitStoreRowLine(Modifier.testTag("cloudy:source:$s:${if (ok == null) "loading" else "failed"}")) {
                KitStoreCaption("${t(s)}: ${t(if (ok == null) "src_loading" else "src_failed")}", color = if (ok == null) LocalKitPalette.current.textSecondary else KitStoreRow.BAD)
            }
        }
    }
}

/** #2368 tile id -> did its address answer; asked once per list, off the main thread, never through a proxy. */
@Composable
private fun reachability(tiles: List<WebyTile>, private_: Boolean, timeout: Int): Map<String, Boolean> {
    val out = remember(tiles) { mutableStateMapOf<String, Boolean>() }
    DisposableEffect(tiles) {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        tiles.forEach { x -> x.url?.let { u -> pool.execute { val up = Reach.check(u, private_, timeout); onMain { out[x.id] = up } } } }
        onDispose { pool.shutdownNow() }
    }
    return out
}

@Composable
private fun CloudyLocalPage(decl: SitesDecl, c: org.json.JSONObject, t: (String) -> String, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val ws = c.optJSONObject("webserver") ?: org.json.JSONObject()
    val timeout = c.optInt("timeout_ms", 0)
    val explorers = remember { Cloudy.webserverExplorers(ws) }
    val pages by loaded(Cloudy.webserverPages(ws), "ws") {
        val store = runCatching { File(ws.optString("repos_store")).readText() }.getOrNull()
        Cloudy.webserverPages(ws) + Cloudy.storeEntries(store)
    }
    val up by loaded(emptyMap<Int, Boolean>(), pages) { (explorers + pages).mapNotNull { it.port }.distinct().associateWith { Cloudy.probe(it, timeout) } }
    val folders = remember(pages) { CloudyWebApps.local(explorers, pages) }
    val down = remember(pages, up) { (explorers + pages).filter { e -> e.port != null && up[e.port] == false }.map { it.url }.toSet() }
    Column(Modifier.fillMaxSize().testTag("cloudy:local")) {
        // The Cloud-Webserver APK: an explicit intent to its launcher activity, a clear message when it is not installed.
        KitStoreRowLine(Modifier.testTag("cloudy:ws:open"), onClick = { openWebserver(ctx, ws, t) }) {
            KitStoreName(t("ws_open"), Modifier.weight(1f), LocalKitPalette.current.accent)
            KitStoreDot("›", LocalKitPalette.current.textSecondary, endPad = KitStoreRow.tight)
        }
        Box(Modifier.weight(1f)) { WebyPage(decl, fixed = folders, down = down, rows = true, onOpen = onOpen) }
    }
}

/** #2368 Cloudy C3: Public (publicly routed) or Private (mesh) addresses, one icon per container by service category, each with its own reachability dot. */
@Composable
private fun C3UrlsPage(decl: SitesDecl, c: org.json.JSONObject, t: (String) -> String, initial: String?, onOpen: (String) -> Unit) {
    var tab by rememberSaveable(initial) { mutableStateOf(initial ?: CloudyC3.PUBLIC) }
    val private_ = tab == CloudyC3.PRIVATE
    val folders = remember(private_) { CloudyC3.folders(c.optJSONArray("routes"), private_, c.optString("private_scheme"), c.optString("public_scheme")) }
    val tiles = remember(folders) { folders.flatMap { it.tiles } }
    val dots = reachability(tiles, private_, c.optInt("timeout_ms", 0) * 2)
    Column(Modifier.fillMaxSize().testTag("cloudy:c3")) {
        KitSegmented(listOf(CloudyC3.PUBLIC to t("c3_public"), CloudyC3.PRIVATE to t("c3_private")), tab, { tab = it }, Modifier.padding(KitStoreRow.padH).testTag("cloudy:c3:tabs"), tag = "cloudy_c3")
        Box(Modifier.weight(1f).testTag("cloudy:c3:$tab")) {
            if (folders.isEmpty()) KitStoreRowLine { KitStoreCaption(t("urls_empty"), color = LocalKitPalette.current.textSecondary) }
            else WebyPage(decl, fixed = folders, dots = dots, rows = true, onOpen = onOpen)
        }
    }
}

/** #2368 a Lnktree page with no web address opens in Cloud Me at that page. */
private fun openCloudMe(ctx: android.content.Context, decl: org.json.JSONObject, page: String, missing: String) {
    val pkg = decl.optString("package")
    val cls = decl.optString("cloud_me_activity").let { if (it.startsWith(".")) pkg + it else it }
    runCatching {
        ctx.startActivity(android.content.Intent().setClassName(pkg, cls).putExtra(decl.optString("cloud_me_extra"), page).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { android.widget.Toast.makeText(ctx, missing, android.widget.Toast.LENGTH_LONG).show() }
}

/** Copy [url] to the clipboard and say so. */
private fun copyUrl(ctx: android.content.Context, url: String, said: String) {
    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)?.setPrimaryClip(android.content.ClipData.newPlainText("url", url))
    android.widget.Toast.makeText(ctx, said, android.widget.Toast.LENGTH_SHORT).show()
}

/** Start the Cloud-Webserver app (explicit intent to its launcher activity), or say it is not installed. */
private fun openWebserver(ctx: android.content.Context, ws: org.json.JSONObject, t: (String) -> String) {
    val target = Cloudy.webserverTarget(ws)
    val comp = target?.let { android.content.ComponentName(it.pkg, it.cls) }
    val installed = comp != null && runCatching { ctx.packageManager.getActivityInfo(comp, 0); true }.getOrDefault(false)
    if (comp == null || !installed) { android.widget.Toast.makeText(ctx, t("ws_not_installed"), android.widget.Toast.LENGTH_LONG).show(); return }
    runCatching { ctx.startActivity(android.content.Intent().setComponent(comp).setAction(android.content.Intent.ACTION_MAIN).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { android.widget.Toast.makeText(ctx, t("ws_not_installed"), android.widget.Toast.LENGTH_LONG).show() }
}

// ───────────────────────────── Domains ─────────────────────────────

/** #1493 Domains: [page] is a ui.sections[domains].pages id (headless_browsers | webview | files | site_perms | history | visited). */
@Composable
fun DomainsPage(page: String?, decl: SitesDecl, onOpen: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val d = decl.domains
    val t = remember { decl.texts(d) }
    when (page) {
        "headless_browsers", null -> HeadlessPage(d, t, onOpen)
        "webview" -> WebViewPage(d, t, onOpen)
        "files" -> FilesPage(t)
        "site_perms" -> PermsPage(d, t)
        "history" -> HistoryPage(d, t)
        else -> VisitedPage(d, t)
    }
}

@Composable
private fun FilesPage(t: (String) -> String) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val files by loaded(emptyList<SiteFile>(), "files") { SiteCache.load(ctx) }
    val open = remember { mutableStateListOf<String>() }
    val entries = remember(files) { SiteCache.entries(files) }
    val rows = remember(files, open.toList()) { KitFileTree.rows(entries, open.toSet(), SiteCache.hosts(files)) }
    val ink = KitFileTreeInk(p.textPrimary, p.textSecondary, p.accent)
    // #1518 Cached sites: the sites pinned or downloaded into the web-core copy, with their size and files, Refresh | Unpin | Delete
    val runner = remember { SiteMirrorRunner.of(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    var run by remember { mutableStateOf(runner.state) }
    DisposableEffect(runner) { runner.onState = { run = it; if (it.done) tick++ }; onDispose { runner.onState = null } }
    val cached by loaded(emptyList<CachedSite>(), tick) { CachedSites.rows(SiteMirrorStore.cache(ctx), SiteOffline.pinned(ctx)) }
    LazyColumn(Modifier.fillMaxSize().testTag("domains:files")) {
        cachedSites(cached, run, t, p,
            onRefresh = { h -> runner.refresh(h) { tick++ } },
            onUnpin = { h -> SiteOffline.setPinned(ctx, CachedSites.unpin(SiteOffline.pinned(ctx), h)); tick++ },
            onDelete = { h -> Thread { SiteOffline.setPinned(ctx, CachedSites.delete(SiteMirrorStore.cache(ctx), SiteOffline.pinned(ctx), h)); onMain { tick++ } }.start() },
            onStop = { runner.cancel() })
        if (files.isEmpty()) item { KitStoreRowLine { KitStoreCaption(t("files_empty"), color = p.textSecondary) } }
        kitFileTree(rows, ink, { com.diegonmarcos.superapp.browser.SiteData.human(it) }, { if (it <= 0L) "" else rel(it) },
            onToggle = { k -> if (!open.remove(k)) open.add(k) }, onOpen = { }, tagPrefix = "domains:files")
    }
}

/** #1518 the Cached sites section of Files Cached: one row per site (size, files, last refresh) and the running download's progress. */
private fun LazyListScope.cachedSites(
    rows: List<CachedSite>, run: SiteMirrorRunner.State, t: (String) -> String, p: com.diegonmarcos.superapp.uikit.KitPalette,
    onRefresh: (String) -> Unit, onUnpin: (String) -> Unit, onDelete: (String) -> Unit, onStop: () -> Unit,
) {
    item { KitStoreRowLine { KitStoreName(t("cached_sites"), Modifier.weight(1f), p.textPrimary) } }
    if (rows.isEmpty()) item { KitStoreRowLine { KitStoreCaption(t("cached_empty"), color = p.textSecondary) } }
    items(rows, key = { "cached:" + it.host }) { r ->
        KitStoreRowLine(Modifier.testTag("domains:cached:${r.host}")) {
            Column(Modifier.weight(1f)) {
                KitStoreName(r.host + if (r.pinned) " · " + t("pinned") else "", color = p.textPrimary)
                KitStoreCaption(
                    com.diegonmarcos.superapp.browser.SiteData.human(r.bytes) + " · " + r.files + " " + t("files") + " · " + t("refreshed") + " " +
                        if (r.lastRefresh <= 0L) t("never") else rel(r.lastRefresh),
                    color = p.textSecondary,
                )
            }
            KitStoreQuick(t("refresh"), KitStoreRow.BLUE_FILL, Modifier.testTag("domains:cached:refresh:${r.host}"), onClick = { onRefresh(r.host) })
            if (r.pinned) {
                Spacer(Modifier.width(KitStoreRow.tight))
                KitStoreQuick(t("unpin"), KitStoreRow.AMBER_FILL, Modifier.testTag("domains:cached:unpin:${r.host}"), onClick = { onUnpin(r.host) })
            }
            Spacer(Modifier.width(KitStoreRow.tight))
            KitStoreQuick(t("delete"), KitStoreRow.BAD, Modifier.testTag("domains:cached:delete:${r.host}"), onClick = { onDelete(r.host) })
        }
    }
    if (run.host.isNotEmpty() && (run.running || run.waiting.isNotEmpty() || run.message.isNotEmpty())) item {
        KitStoreRowLine(Modifier.testTag("domains:cached:progress")) {
            KitStoreCaption(
                run.host + " · " + (run.waiting.ifEmpty { run.message }.ifEmpty { run.current }) + " · " + run.files + " " + t("files") + " · " +
                    com.diegonmarcos.superapp.browser.SiteData.human(run.bytes) + if (run.pending > 0) " · " + run.pending + " …" else "",
                Modifier.weight(1f), p.textSecondary,
            )
            if (run.running || run.waiting.isNotEmpty()) KitStoreQuick(t("stop"), KitStoreRow.BAD, onClick = onStop)
        }
    }
}

@Composable
private fun PermsPage(d: org.json.JSONObject, t: (String) -> String) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    var host by remember { mutableStateOf<String?>(null) }
    val tick = remember { mutableIntStateOf(0) }
    val sites by loaded(emptyList<String>(), tick.intValue) {
        Visited.everSeen(Visited.sites(VisitLogStore(ctx).sync()), BrowserSitePermissions(ctx).rules().keys.map { it.substringBefore('|') })
    }
    val h = host
    if (h == null) {
        LazyColumn(Modifier.fillMaxSize().testTag("domains:perms")) {
            if (sites.isEmpty()) item { KitStoreRowLine { KitStoreCaption(t("perms_empty"), color = p.textSecondary) } }
            items(sites, key = { it }) { s ->
                KitStoreRowLine(Modifier.testTag("domains:perms:site:$s"), onClick = { host = s }) {
                    KitStoreName(s, Modifier.weight(1f), p.textPrimary)
                    KitStoreDot("›", p.textSecondary, endPad = KitStoreRow.tight)
                }
            }
        }
    } else SiteDetail(h, d, t, onBack = { host = null; tick.intValue++ })
}

@Composable
private fun SiteDetail(host: String, d: org.json.JSONObject, t: (String) -> String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val perms = remember { BrowserConfig.parseBase64(com.diegonmarcos.cloudbrowser.BuildConfig.UI_BROWSER_CONFIG_B64).sitePerms }
    val store = remember { BrowserSitePermissions(ctx) }
    val actions = remember { d.optJSONArray("actions") ?: org.json.JSONArray() }
    val media = remember { (0 until (d.optJSONArray("media_mime_prefixes")?.length() ?: 0)).map { d.optJSONArray("media_mime_prefixes")!!.optString(it) } }
    var status by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("domains:perms:detail")) {
        KitStoreRowLine(onClick = onBack) {
            KitStoreDot("‹", p.accent)
            KitStoreName(host, Modifier.weight(1f), p.textPrimary)
        }
        KitStoreRowLine { KitStoreCaption(t("actions"), color = p.textSecondary) }
        for (i in 0 until actions.length()) {
            val a = actions.optJSONObject(i) ?: continue
            val id = a.optString("id")
            KitStoreRowLine(Modifier.testTag("domains:action:$id"), onClick = {
                Thread {
                    val ops = SiteActions.plan(id, host, SiteCache.cached(SiteCache.load(ctx)), media)
                    onMain {
                        if (ops != null) SiteActions.run(ops, AndroidSiteExec(ctx))
                        status = a.optString("label") + " · " + t("done")
                    }
                }.start()
            }) {
                KitStoreName(a.optString("label"), Modifier.weight(1f), p.textPrimary)
                KitStoreCaption(a.optString("detail"), color = p.textSecondary)
            }
        }
        if (status.isNotEmpty()) KitStoreRowLine(Modifier.testTag("domains:status")) { KitStoreCaption(status, color = KitStoreRow.UP) }
        Column(Modifier.padding(horizontal = KitStoreRow.padH)) {
            BrowserPermsList(host, perms, { store.resolve(host, it) }, { store.defaultOf(it) }, { store.hasOwn(host, it.id) },
                { perm, v -> store.set(host, perm.id, v) }, { perm -> store.reset(host, perm.id) })
        }
    }
}

@Composable
private fun HistoryPage(d: org.json.JSONObject, t: (String) -> String) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    var mode by remember { mutableStateOf(d.optString("history_default", "pages")) }
    val browsed by loaded(emptyList<com.diegonmarcos.superapp.browser.BrowserVisit>(), "history") { VisitLogStore(ctx).sync() }
    // #1498 what agents did through the headless browser, tagged "agent" (title [agent:<name>] <command>), newest first with the browsing
    val visits = remember(browsed) {
        (browsed + com.diegonmarcos.superapp.headless.HeadlessRuntime.audit(ctx).map {
            com.diegonmarcos.superapp.browser.BrowserVisit(it.url.ifEmpty { "agent://headless" }, com.diegonmarcos.superapp.headless.HeadlessAudit.title(it), it.ts)
        }).sortedByDescending { it.ts }
    }
    val zone = remember { ZoneId.systemDefault() }
    Column(Modifier.fillMaxSize().testTag("domains:history")) {
        KitSegmented(optionsOf(d, "history_modes"), mode, { mode = it }, Modifier.padding(KitStoreRow.padH), tag = "history")
        LazyColumn(Modifier.fillMaxSize()) {
            if (visits.isEmpty()) item { KitStoreRowLine { KitStoreCaption(t("history_empty"), color = p.textSecondary) } }
            if (mode == "domains") { for (day in HistoryDays.domainsByDay(visits, zone)) {
                dayHeader(day.day, day.domains.sumOf { it.pages }, p.textSecondary, p.textPrimary)
                items(day.domains, key = { day.day + it.domain }) { x ->
                    KitStoreRowLine(Modifier.testTag("domains:history:domain:${day.day}:${x.domain}")) {
                        KitStoreName(x.domain, Modifier.weight(1f), p.textPrimary)
                        KitStoreCaption(x.pages.toString(), color = p.textSecondary)
                    }
                }
            } } else { for (day in HistoryDays.pagesByDay(visits, zone)) {
                dayHeader(day.day, day.pages.size, p.textSecondary, p.textPrimary)
                items(day.pages, key = { day.day + it.url + it.ts }) { v ->
                    KitStoreRowLine(Modifier.testTag("domains:history:page")) {
                        Column(Modifier.weight(1f)) {
                            KitStoreName(v.title, color = p.textPrimary)
                            KitStoreCaption(v.url.substringAfter("://"), color = p.textSecondary, mono = true)
                        }
                    }
                }
            }
            }
        }
    }
}

private fun LazyListScope.dayHeader(day: String, n: Int, dim: androidx.compose.ui.graphics.Color, ink: androidx.compose.ui.graphics.Color) {
    item(key = "day:$day") {
        KitStoreRowLine(Modifier.testTag("domains:history:day:$day")) {
            KitStoreDot("▾", dim)
            KitStoreName(day, Modifier.weight(1f), ink)
            KitStoreCaption(n.toString(), color = dim)
        }
    }
}

@Composable
private fun VisitedPage(d: org.json.JSONObject, t: (String) -> String) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    var by by remember { mutableStateOf(d.optString("visited_default", Visited.BY_LAST)) }
    val visits by loaded(emptyList<com.diegonmarcos.superapp.browser.BrowserVisit>(), "visited") { VisitLogStore(ctx).sync() }
    val sites = remember(visits, by) { Visited.sort(Visited.sites(visits), by) }
    Column(Modifier.fillMaxSize().testTag("domains:visited")) {
        KitSegmented(optionsOf(d, "visited_sorts"), by, { by = it }, Modifier.padding(KitStoreRow.padH), tag = "visited")
        LazyColumn(Modifier.fillMaxSize()) {
            if (sites.isEmpty()) item { KitStoreRowLine { KitStoreCaption(t("visited_empty"), color = p.textSecondary) } }
            items(sites, key = { it.domain }) { s ->
                KitStoreRowLine(Modifier.testTag("domains:visited:${s.domain}")) {
                    KitStoreName(s.domain, Modifier.weight(1f), p.textPrimary)
                    KitStoreCaption(s.pages.toString(), color = p.textSecondary)
                    Spacer(Modifier.width(KitStoreRow.gap))
                    KitStoreCaption(rel(s.last), color = p.textSecondary, align = TextAlign.End)
                }
            }
        }
    }
}

/** A declared list of {id, label} (ui.domains.<key>) as KitSegmented's options. */
private fun optionsOf(d: org.json.JSONObject, key: String): List<Pair<String, String>> {
    val a = d.optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> o.optString("id") to o.optString("label") } }
}
