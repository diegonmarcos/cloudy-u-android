package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.chat.C3BotFeedApi
import com.diegonmarcos.superapp.chat.C3BotFeedClient
import com.diegonmarcos.superapp.chat.C3BotFeedJson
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
    /** #2103 P1c the feed cursor (the last seq read): a restart reads on from here instead of from 0. */
    var cursor: Long
        get() = 0L
        set(value) {}
    /** #2103 P1c/P3 the durable copy of the feed items (the cursor is only meaningful with them): what a restart shows before the network answers. */
    fun items(): List<FeedItem> = emptyList()
    fun saveItems(items: List<FeedItem>) {}
}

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

/** #2103 The durable copy of the feed items: `{"v":1,"items":[<the feed's own item shape>]}`; anything unreadable is an empty copy, never a crash. */
object FeedItemsCodec {
    fun encode(items: List<FeedItem>): String = JSONObject().put("v", 1).put("items", org.json.JSONArray(items.map { C3BotFeedJson.toJson(it) })).toString()
    fun decode(json: String?): List<FeedItem> = runCatching {
        val o = JSONObject(json ?: return emptyList())
        if (o.optInt("v") != 1) return emptyList()
        val a = o.optJSONArray("items") ?: return emptyList()
        (0 until a.length()).mapNotNull { runCatching { C3BotFeedJson.item(a.getJSONObject(it)) }.getOrNull() }.filter { it.id.isNotEmpty() }
    }.getOrDefault(emptyList())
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
    @Suppress("unused") private val bearer: () -> Pair<String, String>,
    private val idGen: () -> String = { UUID.randomUUID().toString() },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : ChatBackend {
    /** Who I am in the feed (the composite sets these to the chat account's when it is signed in, so polls list one voter name). */
    @Volatile var meId: String = "me"
    @Volatile var meName: String = "me"

    private val lock = Any()
    private val byId = LinkedHashMap<String, FeedItem>()
    private var cursor = 0L
    /** #2103 P3 the oldest seq the server said has nothing before it (no more "Load older" round trips for it). */
    @Volatile private var noOlderBefore = -1L
    @Volatile private var down = ""

    init {
        // #2103 P1c the durable copy: the items and the cursor survive a restart (a cursor without its items would hide the history, so it starts at 0)
        val kept = runCatching { store.items() }.getOrDefault(emptyList())
        synchronized(lock) { kept.sortedBy { it.seq }.forEach { byId[it.id] = it }; cursor = if (kept.isEmpty()) 0L else runCatching { store.cursor }.getOrDefault(0L) }
    }

    /** #2103 Writes the items (the newest [MAX_KEEP]) and the cursor; never throws. */
    private fun persist() {
        val (items, c) = synchronized(lock) { byId.values.sortedBy { it.seq }.takeLast(MAX_KEEP) to cursor }
        runCatching { store.saveItems(items); store.cursor = c }
    }

    private val group get() = decl.groups.firstOrNull()

    private fun topicChannelName(topic: String): String = decl.channelName(group?.g.orEmpty(), topic)
    private fun channelOf(i: FeedItem): String = if (i.surface == "group" && group != null) FEED_PREFIX + topicChannelName(i.topic ?: group!!.topics.firstOrNull()?.t.orEmpty()) else DM_ID
    private fun topicOf(channelId: String): String? =
        if (channelId == DM_ID || group == null) null else channelId.removePrefix(FEED_PREFIX).let { n -> (group!!.topics.map { it.t } + seenTopics()).firstOrNull { topicChannelName(it) == n } }
    private fun seenTopics(): List<String> = synchronized(lock) { byId.values.mapNotNull { it.topic }.distinct() }

    override fun notes(): Map<String, String> = if (down.isEmpty()) emptyMap() else mapOf(Sources.FEED to down)

    override fun connect(): ChatBackend.Link {
        // #2200 a missing Cloud Account credential no longer blocks the read: the private mesh is token-free, so the feed is read with no bearer
        // (the client sends no Authorization header); only the public leg needs it, and its refusal is worded as the delivery state (line()).
        return try {
            // #2103 read every page the cursor is behind (a restart after a long time away), not just the first 500
            var pages = 0
            do {
                val page = api.read(synchronized(lock) { cursor }, 0, 500)
                ingest(page.items); synchronized(lock) { cursor = maxOf(cursor, page.cursor) }
                pages++
            } while (page.items.size >= 500 && page.cursor < page.head && pages < MAX_CATCHUP_PAGES)
            persist()
            if (!store.baselined) { channelsNow().forEach { store.setRead(it.id, it.total) }; store.baselined = true }
            down = ""
            ChatBackend.Link.Up(meId, meName)
        } catch (e: Exception) {
            down = line(decl.botName, e)
            ChatBackend.Link.Down(down)
        }
    }

    /** #2103 P1c the one sentence the feed's note shows right now ("" while it is up): the live loop updates it too. */
    fun note(): String = down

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
    /** #2103 P7 only the bot's own direct chat is the feed's: any other username is Cloud Chat's to open. */
    override fun directChannel(username: String): ChatChannel? = if (username != decl.dmUser) null else channelsNow().firstOrNull { it.id == DM_ID }
    override fun readCounts(): Map<String, Long> = store.reads()
    override fun join(channelId: String) {}

    private fun post(i: FeedItem): ChatPost {
        val poll = i.poll?.let { p ->
            MattermostPoll(
                pollId = p.pollId, telegramPollId = p.telegramPollId, question = p.question, options = p.options, multiple = p.multiple, closed = false,
                votes = p.chosen.filter { it in p.options.indices }.associateWith { listOf(meName) }, actionIds = p.options.indices.map { "a$it" },
            )
        }
        // #2103 P5 an expired file stays on its message, marked as such (it used to vanish from the thread)
        val files = i.file?.let { listOf(ChatFile(i.id, it.name, it.size, it.mime, it.expired)) }.orEmpty()
        // #2103 P6 reactions are multi-reactor (the owner, sessions, the c3-bot): the count is every reactor, mine = the owner is one.
        // A tombstone stays in the store (the relay keeps it for the audit trail) and is a system post, which no thread shows.
        val reactions = i.allReactors().filter { it.by.isNotEmpty() }.map { ChatReaction(it.emoji, it.by.size, FeedItem.ME in it.by) }
        return ChatPost(i.id, channelOf(i), if (i.kind == "owner") meId else i.from, i.text, i.atMs, i.deleted, poll, i.replyTo.orEmpty(), reactions, files, edited = i.editedAtMs != null)
    }

    override fun posts(channelId: String, limit: Int): List<ChatPost> {
        // #2103 P3 the server's older history once the phone's copy of this chat runs out ("Load older"): pages before the
        // oldest seq held, a few at most per call; a failure keeps what the phone has.
        var pages = 0
        while (pages < OLDER_PAGES_MAX) {
            val (mine, oldest) = synchronized(lock) { byId.values.count { channelOf(it) == channelId } to (byId.values.minOfOrNull { it.seq } ?: 0L) }
            if (mine >= limit || oldest <= 1L || noOlderBefore == oldest) break
            val page = runCatching { api.older(oldest, OLDER_PAGE_SIZE) }.getOrNull() ?: break
            pages++
            if (page.items.isEmpty()) { noOlderBefore = oldest; break }
            ingest(page.items); persist()
        }
        return synchronized(lock) { byId.values.filter { channelOf(it) == channelId } }.sortedBy { it.atMs }.takeLast(limit).map { post(it) }
    }

    /** #2103 P8 the feed's own server search (the whole stored feed, not only the phone's copy). */
    override fun search(terms: String): List<ChatPost> = api.search(terms, SEARCH_LIMIT).map { post(it) }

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
        // #2103 P4 the server keeps the same mark per chat, so another device (or a reinstall) starts from it; best effort.
        val newest = synchronized(lock) { byId.values.filter { channelOf(it) == channelId }.maxByOrNull { it.seq } } ?: return
        runCatching { api.markRead(if (newest.surface == "group") newest.chatId else null, if (newest.surface == "group") newest.threadId else null, newest.seq) }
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
        // #2103 P6 only my own reactor changes; every other reactor on that emoji stays
        val rs = item.allReactors().map { r -> if (r.emoji == emoji) r.copy(by = if (on) (r.by + FeedItem.ME).distinct() else r.by - FeedItem.ME) else r }
            .let { l -> if (on && l.none { it.emoji == emoji }) l + com.diegonmarcos.superapp.chat.FeedReactor(emoji, listOf(FeedItem.ME)) else l }.filter { it.by.isNotEmpty() }
        synchronized(lock) { byId[postId] = item.copy(reactions = rs.map { it.emoji }, reactors = rs) }
    }

    /**
     * #2103 P6 edit my own feed message: the relay keeps every earlier text (its versions) and refuses anyone else's item; the phone's copy
     * follows at once (the next read brings the relay's own copy with its new seq). A c3-bot message is never editable from the app.
     */
    override fun edit(postId: String, text: String): ChatPost {
        val item = synchronized(lock) { byId[postId] } ?: error("no such item")
        if (item.kind != "owner") error("Only your own messages can be edited")
        if (item.deleted) error("This message was deleted")
        api.edit(postId, text)
        val now = System.currentTimeMillis()
        val next = item.copy(text = text, editedAtMs = now, versions = item.versions + com.diegonmarcos.superapp.chat.FeedVersion(item.rev, item.editedAtMs ?: item.atMs, item.text),
            file = item.file?.copy(caption = text))
        synchronized(lock) { byId[postId] = next }
        persist()
        return post(next)
    }

    /** #2103 P6 delete my own feed message: a tombstone on the relay (nothing is hard-deleted there), hidden on every device. */
    override fun delete(postId: String) {
        val item = synchronized(lock) { byId[postId] } ?: error("no such item")
        if (item.kind != "owner") error("Only your own messages can be deleted")
        api.delete(postId)
        synchronized(lock) { byId[postId] = item.copy(deleted = true, deletedAtMs = System.currentTimeMillis(), deletedBy = FeedItem.ME, text = "",
            versions = item.versions + com.diegonmarcos.superapp.chat.FeedVersion(item.rev, item.editedAtMs ?: item.atMs, item.text)) }
        persist()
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

    /** #2103 P5 a file the relay no longer keeps (404/410) is marked expired on its item (kept in the durable copy) before the failure is passed on. */
    override fun download(file: ChatFile): ByteArray = try { api.file(file.id) } catch (e: FeedException) {
        if (e.code == 404 || e.code == 410) {
            synchronized(lock) { byId[file.id]?.let { i -> i.file?.let { f -> byId[file.id] = i.copy(file = f.copy(expired = true)) } } }
            persist()
        }
        throw e
    }

    /**
     * #2103 P2 (interim, until FCM) the background receive: ONE long-poll read ([waitS] seconds) from the durable cursor. Returns the items
     * new to this device that are not mine, as posts (oldest first); everything read is persisted, so the screen shows it on open. A first
     * run on a device with no copy yet only takes the baseline (the history is not "new"). Never notifies by itself: the caller does.
     */
    fun pull(waitS: Int): List<ChatPost> {
        val first = synchronized(lock) { byId.isEmpty() && cursor == 0L }
        val page = api.read(synchronized(lock) { cursor }, if (first) 0 else waitS, if (first) 500 else 200)
        val got = ingest(page.items)
        synchronized(lock) { cursor = maxOf(cursor, page.cursor) }
        down = ""
        persist()
        if (first) { if (!store.baselined) { channelsNow().forEach { store.setRead(it.id, it.total) }; store.baselined = true }; return emptyList() }
        return got.filter { (i, known) -> !known && i.kind != "owner" }.map { post(it.first) }
    }

    /** #2103 P2 the name a notification shows for a feed chat: the direct chat's label, or "<group> <topic label>". */
    fun titleOf(channelId: String): String {
        if (channelId == DM_ID) return decl.dmLabel
        val g = group ?: return decl.dmLabel
        val t = topicOf(channelId) ?: return g.gn
        val label = g.topics.firstOrNull { it.t == t }?.l ?: synchronized(lock) { byId.values.firstOrNull { it.topic == t }?.topicLabel } ?: t
        return "${g.gn} $label"
    }

    /** #2103 P2 the topic key of a feed chat (null for the direct chat or a channel that is not the feed's): a notification opens that topic. */
    fun topicKey(channelId: String): String? = if (channelId.startsWith(FEED_PREFIX)) topicOf(channelId) else null

    /** #2103 P2 the group key the feed's topics belong to. */
    fun groupKey(): String = group?.g.orEmpty()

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
                    down = ""
                    if (got.isNotEmpty()) persist()
                    if (channelsNow().any { it.id !in before }) onEvent(ChatLive.ChannelsChanged)
                    for ((i, known) in got) { val p = post(i); onEvent(if (known) ChatLive.Edited(p) else ChatLive.Posted(p)) }
                } catch (e: Exception) {
                    if (closed.get()) break
                    down = line(decl.botName, e)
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
        const val FEED_PREFIX = Sources.FEED_PREFIX
        const val LONG_POLL_S = 20
        /** #2103 how many items the durable copy keeps (the relay keeps 2000) and how many 500-item pages a reconnect catches up. */
        const val MAX_KEEP = 2000
        const val MAX_CATCHUP_PAGES = 8
        /** #2103 P3 "Load older": at most this many server pages of [OLDER_PAGE_SIZE] items per call. */
        const val OLDER_PAGES_MAX = 4
        const val OLDER_PAGE_SIZE = 200
        /** #2103 P8 how many hits the feed's server search returns. */
        const val SEARCH_LIMIT = 50

        /**
         * #2103 P1c WHO refused, as one sentence (RC3: every 4xx used to read as a refused bearer). The edge and the two servers answer in
         * different shapes: the edge's sign-in redirect means the bearer is missing or not accepted; the edge's own 401/403 is a refused
         * bearer; c3-public-api's gate says "fleet bearer required"; the relay's `{ok:false,error:unauthorized}` is the server hop's token
         * (a server fault, the phone's bearer was accepted); 503 not_configured and 502 relay_unreachable are server faults; no answer is
         * the network. Never a credential: the servers return none.
         */
        fun line(bot: String, e: Throwable): String {
            if (e !is FeedException || e.code == 0) return "The $bot feed did not answer"
            if (e.missingBearer) return NOT_DELIVERED
            if (e.signIn) return "The fleet edge answered with its sign-in page instead of the $bot feed: the fleet bearer is missing or not accepted. Cloud Account files it from the vault on its next vault Connect"
            val o = runCatching { JSONObject(e.body) }.getOrNull()
            val err = o?.optString("error").orEmpty()
            return when {
                e.code == 401 && o != null && o.has("ok") && !o.optBoolean("ok") && err == "unauthorized" ->
                    "The $bot relay refused the feed service's token: a server fault (the phone's fleet bearer was accepted)"
                e.code in 401..403 && o?.optString("detail").orEmpty().contains("fleet bearer required") -> "The $bot feed service refused the fleet bearer"
                e.code in 401..403 -> "The $bot feed refused the fleet bearer"
                e.code == 503 && err == "not_configured" -> "The $bot feed service has no relay token configured: a server fault"
                e.code == 502 && err == "relay_unreachable" -> "The $bot feed service could not reach the relay: a server fault"
                e.code in 500..599 -> "The $bot feed answered HTTP ${e.code}: a server fault"
                else -> "The $bot feed answered HTTP ${e.code}"
            }
        }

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

        /**
         * The real feed: the fleet bearer from Cloud Account; #2103 every call over the fleet's shared transport ([FleetFeedTransport]): the
         * catalogue's c3-public-api pair mesh first, then its c3-pvt public address, then the older edge route ([TopicsDecl.feedPublicBase]).
         */
        fun create(ctx: Context, decl: TopicsDecl): FeedBackend {
            val bearer = {
                AccountClient.credential(ctx, BEARER_ID, "The fleet bearer").let { it.value to deliveryLine(it) }
            }
            FleetFeedPair.ensure(com.diegonmarcos.superapp.fleetendpoints.FleetTransport.router, BuildConfig.FEED_PUBLIC_URL, BuildConfig.FEED_MESH_URL, decl.feedPath)
            val bases = FleetFeedPair.bases(BuildConfig.FEED_PUBLIC_URL, decl.feedPublicBase, decl.feedPath)
            return FeedBackend(C3BotFeedClient(bases, FleetFeedTransport()) { bearer().first }, decl, PrefsFeedStore(ctx), bearer)
        }
    }
}
