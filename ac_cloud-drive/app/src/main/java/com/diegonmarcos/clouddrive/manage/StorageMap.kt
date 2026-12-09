package com.diegonmarcos.clouddrive.manage

import com.diegonmarcos.clouddrive.Declarations
import kotlin.math.max
import kotlin.math.min

/**
 * #2062 Manage > Overview > STORAGE MAP, the pure half: a squarified treemap of the phone's internal storage. The outer
 * rectangle is the whole volume; inside it Local Apps, Local Data, System and other, and Free; inside Local Apps its parts
 * (App binaries, Data, Cache, then Cloud Apps / Phone Apps), inside Local Data its groups and kinds (the subpage's own
 * DataGroup / DataKind). The numbers are the ones the existing tables show, from the same sources and nothing else:
 * the Emulated row of Overview > LOCAL ([VolumeUsage]), the Local Apps aggregate ([LocalAppsApi], the table's Total
 * rows) and the Local Data scan ([DataScanController] items, the table under the "All" filter). Every node's size is
 * the sum of its children, so the outer rectangle always equals what it is made of.
 */
enum class MapKind { ROOT, APPS, APPS_PART, APPS_GROUP, DATA, DATA_GROUP, DATA_KIND, SYSTEM, FREE }

/** Local Apps' three size columns, the parts of an app's footprint (bin = the APK and its code). */
enum class AppPart { APP, DATA, CACHE }

data class MapNode(
    val id: String,
    val kind: MapKind,
    val bytes: Long,
    val children: List<MapNode> = emptyList(),
    val part: AppPart? = null,
    val appGroup: AppGroup? = null,
    val group: DataGroup? = null,
    val dataKind: DataKind? = null,
) {
    /** The Manage subpage this rectangle stands for (null: System and other, Free and the whole map have none). */
    val page: String? get() = when (kind) {
        MapKind.APPS, MapKind.APPS_PART, MapKind.APPS_GROUP -> Declarations.PAGE_LOCAL_APPS
        MapKind.DATA, MapKind.DATA_GROUP, MapKind.DATA_KIND -> Declarations.PAGE_LOCAL_DATA
        else -> null
    }

    /** The Local Data filter that shows exactly this rectangle's files (null outside Local Data). */
    val dataFilter: DataFilter? get() = when (kind) {
        MapKind.DATA -> DataFilter.DEFAULT
        MapKind.DATA_GROUP -> group?.let { DataFilter(DataKind.inGroup(it).toSet()) }
        MapKind.DATA_KIND -> dataKind?.let { DataFilter(setOf(it)) }
        else -> null
    }

    /** Children that take area, largest first (the order squarify wants). */
    val drawn: List<MapNode> get() = children.filter { it.bytes > 0 }.sortedByDescending { it.bytes }
}

/** What the map knows besides the tree: what is missing and why (shown as status lines under the map, never hidden). */
data class StorageMapModel(
    val root: MapNode,
    /** The volume's own total (null: unreadable), and the bytes counted twice when apps + data exceed the used space. */
    val volumeTotal: Long?,
    val overlap: Long,
    val appsRead: Boolean,
    val dataScanned: Boolean,
)

object StorageMap {
    /**
     * The tree. [volume] = the Emulated row of Overview > LOCAL; [apps] = [LocalAppsApi]'s aggregate (null: Local Apps never
     * read); [data] = the Local Data scan of that same volume (null: not scanned). System and other = used - apps - data; when
     * apps + data exceed the used space (a file counted by both), it is 0 and the outer rectangle is apps + data + free, with
     * the excess reported as [StorageMapModel.overlap].
     */
    fun build(volume: VolumeUsage?, apps: Map<AppGroup, AppTotals>?, data: List<DataScanner.Item>?): StorageMapModel {
        val appsNode = appsNode(apps)
        val dataNode = dataNode(data)
        val readable = volume?.takeIf { it.unavailable == null && (it.total ?: 0L) > 0L }
        val total = readable?.total
        val free = if (readable == null || total == null) 0L else (readable.free ?: (total - (readable.used ?: total))).coerceIn(0L, total)
        val used = if (total == null) 0L else total - free
        val counted = appsNode.bytes + dataNode.bytes
        val system = (used - counted).coerceAtLeast(0L)
        val overlap = if (total == null) 0L else (counted - used).coerceAtLeast(0L)
        val top = listOf(appsNode, dataNode, MapNode("system", MapKind.SYSTEM, system), MapNode("free", MapKind.FREE, free))
        return StorageMapModel(MapNode("root", MapKind.ROOT, top.sumOf { it.bytes }, top), total, overlap, apps != null, data != null)
    }

    private fun appsNode(apps: Map<AppGroup, AppTotals>?): MapNode {
        val groups = AppGroup.entries.map { g -> g to (apps?.get(g) ?: AppTotals(0, 0, 0, 0, 0, 0)) }
        fun bytesOf(t: AppTotals, p: AppPart) = when (p) { AppPart.APP -> t.appBytes; AppPart.DATA -> t.dataBytes; AppPart.CACHE -> t.cacheBytes }
        val parts = AppPart.entries.map { p ->
            val kids = groups.map { (g, t) -> MapNode("apps.${p.name}.${g.name}", MapKind.APPS_GROUP, bytesOf(t, p), part = p, appGroup = g) }
            MapNode("apps.${p.name}", MapKind.APPS_PART, kids.sumOf { it.bytes }, kids, part = p)
        }
        return MapNode("apps", MapKind.APPS, parts.sumOf { it.bytes }, parts)
    }

    private fun dataNode(items: List<DataScanner.Item>?): MapNode {
        val byKind = items.orEmpty().groupBy { it.kind }.mapValues { (_, v) -> v.sumOf { it.size } }
        val groups = DataGroup.entries.map { g ->
            val kids = DataKind.inGroup(g).map { k -> MapNode("data.${g.name}.${k.name}", MapKind.DATA_KIND, byKind[k] ?: 0L, group = g, dataKind = k) }
            MapNode("data.${g.name}", MapKind.DATA_GROUP, kids.sumOf { it.bytes }, kids, group = g)
        }
        return MapNode("data", MapKind.DATA, groups.sumOf { it.bytes }, groups)
    }

    /** [part] as a percent of [whole], one decimal ("12.3%"); 0 of 0 is 0%. */
    fun percent(part: Long, whole: Long): String = String.format(java.util.Locale.ROOT, "%.1f%%", if (whole <= 0) 0.0 else part * 100.0 / whole)
}

/** One rectangle, in any unit (the view uses dp). */
data class MapRect(val x: Double, val y: Double, val w: Double, val h: Double) {
    val area: Double get() = w * h
}

/** One drawn rectangle: [depth] 0 = a child of the shown node, 1 = a grandchild drawn inside it. */
data class MapCell(val node: MapNode, val rect: MapRect, val depth: Int)

object Squarify {
    /**
     * Bruls, Huizing and van Wijk's squarified layout of [values] (positive, best sorted largest first) in [bounds]: each
     * rectangle's area is its value's share of the bounds' area, rows are added while the worst aspect ratio improves.
     * Returns one rectangle per value, in the same order.
     */
    fun layout(values: List<Double>, bounds: MapRect): List<MapRect> {
        val total = values.sum()
        if (values.isEmpty() || total <= 0.0 || bounds.area <= 0.0) return values.map { MapRect(bounds.x, bounds.y, 0.0, 0.0) }
        val scale = bounds.area / total
        val areas = values.map { it * scale }
        val out = ArrayList<MapRect>(values.size)
        var r = bounds
        var i = 0
        while (i < areas.size) {
            val side = min(r.w, r.h)
            var j = i + 1
            while (j < areas.size && worst(areas.subList(i, j + 1), side) <= worst(areas.subList(i, j), side)) j++
            val row = areas.subList(i, j)
            val sum = row.sum()
            if (j == areas.size) {
                // the last row takes what is left exactly, so rounding never leaves a sliver or spills out
                if (r.w >= r.h) { var y = r.y; row.forEachIndexed { k, a -> val h = if (k == row.size - 1) r.y + r.h - y else a / sum * r.h; out += MapRect(r.x, y, r.w, h.coerceAtLeast(0.0)); y += h } }
                else { var x = r.x; row.forEachIndexed { k, a -> val w = if (k == row.size - 1) r.x + r.w - x else a / sum * r.w; out += MapRect(x, r.y, w.coerceAtLeast(0.0), r.h); x += w } }
            } else if (r.w >= r.h) {
                val colW = sum / r.h
                var y = r.y
                row.forEach { a -> val h = a / colW; out += MapRect(r.x, y, colW, h); y += h }
                r = MapRect(r.x + colW, r.y, max(0.0, r.w - colW), r.h)
            } else {
                val rowH = sum / r.w
                var x = r.x
                row.forEach { a -> val w = a / rowH; out += MapRect(x, r.y, w, rowH); x += w }
                r = MapRect(r.x, r.y + rowH, r.w, max(0.0, r.h - rowH))
            }
            i = j
        }
        return out
    }

    /** The worst aspect ratio of [row] laid along a side of length [side]. */
    fun worst(row: List<Double>, side: Double): Double {
        val s = row.sum(); if (s <= 0.0 || side <= 0.0) return Double.MAX_VALUE
        val hi = row.max(); val lo = row.min(); if (lo <= 0.0) return Double.MAX_VALUE
        return max(side * side * hi / (s * s), s * s / (side * side * lo))
    }

    /**
     * The cells of [node] drawn in [bounds]: its children, and inside each child that has children of its own (and room
     * for them below a [header] strip and an [inset] border) those grandchildren.
     */
    fun cells(node: MapNode, bounds: MapRect, header: Double, inset: Double): List<MapCell> {
        val kids = node.drawn
        val out = ArrayList<MapCell>()
        layout(kids.map { it.bytes.toDouble() }, bounds).zip(kids).forEach { (r, c) ->
            out += MapCell(c, r, 0)
            val inner = MapRect(r.x + inset, r.y + header, r.w - 2 * inset, r.h - header - inset)
            val grand = c.drawn
            if (grand.isNotEmpty() && inner.w > 0 && inner.h > 0) layout(grand.map { it.bytes.toDouble() }, inner).zip(grand).forEach { (gr, g) -> out += MapCell(g, gr, 1) }
        }
        return out
    }
}

/** What a tap did: went one level in, asks to open a Manage subpage (with Local Data's filter), or nothing. */
sealed class MapTap {
    data class Drill(val node: MapNode) : MapTap()
    data class Open(val page: String, val filter: DataFilter?) : MapTap()
    object None : MapTap()
}

/**
 * The drill-down: [path] from the whole map to the node shown. Tapping a rectangle that has something inside goes into
 * it; tapping one with nothing inside opens its subpage (Local Apps, or Local Data filtered to that group / kind);
 * System and other and Free have no page. [open] opens the shown node's subpage (the Open pill and a long press).
 */
class MapNav(root: MapNode) {
    var path: List<MapNode> = listOf(root); private set
    val current: MapNode get() = path.last()

    fun tap(n: MapNode): MapTap = when {
        n.drawn.isNotEmpty() -> { path = path + n; MapTap.Drill(n) }
        else -> open(n)
    }

    fun open(n: MapNode = current): MapTap = n.page?.let { MapTap.Open(it, n.dataFilter) } ?: MapTap.None

    fun up(): Boolean = if (path.size > 1) { path = path.dropLast(1); true } else false

    /** Back to crumb [index] of [path] (0 = the whole map). */
    fun upTo(index: Int) { if (index in path.indices) path = path.take(index + 1) }

    /** A new tree (a refresh): keep the same drill path by id as far as it still exists. */
    fun rebase(root: MapNode) {
        val out = mutableListOf(root)
        for (old in path.drop(1)) out.last().children.firstOrNull { it.id == old.id }?.let { out += it } ?: break
        path = out
    }
}
