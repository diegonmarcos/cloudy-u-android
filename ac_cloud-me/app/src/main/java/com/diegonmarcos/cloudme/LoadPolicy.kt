package com.diegonmarcos.cloudme

import android.content.Context
import java.io.File
import org.json.JSONException
import org.json.JSONObject

/**
 * #2038 3a the page load policy, shown and changed in Configs > Cache & Data and kept in files/[FILE]:
 *  - [Mode.PREFETCH] "Prefetch on Wi-Fi" (the default, what the app did before): the declared background job fills the pages on an unmetered network;
 *  - [Mode.LAZY] "Lazy load": no background fill at all; a page and its assets are stored only when the page is opened (still once and kept;
 *    the unmetered rules of #2028 are unchanged).
 * One page may override the app-wide mode. Honoured by [LnktreePrefetchScheduler] and [LnktreePrefetchWorker] (the background job plans only
 * the pages whose mode is PREFETCH, and is not scheduled when there is none) and by [PageFetchQueue] (the section pager fills a lazy page only
 * when it is the page on screen).
 */
object LoadPolicy {
    enum class Mode(val id: String) {
        PREFETCH("prefetch_wifi"), LAZY("lazy");
        companion object { fun of(id: String?): Mode? = values().firstOrNull { it.id == id } }
    }

    data class Choice(val mode: Mode = Mode.PREFETCH, val overrides: Map<String, Mode> = emptyMap()) {
        /** The mode of one page: its own override, else the app-wide mode. */
        fun of(pageId: String): Mode = overrides[pageId] ?: mode
        fun lazy(pageId: String): Boolean = of(pageId) == Mode.LAZY
        /** The pages the background job may fill: every page whose mode is PREFETCH, in the given order. */
        fun background(pages: List<LnktreePage>): List<LnktreePage> = pages.filter { !lazy(it.id) }
        /** False = no page may be filled in the background, so the background job is not scheduled at all. */
        val anyBackground: Boolean get() = mode == Mode.PREFETCH || overrides.values.any { it == Mode.PREFETCH }
        fun withMode(m: Mode): Choice = copy(mode = m)
        /** [m] null = the page follows the app-wide mode again. */
        fun withPage(pageId: String, m: Mode?): Choice = copy(overrides = if (m == null) overrides - pageId else overrides + (pageId to m))
    }

    const val FILE = "load-policy.json"

    /** A missing, unreadable or unknown value is the default (Prefetch on Wi-Fi, no override). */
    fun parse(text: String): Choice = try {
        val o = JSONObject(text)
        val pages = o.optJSONObject("pages") ?: JSONObject()
        Choice(Mode.of(o.optString("mode")) ?: Mode.PREFETCH, pages.keys().asSequence().mapNotNull { k -> Mode.of(pages.optString(k))?.let { k to it } }.toMap())
    } catch (e: JSONException) { Choice() }

    fun json(c: Choice): String = JSONObject().put("mode", c.mode.id).put("pages", JSONObject().also { p -> c.overrides.toSortedMap().forEach { (k, v) -> p.put(k, v.id) } }).toString()

    fun read(f: File): Choice = if (f.isFile) runCatching { parse(f.readText()) }.getOrDefault(Choice()) else Choice()
    fun write(f: File, c: Choice) { f.parentFile?.mkdirs(); val t = File(f.parentFile, f.name + ".tmp"); t.writeText(json(c)); if (!t.renameTo(f)) { f.writeText(json(c)); t.delete() } }

    @Volatile private var cached: Choice? = null
    fun file(ctx: Context): File = File(ctx.applicationContext.filesDir, FILE)
    /** The choice in force (read once per process, then kept in memory; [set] replaces it). */
    fun current(ctx: Context): Choice = cached ?: read(file(ctx)).also { cached = it }

    /** Keeps [c] and applies it at once: no PREFETCH page left = the background job is cancelled; otherwise it is scheduled (it plans only the PREFETCH pages). */
    fun set(ctx: Context, c: Choice) {
        write(file(ctx), c); cached = c
        if (c.anyBackground) LnktreePrefetchScheduler.schedule(ctx, "policy") else LnktreePrefetchScheduler.cancel(ctx)
    }
}
