package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.PureCodec

/**
 * #1539 where the price boards read their quotes: the baked snapshot (data/quotes-snapshot.json) with the quotes the last refresh got over it (the later timestamp wins).
 * A refresh runs when a page opens or is pulled, never on a timer; a symbol asked within the declared TTL is not asked again. Only the source's own answers are kept: a symbol
 * that does not answer stays as it was (the baked quote with its timestamp, or n/a).
 */
object QuotesStore {
    const val DECL = "quotes.json"
    const val SNAPSHOT = "quotes-snapshot.json"

    private val live = platformCache<String, Quote>()
    private val askedAt = platformCache<String, Long>()

    fun decl(ctx: FleetContext): QuotesDecl = QuotesDecl.parse(AssetData.read(ctx, DECL))

    fun snapshot(ctx: FleetContext): QuotesSnapshot = QuotesSnapshot.parse(AssetData.read(ctx, SNAPSHOT)).overlay(live)

    /** #1663 the quotes the source answered with in this process, by symbol (the index holdings: nothing baked stands behind them). */
    fun liveQuotes(): Map<String, Quote> = HashMap(live)

    /** Asks the source for [symbols] (those not asked within the TTL unless [force]); returns how many answered. Blocking: call off the main thread. */
    suspend fun refresh(decl: QuotesDecl, symbols: List<String>, force: Boolean, http: Http = platformHttp(4_000_000), now: () -> Long = { FleetClock.nowMs() }): Int {
        val t = now()
        val todo = symbols.distinct().filter { force || t - (askedAt[it] ?: 0L) >= decl.ttlSeconds * 1000L }
        if (todo.isEmpty()) return 0
        var answered = 0
        platformParallel(6, 120_000L, todo.map { s ->
            suspend {
                val url = decl.source.url.replace("{symbol}", PureCodec.encode(s))
                val q = runCatching { Quotes.parseChart(http.send(url, mapOf("User-Agent" to decl.source.userAgent), null)) }.getOrNull()
                askedAt[s] = t
                if (q != null) { live[s] = q; platformLocked(live) { answered++ } }
            }
        })
        var got = 0
        platformLocked(live) { got = answered }
        return got
    }
}
