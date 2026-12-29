package com.diegonmarcos.clouddrive.manage

import com.diegonmarcos.superapp.uikit.Squarify
import com.diegonmarcos.superapp.uikit.MapRect
import com.diegonmarcos.clouddrive.Declarations
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2062 the storage map: areas are proportional to bytes, every node's size is the sum of its children and the outer one is
 * the volume total, the numbers are the tables' own (Local Apps totals, Local Data scan, the Emulated row), and the
 * drill-down goes in on a block with content and opens the matching subpage on one without. Each property is a checker
 * that returns its errors; the real code gives none, and each checker is run against planted defects (mutants) that it
 * must catch, so a checker that passes everything cannot pass here.
 */
class StorageMap2062Test {
    private val gb = 1L shl 30

    private fun app(pkg: String, fleet: Boolean, app: Long, data: Long, cache: Long) =
        AppRow(pkg, pkg, false, app, data, cache, null, null, "1.0", if (fleet) "☁" else null, null)

    private val rows = listOf(
        app("cld.a", true, 2 * gb, 1 * gb, gb / 2), app("cld.b", true, gb / 4, gb / 8, gb / 16),
        app("com.x", false, 3 * gb, 4 * gb, gb), app("com.y", false, gb / 2, gb / 2, 0),
    )
    private val apps = LocalAppsApi.aggregate(rows)
    private val items = listOf(
        DataScanner.Item("/s/DCIM/a.jpg", 3 * gb, DataKind.PICTURES, "/s"), DataScanner.Item("/s/Movies/b.mp4", 5 * gb, DataKind.VIDEOS, "/s"),
        DataScanner.Item("/s/Download/c.pdf", gb / 3, DataKind.PDF, "/s"), DataScanner.Item("/s/Download/d.zip", gb, DataKind.ARCHIVES, "/s"),
        DataScanner.Item("/s/x/e.bin", gb / 5, DataKind.OTHERS, "/s"),
    )
    private val volume = VolumeUsage("emulated", "Emulated", "smartphone", false, used = 80 * gb, free = 48 * gb, total = 128 * gb)

    // ── checkers ─────────────────────────────────────────────────────────────

    /** Areas proportional to values, inside the bounds, covering them, no two overlapping. */
    private fun layoutErrors(layout: (List<Double>, MapRect) -> List<MapRect>): List<String> {
        val err = ArrayList<String>()
        val rnd = java.util.Random(2062)
        val cases = listOf(listOf(6.0, 6.0, 4.0, 3.0, 2.0, 2.0, 1.0), listOf(1.0), listOf(50.0, 1.0), listOf(5.0, 5.0, 5.0, 5.0)) +
            (1..40).map { (1..(1 + rnd.nextInt(12))).map { 0.5 + rnd.nextDouble() * 100 }.sortedDescending() }
        for ((ci, v) in cases.withIndex()) for (b in listOf(MapRect(0.0, 0.0, 360.0, 240.0), MapRect(10.0, 20.0, 120.0, 400.0))) {
            val rs = layout(v, b)
            if (rs.size != v.size) { err += "case $ci: ${rs.size} rects for ${v.size} values"; continue }
            val sum = v.sum()
            rs.forEachIndexed { i, r ->
                val want = v[i] / sum * b.area
                if (abs(r.area - want) > 1e-6 * b.area) err += "case $ci #$i: area ${r.area} != $want"
                if (r.x < b.x - 1e-6 || r.y < b.y - 1e-6 || r.x + r.w > b.x + b.w + 1e-6 || r.y + r.h > b.y + b.h + 1e-6) err += "case $ci #$i: outside the bounds"
            }
            if (abs(rs.sumOf { it.area } - b.area) > 1e-6 * b.area) err += "case $ci: the blocks do not cover the map"
            for (i in rs.indices) for (j in i + 1 until rs.size) {
                val a = rs[i]; val c = rs[j]
                val ox = minOf(a.x + a.w, c.x + c.w) - maxOf(a.x, c.x); val oy = minOf(a.y + a.h, c.y + c.h) - maxOf(a.y, c.y)
                if (ox > 1e-6 && oy > 1e-6) err += "case $ci: #$i and #$j overlap"
            }
        }
        return err
    }

    /** Every node is the sum of its children; the root is the volume total; the parts are the tables' numbers. */
    private fun sumErrors(build: (VolumeUsage?, Map<AppGroup, AppTotals>?, List<DataScanner.Item>?) -> StorageMapModel): List<String> {
        val err = ArrayList<String>()
        val m = build(volume, apps, items)
        fun walk(n: MapNode) {
            if (n.children.isNotEmpty() && n.children.sumOf { it.bytes } != n.bytes) err += "${n.id}: ${n.bytes} != sum of children ${n.children.sumOf { it.bytes }}"
            n.children.forEach { walk(it) }
        }
        walk(m.root)
        if (m.root.bytes != volume.total) err += "root ${m.root.bytes} != volume total ${volume.total}"
        fun find(n: MapNode, id: String): MapNode? {
            if (n.id == id) return n
            for (c in n.children) find(c, id)?.let { return it }
            return null
        }
        fun node(id: String): MapNode? = find(m.root, id)
        val t = LocalAppsApi.totals(rows)
        if (node("apps")?.bytes != t.totalBytes) err += "apps ${node("apps")?.bytes} != Local Apps Total ${t.totalBytes}"
        if (node("apps.APP")?.bytes != t.appBytes) err += "apps.APP != Local Apps App column"
        if (node("apps.DATA")?.bytes != t.dataBytes) err += "apps.DATA != Local Apps Data column"
        if (node("apps.CACHE")?.bytes != t.cacheBytes) err += "apps.CACHE != Local Apps Cache column"
        if (node("apps.APP.CLOUD")?.bytes != apps.getValue(AppGroup.CLOUD).appBytes) err += "apps.APP.CLOUD != Cloud Apps App"
        if (node("data")?.bytes != DataScanner.filtered(items, DataFilter.DEFAULT).sumOf { it.size }) err += "data != Local Data under All"
        for (k in DataKind.entries) if (node("data.${k.group.name}.${k.name}")?.bytes != DataScanner.filtered(items, DataFilter(setOf(k))).sumOf { it.size }) err += "data kind $k != Local Data filtered to it"
        if (node("free")?.bytes != volume.free) err += "free ${node("free")?.bytes} != ${volume.free}"
        if (node("system")?.bytes != volume.used!! - t.totalBytes - items.sumOf { it.size }) err += "system is not used - apps - data"
        // overlap: apps + data larger than used; the root is then apps + data + free and the excess is reported
        val tight = volume.copy(used = 10 * gb, free = 118 * gb)
        val o = build(tight, apps, items)
        val counted = t.totalBytes + items.sumOf { it.size }
        if (o.root.bytes != counted + 118 * gb) err += "overlap root ${o.root.bytes} != apps + data + free"
        if (o.overlap != counted - 10 * gb) err += "overlap ${o.overlap} != ${counted - 10 * gb}"
        if (o.root.children.sumOf { it.bytes } != o.root.bytes) err += "overlap root is not the sum of its blocks"
        // nothing read yet: zeros, flagged, never a missing block, still summing
        val none = build(volume, null, null)
        if (none.appsRead || none.dataScanned) err += "unread sources reported as read"
        if (none.root.bytes != volume.total || none.root.children.map { it.id } != listOf("apps", "data", "system", "free")) err += "unread map lost a block or its total"
        return err
    }

    /** In on a block with content, out with up, the subpage (and Local Data's filter) on one without, nothing for Free. */
    private fun drillErrors(nav: (MapNode) -> MapNavLike): List<String> {
        val err = ArrayList<String>()
        val m = StorageMap.build(volume, apps, items)
        val n = nav(m.root)
        val appsNode = m.root.children.first { it.id == "apps" }
        val t1 = n.tap(appsNode)
        if (t1 !is MapTap.Drill || n.current().id != "apps") err += "tap Local Apps did not go in: $t1"
        if (n.open() != MapTap.Open(Declarations.PAGE_LOCAL_APPS, null)) err += "Open on Local Apps does not open Local Apps"
        val part = n.current().children.first { it.id == "apps.DATA" }
        n.tap(part)
        if (n.current().id != "apps.DATA") err += "tap App data did not go in"
        val leaf = n.current().children.first { it.bytes > 0 }
        val t2 = n.tap(leaf)
        if (t2 != MapTap.Open(Declarations.PAGE_LOCAL_APPS, null)) err += "tap on an app leaf did not open Local Apps: $t2"
        if (n.current().id != "apps.DATA") err += "a leaf tap moved the drill path"
        if (!n.up() || n.current().id != "apps") err += "up did not go back to Local Apps"
        n.upTo(0)
        if (n.current().id != "root") err += "crumb 0 is not the whole map"
        val data = m.root.children.first { it.id == "data" }
        n.tap(data); val media = n.current().children.first { it.id == "data.MEDIA" }; n.tap(media)
        if (n.current().id != "data.MEDIA") err += "tap Media did not go in"
        if (n.open() != MapTap.Open(Declarations.PAGE_LOCAL_DATA, DataFilter(DataKind.inGroup(DataGroup.MEDIA).toSet()))) err += "Open on Media is not Local Data filtered to Media"
        val vid = n.current().children.first { it.id == "data.MEDIA.VIDEOS" }
        if (n.tap(vid) != MapTap.Open(Declarations.PAGE_LOCAL_DATA, DataFilter(setOf(DataKind.VIDEOS)))) err += "tap Videos is not Local Data filtered to Videos"
        n.upTo(0)
        if (n.tap(m.root.children.first { it.id == "free" }) != MapTap.None || n.current().id != "root") err += "Free opened or drilled"
        // a refresh keeps the path by id
        n.tap(data); n.rebase(StorageMap.build(volume, apps, items + DataScanner.Item("/s/z.png", gb, DataKind.PICTURES, "/s")).root)
        if (n.current().id != "data") err += "a refresh lost the drill path"
        return err
    }

    /** The view drives MapNav through these; a mutant overrides one. */
    private open class MapNavLike(root: MapNode) {
        val real = MapNav(root)
        open fun tap(n: MapNode): MapTap = real.tap(n)
        open fun open(): MapTap = real.open()
        open fun up(): Boolean = real.up()
        open fun upTo(i: Int) = real.upTo(i)
        open fun rebase(r: MapNode) = real.rebase(r)
        fun current(): MapNode = real.current
    }

    // ── the real code passes ─────────────────────────────────────────────────

    @Test fun areasAreProportional() = assertEquals(emptyList<String>(), layoutErrors(Squarify::layout))

    @Test fun sumsEqualTheTotalAndTheTablesNumbers() = assertEquals(emptyList<String>(), sumErrors(StorageMap::build))

    @Test fun drillDownGoesInAndOpensTheSubpage() = assertEquals(emptyList<String>(), drillErrors { MapNavLike(it) })

    @Test fun nestedCellsAreProportionalInsideTheirParent() {
        val m = StorageMap.build(volume, apps, items)
        val cells = Squarify.cells(m.root, MapRect(0.0, 0.0, 360.0, 240.0), 16.0, 3.0)
        val tops = cells.filter { it.depth == 0 }
        assertEquals(m.root.drawn.map { it.id }, tops.map { it.node.id })
        for (t in tops) {
            val kids = cells.filter { it.depth == 1 && t.node.children.any { k -> k.id == it.node.id } }
            if (kids.isEmpty()) continue
            val inner = (t.rect.w - 6.0) * (t.rect.h - 16.0 - 3.0)
            for (k in kids) assertEquals(k.node.id, k.node.bytes.toDouble() / t.node.bytes * inner, k.rect.area, 1e-6 * inner)
        }
        assertTrue("Local Data's groups are drawn inside it", cells.any { it.depth == 1 && it.node.id == "data.MEDIA" })
    }

    @Test fun percentLabels() {
        assertEquals("25.0%", StorageMap.percent(1, 4))
        assertEquals("0.0%", StorageMap.percent(0, 0))
        assertEquals("33.3%", StorageMap.percent(1, 3))
    }

    // ── the mutants are caught ───────────────────────────────────────────────

    /** A checker that reports errors, or one that cannot even walk the mutant's result (it throws), has caught the defect. */
    private fun caught(check: () -> List<String>): Boolean = runCatching { check() }.fold({ it.isNotEmpty() }, { true })

    @Test fun layoutMutantsAreCaught() {
        val mutants = mapOf<String, (List<Double>, MapRect) -> List<MapRect>>(
            "equal areas" to { v, b -> Squarify.layout(v.map { 1.0 }, b) },
            "square-root areas" to { v, b -> Squarify.layout(v.map { Math.sqrt(it) }, b) },
            "last value dropped" to { v, b -> Squarify.layout(v.dropLast(1), b) },
            "all in one strip ignoring order" to { v, b -> val s = v.sum(); var x = b.x; v.map { val w = b.w * it / s; MapRect(x, b.y, w, b.h).also { x += w * 0.9 } } },
            "spills out of the bounds" to { v, b -> Squarify.layout(v, MapRect(b.x, b.y, b.w * 1.1, b.h)) },
        )
        for ((name, m) in mutants) assertTrue("planted defect survived: $name", caught { layoutErrors(m) })
    }

    @Test fun sumMutantsAreCaught() {
        val mutants = mapOf<String, (VolumeUsage?, Map<AppGroup, AppTotals>?, List<DataScanner.Item>?) -> StorageMapModel>(
            "free dropped" to { v, a, d -> StorageMap.build(v!!.copy(free = 0L, used = v.total), a, d) },
            "cache counted as part of data twice" to { v, a, d -> StorageMap.build(v, a?.mapValues { (_, t) -> t.copy(dataBytes = t.dataBytes + t.cacheBytes) }, d) },
            "one data kind missed" to { v, a, d -> StorageMap.build(v, a, d?.filter { it.kind != DataKind.PDF }) },
            "Cloud Apps left out" to { v, a, d -> StorageMap.build(v, a?.filterKeys { it != AppGroup.CLOUD }, d) },
            "root not the sum" to { v, a, d -> StorageMap.build(v, a, d).let { it.copy(root = it.root.copy(bytes = it.root.bytes + 1)) } },
            "a child not the sum" to { v, a, d -> StorageMap.build(v, a, d).let { m -> m.copy(root = m.root.copy(children = m.root.children.map { if (it.id == "data") it.copy(bytes = it.bytes / 2) else it })) } },
            "overlap hidden" to { v, a, d -> StorageMap.build(v, a, d).copy(overlap = 0) },
        )
        for ((name, m) in mutants) assertTrue("planted defect survived: $name", caught { sumErrors(m) })
    }

    @Test fun drillMutantsAreCaught() {
        val mutants = mapOf<String, (MapNode) -> MapNavLike>(
            "tap opens instead of going in" to { r -> object : MapNavLike(r) { override fun tap(n: MapNode) = real.open(n) } },
            "tap never opens" to { r -> object : MapNavLike(r) { override fun tap(n: MapNode) = real.tap(n).let { if (it is MapTap.Open) MapTap.None else it } } },
            "Open drops the Local Data filter" to { r -> object : MapNavLike(r) { override fun open() = real.open().let { if (it is MapTap.Open) it.copy(filter = null) else it } } },
            "up is a no-op" to { r -> object : MapNavLike(r) { override fun up() = true } },
            "crumbs go nowhere" to { r -> object : MapNavLike(r) { override fun upTo(i: Int) {} } },
            "refresh resets the path" to { r -> object : MapNavLike(r) { override fun rebase(r2: MapNode) { real.upTo(0); real.rebase(r2) } } },
        )
        for ((name, m) in mutants) assertTrue("planted defect survived: $name", caught { drillErrors(m) })
    }

    // ── wiring: the map is at the very bottom of Overview and reads the tables' sources ──────────────────────────

    private fun src(rel: String) = File(System.getProperty("user.dir")).let { if (File(it, "app").isDirectory) File(it, "app") else it }
        .resolve("src/main/java/com/diegonmarcos/clouddrive/$rel").readText()

    private fun wiringErrors(overview: String, view: String, manage: String): List<String> {
        val err = ArrayList<String>()
        val body = overview.substringAfter("LazyColumn(Modifier.fillMaxSize().testTag(DriveTags.OVERVIEW))", "")
        val lastItem = Regex("""\bitems?\s*\(""").findAll(body).lastOrNull()?.let { body.substring(it.range.first) }.orEmpty()
        if (!lastItem.startsWith("item(key = \"storage_map\") { StorageMapSection(local, prefs, onOpenPage, pageScope) }")) err += "the map is not the last item of Overview, or does not get the LOCAL list"
        if ("LocalAppsApi.state.collectAsState()" !in view) err += "the map does not read the Local Apps aggregate"
        if ("DataScanController.get(ctx)" !in view || "scan.items" !in view) err += "the map does not read the Local Data scan"
        if ("StorageMap.build(volume, apps, items)" !in view) err += "the map builds from something else"
        if ("prefs?.setDataFilter(filter.encode())" !in view) err += "opening Local Data does not carry the filter"
        if ("OverviewPage(storage, prefs) { current = it }" !in manage) err += "Open does not switch the Manage page"
        return err
    }

    @Test fun theMapIsWiredAtTheBottomToTheTablesSources() {
        val o = src("manage/OverviewPage.kt"); val v = src("manage/StorageMapView.kt"); val m = src("manage/ManageScreen.kt")
        assertEquals(emptyList<String>(), wiringErrors(o, v, m))
        val mutants = listOf(
            Triple("moved above DATA", o.replace("        item { SectionHeader(stringResource(R.string.manage_overview_map)) }\n        item(key = \"storage_map\") { StorageMapSection(local, prefs, onOpenPage, pageScope) }\n", "").replace("        if (decl.dataStrips.isNotEmpty()) {", "        item(key = \"storage_map\") { StorageMapSection(local, prefs, onOpenPage, pageScope) }\n        if (decl.dataStrips.isNotEmpty()) {"), v),
            Triple("own volume list", o.replace("StorageMapSection(local, prefs", "StorageMapSection(null, prefs"), v),
            Triple("apps from elsewhere", o, v.replace("LocalAppsApi.state.collectAsState()", "remember { mutableStateOf(null) }")),
            Triple("filter not carried", o, v.replace("prefs?.setDataFilter(filter.encode())", "Unit")),
        )
        for ((name, oo, vv) in mutants) {
            assertTrue("mutation did not apply: $name", oo != o || vv != v)
            assertTrue("planted defect survived: $name", wiringErrors(oo, vv, m).isNotEmpty())
        }
        assertTrue("planted defect survived: Open ignored", wiringErrors(o, v, m.replace("OverviewPage(storage, prefs) { current = it }", "OverviewPage(storage)")).isNotEmpty())
    }
}
