package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetIOException

/** What the app calls itself to the sources it asks. */
const val FIN_AGENT = "Capital-Stack-FinTerminal"

/** A GET that answers the body text or throws [FleetIOException]. The app's one network seam; the tests give it a fake. */
interface Http {
    suspend fun get(url: String): String

    /** A bodiless POST (the container actions); the answer's text. */
    suspend fun post(url: String): String

    /** #1416 a request with its own headers (a declared User-Agent, a key header) and an optional JSON body (POST when present). */
    suspend fun send(url: String, headers: Map<String, String>, body: String?): String = if (body == null) get(url) else throw FleetIOException("no body support")
}

/**
 * Remembers an answer for [ttlMs], or for [ttlFor] of its address when that names a longer one (a source's declared schedule.ttl_s), so two panels
 * reading the same series (or a re-opened dashboard) cost one request and a rate-limited source is never asked more often than declared.
 */
class CachedHttp(
    private val inner: Http,
    private val ttlMs: Long = 60_000L,
    ttlFor: (String) -> Long? = { null },
    private val clock: () -> Long = { FleetClock.nowMs() },
) : Http {
    private val seen = platformCache<String, Pair<Long, String>>()

    // kept in the platform cache: it is set after construction and read by the threads that load panels
    private val declared = platformCache<Unit, (String) -> Long?>().also { it[Unit] = ttlFor }
    var ttlFor: (String) -> Long?
        get() = declared.getValue(Unit)
        set(value) { declared[Unit] = value }

    private fun ttl(url: String): Long = maxOf(ttlMs, ttlFor(url) ?: 0L)

    /** Forgets the answers kept for the default time, so a refresh asks those sources again; one kept longer (a declared schedule) stays. */
    fun clear() {
        seen.keys.filter { ttl(it) <= ttlMs }.forEach { seen.remove(it) }
    }

    override suspend fun get(url: String): String {
        val now = clock()
        seen[url]?.let { (at, body) -> if (now - at < ttl(url)) return body }
        val body = inner.get(url)
        seen[url] = now to body
        return body
    }

    override suspend fun post(url: String): String = inner.post(url).also { seen.clear() }
}

/** Answers `asset:<name>` from [read] (a file declared in the app's data/ folder, e.g. the central bank calendar); anything else goes to [inner]. */
class AssetHttp(private val inner: Http, private val read: (String) -> String) : Http {
    override suspend fun get(url: String): String =
        if (url.startsWith(ASSET)) try { read(url.removePrefix(ASSET)) } catch (e: Exception) { throw FleetIOException("asset ${url.removePrefix(ASSET)}") } else inner.get(url)

    override suspend fun post(url: String): String = inner.post(url)

    companion object {
        const val ASSET = "asset:"
    }
}
