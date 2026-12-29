package com.diegonmarcos.superapp.fleetconfigs

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #2030 / #2031 The model of Configs > Cache & Data, the shared tab every app shows right before Perms. Pure JVM (no Android, no
 * Compose), so the whole behaviour is unit-tested.
 *
 * STATIC FIRST, LAZY AFTER: the rows of the page ([CacheRowSpec]) are known without touching the disk, so [FleetCacheModel.rows]
 * answers at once. Each row's figures are read by its own [CacheLoader], off the caller's thread, and arrive one row at a time:
 * a row is [CacheRowState.Reading] until its loader answers, then [CacheRowState.Done], [CacheRowState.Failed] (with the reason) or
 * [CacheRowState.TimedOut]. A slow or failing row never holds another row or the page. The last good reading of every row is kept
 * (in memory and through [CacheResultStore]) and shown with its time while a new reading is on its way.
 */
public data class CacheChild(val name: String, val bytes: Long, val files: Long, val newest: Long)

/** What one row measured: [bytes] in [files] files, the [newest] modification time (0 = none), and its first-level [children]. */
public data class CacheReading(
    val bytes: Long,
    val files: Long,
    val newest: Long,
    val children: List<CacheChild> = emptyList(),
) {
    public fun toJson(): JSONObject = JSONObject().put("bytes", bytes).put("files", files).put("newest", newest).put(
        "children",
        JSONArray().also { a -> children.forEach { a.put(JSONObject().put("name", it.name).put("bytes", it.bytes).put("files", it.files).put("newest", it.newest)) } },
    )

    public companion object {
        public fun fromJson(o: JSONObject): CacheReading {
            val a = o.optJSONArray("children")
            val kids = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                .map { CacheChild(it.optString("name"), it.optLong("bytes"), it.optLong("files"), it.optLong("newest")) }
            return CacheReading(o.optLong("bytes"), o.optLong("files"), o.optLong("newest"), kids)
        }
    }
}

/** A reading and when it was taken (epoch ms). */
public data class CacheStamped(val reading: CacheReading, val at: Long)

/** Thrown by a loader that stopped because its row ran out of time. */
public class CacheScanTimeout(message: String) : RuntimeException(message)

/** Reads one row. Runs off the main thread; checks [cancelled] while it works and throws [CacheScanTimeout] when it is set. */
public fun interface CacheLoader {
    public fun load(cancelled: () -> Boolean): CacheReading
}

/** The groups of the page, in the order they are drawn. */
public object CacheKind {
    /** Android's own figures (StorageStatsManager): children App, Data, Cache. */
    public const val ANDROID: String = "android"
    /** What Android's "Clear cache" empties: cacheDir, code_cache, the external cache. */
    public const val CACHE: String = "cache"
    /** Everything else under the app's data directory. */
    public const val DATA: String = "data"
    /** WebView site storage, one child per origin. */
    public const val SITES: String = "sites"
    public val ALL: List<String> = listOf(ANDROID, CACHE, DATA, SITES)
    /** #2030 The stores the app declares (build.json::background_network.stores[]), by name, and every undeclared folder over 1 MB. */
    public const val STORES: String = "stores"
    /** #2030 The richer sections an app contributes ([FleetCacheDetails]): offline pins, offline bodies, tiles, mirrors, models. */
    public const val DETAIL: String = "detail"
    /** The groups of the page in drawing order: the declared stores and the app's own sections come right after Android's figures. */
    public val PAGE: List<String> = listOf(ANDROID, STORES, DETAIL, CACHE, DATA, SITES)
}

/** One row of the page, known with no disk access: its [id], [label], group [kind], the [path] it measures ("" when it is no folder) and how to read it. */
public data class CacheRowSpec(
    val id: String,
    val label: String,
    val kind: String,
    val path: String,
    val loader: CacheLoader,
)

public sealed class CacheRowState {
    /** The last good reading, if any: shown (with its time) whatever the row is doing now. */
    public abstract val last: CacheStamped?

    public data class Reading(override val last: CacheStamped?) : CacheRowState()
    public data class Done(override val last: CacheStamped) : CacheRowState()
    public data class Failed(val why: String, override val last: CacheStamped?) : CacheRowState()
    public data class TimedOut(val afterMs: Long, override val last: CacheStamped?) : CacheRowState()

    public val name: String get() = when (this) { is Reading -> "reading"; is Done -> "done"; is Failed -> "error"; is TimedOut -> "timeout" }
}

public data class CacheRow(val spec: CacheRowSpec, val state: CacheRowState)

/** Keeps the last good reading of each row across process restarts. */
public interface CacheResultStore {
    public fun load(): Map<String, CacheStamped>
    public fun save(id: String, value: CacheStamped)
}

/** Walks a folder: every regular file once (a hard link is one file), symbolic links never followed. */
public object CacheFolderWalk {
    /** The cap of one walk: a row that large reports what it counted and says so by timing out instead of walking for minutes. */
    public const val MAX_FILES: Long = 2_000_000L

    /**
     * [dir] without its first-level entries named in [exclude]; each remaining first-level folder is a child (largest first), the
     * loose files of [dir] itself the child "(files)". A missing folder reads as empty.
     */
    public fun scan(dir: File, exclude: Set<String> = emptySet(), cancelled: () -> Boolean = { false }): CacheReading {
        if (!dir.isDirectory) return CacheReading(0, 0, 0)
        val seen = HashSet<Any>()
        val kids = ArrayList<CacheChild>()
        var looseBytes = 0L; var looseFiles = 0L; var looseNewest = 0L
        for (f in dir.listFiles().orEmpty().sortedBy { it.name }) {
            if (f.name in exclude || isLink(f)) continue
            if (f.isDirectory) {
                val t = Totals()
                walk(f, t, seen, cancelled)
                kids += CacheChild(f.name, t.bytes, t.files, t.newest)
            } else if (f.isFile && once(f, seen)) {
                looseBytes += f.length(); looseFiles++; looseNewest = maxOf(looseNewest, f.lastModified())
            }
        }
        if (looseFiles > 0) kids += CacheChild(LOOSE, looseBytes, looseFiles, looseNewest)
        return CacheReading(kids.sumOf { it.bytes }, kids.sumOf { it.files }, kids.maxOfOrNull { it.newest } ?: 0L, kids.sortedByDescending { it.bytes })
    }

    public const val LOOSE: String = "(files)"

    private class Totals { var bytes = 0L; var files = 0L; var newest = 0L }

    private fun walk(dir: File, t: Totals, seen: HashSet<Any>, cancelled: () -> Boolean) {
        val stack = ArrayDeque<File>().apply { add(dir) }
        while (stack.isNotEmpty()) {
            if (cancelled()) throw CacheScanTimeout("stopped after ${t.files} files")
            for (f in stack.removeLast().listFiles().orEmpty()) {
                if (isLink(f)) continue
                if (f.isDirectory) stack.add(f)
                else if (f.isFile && once(f, seen)) {
                    t.bytes += f.length(); t.files++; t.newest = maxOf(t.newest, f.lastModified())
                    if (t.files > MAX_FILES || (t.files % 256L == 0L && cancelled())) throw CacheScanTimeout("stopped after ${t.files} files")
                }
            }
        }
    }

    private fun isLink(f: File): Boolean = runCatching { java.nio.file.Files.isSymbolicLink(f.toPath()) }.getOrDefault(false)

    /** False for a second hard link to a file already counted (the file system's own file key says so; none = count it). */
    private fun once(f: File, seen: HashSet<Any>): Boolean {
        val key = runCatching { java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).fileKey() }.getOrNull()
        return key == null || seen.add(key)
    }

    /** Deletes what is inside [dir], never [dir] itself; returns the number of first-level entries removed. */
    public fun clear(dir: File?): Int {
        var n = 0
        dir?.listFiles()?.forEach { if (it.deleteRecursively()) n++ }
        return n
    }
}

/** The folder rows every app has, from its directories alone (no per-app declaration, no disk access). */
public object FleetCacheFolders {
    public const val ID_ANDROID: String = "android"
    public const val ID_CACHE: String = "cache_dir"
    public const val ID_CODE_CACHE: String = "code_cache"
    public const val ID_EXTERNAL_CACHE: String = "external_cache"
    public const val ID_FILES: String = "files"
    public const val ID_NO_BACKUP: String = "no_backup"
    public const val ID_DATABASES: String = "databases"
    public const val ID_SHARED_PREFS: String = "shared_prefs"
    public const val ID_WEBVIEW: String = "app_webview"
    public const val ID_OTHER: String = "other"
    public const val ID_EXTERNAL_FILES: String = "external_files"
    public const val ID_SITES: String = "sites"

    /**
     * The rows of Cache (cacheDir with each sub-folder, code_cache, the external cache) and of Data (files, no_backup, databases,
     * shared_prefs, app_webview, any other folder of the data directory, the external files), each read by [scan].
     * [dataDir]'s own name for a folder is used, so the labels are the paths a person finds on the device.
     */
    public fun specs(
        dataDir: File,
        cacheDir: File = File(dataDir, "cache"),
        codeCacheDir: File = File(dataDir, "code_cache"),
        filesDir: File = File(dataDir, "files"),
        noBackupDir: File = File(dataDir, "no_backup"),
        externalCacheDir: File? = null,
        externalFilesDir: File? = null,
        scan: (File, Set<String>, () -> Boolean) -> CacheReading = { d, x, c -> CacheFolderWalk.scan(d, x, c) },
    ): List<CacheRowSpec> {
        fun row(id: String, label: String, kind: String, dir: File, exclude: Set<String> = emptySet()) =
            CacheRowSpec(id, label, kind, dir.path, CacheLoader { cancelled -> scan(dir, exclude, cancelled) })
        val named = listOf(cacheDir, codeCacheDir, filesDir, noBackupDir).filter { it.parentFile == dataDir }.map { it.name }.toSet() +
            setOf("databases", "shared_prefs", "app_webview", "lib")
        return listOfNotNull(
            row(ID_CACHE, "cache", CacheKind.CACHE, cacheDir),
            row(ID_CODE_CACHE, "code_cache", CacheKind.CACHE, codeCacheDir),
            externalCacheDir?.let { row(ID_EXTERNAL_CACHE, "external cache", CacheKind.CACHE, it) },
            row(ID_FILES, "files", CacheKind.DATA, filesDir),
            row(ID_NO_BACKUP, "no_backup", CacheKind.DATA, noBackupDir),
            row(ID_DATABASES, "databases", CacheKind.DATA, File(dataDir, "databases")),
            row(ID_SHARED_PREFS, "shared_prefs", CacheKind.DATA, File(dataDir, "shared_prefs")),
            row(ID_WEBVIEW, "app_webview", CacheKind.DATA, File(dataDir, "app_webview")),
            row(ID_OTHER, "other folders", CacheKind.DATA, dataDir, named),
            externalFilesDir?.let { row(ID_EXTERNAL_FILES, "external files", CacheKind.DATA, it) },
        )
    }

    /** What a first-level folder of a row is, where the folder's name alone does not say it. */
    public fun childNote(rowId: String, child: String): String = when {
        rowId == ID_CACHE && child == "WebView" -> "WebView HTTP cache"
        rowId == ID_CACHE && child == "image_cache" -> "image cache"
        rowId == ID_WEBVIEW && child == "Default" -> "WebView profile: cookies, site storage"
        rowId == ID_WEBVIEW && child.startsWith("Profile") -> "WebView profile"
        rowId == ID_FILES && child == "datastore" -> "DataStore preferences"
        else -> ""
    }
}

/** #2030 A folder over the threshold that no declared store covers: the page shows it as "undeclared", the CI guard fails it. */
public data class UndeclaredFolder(val rowId: String, val path: String, val bytes: Long, val files: Long, val newest: Long)

/**
 * #2030 The declared stores of an app (build.json::background_network.stores[], baked into [FleetConfigsDecl.cacheStores]) as rows
 * of the page, and the folders that no store declares.
 */
public object FleetCacheStores {
    public const val ROW_PREFIX: String = "store:"
    /** A folder over this size that no store covers is "undeclared" (1 MB). */
    public const val UNDECLARED_BYTES: Long = 1L shl 20

    public fun rowId(storeId: String): String = ROW_PREFIX + storeId

    /** The store a row shows, or null when the row is no store. */
    public fun storeOf(rowId: String, stores: List<CacheStoreDecl>): CacheStoreDecl? =
        if (!rowId.startsWith(ROW_PREFIX)) null else rowId.removePrefix(ROW_PREFIX).let { id -> stores.firstOrNull { it.id == id } }

    /** The first path segment of each folder row (the segment a store's path starts with); code_cache is Android's own and absent. */
    public fun prefixOf(rowId: String): String? = when (rowId) {
        FleetCacheFolders.ID_CACHE -> "cache"
        FleetCacheFolders.ID_FILES -> "files"
        FleetCacheFolders.ID_NO_BACKUP -> "no_backup"
        FleetCacheFolders.ID_DATABASES -> "databases"
        FleetCacheFolders.ID_SHARED_PREFS -> "shared_prefs"
        FleetCacheFolders.ID_WEBVIEW -> "app_webview"
        FleetCacheFolders.ID_EXTERNAL_CACHE -> "external_cache"
        FleetCacheFolders.ID_EXTERNAL_FILES -> "external_files"
        FleetCacheFolders.ID_OTHER -> ""
        else -> null
    }

    /** The file or folder a store [path] names: external_cache/... and external_files/... under the external folders, the rest under [dataDir]. */
    public fun resolve(path: String, dataDir: File, externalCache: () -> File? = { null }, externalFiles: () -> File? = { null }): File? {
        val p = path.trim('/')
        val first = p.substringBefore('/')
        val rest = p.substringAfter('/', "")
        return when (first) {
            "external_cache" -> externalCache()?.let { if (rest.isEmpty()) it else File(it, rest) }
            "external_files" -> externalFiles()?.let { if (rest.isEmpty()) it else File(it, rest) }
            else -> File(dataDir, p)
        }
    }

    /** Reads one store: a folder is walked ([CacheFolderWalk.scan]), a file counts once, a last segment with `*` sums every match. */
    public fun read(target: File?, cancelled: () -> Boolean = { false }): CacheReading {
        if (target == null) return CacheReading(0, 0, 0)
        if (target.name.contains('*')) {
            val rx = glob(target.name)
            val hits = target.parentFile?.listFiles().orEmpty().filter { rx.matches(it.name) }.sortedBy { it.name }
            val kids = hits.map { h -> one(h, cancelled).let { CacheChild(h.name, it.bytes, it.files, it.newest) } }
            return CacheReading(kids.sumOf { it.bytes }, kids.sumOf { it.files }, kids.maxOfOrNull { it.newest } ?: 0L, kids.sortedByDescending { it.bytes })
        }
        return one(target, cancelled)
    }

    private fun one(f: File, cancelled: () -> Boolean): CacheReading = when {
        f.isDirectory -> CacheFolderWalk.scan(f, emptySet(), cancelled)
        f.isFile -> CacheReading(f.length(), 1, f.lastModified())
        else -> CacheReading(0, 0, 0)
    }

    private fun glob(segment: String): Regex = Regex(segment.split('*').joinToString("[^/]*") { Regex.escape(it) })

    /** One row per declared store, in declaration order; nothing is read here. */
    public fun specs(stores: List<CacheStoreDecl>, locate: (String) -> File?): List<CacheRowSpec> = stores.map { st ->
        CacheRowSpec(rowId(st.id), st.label, CacheKind.STORES, st.path, CacheLoader { c -> read(locate(st.path), c) })
    }

    /** True when the store path [decl] names [path], a folder inside it, or a folder that holds it (segment-wise, `*` = any name). */
    public fun covers(decl: String, path: String): Boolean {
        val d = decl.trim('/').split('/').filter { it.isNotEmpty() }
        val p = path.trim('/').split('/').filter { it.isNotEmpty() }
        if (d.isEmpty() || p.isEmpty()) return false
        return (0 until minOf(d.size, p.size)).all { i -> glob(d[i]).matches(p[i]) }
    }

    /**
     * Every first-level folder of the folder rows (and the loose files of a folder, as `<folder>/(files)`) over [threshold] bytes
     * that no store in [stores] covers, by the rows' last readings. code_cache, Android's figures and the WebView origins are not
     * the app's stores and are never listed.
     */
    public fun undeclared(rows: List<CacheRow>, stores: List<CacheStoreDecl>, threshold: Long = UNDECLARED_BYTES): List<UndeclaredFolder> =
        rows.flatMap { r ->
            val prefix = prefixOf(r.spec.id) ?: return@flatMap emptyList()
            r.state.last?.reading?.children.orEmpty().filter { it.bytes > threshold }.mapNotNull { k ->
                val loose = k.name == CacheFolderWalk.LOOSE
                val path = if (loose) prefix else listOf(prefix, k.name).filter { it.isNotEmpty() }.joinToString("/")
                val covered = if (loose) {
                    // loose files: covered by a store on the folder itself or on a file (or `*` pattern) directly in it
                    stores.any { st -> val sp = st.path.trim('/'); sp == prefix || (prefix.isNotEmpty() && sp.substringBeforeLast('/', "") == prefix) }
                } else stores.any { covers(it.path, path) }
                if (covered || path.isEmpty()) null
                else UndeclaredFolder(r.spec.id, if (loose) "$path/${CacheFolderWalk.LOOSE}" else path, k.bytes, k.files, k.newest)
            }
        }.sortedByDescending { it.bytes }
}

/**
 * #2030 The per-app detail hook: an app with rich stores (Gallery's offline pins, Mail's offline bodies, Nav's tiles, Browser's
 * site mirrors, Store's torrents and APK cache, Keyboard's models) registers a section here, in its Application.onCreate (before
 * any Configs page opens). The page draws it under the declared stores: its [title], its [note] and the [loader]'s reading (one
 * line per entry, with size, files and date), read off the main thread like every other row.
 */
public class FleetCacheDetail(public val id: String, public val title: String, public val note: String = "", public val loader: CacheLoader)

public object FleetCacheDetails {
    public const val ROW_PREFIX: String = "detail:"
    private val registered = LinkedHashMap<String, FleetCacheDetail>()

    /** Adds [detail], replacing an earlier one with the same id. */
    public fun register(detail: FleetCacheDetail): Unit = synchronized(registered) { registered[detail.id] = detail }

    public fun all(): List<FleetCacheDetail> = synchronized(registered) { registered.values.toList() }

    public fun clearForTest(): Unit = synchronized(registered) { registered.clear() }

    public fun of(rowId: String): FleetCacheDetail? = if (!rowId.startsWith(ROW_PREFIX)) null else synchronized(registered) { registered[rowId.removePrefix(ROW_PREFIX)] }

    public fun specs(details: List<FleetCacheDetail> = all()): List<CacheRowSpec> =
        details.map { CacheRowSpec(ROW_PREFIX + it.id, it.title, CacheKind.DETAIL, "", it.loader) }
}

/**
 * The live state of the page. [launch] runs a loader off the caller's thread, [after] runs a block once a delay passed (the row
 * timeout); both are seams so a test drives them by hand. [onChange] is called (on any thread) whenever a row changed.
 */
public class FleetCacheModel(
    public val specs: List<CacheRowSpec>,
    private val launch: (Runnable) -> Unit,
    private val after: (Long, Runnable) -> Unit,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val store: CacheResultStore? = null,
) {
    private val lock = Any()
    private val states = LinkedHashMap<String, CacheRowState>()
    private val generation = HashMap<String, Int>()
    private val cancels = HashMap<String, AtomicBoolean>()
    @Volatile public var onChange: () -> Unit = {}
    @Volatile private var restored = false

    init {
        // Nothing is read here, not even the saved readings: the rows exist at once, each "reading" with no figure yet.
        specs.forEach { states[it.id] = CacheRowState.Reading(null) }
    }

    /** Every row with its state, at once: never waits on a loader. */
    public fun rows(): List<CacheRow> = synchronized(lock) { specs.map { CacheRow(it, states.getValue(it.id)) } }

    public fun row(id: String): CacheRow? = rows().firstOrNull { it.spec.id == id }

    /** True while at least one row is being read. */
    public fun busy(): Boolean = synchronized(lock) { states.values.any { it is CacheRowState.Reading } }

    /** The time of the oldest reading shown (0 when no row has one yet): "measured at". */
    public fun measuredAt(): Long = synchronized(lock) { states.values.mapNotNull { it.last?.at }.minOrNull() ?: 0L }

    /** Reads every row again (or only [ids]); returns at once. A row keeps showing its last good reading while it is read. */
    public fun refresh(ids: Collection<String>? = null) {
        val todo = specs.filter { ids == null || it.id in ids }
        todo.forEach { spec ->
            val cancel = AtomicBoolean(false)
            val gen = synchronized(lock) {
                cancels[spec.id]?.set(true)   // a reading still on its way is superseded
                cancels[spec.id] = cancel
                val g = (generation[spec.id] ?: 0) + 1
                generation[spec.id] = g
                states[spec.id] = CacheRowState.Reading(states[spec.id]?.last)
                g
            }
            launch(Runnable {
                restoreOnce()
                val result = runCatching { spec.loader.load { cancel.get() } }
                val changed = synchronized(lock) {
                    if (generation[spec.id] != gen) return@synchronized false
                    val last = states[spec.id]?.last
                    val r = result.getOrNull()
                    states[spec.id] = when {
                        r != null -> CacheRowState.Done(CacheStamped(r, now()))
                        result.exceptionOrNull() is CacheScanTimeout || cancel.get() -> CacheRowState.TimedOut(timeoutMs, last)
                        else -> CacheRowState.Failed(reason(result.exceptionOrNull()), last)
                    }
                    true
                }
                if (changed) {
                    (synchronized(lock) { states[spec.id] } as? CacheRowState.Done)?.let { d -> runCatching { store?.save(spec.id, d.last) } }
                    onChange()
                }
            })
            after(timeoutMs, Runnable {
                val changed = synchronized(lock) {
                    if (generation[spec.id] != gen || states[spec.id] !is CacheRowState.Reading) return@synchronized false
                    cancel.set(true)   // a walk stops at its next file; a loader that never checks is simply left behind
                    states[spec.id] = CacheRowState.TimedOut(timeoutMs, states[spec.id]?.last)
                    true
                }
                if (changed) onChange()
            })
        }
        onChange()
    }

    /** The saved readings (read off the main thread, once): a row still being read shows its saved figure with its time. */
    private fun restoreOnce() {
        val st = store
        if (restored || st == null) return
        val saved = runCatching { st.load() }.getOrDefault(emptyMap())
        val changed = synchronized(lock) {
            if (restored) return
            restored = true
            var any = false
            for ((id, v) in saved) {
                val s = states[id] ?: continue
                if (s.last != null) continue
                states[id] = when (s) {
                    is CacheRowState.Reading -> CacheRowState.Reading(v)
                    is CacheRowState.Failed -> s.copy(last = v)
                    is CacheRowState.TimedOut -> s.copy(last = v)
                    is CacheRowState.Done -> s
                }
                any = true
            }
            any
        }
        if (changed) onChange()
    }

    private fun reason(t: Throwable?): String =
        if (t == null) "no result" else (t.javaClass.simpleName + (t.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")).take(200)

    /** The sum of the last good readings of the rows of [kind], and whether every such row has one that is current. */
    public fun total(kind: String): Pair<Long, Boolean> = synchronized(lock) {
        val mine = specs.filter { it.kind == kind }.map { states.getValue(it.id) }
        Pair(mine.sumOf { it.last?.reading?.bytes ?: 0L }, mine.all { it is CacheRowState.Done })
    }

    public companion object {
        public const val DEFAULT_TIMEOUT_MS: Long = 20_000L
    }
}

/** Sizes, dates and the exports of the page (Markdown for the clipboard, CSV and JSON for the share sheet). */
public object FleetCacheReport {
    public fun human(bytes: Long): String {
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var u = 0
        while (v >= 1024 && u < units.lastIndex) { v /= 1024; u++ }
        return if (u == 0) "$bytes B" else String.format(java.util.Locale.ROOT, "%.2f %s", v, units[u])
    }

    /** How old a date is, the short way ("12 min", "5 h", "3 d"); "" for no date. */
    public fun age(now: Long, ms: Long): String {
        if (ms <= 0) return ""
        val s = maxOf(0L, now - ms) / 1000
        return when {
            s < 60 -> "${s} s"
            s < 3600 -> "${s / 60} min"
            s < 86_400 -> "${s / 3600} h"
            else -> "${s / 86_400} d"
        }
    }

    public fun date(ms: Long): String = if (ms <= 0) "" else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
        .apply { timeZone = java.util.TimeZone.getDefault() }.format(java.util.Date(ms))

    /** Who the report is about: no secret, nothing but what Configs > About already shows. */
    public data class Meta(val app: String, val pkg: String, val version: String, val sha: String, val at: Long)

    public val COLUMNS: List<String> = listOf("group", "row", "folder", "path", "state", "bytes", "size", "files", "newest", "measured")

    /** One line per row and per first-level folder of a row, in page order: the flat table every export is made of. */
    public fun lines(rows: List<CacheRow>): List<List<String>> = rows.flatMap { r ->
        val last = r.state.last
        val state = when (val s = r.state) {
            is CacheRowState.Failed -> "error: " + s.why
            is CacheRowState.TimedOut -> "timeout after ${s.afterMs / 1000} s"
            else -> s.name
        }
        fun line(folder: String, bytes: Long?, files: Long?, newest: Long?) = listOf(
            r.spec.kind, r.spec.label, folder, r.spec.path, state, bytes?.toString().orEmpty(), bytes?.let { human(it) }.orEmpty(),
            files?.toString().orEmpty(), newest?.let { date(it) }.orEmpty(), last?.let { date(it.at) }.orEmpty(),
        )
        listOf(line("", last?.reading?.bytes, last?.reading?.files, last?.reading?.newest)) +
            last?.reading?.children.orEmpty().map { line(it.name, it.bytes, it.files, it.newest) }
    }

    public fun markdown(
        meta: Meta, rows: List<CacheRow>, stores: List<CacheStoreDecl> = emptyList(),
        use: List<FleetDataUse.JobUse> = emptyList(), storeResults: Map<String, FleetDataUse.StoreResult> = emptyMap(),
    ): String = buildString {
        append("# Cache & Data: ").append(meta.app.ifBlank { meta.pkg }).append("\n\n")
        append("- Package: `").append(meta.pkg).append("`\n")
        append("- Version: ").append(meta.version.ifBlank { "?" }).append("\n")
        append("- Build: ").append(meta.sha.ifBlank { "local" }).append("\n")
        append("- Report time: ").append(date(meta.at)).append("\n")
        for (kind in CacheKind.PAGE) {
            val mine = rows.filter { it.spec.kind == kind }
            if (kind == CacheKind.STORES) {
                // #2030 the declared stores with what they hold, and every undeclared folder over 1 MB
                append("\n## ").append(title(kind)).append("\n\n")
                if (mine.isEmpty()) append("No store declared (build.json background_network.stores).\n")
                else {
                    append("| Store | Path | Size | Entries | Newest | Age | What | Refetch cost | Invalidation | Survives update | State |\n|---|---|---:|---:|---|---|---|---|---|---|---|\n")
                    for (r in mine) {
                        val st = FleetCacheStores.storeOf(r.spec.id, stores)
                        val rd = r.state.last?.reading
                        append("| ").append(listOf(
                            r.spec.label, r.spec.path, rd?.let { human(it.bytes) }.orEmpty(), rd?.files?.toString().orEmpty(), rd?.let { date(it.newest) }.orEmpty(),
                            rd?.let { age(meta.at, it.newest) }.orEmpty(), st?.what.orEmpty(), st?.refetchCost.orEmpty(), st?.invalidation.orEmpty(),
                            st?.let { if (it.survivesUpdate) "yes" else "no" }.orEmpty(), r.state.name,
                        ).joinToString(" | ") { it.replace("|", "\\|").replace("\n", " ") }).append(" |\n")
                    }
                }
                // #2039 each store's last refresh result (BackgroundNet ledger)
                val results = mine.mapNotNull { r -> FleetCacheStores.storeOf(r.spec.id, stores)?.let { st -> storeResults[st.id] } }
                if (results.isNotEmpty()) {
                    append("\nLast refresh per store:\n\n| Store | Result | When | Bytes | Job | Detail |\n|---|---|---|---:|---|---|\n")
                    results.forEach { x ->
                        append("| ").append(listOf(x.store, x.result, date(x.at), human(x.bytes), x.job, x.detail).joinToString(" | ") { it.replace("|", "\\|") }).append(" |\n")
                    }
                }
                val und = FleetCacheStores.undeclared(rows, stores)
                if (und.isNotEmpty()) {
                    append("\nUndeclared folders over 1 MB:\n\n| Path | Size | Files | Newest |\n|---|---:|---:|---|\n")
                    und.forEach { u -> append("| ").append(u.path).append(" | ").append(human(u.bytes)).append(" | ").append(u.files).append(" | ").append(date(u.newest)).append(" |\n") }
                }
                continue
            }
            if (mine.isEmpty()) continue
            append("\n## ").append(title(kind))
            if (kind == CacheKind.CACHE || kind == CacheKind.DATA) append(": ").append(human(mine.sumOf { it.state.last?.reading?.bytes ?: 0L }))
            append("\n\n| Row | Folder | Size | Files | Newest | State | Measured |\n|---|---|---:|---:|---|---|---|\n")
            for (l in lines(mine)) {
                append("| ").append(listOf(l[1], l[2], l[6], l[7], l[8], l[4], l[9]).joinToString(" | ") { it.replace("|", "\\|").replace("\n", " ") }).append(" |\n")
            }
        }
        dataUse(use)
    }

    /** #2039 the Data use table (Markdown): every declared job, today's and this month's bytes per network, runs, refusals. */
    private fun StringBuilder.dataUse(use: List<FleetDataUse.JobUse>) {
        if (use.isEmpty()) return
        append("\n## Data use (background jobs)\n\n| Job | Rule | Today unmetered | Today metered | Month unmetered | Month metered | Runs | Refused | Last refusal |\n")
        append("|---|---|---:|---:|---:|---:|---:|---:|---|\n")
        use.forEach { j ->
            append("| ").append(listOf(
                j.id, j.job?.metered ?: "not declared", human(j.today.unmetered), human(j.today.metered), human(j.month.unmetered), human(j.month.metered),
                j.month.runs.toString(), j.month.refused.toString(), j.lastRefusal,
            ).joinToString(" | ") { it.replace("|", "\\|") }).append(" |\n")
        }
    }

    public fun title(kind: String): String = when (kind) {
        CacheKind.ANDROID -> "Android storage"
        CacheKind.CACHE -> "Cache by folder"
        CacheKind.DATA -> "Data by folder"
        CacheKind.SITES -> "Site storage per origin (WebView)"
        CacheKind.STORES -> "Declared stores"
        CacheKind.DETAIL -> "App sections"
        else -> kind
    }

    public fun csv(rows: List<CacheRow>): String = (listOf(COLUMNS) + lines(rows)).joinToString("\n", postfix = "\n") { line ->
        line.joinToString(",") { cell -> if (cell.any { it == ',' || it == '"' || it == '\n' }) "\"" + cell.replace("\"", "\"\"") + "\"" else cell }
    }

    public fun json(
        meta: Meta, rows: List<CacheRow>, stores: List<CacheStoreDecl> = emptyList(),
        use: List<FleetDataUse.JobUse> = emptyList(), storeResults: Map<String, FleetDataUse.StoreResult> = emptyMap(),
    ): String = JSONObject()
        .put("app", meta.app).put("package", meta.pkg).put("version", meta.version).put("build", meta.sha).put("report_time", date(meta.at)).put("report_time_ms", meta.at)
        .put("rows", JSONArray().also { a ->
            rows.forEach { r ->
                val o = JSONObject().put("id", r.spec.id).put("group", r.spec.kind).put("label", r.spec.label).put("path", r.spec.path).put("state", r.state.name)
                (r.state as? CacheRowState.Failed)?.let { o.put("error", it.why) }
                (r.state as? CacheRowState.TimedOut)?.let { o.put("timeout_ms", it.afterMs) }
                r.state.last?.let { o.put("measured_ms", it.at).put("reading", it.reading.toJson()) }
                FleetCacheStores.storeOf(r.spec.id, stores)?.let { st ->
                    o.put("store", JSONObject().put("id", st.id).put("what", st.what).put("refetch_cost", st.refetchCost)
                        .put("invalidation", st.invalidation).put("survives_update", st.survivesUpdate))
                    storeResults[st.id]?.let { x ->
                        o.put("last_refresh", JSONObject().put("result", x.result).put("at_ms", x.at).put("bytes", x.bytes).put("job", x.job).put("detail", x.detail))
                    }
                }
                a.put(o)
            }
        }).put("undeclared", JSONArray().also { a ->
            FleetCacheStores.undeclared(rows, stores).forEach { u ->
                a.put(JSONObject().put("row", u.rowId).put("path", u.path).put("bytes", u.bytes).put("files", u.files).put("newest", u.newest))
            }
        }).put("data_use", JSONArray().also { a ->
            use.forEach { j ->
                fun u(x: FleetDataUse.Use) = JSONObject().put("unmetered", x.unmetered).put("metered", x.metered).put("runs", x.runs).put("refused", x.refused)
                a.put(JSONObject().put("job", j.id).put("rule", j.job?.metered ?: "not declared").put("today", u(j.today)).put("month", u(j.month))
                    .put("last_at_ms", j.lastAt).put("last_refusal", j.lastRefusal))
            }
        }).toString(2)

    /** `cache-data_<package>_<yyyyMMdd-HHmm>_<sha>.<ext>`: the name a shared export carries. */
    public fun fileName(meta: Meta, ext: String): String =
        "cache-data_" + meta.pkg.ifBlank { "app" } + "_" + date(meta.at).replace("-", "").replace(":", "").replace(" ", "-") + "_" + meta.sha.ifBlank { "local" }.take(12) + "." + ext
}
