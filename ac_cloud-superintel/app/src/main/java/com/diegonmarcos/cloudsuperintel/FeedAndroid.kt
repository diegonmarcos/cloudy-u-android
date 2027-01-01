package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.chat.C3BotFeedClient
import com.diegonmarcos.superapp.chat.FeedItem
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/* The Android half of the C3 Bot feed: its files, its credential and shared transport, and the thread of its live reads. */

/**
 * [FeedStore] over JSON files in the app's private storage (files/si-feed-state.json for the read state and the cursor, files/si-feed-items.json
 * for the items, written whole through a temp file; no preferences store, nothing secret in either).
 */
class PrefsFeedStore(ctx: Context) : FeedStore {
    private val f = java.io.File(ctx.filesDir, "si-feed-state.json")
    private val itemsFile = java.io.File(ctx.filesDir, "si-feed-items.json")
    private val lock = Any()
    private fun load(): JSONObject = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    private fun save(o: JSONObject) { runCatching { f.writeText(o.toString()) } }
    override fun reads(): Map<String, Long> = synchronized(lock) { load().optJSONObject("reads")?.let { r -> r.keys().asSequence().associateWith { r.optLong(it) } }.orEmpty() }
    override fun setRead(channelId: String, n: Long) = synchronized(lock) { val o = load(); save(o.put("reads", (o.optJSONObject("reads") ?: JSONObject()).put(channelId, n))); Unit }
    override var baselined: Boolean
        get() = synchronized(lock) { load().optBoolean("baselined") }
        set(v) { synchronized(lock) { save(load().put("baselined", v)) } }
    override var cursor: Long
        get() = synchronized(lock) { load().optLong("cursor") }
        set(v) { synchronized(lock) { save(load().put("cursor", v)) } }
    override fun items(): List<FeedItem> = synchronized(lock) { FeedItemsCodec.decode(runCatching { itemsFile.readText() }.getOrNull()) }
    override fun saveItems(items: List<FeedItem>) = synchronized(lock) {
        runCatching {
            val tmp = java.io.File(itemsFile.path + ".tmp"); tmp.writeText(FeedItemsCodec.encode(items))
            if (!tmp.renameTo(itemsFile)) { itemsFile.writeText(tmp.readText()); tmp.delete() }
        }; Unit
    }
}

/** Cloud Account's generic "enter it" sentence for a missing credential becomes the delivery state; any other line (refusal, not installed) stays. */
fun FeedBackend.Companion.deliveryLine(c: AppCredentialsContract.Credential): String =
    if (!c.present && c.line == AppCredentialsContract.missing("The fleet bearer")) NOT_DELIVERED else c.line

/**
 * The real feed: the fleet bearer from Cloud Account; #2103 every call over the fleet's shared transport ([FleetFeedTransport]): the
 * catalogue's c3-public-api pair mesh first, then its c3-pvt public address, then the older edge route ([TopicsDecl.feedPublicBase]).
 */
fun FeedBackend.Companion.create(ctx: Context, decl: TopicsDecl): FeedBackend {
    val bearer = {
        AccountClient.credential(ctx, BEARER_ID, "The fleet bearer").let { it.value to deliveryLine(it) }
    }
    FleetFeedPair.ensure(com.diegonmarcos.superapp.fleetendpoints.FleetTransport.router, BuildConfig.FEED_PUBLIC_URL, BuildConfig.FEED_MESH_URL, decl.feedPath)
    val bases = FleetFeedPair.bases(BuildConfig.FEED_PUBLIC_URL, decl.feedPublicBase, decl.feedPath)
    return FeedBackend(C3BotFeedClient(bases, FleetFeedTransport()) { bearer().first }, decl, PrefsFeedStore(ctx), bearer)
}

/** A daemon thread holding one long-poll after another. */
internal actual fun feedLive(sleep: ((Long) -> Unit)?, step: FeedStep): AutoCloseable {
    val closed = AtomicBoolean(false)
    val t = Thread({
        while (!closed.get()) {
            val rest = step(FeedBackend.LONG_POLL_S, closed::get) ?: break
            if (rest > 0) runCatching { sleep?.invoke(rest) ?: Thread.sleep(rest) }
        }
    }, "si-feed-live")
    t.isDaemon = true; t.start()
    return AutoCloseable { closed.set(true); t.interrupt() }
}
