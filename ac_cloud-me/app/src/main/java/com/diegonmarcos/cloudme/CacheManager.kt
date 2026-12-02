package com.diegonmarcos.cloudme

import org.json.JSONObject
import java.io.File

/**
 * #2028 Configs > Cache & Data: the pure part (no Android), so every number the page shows is a JVM test.
 *  - [PageSizes]: the declared download size of every page, measured in CI (data/regen-page-sizes.py -> the asset page-sizes.json);
 *  - [FolderScan]: the real size of a folder on the device (bytes, files, newest and oldest file; a hard-linked file counted once);
 *  - [CacheManagerModel]: one row per page (declared size, stored documents and assets, cached date, age, last refresh result, bytes
 *    downloaded today and in total per network kind, loop-detector hits), the breakdown of Data and Cache by folder, and the policy.
 */
class PageSizes(val measuredAt: String, val uniqueBytes: Long, val uniqueFiles: Int, val unmeasurableFiles: Int, private val pages: Map<String, Declared>) {
    data class Declared(
        val url: String, val bytes: Long, val files: Int, val ownBytes: Long, val otherBytes: Long, val documentBytes: Long, val assetBytes: Long,
        val mediaFiles: Int, val mediaBytes: Long, val videoFiles: Int, val videoBytes: Long, val unmeasurable: Int,
    )
    fun of(pageId: String): Declared? = pages[pageId]
    val size: Int get() = pages.size
    /** #2038 every measured page, in the order of the measurement file: the STATIC rows the Configs page draws before it reads the disk. */
    fun ids(): List<String> = pages.keys.toList()

    companion object {
        const val ASSET = "page-sizes.json"
        val NONE = PageSizes("", 0, 0, 0, emptyMap())
        fun parse(text: String): PageSizes = try {
            val o = JSONObject(text); val t = o.optJSONObject("totals") ?: JSONObject(); val p = o.optJSONObject("pages") ?: JSONObject()
            PageSizes(o.optString("measured_at"), t.optLong("unique_bytes"), t.optInt("unique_files"), t.optInt("unmeasurable_files"), p.keys().asSequence().associateWith { k ->
                val r = p.getJSONObject(k)
                Declared(r.optString("url"), r.optLong("bytes"), r.optInt("files"), r.optLong("own_host_bytes"), r.optLong("other_host_bytes"), r.optLong("document_bytes"), r.optLong("asset_bytes"),
                    r.optInt("media_files"), r.optLong("media_bytes"), r.optInt("video_files"), r.optLong("video_bytes"), r.optJSONArray("unmeasurable")?.length() ?: 0)
            })
        } catch (e: org.json.JSONException) { NONE }
    }
}

object FolderScan {
    data class Folder(val name: String, val bytes: Long, val files: Int, val newest: Long, val oldest: Long) {
        operator fun plus(o: Folder) = Folder(name, bytes + o.bytes, files + o.files, maxOf(newest, o.newest), if (oldest == 0L) o.oldest else if (o.oldest == 0L) oldest else minOf(oldest, o.oldest))
    }

    /** [dir] measured whole. [seen] holds the identity of every file counted so far, so a file reachable by two names (a hard link) is counted once. */
    fun of(name: String, dir: File?, seen: MutableSet<Any> = HashSet()): Folder {
        var bytes = 0L; var files = 0; var newest = 0L; var oldest = 0L
        if (dir != null && dir.exists()) for (f in dir.walkTopDown()) {
            if (!f.isFile) continue
            val key = try { java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java).fileKey() } catch (e: Exception) { null }
            if (key != null && !seen.add(key)) continue
            bytes += f.length(); files++
            val t = f.lastModified(); if (t > newest) newest = t; if (oldest == 0L || (t in 1 until oldest)) oldest = t
        }
        return Folder(name, bytes, files, newest, oldest)
    }
}

object CacheManagerModel {
    val NETS = listOf("wifi", "mobile", "other")

    data class PageRow(
        val id: String, val url: String, val declared: PageSizes.Declared?, val stored: LnktreeCacheStore.PageUsage, val cachedAt: Long?, val state: String,
        val missing: Int, val lastResult: Pair<Long, String>?, val today: Map<String, Long>, val total: Map<String, Long>, val loops: Long,
    )

    fun row(p: LnktreePage, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, ledger: FetchLedger, sizes: PageSizes): PageRow {
        val main = store.get(p.id, p.url)?.takeIf { it.status == 200 }
        val missing = if (main == null) 0 else store.missing(p.id, p.url).size
        val state = when {
            main == null -> "no copy"
            store.state(p.id, p.url, cfg.ttlMs) == CacheState.STALE -> "documents past ttl"
            missing > 0 || !store.paintable(p.id, p.url) -> "incomplete"
            else -> "complete"
        }
        val dir = CacheKey.dirName(p.id)
        return PageRow(p.id, p.url, sizes.of(p.id), store.usage(p.id, cfg), main?.fetchedAt, state, missing, ledger.lastResult(p.id),
            NETS.associateWith { ledger.value("d.page.$dir.$it") }, NETS.associateWith { ledger.value("t.page.$dir.$it") }, ledger.loops(p.id))
    }

    data class Bucket(val label: String, val kind: String, val path: String, val folder: FolderScan.Folder)

    /**
     * Data and Cache by folder, nothing left out: the named stores first, then every other top-level folder under its own name, so an
     * unexplained size always has a row. `kind` is "cache" (what Android's Clear cache empties: cacheDir, code_cache) or "data".
     */
    fun buckets(dataDir: File, cacheDir: File, codeCacheDir: File?, filesDir: File, externalFiles: File? = null, externalCache: File? = null): List<Bucket> {
        val seen = HashSet<Any>()
        return bucketSpecs(dataDir, cacheDir, codeCacheDir, filesDir, externalFiles, externalCache).map { scan(it, seen) }
    }

    /** #2038 one folder of the breakdown, not measured yet: the page lists them at once and measures them one by one ([scan], in this order, with one `seen` set). */
    data class FolderSpec(val label: String, val kind: String, val dir: File)
    fun scan(spec: FolderSpec, seen: MutableSet<Any>): Bucket = Bucket(spec.label, spec.kind, spec.dir.path, FolderScan.of(spec.label, spec.dir, seen))

    /** The folders [buckets] measures, in its order (a listing of the top-level folders only: no file is measured here). */
    fun bucketSpecs(dataDir: File, cacheDir: File, codeCacheDir: File?, filesDir: File, externalFiles: File? = null, externalCache: File? = null): List<FolderSpec> {
        val out = ArrayList<FolderSpec>()
        fun add(label: String, kind: String, f: File?) { if (f != null && f.exists()) out += FolderSpec(label, kind, f) }
        fun rest(prefix: String, kind: String, dir: File, skip: Set<String>) = (dir.listFiles() ?: emptyArray()).filter { it.name !in skip }.sortedBy { it.name }.forEach { add("$prefix/${it.name}", kind, it) }
        // #2038 E what interrupted work left in the page cache (removed at every start; a row only while there is one), before the page cache so it is counted here
        for ((d, label) in LEFTOVER_ROWS) add(label, "cache", File(File(cacheDir, "lnktree-cache"), d))
        add("Page cache", "cache", File(cacheDir, "lnktree-cache"))
        add("WebView HTTP cache", "cache", File(cacheDir, "WebView"))
        add("Code cache", "cache", codeCacheDir)
        rest("cache", "cache", cacheDir, setOf("lnktree-cache", "WebView"))
        add("External cache", "cache", externalCache)
        val web = File(dataDir, "app_webview")
        rest("WebView site storage", "data", File(web, "Default"), emptySet())
        rest("WebView profile", "data", web, setOf("Default"))
        add("Inventory photos", "data", File(filesDir, "inventory_photos"))
        add("API cache", "data", File(filesDir, "cloud-me-api"))
        rest("files", "data", filesDir, setOf("inventory_photos", "cloud-me-api"))
        // #2038 data/no_backup was ONE unexplained row (1.50 GB in 51 files on the owner's phone). The only writer of that folder in this app is
        // libs:updater's ApkCache (no_backup/updater/<release.apk_cache.dir>): the APKs the Store and the updater download, kept until the device proves
        // them installed. It has its own row, and whatever else sits in no_backup keeps a row under its own name.
        val noBackup = File(dataDir, NO_BACKUP)
        add(APK_STORE_LABEL, "data", File(noBackup, APK_STORE_DIR))
        rest("data/$NO_BACKUP", "data", noBackup, setOf(APK_STORE_DIR))
        rest("data", "data", dataDir, setOf(cacheDir.name, codeCacheDir?.name.orEmpty(), filesDir.name, "app_webview", "lib", NO_BACKUP))
        add("External files", "data", externalFiles)
        return out
    }

    /** #2038 E the leftover folders of the page cache and their rows. */
    val LEFTOVER_ROWS = listOf(".staging" to "Page cache: refetch staging (leftover)", ".old" to "Page cache: replaced copies (leftover)", ".spool" to "Page cache: downloads in progress (spool)")
    const val NO_BACKUP = "no_backup"
    const val APK_STORE_DIR = "updater"
    const val APK_STORE_LABEL = "APK downloads (updater)"

    /** #2038 one file of a named store, for the list the page shows under the folder breakdown. */
    data class StoreFile(val path: String, val bytes: Long, val modified: Long)
    /** A store with a declared owner and bound: where it is, what its rule is, and its files, largest first ([shown] of [files] in all). */
    data class NamedStore(val label: String, val path: String, val rule: String, val bytes: Long, val files: Int, val shown: List<StoreFile>)

    /** The files under [dir], largest first, at most [max] listed; the totals count every file. */
    fun namedStore(label: String, dir: File, rule: String, max: Int = 60): NamedStore {
        val all = if (dir.exists()) dir.walkTopDown().filter { it.isFile }.map { StoreFile(it.relativeTo(dir).path, it.length(), it.lastModified()) }.toList() else emptyList()
        return NamedStore(label, dir.path, rule, all.sumOf { it.bytes }, all.size, all.sortedWith(compareByDescending<StoreFile> { it.bytes }.thenBy { it.path }).take(max))
    }

    /** #2038 the per-page table: declared against on disk, in the order and with the filter the page asks for. */
    enum class Sort { DECLARED, ON_DISK, PERCENT, NAME }
    enum class Filter(val label: String) { ALL("All"), COMPLETE("Complete"), INCOMPLETE("Incomplete"), NO_COPY("No copy"), UNREAD("Not read") }
    data class TableRow(val id: String, val declared: Long?, val onDisk: Long?, val percent: Int?, val state: String)
    fun percent(declared: Long?, onDisk: Long?): Int? = if (declared == null || declared <= 0 || onDisk == null) null else ((onDisk * 100) / declared).toInt()
    fun table(pages: List<LnktreePage>, sizes: PageSizes, row: (String) -> PageRow?, sort: Sort, filter: Filter): List<TableRow> {
        val rows = pages.map { p -> val r = row(p.id); val d = sizes.of(p.id)?.bytes; TableRow(p.id, d, r?.stored?.bytes, percent(d, r?.stored?.bytes), r?.state ?: "not read") }
        val kept = rows.filter { when (filter) { Filter.ALL -> true; Filter.COMPLETE -> it.state == "complete"; Filter.NO_COPY -> it.state == "no copy"; Filter.UNREAD -> it.state == "not read"
            Filter.INCOMPLETE -> it.state != "complete" && it.state != "no copy" && it.state != "not read" } }
        return when (sort) {
            Sort.NAME -> kept.sortedBy { it.id }
            Sort.DECLARED -> kept.sortedWith(compareByDescending<TableRow> { it.declared ?: -1L }.thenBy { it.id })
            Sort.ON_DISK -> kept.sortedWith(compareByDescending<TableRow> { it.onDisk ?: -1L }.thenBy { it.id })
            Sort.PERCENT -> kept.sortedWith(compareByDescending<TableRow> { it.percent ?: -1 }.thenBy { it.id })
        }
    }

    /** #2038 3a the load policy as report lines (the export's Policy section). */
    fun loadPolicy(c: LoadPolicy.Choice): List<Pair<String, String>> {
        fun n(m: LoadPolicy.Mode) = if (m == LoadPolicy.Mode.LAZY) "Lazy load (no background fill; a page is stored when it is opened)" else "Prefetch on Wi-Fi (the background job fills the pages on an unmetered network)"
        return listOf("Load policy" to n(c.mode)) + (if (c.overrides.isEmpty()) emptyList() else listOf("Load policy per page" to c.overrides.entries.sortedBy { it.key }.joinToString(", ") { it.key + ": " + it.value.id }))
    }

    fun human(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f kB", bytes / 1024.0)
        else -> "$bytes B"
    }

    fun nets(m: Map<String, Long>): String = NETS.joinToString(" · ") { "$it ${human(m[it] ?: 0L)}" }

    fun declared(d: PageSizes.Declared?): String = if (d == null) "not measured" else if (d.bytes == 0L) "could not be measured (the page did not answer the measurement; ${d.unmeasurable} files recorded with their reason)" else
        "${human(d.bytes)} in ${d.files} files (own host ${human(d.ownBytes)}, other hosts ${human(d.otherBytes)}; documents ${human(d.documentBytes)}, assets ${human(d.assetBytes)}; " +
            "media ${d.mediaFiles} files ${human(d.mediaBytes)}, of which video ${d.videoFiles} files ${human(d.videoBytes)}" + (if (d.unmeasurable > 0) "; ${d.unmeasurable} files could not be measured and are not counted" else "") + ")"

    /** The declared policy, read-only, as label/value rows. */
    fun policy(c: LnktreeCacheConfig): List<Pair<String, String>> = listOf(
        "Background downloads" to (if (!c.backgroundEnabled) "off" else if (c.backgroundUnmeteredOnly) "unmetered Wi-Fi only (never on mobile data, a hotspot or a metered Wi-Fi)" else "any network"),
        "On mobile data" to "nothing in the background; the page on screen loads normally; a stored page refreshes only when you refresh it",
        "Page documents (HTML, data files)" to "valid ${c.ttlMs / LnktreeCacheConfig.DAY_MS} days, then downloaded again on unmetered Wi-Fi",
        "Assets (images, videos, CSS, JS, fonts)" to (if (c.assetsPermanent) "downloaded once, kept for good: no expiry, never downloaded again" else "age with their page"),
        "Size cap" to (if (c.evictBySize) "${human(c.maxBytes)}, oldest files deleted" else "none: nothing is deleted for size"),
        "Low storage" to (if (c.backgroundMinFreeBytes > 0) "new background downloads pause under ${human(c.backgroundMinFreeBytes)} free; nothing is deleted" else "no guard"),
        "App update" to (if (c.cacheVersionWipes) "a new cache version wipes the cache" else "wipes nothing"),
        "Loop detector" to "a stored file asked for again in the background is not downloaded; it is counted below",
        "Background attempts per page" to "${c.attemptsPerPagePerDay} a day",
        "Site storage per origin" to (if (c.siteStorageMaxBytes > 0) "cleared when over ${human(c.siteStorageMaxBytes)}" else "no cap"),
        "Offscreen page loads in the background" to (if (c.backgroundHarvest) "on" else "off (they left site storage behind)"),
    )

    /** #2028 decision 7: the origins whose WebView site storage is over the declared cap (they are cleared: site storage counts as cache). */
    fun overCap(usage: Map<String, Long>, capBytes: Long): List<String> = if (capBytes <= 0) emptyList() else usage.filterValues { it > capBytes }.keys.sorted()
}
