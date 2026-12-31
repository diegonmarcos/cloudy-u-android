package com.diegonmarcos.cgomniverse

import com.diegonmarcos.cgomniverse.ui.Pinned
import com.diegonmarcos.cloudlib.web.MirrorScope
import com.diegonmarcos.cloudlib.web.PinLog
import com.diegonmarcos.cloudlib.web.SiteCache
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONObject

/**
 * #2510 the ONE offline store of the app, in its private storage (Android never evicts it): under [root], a world's release
 * bundle (site/<id>, [WorldBundles]) and every request the world made (recorded/<id>, a [SiteCache] keyed by URL with content
 * type and headers). The WebView's HTTP cache is not relied on. The first request is fetched once and stored as it streams to
 * the page; every later one is answered from here and refreshed in the background. Download for offline fills the same store.
 * Plain java.io, so the JVM suite runs it against a local server.
 */
class WorldStore(
    private val root: File,
    private val cookiesOf: (String) -> String? = { null },
    private val setCookie: (String, String) -> Unit = { _, _ -> },
    /** May a background refresh move bytes now (BackgroundNet: unmetered only). */
    private val mayRefresh: () -> Boolean = { true },
    private val background: (() -> Unit) -> Unit = { job -> pool.execute(job) },
) {
    class Request(val url: String, val method: String = "GET", val headers: Map<String, String> = emptyMap(), val mainFrame: Boolean = false) {
        fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
    }

    /** [fromStore] = answered from the device, not from the network. */
    class Answer(val status: Int, val mime: String, val encoding: String?, val headers: Map<String, String>, val body: InputStream, val fromStore: Boolean)

    val bundles = WorldBundles(root)

    private fun dir(id: String) = File(root, "recorded/$id")
    fun cache(id: String) = SiteCache(dir(id))

    fun bytes(id: String): Long = bundles.bytes(id) + dir(id).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun worlds(): List<String> = (File(root, "recorded").list().orEmpty().toList() + File(root, "site").list().orEmpty()).distinct().sorted()

    fun clear(id: String) {
        if (!ID.matches(id)) return
        dir(id).deleteRecursively()
        bundles.delete(id)
        asked.removeAll { it.startsWith("${root.path} $id ") }
    }

    /** A copy an earlier build kept under [legacy]/<host> becomes [id]'s record, once. */
    fun adopt(id: String, legacy: File, url: String) {
        val host = hostOf(url) ?: return
        val from = File(legacy, host)
        val to = File(dir(id), host)
        if (from.isDirectory && !to.exists()) { to.parentFile?.mkdirs(); from.renameTo(to) }
    }

    fun holds(id: String, url: String): Boolean = hostOf(url)?.let { cache(id).lookup(it, url) } != null

    /**
     * The answer for one request of world [id]; null = the WebView's own network stack takes it (a POST, a websocket, an event
     * stream, a request with credentials of its own, a media stream not yet stored, or nothing to answer with). [online] false
     * also answers a cache-defeating query that was never stored with the newest stored query of its path; [refresh] = the user
     * asked to reload, so the live answer comes first and the stored one only when it fails.
     */
    fun answer(id: String, r: Request, online: Boolean, refresh: Boolean = false): Answer? {
        if (!ID.matches(id) || r.method != "GET" || !(r.url.startsWith("https://") || r.url.startsWith("http://"))) return null
        if (r.header("Authorization") != null || r.header("Accept").orEmpty().contains("text/event-stream")) return null
        val url = SiteCache.normalise(r.url)
        val host = hostOf(url) ?: return null
        val c = cache(id)
        fun held(anyQuery: Boolean): Answer? = c.serve(host, url, r.header("Range"), r.header("Origin"), anyQuery)?.let {
            PinLog.add(if (anyQuery) PinLog.SERVED_NEWEST else PinLog.SERVED, url, 0L, "${it.body.size} bytes")
            Answer(it.status, it.mime, it.encoding, it.headers, ByteArrayInputStream(it.body), true)
        }
        if (!refresh || !online) held(false)?.let { if (online) update(id, r, url, host); return it }
        if (!online) return held(true)
        PinLog.add(PinLog.LIVE, url, -1L, if (refresh) "reload" else "not in the copy yet")
        // a media element asks in ranges and re-asks as it seeks: the network streams it, the whole file is stored behind
        if (!Pinned.handles(host, host, r.header("Range"), r.header("Accept-Encoding"))) { update(id, r, url, host); return null }
        return runCatching { fetch(c, host, url, r) }.getOrNull() ?: held(true)
    }

    /** Fetched once: what the page reads is what is stored, committed only when the body arrived whole. */
    private fun fetch(c: SiteCache, host: String, url: String, r: Request): Answer? {
        val (conn, last) = open(url, r, null)
        if (last != url && r.mainFrame) { conn.disconnect(); return stub(c, host, url, last) }
        val code = conn.responseCode
        if (code < 200 || code in 300..399) { conn.disconnect(); return null }
        val headers = conn.headerFields.filterKeys { it != null }.mapValues { it.value.last() }
        val type = conn.contentType.orEmpty()
        val mime = SiteCache.mimeFor(url, type)
        val raw = (if (code >= 400) conn.errorStream else conn.inputStream) ?: ByteArrayInputStream(ByteArray(0))
        val body = if (code != 200) raw else Recording(raw, conn.contentLengthLong) { bytes ->
            c.put(host, url, 200, mime, SiteCache.keepHeaders(headers), bytes)
            PinLog.add(PinLog.RECORDED, url, -1L, "${bytes.size} bytes")
        }
        return Answer(code, mime, SiteCache.charsetOf(type), headers.filterKeys { k -> HOP.none { it.equals(k, true) } }, body, false)
    }

    /** A redirected document: the page must load at its real address, or its relative addresses resolve against the wrong one. */
    private fun stub(c: SiteCache, host: String, url: String, to: String): Answer {
        val page = "<!doctype html><meta charset=utf-8><script>location.replace(${JSONObject.quote(to)})</script>".toByteArray()
        c.put(host, url, 200, "text/html", emptyMap(), page)
        return Answer(200, "text/html", "utf-8", emptyMap(), ByteArrayInputStream(page), false)
    }

    /** Refreshes a stored (or streamed) address behind the page, once per app run. */
    private fun update(id: String, r: Request, url: String, host: String) {
        val key = "${root.path} $id $url"
        if (!asked.add(key)) return
        background {
            val stored = runCatching { if (mayRefresh()) { store(cache(id), host, url, r, follow = true); true } else false }.getOrDefault(false)
            if (!stored) asked.remove(key)
        }
    }

    /**
     * One background fetch into the copy. A changed document is committed only after the same-origin files it names are held,
     * so the copy never holds a page that points at files it does not have (#1662).
     */
    private fun store(c: SiteCache, host: String, url: String, r: Request, follow: Boolean) {
        val old = c.lookup(host, url)
        val (conn, last) = open(url, r, old?.headers?.entries?.firstOrNull { it.key.equals("ETag", true) }?.value)
        try {
            if (last != url && r.mainFrame) { stub(c, host, url, last); return }
            if (conn.responseCode != 200 || conn.contentLengthLong > MAX_BODY) return
            val headers = conn.headerFields.filterKeys { it != null }.mapValues { it.value.last() }
            val mime = SiteCache.mimeFor(url, conn.contentType.orEmpty())
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BODY) return
                }
            }
            val body = out.toByteArray()
            if (follow && old != null && old.hash != SiteCache.sha256(body) && Pinned.networkFirst(r.mainFrame, r.header("Accept"))) {
                MirrorScope.links(url, body.decodeToString(), mime).take(MAX_LINKS).forEach {
                    val link = SiteCache.normalise(it)
                    if (c.lookup(host, link) == null) store(c, host, link, Request(link), follow = false)
                }
            }
            c.put(host, url, 200, mime, SiteCache.keepHeaders(headers), body)
        } finally {
            conn.disconnect()
        }
    }

    /** The connection that answered [url] after its redirects, and the address it ended at. */
    private fun open(url: String, r: Request, etag: String?): Pair<HttpURLConnection, String> {
        var at = url
        repeat(MAX_REDIRECTS) {
            val c = URL(at).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.useCaches = false
            c.instanceFollowRedirects = false
            r.headers.filterKeys { k -> OWN.none { it.equals(k, true) } }.forEach { (k, v) -> c.setRequestProperty(k, v) }
            cookiesOf(at)?.let { c.setRequestProperty("Cookie", it) }
            etag?.let { c.setRequestProperty("If-None-Match", it) }
            val code = c.responseCode
            c.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }.forEach { e -> e.value.forEach { setCookie(at, it) } }
            val to = c.getHeaderField("Location")
            if (code !in REDIRECTS || to == null) return c to at
            c.disconnect()
            at = URL(URL(at), to).toString()
        }
        throw IOException("too many redirects: $url")
    }

    /** Passes [input] through and hands the whole body to [commit] at its end; a body cut short or too large is not stored. */
    private class Recording(input: InputStream, private val expected: Long, private val commit: (ByteArray) -> Unit) : FilterInputStream(input) {
        private val source = input
        private var copy: ByteArrayOutputStream? = ByteArrayOutputStream()

        override fun read(): Int = source.read().also { if (it < 0) done() else take { o -> o.write(it) } }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            source.read(b, off, len).also { n -> if (n < 0) done() else take { o -> o.write(b, off, n) } }

        private fun take(write: (ByteArrayOutputStream) -> Unit) {
            copy?.let { write(it); if (it.size() > MAX_BODY) copy = null }
        }

        private fun done() {
            val c = copy ?: return
            copy = null
            if (expected < 0 || c.size().toLong() == expected) runCatching { commit(c.toByteArray()) }
        }
    }

    companion object {
        private const val MAX_BODY = 48L * 1024 * 1024
        private const val MAX_REDIRECTS = 6
        private const val MAX_LINKS = 100
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val ID = Regex("[a-z0-9][a-z0-9-]{0,63}")

        /** Request headers the store sets itself (or must not send: a stored answer is always a whole, plain 200). */
        private val OWN = listOf("Range", "Accept-Encoding", "If-None-Match", "If-Modified-Since", "If-Range", "Cookie")
        private val HOP = listOf("Content-Length", "Content-Encoding", "Transfer-Encoding", "Set-Cookie", "Connection")

        private val pool by lazy { Executors.newFixedThreadPool(2) { r -> Thread(r, "world-store").apply { isDaemon = true } } }
        private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()

        fun hostOf(url: String): String? = runCatching { URL(url).host }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { MirrorScope.hostKey(it) }
    }
}
