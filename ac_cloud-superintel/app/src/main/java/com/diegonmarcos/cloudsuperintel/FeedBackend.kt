package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.chat.C3BotFeedApi
import com.diegonmarcos.superapp.chat.C3BotFeedClient
import com.diegonmarcos.superapp.chat.FeedException
import com.diegonmarcos.superapp.chat.FeedFile
import com.diegonmarcos.superapp.chat.FeedItem
import com.diegonmarcos.superapp.chat.MattermostPoll
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import org.json.JSONObject
import java.util.UUID

/** #2092 Where the app keeps what it read of the feed: per chat, how many items I have seen (the read state; the feed has no server-side one). */
interface FeedStore {
    fun reads(): Map<String, Long>
    fun setRead(channelId: String, n: Long)
    /** true once the first full load set every chat's baseline (the history before this install is not "unread"). */
    var baselined: Boolean
}

/** [FeedStore] over one JSON file in the app's private storage (files/si-feed-state.json; no preferences store, nothing secret in it). */
class PrefsFeedStore(ctx: Context) : FeedStore {
    private val f = java.io.File(ctx.filesDir, "si-feed-state.json")
    private val lock = Any()
    private fun load(): JSONObject = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    private fun save(o: JSONObject) { runCatching { f.writeText(o.toString()) } }
    override fun reads(): Map<String, Long> = synchronized(lock) { load().optJSONObject("reads")?.let { r -> r.keys().asSequence().associateWith { r.optLong(it) } }.orEmpty() }
    override fun setRead(channelId: String, n: Long) = synchronized(lock) { val o = load(); save(o.put("reads", (o.optJSONObject("reads") ?: JSONObject()).put(channelId, n))); Unit }
    override var baselined: Boolean
        get() = synchronized(lock) { load().optBoolean("baselined") }
        set(v) { synchronized(lock) { save(load().put("baselined", v)) } }
}

/**
 * #2092 THE C3 BOT AS A CHAT SOURCE, WITHOUT MATTERMOST: reads the c3bot-relay feed through c3-public-api (mesh first, then the public edge)
 * with the fleet bearer Cloud Account delivers, and presents it as the same channels [TopicsModel] already derives its groups from: the
 * direct chat ([DM_ID]) and one channel per topic of the declared C3 Bot group (plus any topic the server adds), each carrying the group
 * marker line the declaration's grammar defines. Polls vote through the feed. Pure over [C3BotFeedApi], [FeedStore] and the bearer, so the
 * JVM tests run it against fakes.
 */
class FeedBackend(
    private val api: C3BotFeedApi,
    private val decl: TopicsDecl,
    private val store: FeedStore,
    /** The fleet bearer and the sentence naming where it is filed when it is missing. */
    private val bearer: () -> Pair<String, String>,
    private val idGen: () -> String = { UUID.randomUUID().toString() },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : ChatBackend {
    /** Who I am in the feed (the composite sets these to the chat account's when it is signed in, so polls list one voter name). */
    @Volatile var meId: String = "me"
    @Volatile var meName: String = "me"

    private val lock = Any()
    private val byId = LinkedHashMap<String, FeedItem>()
    private var cursor = 0L
    private var down = ""

    private val group get() = decl.groups.firstOrNull()

    private fun topicChannelName(topic: String): String = decl.channelName(group?.g.orEmpty(), topic)
    private fun channelOf(i: FeedItem): String = if (i.surface == "group" && group != null) FEED_PREFIX + topicChannelName(i.topic ?: group!!.topics.firstOrNull()?.t.orEmpty()) else DM_ID
    private fun topicOf(channelId: String): String? =
        if (channelId == DM_ID || group == null) null else channelId.removePrefix(FEED_PREFIX).let { n -> (group!!.topics.map { it.t } + seenTopics()).firstOrNull { topicChannelName(it) == n } }
    private fun seenTopics(): List<String> = synchronized(lock) { byId.values.mapNotNull { it.topic }.distinct() }

    override fun notes(): Map<String, String> = if (down.isEmpty()) emptyMap() else mapOf(Sources.FEED to down)

    override fun connect(): ChatBackend.Link {
        val (tok, missing) = bearer()
        if (tok.isBlank()) { down = missing.ifBlank { NOT_DELIVERED }; return ChatBackend.Link.Down(down) }
        return try {
            val page = api.read(synchronized(lock) { cursor }, 0, 500)
            ingest(page.items); synchronized(lock) { cursor = maxOf(cursor, page.cursor) }
            if (!store.baselined) { channelsNow().forEach { store.setRead(it.id, it.total) }; store.baselined = true }
            down = ""
            ChatBackend.Link.Up(meId, meName)
        } catch (e: FeedException) {
            down = if (e.code in 400..499) "The ${decl.botName} feed refused the fleet bearer" else "The ${decl.botName} feed did not answer"
            ChatBackend.Link.Down(down)
        } catch (e: Exception) {
            down = "The ${decl.botName} feed did not answer"; ChatBackend.Link.Down(down)
        }
    }

    private fun ingest(items: List<FeedItem>): List<Pair<FeedItem, Boolean>> = synchronized(lock) {
        items.sortedBy { it.seq }.map { i -> val known = byId.containsKey(i.id); byId[i.id] = i; i to known }
    }

    private fun marker(topic: String, label: String, order: Int, icon: String, pin: Boolean): String {
        val g = group ?: return ""
        return decl.prefix + JSONObject().put("v", decl.version).put("g", g.g).put("gn", g.gn).put("t", topic).put("l", label).put("o", order).put("i", icon).put("pin", pin).put("gen", false).put("ca", false)
    }

    private fun channelsNow(): List<ChatChannel> {
        val g = group
        val counts = synchronized(lock) { byId.values.groupingBy { channelOf(it) }.eachCount() }
        val out = ArrayList<ChatChannel>()
        out += ChatChannel(DM_ID, decl.dmUser, "", (counts[DM_ID] ?: 0).toLong(), Sources.FEED, "feed", decl.dmLabel)
        if (g != null) {
            for (t in g.topics) out += ChatChannel(FEED_PREFIX + topicChannelName(t.t), topicChannelName(t.t), marker(t.t, t.l, t.o, t.i, t.pin), (counts[FEED_PREFIX + topicChannelName(t.t)] ?: 0).toLong(), Sources.FEED, "feed")
            val extra = synchronized(lock) { byId.values.filter { it.surface == "group" && it.topic != null && g.topics.none { t -> t.t == it.topic } }.associate { it.topic!! to (it.topicLabel ?: it.topic!!) } }
            var o = 100
            for ((t, l) in extra) out += ChatChannel(FEED_PREFIX + topicChannelName(t), topicChannelName(t), marker(t, l, o++, "", false), (counts[FEED_PREFIX + topicChannelName(t)] ?: 0).toLong(), Sources.FEED, "feed")
        }
        return out
    }

    /** The C3 Bot's channels: the DM is returned by [directChannel], so this lists the group's topics only. */
    override fun publicChannels(): List<ChatChannel> = channelsNow().filter { it.id != DM_ID }
    override fun directChannel(username: String): ChatChannel? = channelsNow().firstOrNull { it.id == DM_ID }
    override fun readCounts(): Map<String, Long> = store.reads()
    override fun join(channelId: String) {}

    private fun post(i: FeedItem): ChatPost {
        val poll = i.poll?.let { p ->
            MattermostPoll(
                pollId = p.pollId, telegramPollId = p.telegramPollId, question = p.question, options = p.options, multiple = p.multiple, closed = false,
                votes = p.chosen.filter { it in p.options.indices }.associateWith { listOf(meName) }, actionIds = p.options.indices.map { "a$it" },
            )
        }
        val files = i.file?.takeIf { !it.expired }?.let { listOf(ChatFile(i.id, it.name, it.size, it.mime)) }.orEmpty()
        return ChatPost(i.id, channelOf(i), if (i.kind == "owner") meId else i.from, i.text, i.atMs, false, poll, i.replyTo.orEmpty(), i.reactions.map { ChatReaction(it, 1, true) }, files)
    }

    override fun posts(channelId: String, limit: Int): List<ChatPost> =
        synchronized(lock) { byId.values.filter { channelOf(it) == channelId } }.sortedBy { it.atMs }.takeLast(limit).map { post(it) }

    override fun send(channelId: String, text: String, replyTo: String): ChatPost {
        val id = "own-" + idGen()
        val topic = topicOf(channelId)
        if (channelId != DM_ID && topic == null) error("This topic is not on the feed")
        val stored = api.send(text, topic, replyTo.ifEmpty { null }, id)
        val now = System.currentTimeMillis()
        val item = FeedItem(0, stored, now, 1, "owner", if (topic == null) "dm" else "group", "", null, topic, null, "me", text, replyTo.ifEmpty { null })
        return post(item)
    }

    /** Only the bot's id is the feed's to name; every other id is left to the source that knows it. */
    override fun usernames(ids: Set<String>): Map<String, String> = ids.filter { it == decl.dmUser }.associateWith { decl.dmLabel }

    override fun markRead(channelId: String) {
        store.setRead(channelId, channelsNow().firstOrNull { it.id == channelId }?.total ?: return)
    }

    /** The poll's buttons toggle like Cloud Chat's: pressing an option I hold takes it back; a single-choice poll moves the vote. */
    override fun vote(postId: String, actionId: String) {
        val item = synchronized(lock) { byId[postId] } ?: error("no such poll")
        val p = item.poll ?: error("not a poll")
        val idx = actionId.removePrefix("a").toIntOrNull()?.takeIf { it in p.options.indices } ?: error("no such option")
        val next = if (idx in p.chosen) p.chosen - idx else if (p.multiple) (p.chosen + idx).sorted() else listOf(idx)
        api.answer(p.pollId, next)
        synchronized(lock) { byId[postId] = item.copy(poll = p.copy(chosen = next)) }
    }

    override fun react(postId: String, emoji: String, on: Boolean) {
        val item = synchronized(lock) { byId[postId] } ?: error("no such item")
        api.react(postId, emoji, on)
        synchronized(lock) { byId[postId] = item.copy(reactions = if (on) (item.reactions + emoji).distinct() else item.reactions - emoji) }
    }

    /** #2092 The owner sends a file to the DM or a group topic through the feed; the item is shown at once as mine with its file. */
    override fun attach(channelId: String, name: String, bytes: ByteArray, caption: String, replyTo: String): ChatPost {
        val id = "own-" + idGen()
        val topic = topicOf(channelId)
        if (channelId != DM_ID && topic == null) error("This topic is not on the feed")
        val mime = mimeOf(name)
        val stored = api.sendFile(name, mime, bytes, caption, topic, replyTo.ifEmpty { null }, id)
        val item = FeedItem(0, stored, System.currentTimeMillis(), 1, "owner", if (topic == null) "dm" else "group", "", null, topic, null, "me", caption, replyTo.ifEmpty { null }, file = FeedFile(name, bytes.size.toLong(), mime, caption))
        return post(item)
    }

    override fun download(file: ChatFile): ByteArray = api.file(file.id)

    /** true when [id] (a post or file id) is one of the feed's items. */
    fun owns(id: String): Boolean = synchronized(lock) { byId.containsKey(id) }

    override fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit): AutoCloseable {
        val closed = java.util.concurrent.atomic.AtomicBoolean(false)
        val t = Thread({
            var attempt = 0
            while (!closed.get()) {
                try {
                    val page = api.read(synchronized(lock) { cursor }, LONG_POLL_S, 200)
                    onState(true); attempt = 0
                    val before = channelsNow().map { it.id }.toSet()
                    val got = ingest(page.items)
                    synchronized(lock) { cursor = maxOf(cursor, page.cursor) }
                    if (channelsNow().any { it.id !in before }) onEvent(ChatLive.ChannelsChanged)
                    for ((i, known) in got) { val p = post(i); onEvent(if (known) ChatLive.Edited(p) else ChatLive.Posted(p)) }
                } catch (e: Exception) {
                    if (closed.get()) break
                    onState(false); attempt++
                    runCatching { sleep(minOf(30_000L, 1_000L shl attempt.coerceIn(0, 5))) }
                }
            }
        }, "si-feed-live")
        t.isDaemon = true; t.start()
        return AutoCloseable { closed.set(true); t.interrupt() }
    }

    companion object {
        const val DM_ID = "feed:direct"
        const val FEED_PREFIX = "feed:"
        const val LONG_POLL_S = 20

        /** The type of a file the owner attaches, from its name (the picker hands over a name and bytes only). */
        fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"
            "pdf" -> "application/pdf"; "txt", "log" -> "text/plain"; "md" -> "text/markdown"; "json" -> "application/json"
            "csv" -> "text/csv"; "html", "htm" -> "text/html"; "mp4" -> "video/mp4"; "mp3" -> "audio/mpeg"; "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
        const val BEARER_ID = "fleet.bearer"
        /** #2092 P8 the delivery state shown while the vault has not filed the bearer: nothing is typed, Cloud Account files it from the vault bundle on Connect/Import. */
        const val NOT_DELIVERED = "The fleet bearer has not been delivered yet: Cloud Account files it from the vault on its next vault Connect"

        /** Cloud Account's generic "enter it" sentence for a missing credential becomes the delivery state; any other line (refusal, not installed) stays. */
        fun deliveryLine(c: AppCredentialsContract.Credential): String =
            if (!c.present && c.line == AppCredentialsContract.missing("The fleet bearer")) NOT_DELIVERED else c.line

        /** The real feed: the fleet bearer from Cloud Account, mesh address first (when the fleet catalogue declares one), then the public edge. */
        fun create(ctx: Context, decl: TopicsDecl): FeedBackend {
            val bearer = {
                AccountClient.credential(ctx, BEARER_ID, "The fleet bearer").let { it.value to deliveryLine(it) }
            }
            val bases = listOf(BuildConfig.FEED_MESH_URL, decl.feedPublicBase).filter { it.isNotBlank() }.map { it.trimEnd('/') + decl.feedPath }
            return FeedBackend(C3BotFeedClient(bases) { bearer().first }, decl, PrefsFeedStore(ctx), bearer)
        }
    }
}
