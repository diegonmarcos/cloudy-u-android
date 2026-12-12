package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.C3BotFeedJson
import com.diegonmarcos.superapp.chat.FeedException
import com.diegonmarcos.superapp.chat.FeedItem
import com.diegonmarcos.superapp.chat.FeedPage
import com.diegonmarcos.superapp.chat.FeedTransport
import java.io.IOException
import java.net.URLEncoder
import org.json.JSONObject

/**
 * #2103 THE FEED'S SERVER HALVES that Cloud SI reads (c3-public-api `/c3bot/feed...` over the relay): P3 the history before a cursor
 * ("Load older" past the phone's copy), P8 the server's search over the whole stored feed, P4 one read mark per chat on the server.
 * Kept in this app (not libs:chat) so the change ships Cloud SI alone. Every call BLOCKS.
 */
interface FeedHistoryApi {
    /** GET feed?before=: the page just older than [before], oldest first; `cursor` is the oldest seq returned. */
    fun older(before: Long, limit: Int): FeedPage
    /** GET feed/search?q=: newest first. */
    fun search(q: String, limit: Int): List<FeedItem>
    /** POST feed/read: my read mark of one chat ([chatId] null = the DM, [threadId] null = General); the server never moves it back. */
    fun markRead(chatId: String?, threadId: Int?, seq: Long)
}

/**
 * The same rules as the feed client ([com.diegonmarcos.superapp.chat.C3BotFeedClient]): [bases] in order over [transport] (mesh first,
 * public second), the bearer on every base and leg, a redirect never followed (a 3xx is the sign-in page: an error), a network failure
 * or a 5xx (or any refusal but the last base's) moves to the next base; no bearer means no request at all.
 */
class FeedHistoryClient(
    private val bases: List<String>,
    private val transport: FeedTransport,
    private val bearer: () -> String,
) : FeedHistoryApi {
    override fun older(before: Long, limit: Int): FeedPage = C3BotFeedJson.page(call("GET", "?before=$before&limit=$limit", null))

    override fun search(q: String, limit: Int): List<FeedItem> =
        C3BotFeedJson.page(call("GET", "/search?q=${URLEncoder.encode(q, "UTF-8")}&limit=$limit", null)).items

    override fun markRead(chatId: String?, threadId: Int?, seq: Long) {
        val b = JSONObject().put("seq", seq)
        if (chatId != null) b.put("chat_id", chatId)
        if (threadId != null) b.put("thread_id", threadId)
        call("POST", "/read", b.toString())
    }

    private fun call(method: String, path: String, body: String?): String {
        val token = bearer()
        if (token.isBlank()) throw FeedException(0, "The fleet bearer is not on this phone", missingBearer = true)
        val list = bases.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }
        if (list.isEmpty()) throw FeedException(0, "No feed address is declared")
        val headers = mapOf("Authorization" to "Bearer $token", "Accept" to "application/json")
        var refusal: FeedException? = null
        var last: Throwable? = null
        for ((i, b) in list.withIndex()) {
            val isLast = i == list.lastIndex
            try {
                val r = transport.exchange(method, b + path, headers, body?.toByteArray(Charsets.UTF_8), if (body != null) "application/json" else null, 20_000)
                if (r.code in 200..299) return r.body.toString(Charsets.UTF_8)
                val e = FeedException(r.code, "The feed answered ${r.code}", r.body.toString(Charsets.UTF_8).take(200), r.location)
                if (isLast) throw e
                if (r.code !in 500..599) refusal = e
                last = e
            } catch (e: FeedException) {
                throw e
            } catch (e: IOException) {
                last = e
            }
        }
        throw refusal ?: (last as? FeedException) ?: FeedException(0, "The feed did not answer")
    }
}
