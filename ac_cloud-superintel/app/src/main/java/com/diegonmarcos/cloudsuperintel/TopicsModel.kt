package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** #2083 Pure: what the server told, as the data the Topics screen draws. */
object TopicsAssembler {
    /** The declared default: the direct chat and the C3 Bot group, empty and waiting (no server yet, or none reachable). */
    fun initial(decl: TopicsDecl, note: String = ""): TopicsData =
        TopicsData(decl, DmChat(null, decl.dmLabel), TopicGroups.derive(emptyList(), decl), note = note)

    fun build(
        decl: TopicsDecl, channels: List<ChatChannel>, dm: ChatChannel?, posts: Map<String, List<ChatPost>>,
        names: Map<String, String>, me: String, reads: Map<String, Long>, totals: Map<String, Long> = emptyMap(), note: String = "",
    ): TopicsData {
        val all = channels + listOfNotNull(dm)
        val total = all.associate { it.id to (totals[it.id] ?: it.total) }
        val msgs = posts.mapValues { (c, ps) ->
            ps.filter { !it.system }.map { TopicMessage(it.id, c, names[it.userId] ?: it.userId.take(6), it.message, it.atMs, it.userId == me) }.sortedBy { it.atMs }
        }
        return TopicsData(
            decl, DmChat(dm?.id, decl.dmLabel), TopicGroups.derive(channels.map { ChannelInfo(it.id, it.name, it.purpose) }, decl),
            last = msgs.mapNotNull { (c, ms) -> ms.lastOrNull()?.let { c to LastPost(it.sender, it.text, it.atMs) } }.toMap(),
            unread = reads.mapNotNull { (c, read) -> total[c]?.let { c to (it - read).coerceAtLeast(0L).toInt() } }.toMap(),
            messages = msgs, totals = total.mapValues { it.value.toInt() }.filterValues { it > 0 }, note = note,
        )
    }
}

/**
 * #2083 The live source of the Topics screen: connects through [ChatBackend] (the Cloud Chat server, Cloud Account's login), derives the
 * groups from the channels' markers, loads the threads, and keeps them current from the live socket. Never throws to the UI: while the
 * server is unreachable, unsigned or has no c3-bot channels yet, [data] is the declared default group with a one-line [TopicsData.note].
 */
class TopicsModel(
    private val backend: ChatBackend,
    private val decl: TopicsDecl,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val perChannel: Int = 60,
) {
    var data: TopicsData by mutableStateOf(TopicsAssembler.initial(decl))
        private set

    private val lock = Any()
    private var me = ""
    private var channels = emptyList<ChatChannel>()
    private var dm: ChatChannel? = null
    private val posts = mutableMapOf<String, List<ChatPost>>()
    private val names = mutableMapOf<String, String>()
    private val reads = mutableMapOf<String, Long>()
    private val totals = mutableMapOf<String, Long>()
    private var open = emptySet<String>()
    private var live: AutoCloseable? = null
    private var wasDown = false

    fun start() { scope.launch { refresh(); startLive() } }

    fun stop() { live?.close(); live = null }

    /** The channels now on screen (a group's topics, or the direct chat): their posts count as read. */
    fun opened(channelIds: List<String>) {
        synchronized(lock) { open = channelIds.toSet(); channelIds.forEach { c -> totals[c]?.let { reads[c] = it } } }
        publish()
        scope.launch(io) { channelIds.forEach { c -> runCatching { backend.markRead(c) } } }
    }

    /** Posts [text] to [channelId]; the thread shows it when the server has taken it (and the live frame for it is ignored as a duplicate). */
    fun send(channelId: String, text: String) {
        scope.launch(io) { runCatching { backend.send(channelId, text) }.onSuccess { add(it, mine = true) } }
    }

    /** Full read: channels (markers decide the groups), the c3-bot direct chat, then the newest posts of each bound channel. Safe to repeat. */
    suspend fun refresh(): Unit = withContext(io) {
        when (val link = backend.connect()) {
            is ChatBackend.Link.Down -> { wasDown = true; synchronized(lock) { note = link.line }; publish() }
            is ChatBackend.Link.Up -> {
                runCatching { load(link.meId) }.onFailure { synchronized(lock) { note = "The chat server did not answer" }; publish() }
            }
        }
    }

    @Volatile private var note = ""

    private fun load(meId: String) {
        val found = backend.publicChannels()
        val groups = TopicGroups.derive(found.map { ChannelInfo(it.id, it.name, it.purpose) }, decl)
        val bound = groups.flatMap { g -> g.topics.mapNotNull { it.channelId } }.toSet()
        val own = found.filter { it.id in bound }
        val direct = decl.dmUser.takeIf { it.isNotBlank() }?.let { runCatching { backend.directChannel(it) }.getOrNull() }
        val read = runCatching { backend.readCounts() }.getOrDefault(emptyMap())
        own.filter { it.id !in read }.forEach { c -> runCatching { backend.join(c.id) } }   // the mirror channels are public: join so their unread counts exist
        val ids = own.map { it.id } + listOfNotNull(direct?.id)
        val loaded = ids.associateWith { c -> runCatching { backend.posts(c, perChannel) }.getOrDefault(emptyList()) }
        val unknown = loaded.values.flatten().map { it.userId }.filter { it !in names }.toSet()
        val got = if (unknown.isEmpty()) emptyMap() else runCatching { backend.usernames(unknown) }.getOrDefault(emptyMap())
        synchronized(lock) {
            me = meId; channels = own; dm = direct; note = ""
            names += got; posts.clear(); posts += loaded
            reads.clear(); reads += read.filterKeys { it in ids }
            totals.clear(); totals += (own + listOfNotNull(direct)).associate { it.id to it.total }
            if (wasDown) wasDown = false
            open.forEach { c -> totals[c]?.let { reads[c] = it } }
        }
        publish()
    }

    private fun startLive() {
        if (live != null || synchronized(lock) { me.isEmpty() }) return
        live = runCatching {
            backend.live({ e ->
                when (e) {
                    is ChatLive.Posted -> add(e.post, mine = false)
                    ChatLive.ChannelsChanged -> scope.launch { refresh() }
                }
            }, { up -> onLink(up) })
        }.getOrNull()
    }

    private fun onLink(up: Boolean) {
        if (!up) { wasDown = true; return }
        if (wasDown) scope.launch { refresh() }
    }

    private fun add(p: ChatPost, mine: Boolean) {
        var needName = false
        val track = synchronized(lock) {
            val known = channels.any { it.id == p.channelId } || dm?.id == p.channelId
            if (known && posts[p.channelId].orEmpty().none { it.id == p.id }) {
                posts[p.channelId] = (posts[p.channelId].orEmpty() + p).sortedBy { it.atMs }
                totals[p.channelId] = (totals[p.channelId] ?: 0L) + 1
                if (mine || p.channelId in open) reads[p.channelId] = totals[p.channelId] ?: 0L
                needName = p.userId !in names
            }
            known
        }
        if (!track) return
        publish()
        if (p.channelId in open) scope.launch(io) { runCatching { backend.markRead(p.channelId) } }
        if (needName) scope.launch(io) {
            val got = runCatching { backend.usernames(setOf(p.userId)) }.getOrDefault(emptyMap())
            synchronized(lock) { names += got }
            publish()
        }
    }

    private fun publish() {
        data = synchronized(lock) {
            if (me.isEmpty()) TopicsAssembler.initial(decl, note)
            else TopicsAssembler.build(decl, channels, dm, posts.toMap(), names.toMap(), me, reads.toMap(), totals.toMap(), note)
        }
    }
}
