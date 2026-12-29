package com.diegonmarcos.clouddrive.manage

import com.diegonmarcos.superapp.uikit.Squarify
import com.diegonmarcos.superapp.uikit.MapRect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.DrivePrefs
import com.diegonmarcos.clouddrive.R
import com.diegonmarcos.clouddrive.files.FileOps
import com.diegonmarcos.clouddrive.files.Places
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.clouddrive.ui.Hairline
import com.diegonmarcos.clouddrive.ui.Pill
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #2062 the storage map at the very bottom of Manage > Overview, wired to the SAME sources as the tables above it: [local]
 * is the LOCAL section's list (its Emulated row), [LocalAppsApi.state] the Local Apps aggregate (the APPS table), and
 * [DataScanController] the Local Data scan of that volume. Opening a block's page sets Local Data's filter first (a group or
 * a kind) through [prefs], then [onOpenPage] switches the Manage strip to that page.
 */
@Composable
internal fun StorageMapSection(local: List<VolumeUsage>?, prefs: DrivePrefs?, onOpenPage: (String) -> Unit, pageScope: kotlinx.coroutines.CoroutineScope? = null) {
    val ctx = LocalContext.current
    // The scan runs in the PAGE's scope: a LazyColumn item's own scope is cancelled when the item scrolls off screen.
    val itemScope = rememberCoroutineScope()
    val scope = pageScope ?: itemScope
    val source = remember { Declarations.manage.local.firstOrNull { it.kind == VolumeOverview.KIND_EMULATED } }
    val volume = local?.firstOrNull { it.id == source?.id }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { LocalAppsApi.aggregate(ctx) } }
    val apps by LocalAppsApi.state.collectAsState()
    val controller = remember { DataScanController.get(ctx) }
    val scan by controller.state.collectAsState()
    val hasAccess = remember { Places.hasAllFilesAccess(ctx) }
    val probe = remember { AndroidVolumeProbe(ctx) }
    val mine = source != null && scan.key == source.id
    val items = if (mine && (scan.scannedAt > 0L || scan.items.isNotEmpty())) scan.items else null
    val startScan: () -> Unit = {
        if (source != null) scope.launch {
            val roots = withContext(Dispatchers.IO) { VolumeOverview.rootsOf(source, probe).filter { it.isDirectory } }
            if (roots.isNotEmpty()) controller.scan(scope, volumeRoots = roots, key = source.id)
        }
    }
    // The Local Data page scans on open; so does the map while this volume has no finished scan in this process (the
    // controller ignores a second call while its job for the same volume is alive, and restarts one that was cancelled).
    LaunchedEffect(hasAccess, source) { if (hasAccess && scan.scannedAt == 0L && (scan.key.isEmpty() || mine)) startScan() }
    val model = remember(volume, apps, items) { StorageMap.build(volume, apps, items) }
    Column(Modifier.fillMaxWidth().testTag(DriveTags.OVERVIEW_MAP)) {
        StorageMapView(model, onOpen = { page, filter -> if (filter != null) prefs?.setDataFilter(filter.encode()); onOpenPage(page) }) {
            val label = source?.label.orEmpty()
            val total = volume?.total
            when {
                volume == null -> MapStatus(stringResource(R.string.manage_overview_checking))
                volume.unavailable != null || total == null -> MapStatus(stringResource(R.string.manage_map_volume_na, volume.unavailable ?: label), error = true)
                else -> MapStatus(stringResource(R.string.manage_map_volume, label, FileOps.humanBytes(volume.used ?: (total - (volume.free ?: 0L))), FileOps.humanBytes(total), FileOps.humanBytes(volume.free ?: 0L)))
            }
            if (!model.appsRead) MapStatus(stringResource(R.string.manage_map_apps_unread), error = true)
            if (scan.running && mine) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.gutter, vertical = DriveMetrics.tight))
                MapStatus(stringResource(R.string.manage_map_scanning))
            } else if (!hasAccess) MapStatus(stringResource(R.string.manage_map_data_no_access), error = true)
            else if (!model.dataScanned) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { MapStatus(stringResource(R.string.manage_map_data_unscanned, label), error = true) }
                Pill(stringResource(R.string.manage_map_scan), startScan, modifier = Modifier.padding(end = DriveMetrics.gutter).testTag(DriveTags.MAP_SCAN), filled = true)
            }
            if (model.overlap > 0) MapStatus(stringResource(R.string.manage_map_overlap, FileOps.humanBytes(model.overlap), FileOps.humanBytes(model.root.bytes)))
        }
    }
    Hairline()
}

@Composable
private fun MapStatus(text: String, error: Boolean = false) =
    KitStoreCaption(text, Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.tight).testTag(DriveTags.MAP_STATUS),
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)

/** The node's name, from the string table (Local Data's groups and kinds use the subpage's own labels). */
@Composable
internal fun mapLabel(n: MapNode): String = when (n.kind) {
    MapKind.ROOT -> stringResource(R.string.manage_map_all)
    MapKind.APPS -> stringResource(R.string.manage_map_apps)
    MapKind.DATA -> stringResource(R.string.manage_map_data)
    MapKind.SYSTEM -> stringResource(R.string.manage_map_system)
    MapKind.FREE -> stringResource(R.string.manage_map_free)
    MapKind.APPS_PART -> stringResource(when (n.part) { AppPart.APP -> R.string.manage_map_part_app; AppPart.DATA -> R.string.manage_map_part_data; else -> R.string.manage_map_part_cache })
    MapKind.APPS_GROUP -> stringResource(if (n.appGroup == AppGroup.CLOUD) R.string.manage_map_cloud else R.string.manage_map_phone)
    MapKind.DATA_GROUP -> n.group?.let { groupLabel(it) }.orEmpty()
    MapKind.DATA_KIND -> n.dataKind?.let { kindLabel(it) }.orEmpty()
}

/** The block's colour: a palette role (colors.xml map_*), a child of a coloured block takes that colour in lighter steps by its rank. */
@Composable
internal fun mapColor(n: MapNode, siblings: List<MapNode>): Color {
    val base = when (n.kind) {
        MapKind.ROOT, MapKind.APPS, MapKind.APPS_PART, MapKind.APPS_GROUP -> colorResource(R.color.map_apps)
        MapKind.DATA -> colorResource(R.color.map_data)
        MapKind.SYSTEM -> colorResource(R.color.map_system)
        MapKind.FREE -> colorResource(R.color.map_free)
        MapKind.DATA_GROUP, MapKind.DATA_KIND -> colorResource(when (n.group) {
            DataGroup.MEDIA -> R.color.map_media; DataGroup.OFFICE -> R.color.map_office; DataGroup.STRUCTURE -> R.color.map_structure
            DataGroup.BINS -> R.color.map_bins; DataGroup.TMP -> R.color.map_tmp; DataGroup.BIN -> R.color.map_bin; else -> R.color.map_others
        })
    }
    val stepped = n.kind == MapKind.APPS_PART || n.kind == MapKind.APPS_GROUP || n.kind == MapKind.DATA_KIND
    val rank = if (stepped) siblings.indexOfFirst { it.id == n.id }.coerceAtLeast(0) else 0
    return base.copy(alpha = (1f - rank * SHADE_STEP).coerceAtLeast(SHADE_FLOOR))
}

private const val SHADE_STEP = 0.18f
private const val SHADE_FLOOR = 0.4f

/**
 * The map itself: crumbs (whole map > ... > shown block) with Up and Open, the squarified blocks of the shown node with each
 * block's own children drawn inside it, and the legend (every child and grandchild, zero ones included, with size and
 * percent of the shown block). [status] draws the lines under the crumbs (what the numbers are and what is missing).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StorageMapView(model: StorageMapModel, onOpen: (page: String, filter: DataFilter?) -> Unit, status: @Composable () -> Unit = {}) {
    val nav = remember { MapNav(model.root) }
    var path by remember { mutableStateOf(nav.path) }
    LaunchedEffect(model.root) { nav.rebase(model.root); path = nav.path }
    val current = path.last()
    val act: (MapTap) -> Unit = { t -> path = nav.path; if (t is MapTap.Open) onOpen(t.page, t.filter) }
    val tap: (MapNode) -> Unit = { n -> act(nav.tap(n)) }
    // A block drawn inside another zooms one level: into its parent (the block that holds it).
    val tapNested: (MapNode, MapNode) -> Unit = { parent, _ -> act(nav.tap(parent)) }
    // A legend row of a grandchild: into its parent, then the same as a tap on it there (in, or its page).
    val tapLegendNested: (MapNode, MapNode) -> Unit = { parent, n -> if (parent.drawn.isNotEmpty()) { nav.tap(parent); act(nav.tap(n)) } else act(nav.open(n)) }
    val longPress: (MapNode) -> Unit = { n -> act(nav.open(n)) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = DriveMetrics.gutter), horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gap), verticalAlignment = Alignment.CenterVertically) {
            path.forEachIndexed { i, n -> Pill(mapLabel(n), { nav.upTo(i); path = nav.path }, modifier = Modifier.testTag(DriveTags.mapCrumb(i)), filled = i == path.size - 1) }
            if (path.size > 1) Pill(stringResource(R.string.manage_map_up), { nav.up(); path = nav.path }, modifier = Modifier.testTag(DriveTags.MAP_UP))
            if (current.page != null) Pill(stringResource(R.string.manage_map_open, mapLabel(current)), { act(nav.open()) }, modifier = Modifier.testTag(DriveTags.MAP_OPEN), filled = true)
        }
        status()
        KitStoreCaption(stringResource(R.string.manage_map_label_line, mapLabel(current), FileOps.humanBytes(current.bytes), StorageMap.percent(current.bytes, model.root.bytes)),
            Modifier.padding(horizontal = DriveMetrics.sectionInset), color = MaterialTheme.colorScheme.onSurface)
        val ink = colorResource(R.color.map_ink)
        val outline = MaterialTheme.colorScheme.background
        BoxWithConstraints(Modifier.fillMaxWidth().height(DriveMetrics.treemapHeight).padding(horizontal = DriveMetrics.gutter, vertical = DriveMetrics.gap)) {
            val w = maxWidth.value.toDouble(); val h = maxHeight.value.toDouble()
            val cells = remember(current, w, h) { Squarify.cells(current, MapRect(0.0, 0.0, w, h), DriveMetrics.treemapHeader.value.toDouble(), DriveMetrics.treemapInset.value.toDouble()) }
            val tops = current.drawn
            for (c in cells) {
                val parent = if (c.depth == 0) current else tops.firstOrNull { p -> p.children.any { it.id == c.node.id } } ?: current
                val fill = mapColor(c.node, parent.drawn)
                val free = c.node.kind == MapKind.FREE
                val label = mapLabel(c.node)
                val size = FileOps.humanBytes(c.node.bytes)
                val pct = StorageMap.percent(c.node.bytes, current.bytes)
                val a11y = stringResource(R.string.manage_map_block, label, size, pct)
                Box(
                    Modifier.offset(c.rect.x.toFloat().dp, c.rect.y.toFloat().dp).size(c.rect.w.toFloat().dp, c.rect.h.toFloat().dp)
                        .background(fill).border(DriveMetrics.hairline, outline)
                        .combinedClickable(onClick = { if (c.depth == 0) tap(c.node) else tapNested(parent, c.node) }, onLongClick = { longPress(c.node) })
                        .semantics { contentDescription = a11y }
                        .testTag(DriveTags.mapCell(c.node.id)),
                ) {
                    val roomy = c.rect.w >= DriveMetrics.treemapLabelW.value && c.rect.h >= DriveMetrics.treemapLabelH.value
                    val headed = c.depth == 0 && c.node.drawn.isNotEmpty()
                    val color = if (free) MaterialTheme.colorScheme.onSurface else ink
                    if (headed && c.rect.w >= DriveMetrics.treemapLabelW.value) Text(stringResource(R.string.manage_map_label_line, label, size, pct), Modifier.padding(horizontal = DriveMetrics.gap), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else if (!headed && roomy) Column(Modifier.padding(DriveMetrics.gap)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.manage_map_size_pct, size, pct), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        KitStoreCaption(stringResource(R.string.manage_map_hint), Modifier.padding(horizontal = DriveMetrics.sectionInset), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.manage_map_legend), Modifier.padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.gap), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val kids = current.children.sortedByDescending { it.bytes }
        for (k in kids) {
            LegendRow(k, mapColor(k, current.drawn), current.bytes, nested = false) { tap(k) }
            for (g in k.children.sortedByDescending { it.bytes }) LegendRow(g, mapColor(g, k.drawn), current.bytes, nested = true) { tapLegendNested(k, g) }
        }
    }
}

@Composable
private fun LegendRow(n: MapNode, color: Color, whole: Long, nested: Boolean, onTap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = DriveMetrics.tapSmall).clickable(onClick = onTap)
            .padding(start = DriveMetrics.sectionInset + if (nested) DriveMetrics.treeIndent else DriveMetrics.none, end = DriveMetrics.sectionInset)
            .testTag(DriveTags.mapLegend(n.id)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(DriveMetrics.treemapSwatch).background(color).border(DriveMetrics.hairline, MaterialTheme.colorScheme.outline))
        Spacer(Modifier.width(DriveMetrics.pad))
        Text(mapLabel(n), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = if (nested) null else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(FileOps.humanBytes(n.bytes), Modifier.width(DriveMetrics.tableCell), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, textAlign = TextAlign.End)
        Text(StorageMap.percent(n.bytes, whole), Modifier.width(DriveMetrics.tableCell), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, textAlign = TextAlign.End)
    }
}
