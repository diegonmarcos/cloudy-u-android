package com.diegonmarcos.cloudme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #2038 Configs > Cache & Data, the lazy disk read.
 *
 * THE BUG IT REPLACES. The page drew nothing but "Measuring the device…" until ONE background block had finished everything: for each of the
 * 65 pages every file its manifest names was looked up twice (missing files, then sizes), each lookup opening and parsing a .meta file (the
 * measured pages name 31,807 files, so about 64,000 small reads, most of them of the same 2,422 shared files), then every app folder was
 * walked with three system calls a file, the page store was walked twice more and Android's storage service was asked. Nothing was shown
 * before the last of these returned, nothing was kept, and the whole block ran again on every opening of the tab and after every action,
 * while the fill job wrote into the same folders.
 *
 * NOW. The page draws at once from STATIC data (the declared size of every page from page-sizes.json, the policy). Each DYNAMIC value is a
 * [Cell]: read off the main thread, one after the other, shown as "reading…" until it arrives; a read that does not answer within the
 * declared time (ui.lnktree_cache.manager.scan_timeout_s) says so and the scan goes on, the late answer still fills in; a read that fails
 * says why and never blocks the others. The last result of every read is kept ([CacheScanStore]) and shown with its time on the next opening.
 * A meta file is parsed once for the whole pass ([LnktreeCacheStore.withMemo]).
 *
 * Generic on purpose (folders, storage numbers, export, the lazy scan): the same page becomes the shared tab of every app (#2031).
 */
data class Cell<T>(val value: T? = null, val at: Long = 0, val status: Status = Status.IDLE, val error: String = "", val since: Long = 0) {
    enum class Status { IDLE, READING, OK, ERROR, TIMEOUT }

    /** What the page says next to (or instead of) the value: empty when the value is the fresh answer. */
    fun note(now: Long): String {
        val last = if (value != null && at > 0) " (shown: the read of ${CacheScan.clockTime(at)})" else ""
        return when (status) {
            Status.OK -> ""
            Status.IDLE -> if (value != null) "last read ${CacheScan.clockTime(at)}" else "not read yet"
            Status.READING -> "reading…$last"
            Status.TIMEOUT -> "no answer after ${((now - since) / 1000).coerceAtLeast(1)} s, still reading$last"
            Status.ERROR -> "could not be read: $error$last"
        }
    }
}

/** The DYNAMIC side of the page: every call may be slow or throw. Called off the main thread only. */
interface CacheDisk {
    /** The pages the cache covers now (the declaration, read from the page files). */
    fun pages(): List<LnktreePage>
    fun row(p: LnktreePage, memo: LnktreeCacheStore.ScanMemo): CacheManagerModel.PageRow
    fun folderSpecs(): List<CacheManagerModel.FolderSpec>
    fun folder(spec: CacheManagerModel.FolderSpec, seen: MutableSet<Any>): CacheManagerModel.Bucket
    /** App, data (cache included) and cache bytes as Android counts them; null when the system gives none. */
    fun android(): Triple<Long, Long, Long>?
    fun store(): CacheScan.StoreTotals
    fun ledger(): Map<String, Long>
    /** #2038 the stores with a declared owner (the updater's APK downloads): their rule and their files. */
    fun stores(): List<CacheManagerModel.NamedStore> = emptyList()
}

class CacheScan(
    private val disk: CacheDisk, private val scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO, private val timeoutMs: Long = 10_000,
    private val clock: () -> Long = System::currentTimeMillis, private val keep: CacheScanStore? = null,
) {
    data class StoreTotals(val storeBytes: Long, val sharedBytes: Long, val free: Long)

    val rows = mutableStateMapOf<String, Cell<CacheManagerModel.PageRow>>()
    val folders = mutableStateMapOf<String, Cell<CacheManagerModel.Bucket>>()
    var folderSpecs by mutableStateOf<Cell<List<CacheManagerModel.FolderSpec>>>(Cell())
    var android by mutableStateOf<Cell<Triple<Long, Long, Long>>>(Cell())
    var store by mutableStateOf<Cell<StoreTotals>>(Cell())
    var ledger by mutableStateOf<Cell<Map<String, Long>>>(Cell())
    var stores by mutableStateOf<Cell<List<CacheManagerModel.NamedStore>>>(Cell())
    /** The pages being read: the static list first, the declared one once the disk said it. */
    var pages by mutableStateOf<List<LnktreePage>>(emptyList())
    var running by mutableStateOf(false)
        private set
    /** How many full passes have finished (the page and the tests read it). */
    var passes by mutableStateOf(0)
        private set
    private var job: Job? = null
    private var restored = false
    private var generation = 0

    /** Starts a pass over [static] unless one runs. The page calls it when it opens; the cells of the last pass stay on screen while it runs. */
    fun start(static: List<LnktreePage>) {
        if (job?.isActive == true) return
        if (pages.isEmpty()) pages = static
        running = true
        val mine = ++generation
        job = scope.launch {
            try { pass(static) } finally { if (generation == mine) running = false }
            passes++   // only a pass that ran to its end (a cancelled one never gets here), and only once `running` says so
        }
    }

    /** Re-measure: the pass starts again from the top (a running one is dropped; its values stay). */
    fun restart(static: List<LnktreePage>) { job?.cancel(); job = null; start(static) }

    /** After an action on one page: that page and the store totals only. */
    fun refresh(p: LnktreePage) {
        scope.launch {
            val memo = LnktreeCacheStore.ScanMemo()
            read(rows[p.id] ?: Cell(), { rows[p.id] = it }) { disk.row(p, memo) }
            read(store, { store = it }) { disk.store() }
            save()
        }
    }

    private suspend fun pass(static: List<LnktreePage>) {
        if (!restored) { restored = true; restore() }
        read(android, { android = it }) { disk.android() ?: throw IllegalStateException("Android gave no storage numbers for this app") }
        read(ledger, { ledger = it }) { disk.ledger() }
        var declared: List<LnktreePage>? = null
        read(Cell<List<LnktreePage>>(), { c -> c.value?.let { declared = it } }) { disk.pages() }
        declared?.let { d -> pages = d; rows.keys.filter { k -> d.none { it.id == k } }.forEach { rows.remove(it) } }
        read(store, { store = it }) { disk.store() }
        val memo = LnktreeCacheStore.ScanMemo()
        for (p in pages.ifEmpty { static }) read(rows[p.id] ?: Cell(), { rows[p.id] = it }) { disk.row(p, memo) }
        read(folderSpecs, { folderSpecs = it }) { disk.folderSpecs() }
        val seen = java.util.Collections.synchronizedSet(HashSet<Any>())
        val specs = folderSpecs.value.orEmpty()
        folders.keys.filter { k -> specs.none { it.label == k } }.forEach { folders.remove(it) }
        for (s in specs) read(folders[s.label] ?: Cell(), { folders[s.label] = it }) { disk.folder(s, seen) }
        read(stores, { stores = it }) { disk.stores() }
        save()
    }

    /**
     * One read: READING at once (the last value stays visible), then the answer, the failure with its reason, or TIMEOUT after [timeoutMs];
     * a read that timed out keeps running and its answer is taken when it comes. Never throws, never blocks the caller's thread.
     */
    private suspend fun <T> read(prev: Cell<T>, set: (Cell<T>) -> Unit, block: () -> T) {
        val t0 = clock()
        set(prev.copy(status = Cell.Status.READING, since = t0, error = ""))
        val answer = scope.async(io) { runCatching(block) }
        val r = withTimeoutOrNull(timeoutMs) { answer.await() }
        if (r != null) set(done(prev, r))
        else {
            set(prev.copy(status = Cell.Status.TIMEOUT, since = t0, error = ""))
            scope.launch { set(done(prev, answer.await())) }
        }
    }

    private fun <T> done(prev: Cell<T>, r: Result<T>): Cell<T> = r.fold(
        { Cell(it, clock(), Cell.Status.OK) },
        { e -> prev.copy(status = Cell.Status.ERROR, error = e.javaClass.simpleName + (e.message?.let { m -> ": $m" } ?: "")) },
    )

    private suspend fun restore() {
        val k = keep ?: return
        val saved = scope.async(io) { runCatching { k.load() }.getOrNull() }.await() ?: return
        for ((id, c) in saved.rows) if (rows[id] == null) rows[id] = c
        for ((label, c) in saved.folders) if (folders[label] == null) folders[label] = c
        if (android.value == null) saved.android?.let { android = it }
        if (store.value == null) saved.store?.let { store = it }
    }

    private fun save() {
        val k = keep ?: return
        val snap = CacheScanStore.Saved(rows.toMap(), folders.toMap(), android.takeIf { it.value != null }, store.takeIf { it.value != null })
        scope.launch(io) { runCatching { k.save(snap) } }
    }

    companion object {
        fun clockTime(ms: Long): String = if (ms <= 0) "–" else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(ms))
    }
}

/**
 * #2038 the last answer of every read, kept in one small file so the page shows real numbers (with the time they were read) the moment it
 * opens again, also after the app was closed. Only what a read answered is written: sizes, counts, dates, states. No URL content, no secret.
 */
class CacheScanStore(private val file: File) {
    class Saved(
        val rows: Map<String, Cell<CacheManagerModel.PageRow>>, val folders: Map<String, Cell<CacheManagerModel.Bucket>>,
        val android: Cell<Triple<Long, Long, Long>>?, val store: Cell<CacheScan.StoreTotals>?,
    )

    fun save(s: Saved) {
        val text = encode(s)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        file.delete()
        tmp.renameTo(file)
    }

    fun load(): Saved? = if (file.isFile) decode(file.readText()) else null

    companion object {
        const val FILE = "cache-scan.json"

        fun encode(s: Saved): String {
            val o = JSONObject()
            val rows = JSONArray()
            for ((_, c) in s.rows) {
                val r = c.value ?: continue
                rows.put(JSONObject().put("id", r.id).put("url", r.url).put("at", c.at)
                    .put("docBytes", r.stored.docBytes).put("docFiles", r.stored.docFiles).put("assetBytes", r.stored.assetBytes).put("assetFiles", r.stored.assetFiles).put("marks", r.stored.marks)
                    .put("cachedAt", r.cachedAt ?: 0L).put("state", r.state).put("missing", r.missing)
                    .put("resultAt", r.lastResult?.first ?: 0L).put("result", r.lastResult?.second ?: "")
                    .put("today", JSONObject(r.today)).put("total", JSONObject(r.total)).put("loops", r.loops))
            }
            o.put("rows", rows)
            val folders = JSONArray()
            for ((_, c) in s.folders) {
                val b = c.value ?: continue
                folders.put(JSONObject().put("label", b.label).put("kind", b.kind).put("path", b.path).put("at", c.at)
                    .put("bytes", b.folder.bytes).put("files", b.folder.files).put("newest", b.folder.newest).put("oldest", b.folder.oldest))
            }
            o.put("folders", folders)
            s.android?.let { c -> c.value?.let { (app, data, cache) -> o.put("android", JSONObject().put("at", c.at).put("app", app).put("data", data).put("cache", cache)) } }
            s.store?.let { c -> c.value?.let { t -> o.put("store", JSONObject().put("at", c.at).put("store", t.storeBytes).put("shared", t.sharedBytes).put("free", t.free)) } }
            return o.toString()
        }

        /** The saved answers as IDLE cells (a value and the time it was read); null for a file that is not ours. The declared sizes are not saved: they come from the asset. */
        fun decode(text: String, sizes: PageSizes = PageSizes.NONE): Saved? = try {
            val o = JSONObject(text)
            fun nets(j: JSONObject?): Map<String, Long> = CacheManagerModel.NETS.associateWith { j?.optLong(it) ?: 0L }
            val rows = LinkedHashMap<String, Cell<CacheManagerModel.PageRow>>()
            val ra = o.optJSONArray("rows") ?: JSONArray()
            for (i in 0 until ra.length()) {
                val r = ra.getJSONObject(i); val id = r.getString("id")
                val usage = LnktreeCacheStore.PageUsage(r.optLong("docBytes"), r.optInt("docFiles"), r.optLong("assetBytes"), r.optInt("assetFiles"), r.optInt("marks"))
                val result = r.optLong("resultAt").takeIf { it > 0 }?.let { it to r.optString("result") }
                rows[id] = Cell(CacheManagerModel.PageRow(id, r.optString("url"), sizes.of(id), usage, r.optLong("cachedAt").takeIf { it > 0 }, r.optString("state"), r.optInt("missing"), result,
                    nets(r.optJSONObject("today")), nets(r.optJSONObject("total")), r.optLong("loops")), r.optLong("at"))
            }
            val folders = LinkedHashMap<String, Cell<CacheManagerModel.Bucket>>()
            val fa = o.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until fa.length()) {
                val f = fa.getJSONObject(i); val label = f.getString("label")
                folders[label] = Cell(CacheManagerModel.Bucket(label, f.optString("kind"), f.optString("path"), FolderScan.Folder(label, f.optLong("bytes"), f.optInt("files"), f.optLong("newest"), f.optLong("oldest"))), f.optLong("at"))
            }
            val a = o.optJSONObject("android")?.let { Cell(Triple(it.optLong("app"), it.optLong("data"), it.optLong("cache")), it.optLong("at")) }
            val s = o.optJSONObject("store")?.let { Cell(CacheScan.StoreTotals(it.optLong("store"), it.optLong("shared"), it.optLong("free")), it.optLong("at")) }
            Saved(rows, folders, a, s)
        } catch (e: org.json.JSONException) { null }
    }
}

/**
 * #2038 Export: the whole Cache & Data report as text. [markdown] is what "Copy as Markdown" puts on the clipboard: the build, the totals,
 * the per-page table (declared against on disk), the folders, the data use, the loop detector and the policy. It holds sizes, counts,
 * states and the public page addresses the app declares; no credential and nothing of a page's content.
 */
object CacheExport {
    class PageLine(val id: String, val url: String, val declared: PageSizes.Declared?, val cell: Cell<CacheManagerModel.PageRow>?)
    class Report(
        val app: String, val build: String, val built: String, val time: Long, val totals: List<Pair<String, String>>, val pages: List<PageLine>,
        val folders: List<Cell<CacheManagerModel.Bucket>>, val android: Cell<Triple<Long, Long, Long>>, val dataUse: List<Pair<String, String>>,
        val loops: List<Pair<String, String>>, val policy: List<Pair<String, String>>, val stores: List<CacheManagerModel.NamedStore> = emptyList(),
    )

    private fun cell(s: String): String = s.replace("|", "\\|").replace("\n", " ").ifBlank { "–" }
    private fun table(head: List<String>, rows: List<List<String>>): String =
        (listOf("| " + head.joinToString(" | ") + " |", "|" + head.joinToString("|") { " --- " } + "|") + rows.map { r -> "| " + r.joinToString(" | ") { cell(it) } + " |" }).joinToString("\n")
    private fun pairs(p: List<Pair<String, String>>): String = table(listOf("Item", "Value"), p.map { listOf(it.first, it.second) })
    private fun h(b: Long?): String = if (b == null) "–" else CacheManagerModel.human(b)

    val PAGE_COLUMNS = listOf("Page", "Declared", "Declared files", "On disk", "Documents", "Assets", "Files on disk", "State", "Cached", "Read")

    fun pageRow(p: PageLine, now: Long): List<String> {
        val r = p.cell?.value; val d = p.declared
        val read = p.cell?.let { c -> if (c.status == Cell.Status.OK) CacheScan.clockTime(c.at) else c.note(now) } ?: "not read yet"
        return listOf(p.id, if (d == null) "not measured" else h(d.bytes), d?.files?.toString() ?: "–", h(r?.stored?.bytes), h(r?.stored?.docBytes), h(r?.stored?.assetBytes),
            r?.let { (it.stored.docFiles + it.stored.assetFiles).toString() } ?: "–", r?.let { it.state + (if (it.missing > 0) " (${it.missing} to fetch)" else "") } ?: "–",
            r?.cachedAt?.let { CacheScan.clockTime(it) } ?: "–", read)
    }

    /** `cloud-me-cache-<yyyyMMdd-HHmm>-<build>.<ext>`: the app, the time of the report and the build it came from. */
    fun fileName(r: Report, ext: String): String =
        r.app.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') + "-cache-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date(r.time)) + "-" + r.build.replace(Regex("[^A-Za-z0-9]+"), "") + "." + ext

    val CSV_COLUMNS = listOf("page", "url", "declared_bytes", "declared_files", "declared_unmeasurable", "on_disk_bytes", "document_bytes", "document_files", "asset_bytes", "asset_files", "known_missing", "percent", "state", "files_to_fetch", "cached_at", "last_refresh", "read_at", "read_status")
    private fun csvCell(v: Any?): String { val s = v?.toString() ?: ""; return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s }
    private fun pageValues(p: PageLine): List<Any?> {
        val r = p.cell?.value; val d = p.declared
        return listOf(p.id, p.url, d?.bytes, d?.files, d?.unmeasurable, r?.stored?.bytes, r?.stored?.docBytes, r?.stored?.docFiles, r?.stored?.assetBytes, r?.stored?.assetFiles, r?.stored?.marks,
            CacheManagerModel.percent(d?.bytes, r?.stored?.bytes), r?.state, r?.missing, r?.cachedAt, r?.lastResult?.second, p.cell?.at?.takeIf { it > 0 }, p.cell?.status?.name ?: "IDLE")
    }

    /** The per-page table as CSV (one header line, one line per declared page; sizes in bytes, times in epoch milliseconds). */
    fun csv(r: Report): String = (listOf(CSV_COLUMNS.joinToString(",")) + r.pages.map { p -> pageValues(p).joinToString(",") { csvCell(it) } }).joinToString("\n") + "\n"

    /** The whole report as JSON: build, totals, pages (the CSV columns as keys), Android storage, folders, named stores, data use, loop detector, policy. */
    fun json(r: Report): String {
        fun obj(p: List<Pair<String, String>>) = JSONObject().also { o -> p.forEach { (k, v) -> o.put(k, v) } }
        val o = JSONObject().put("app", r.app).put("build", r.build).put("built", r.built).put("report_time", r.time).put("totals", obj(r.totals))
        o.put("pages", JSONArray().also { a -> r.pages.forEach { p -> a.put(JSONObject().also { j -> CSV_COLUMNS.zip(pageValues(p)).forEach { (k, v) -> j.put(k, v ?: JSONObject.NULL) } }) } })
        r.android.value?.let { (app, data, cache) -> o.put("android_storage", JSONObject().put("app_bytes", app).put("data_bytes", data - cache).put("cache_bytes", cache).put("read_at", r.android.at)) }
        o.put("folders", JSONArray().also { a -> r.folders.forEach { c -> c.value?.let { b -> a.put(JSONObject().put("folder", b.label).put("kind", b.kind).put("path", b.path).put("bytes", b.folder.bytes).put("files", b.folder.files).put("newest", b.folder.newest).put("read_at", c.at)) } } })
        o.put("stores", JSONArray().also { a -> r.stores.forEach { s -> a.put(JSONObject().put("store", s.label).put("path", s.path).put("rule", s.rule).put("bytes", s.bytes).put("files", s.files)
            .put("listed", JSONArray().also { l -> s.shown.forEach { f -> l.put(JSONObject().put("file", f.path).put("bytes", f.bytes).put("modified", f.modified)) } })) } })
        o.put("data_use", obj(r.dataUse)).put("loop_detector", obj(r.loops)).put("policy", obj(r.policy))
        return o.toString(2)
    }

    fun markdown(r: Report): String = buildString {
        append("# ${r.app}: Cache & Data\n\n")
        append("- Build: ${r.build} (${r.built})\n- Report: ${CacheScan.clockTime(r.time)}\n\n")
        append("## Totals\n\n").append(pairs(r.totals)).append("\n\n")
        append("## Pages: declared size and on disk (${r.pages.size})\n\n").append(table(PAGE_COLUMNS, r.pages.map { pageRow(it, r.time) })).append("\n\n")
        append("## Android storage\n\n")
        append(r.android.value?.let { (app, data, cache) -> pairs(listOf("App" to h(app), "Data" to h(data - cache), "Cache" to h(cache), "Read" to CacheScan.clockTime(r.android.at))) } ?: r.android.note(r.time)).append("\n\n")
        append("## Data and Cache by folder\n\n")
        append(table(listOf("Folder", "Kind", "Size", "Files", "Newest file", "Read"), r.folders.mapNotNull { c -> c.value?.let { b -> listOf(b.label, b.kind, h(b.folder.bytes), b.folder.files.toString(), CacheScan.clockTime(b.folder.newest), CacheScan.clockTime(c.at)) } })).append("\n\n")
        for (s in r.stores) {
            append("## ${s.label}\n\n").append(pairs(listOf("Folder" to s.path, "Size" to h(s.bytes), "Files" to s.files.toString(), "Rule" to s.rule))).append("\n\n")
            if (s.shown.isNotEmpty()) append(table(listOf("File", "Size", "Modified"), s.shown.map { listOf(it.path, h(it.bytes), CacheScan.clockTime(it.modified)) })).append("\n\n")
        }
        append("## Data use\n\n").append(pairs(r.dataUse)).append("\n\n")
        append("## Loop detector\n\n").append(pairs(r.loops)).append("\n\n")
        append("## Policy\n\n").append(pairs(r.policy)).append("\n")
    }
}
