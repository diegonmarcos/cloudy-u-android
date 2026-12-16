package com.diegonmarcos.superapp.appstore

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * #2141 THE ONE PERSISTENT CACHE of the Cloud page's remote views (Releases data, Repos tree and files, Commits, Actions, Drive cloud
 * stats): every answer is kept on disk with the time it was fetched and its ETag, so a view can draw the last answer at once ("as of
 * 09:13 (5 min ago)"), refresh in the background with a conditional request (If-None-Match: a 304 spends nothing and only moves the
 * timestamp), and, when the refresh fails (quota, offline, doze), KEEP showing the last answer beside the real error.
 *
 * One file per key under [dir] (private files dir of the app, not shared, no secrets: public repo data and fleet figures), named by the
 * key's SHA-256. BOUNDED: at most [maxEntries] entries and [maxBytes] bytes on disk, the oldest fetch evicted first; one body over
 * [maxEntryBytes] is not kept. Without [init] (a unit test, a host that has no dir) it is a bounded in-memory cache with the same rules.
 * Thread-safe; a corrupt file is a miss, never a crash.
 */
object RemoteCache {
    /** One cached answer. [fetchedAt] is epoch seconds of the last time the server confirmed it (a 304 moves it). */
    class Entry(val key: String, val etag: String?, val fetchedAt: Long, val body: String)

    @Volatile var maxEntries = 400
    @Volatile var maxBytes = 12L * 1024 * 1024
    @Volatile var maxEntryBytes = 2L * 1024 * 1024
    private const val MEM_ENTRIES = 120

    @Volatile private var dir: File? = null
    private val mem = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MEM_ENTRIES
    }

    /** Point the cache at a directory (created if absent). Idempotent. */
    @Synchronized fun init(directory: File) { directory.mkdirs(); dir = directory }

    /** Point the cache at the app's private files dir unless a directory was already set. */
    fun ensure(ctx: android.content.Context) { if (dir == null) init(File(ctx.applicationContext.filesDir, "store-remote-cache")) }

    /** Forget everything held in memory and detach from disk (tests). The files stay. */
    @Synchronized fun detach() { mem.clear(); dir = null }

    /** Delete every cached answer (memory and disk). */
    @Synchronized fun clear() { mem.clear(); dir?.listFiles()?.forEach { it.delete() } }

    private fun name(key: String) = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) } + ".json"

    @Synchronized fun get(key: String): Entry? {
        mem[key]?.let { return it }
        val f = dir?.let { File(it, name(key)) }?.takeIf { it.isFile } ?: return null
        return runCatching {
            val o = JSONObject(f.readText())
            // the fetch time is the file's own mtime (a 304 only has to touch it); the JSON copy is the fallback of a filesystem that drops mtimes
            val at = f.lastModified().takeIf { it > 0 }?.div(1000) ?: o.getLong("t")
            Entry(o.getString("k"), o.optString("e").takeIf { it.isNotEmpty() }, at, o.getString("b")).takeIf { it.key == key }
        }.getOrNull()?.also { mem[key] = it }
    }

    @Synchronized fun put(key: String, etag: String?, body: String, now: Long) {
        val e = Entry(key, etag, now, body)
        if (body.length > maxEntryBytes) { mem.remove(key); dir?.let { File(it, name(key)).delete() }; return }
        mem[key] = e
        val d = dir ?: return
        runCatching {
            val f = File(d, name(key))
            f.writeText(JSONObject().put("k", key).put("e", etag ?: "").put("t", now).put("b", body).toString())
            f.setLastModified(now * 1000)
            trim(d)
        }
    }

    /** The server said "not modified": the answer stands, its fetch time moves to [now]. */
    @Synchronized fun touch(key: String, now: Long) {
        val e = get(key) ?: return
        mem[key] = Entry(key, e.etag, now, e.body)
        dir?.let { File(it, name(key)).setLastModified(now * 1000) }   // the body is not rewritten: a 304 costs one metadata update
    }

    /** Evict the oldest fetches until the count and the byte bounds hold. */
    private fun trim(d: File) {
        var files = d.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.sortedBy { it.lastModified() } ?: return
        var bytes = files.sumOf { it.length() }
        var n = files.size
        for (f in files) {
            if (n <= maxEntries && bytes <= maxBytes) break
            bytes -= f.length(); n--; f.delete()
        }
        if (mem.size > MEM_ENTRIES) mem.keys.toList().take(mem.size - MEM_ENTRIES).forEach { mem.remove(it) }
    }

    /** Entries and bytes on disk now (for the Drive page's own cache line and the tests). */
    @Synchronized fun stats(): Pair<Int, Long> {
        val fs = dir?.listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty()
        return fs.size to fs.sumOf { it.length() }
    }
}
