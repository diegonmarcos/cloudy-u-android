package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.chat.MattermostPoll
import com.diegonmarcos.superapp.chat.MattermostPolls
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** #2083 Pure: what the server told, as the data the Topics screen draws. */
object TopicsAssembler {
    /** The declared default: the direct chat and the C3 Bot group, empty and waiting (no server yet, or none reachable). */
    fun initial(decl: TopicsDecl, note: String = "", sourceNotes: Map<String, String> = emptyMap()): TopicsData =
        TopicsData(decl, DmChat(null, decl.dmLabel), TopicGroups.derive(emptyList(), decl), note = note, sourceNotes = sourceNotes)

    fun build(
        decl: TopicsDecl, channels: List<ChatChannel>, dm: ChatChannel?, posts: Map<String, List<ChatPost>>,
        names: Map<String, String>, me: String, reads: Map<String, Long>, totals: Map<String, Long> = emptyMap(), note: String = "", meName: String = "",
        others: List<ChatChannel> = emptyList(), sourceNotes: Map<String, String> = emptyMap(), offline: Boolean = false,
    ): TopicsData {
        val all = channels + listOfNotNull(dm) + others
        val total = all.associate { it.id to (totals[it.id] ?: it.total) }
        val msgs = posts.mapValues { (c, ps) ->
            ps.filter { !it.system }.map { TopicMessage(it.id, c, names[it.userId] ?: it.userId.take(6), it.message, it.atMs, it.userId == me, it.poll, it.replyTo, it.reactions, it.files) }.sortedBy { it.atMs }
        }
        return TopicsData(
            decl, DmChat(dm?.id, decl.dmLabel), TopicGroups.derive(channels.map { ChannelInfo(it.id, it.name, it.purpose) }, decl),
            last = msgs.mapNotNull { (c, ms) -> ms.lastOrNull()?.let { c to LastPost(it.sender, it.text, it.atMs) } }.toMap(),
            unread = reads.mapNotNull { (c, read) -> total[c]?.let { c to (it - read).coerceAtLeast(0L).toInt() } }.toMap(),
            messages = msgs, totals = total.mapValues { it.value.toInt() }.filterValues { it > 0 }, note = note, meName = meName,
            others = others.map { OtherChat(it.id, it.title.ifEmpty { it.name }, it.kind, it.source) }, sourceNotes = sourceNotes, offline = offline,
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
    /** #2092 the offline copy (null = none) and the notification of a new message that is not on screen. */
    private val cache: TopicsCache? = null,
    private val notify: (title: String, sender: String, text: String, channelId: String) -> Unit = { _, _, _, _ -> },
    private val now: () -> Long = System::currentTimeMillis,
    /** #2103 P1c how long to wait before retry [n] (0-based) while a source is down: 2 s doubling to 5 min; reset by a network change. */
    private val retryDelayMs: (Int) -> Long = { n -> minOf(300_000L, 2_000L shl n.coerceIn(0, 8)) },
) {
    var data: TopicsData by mutableStateOf(TopicsAssembler.initial(decl))
        private set

    private val lock = Any()
    private var me = ""
    private var meName = ""
    private var channels = emptyList<ChatChannel>()
    private var dm: ChatChannel? = null
    private var others = emptyList<ChatChannel>()
    private var sourceNotes = emptyMap<String, String>()
    private var offline = false
    private val posts = mutableMapOf<String, List<ChatPost>>()
    private val names = mutableMapOf<String, String>()
    private val reads = mutableMapOf<String, Long>()
    private val totals = mutableMapOf<String, Long>()
    private var open = emptySet<String>()
    private var live: AutoCloseable? = null
    private var wasDown = false
    /** #2103 P1c the streams the open [live] serves ([ChatBackend.liveKey]); the started flag, and the one pending retry. */
    private var liveKey: String? = null
    @Volatile private var started = false
    @Volatile private var retryJob: Job? = null
    @Volatile private var retryN = 0

    fun start() { started = true; scope.launch { restore(); refresh() } }

    fun stop() { started = false; retryJob?.cancel(); retryJob = null; live?.close(); live = null; liveKey = null; save() }

    /** #2103 P1c the network changed (Wi-Fi, mobile, the mesh VPN): a source that is down is tried again now, the backoff starts over. */
    fun networkChanged() {
        if (!started) return
        retryN = 0; retryJob?.cancel(); retryJob = null
        scope.launch { refresh() }
    }

    /**
     * #2103 P1c after every refresh while the screen is open: the live streams follow the sources that are up (a feed that was down at
     * launch and is up now gets its long-poll without reopening the screen), and while any source is down the next refresh is scheduled
     * with backoff. RC3: start() used to connect once, so a feed down at launch stayed down until the screen was reopened.
     */
    private fun afterRefresh() {
        if (!started) return
        ensureLive()
        val degraded = synchronized(lock) { me.isEmpty() || note.isNotEmpty() || sourceNotes.isNotEmpty() }
        if (!degraded) { retryN = 0; retryJob?.cancel(); retryJob = null; return }
        if (retryJob?.isActive == true) return
        val wait = retryDelayMs(retryN++)
        retryJob = scope.launch { delay(wait); retryJob = null; if (started) refresh() }
    }

    /** The channels now on screen (a group's topics, or the direct chat): their posts count as read. */
    fun opened(channelIds: List<String>) {
        synchronized(lock) { open = channelIds.toSet(); channelIds.forEach { c -> totals[c]?.let { reads[c] = it } } }
        publish()
        scope.launch(io) { channelIds.forEach { c -> runCatching { backend.markRead(c) } } }
    }

    /** Posts [text] to [channelId]; the thread shows it when the server has taken it (and the live frame for it is ignored as a duplicate). */
    fun send(channelId: String, text: String, replyTo: String = "") {
        scope.launch(io) { runCatching { backend.send(channelId, text, replyTo) }.onSuccess { add(it, mine = true) } }
    }

    /** #2092 Sends [bytes] as the file [name] (with [caption] under it) to [channelId]; [onDone] says whether the server took it. */
    fun attach(channelId: String, name: String, bytes: ByteArray, caption: String = "", replyTo: String = "", onDone: (Boolean) -> Unit = {}) {
        scope.launch(io) {
            val r = runCatching { backend.attach(channelId, name, bytes, caption, replyTo) }
            r.onSuccess { add(it, mine = true) }
            onDone(r.isSuccess)
        }
    }

    /** #2092 The bytes of an attachment ([onDone] gets null when it cannot be fetched). */
    fun download(file: ChatFile, onDone: (ByteArray?) -> Unit) {
        scope.launch(io) { onDone(runCatching { backend.download(file) }.getOrNull()) }
    }

    /** #2092 Puts my reaction [emoji] on [postId], or takes it back when I already had it: shown at once, put back if the server refuses. */
    fun react(postId: String, emoji: String) {
        val had = synchronized(lock) { postOf(postId)?.reactions.orEmpty().any { it.emoji == emoji && it.mine } }
        val before = replacePost(postId) { p -> p.copy(reactions = toggled(p.reactions, emoji, !had)) } ?: return
        publish()
        scope.launch(io) {
            if (runCatching { backend.react(postId, emoji, !had) }.isFailure) { replacePost(postId) { before }; publish() }
        }
    }

    private fun toggled(rs: List<ChatReaction>, emoji: String, on: Boolean): List<ChatReaction> {
        val cur = rs.firstOrNull { it.emoji == emoji }
        return when {
            on && cur == null -> rs + ChatReaction(emoji, 1, true)
            on && !cur!!.mine -> rs.map { if (it.emoji == emoji) it.copy(count = it.count + 1, mine = true) else it }
            !on && cur != null -> rs.mapNotNull { r -> if (r.emoji != emoji) r else if (r.count <= 1) null else r.copy(count = r.count - 1, mine = false) }
            else -> rs
        }
    }

    private fun postOf(id: String): ChatPost? = posts.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.id == id } }

    /** Swaps post [id] for [f] of it; returns the post it had (null when unknown). */
    private fun replacePost(id: String, f: (ChatPost) -> ChatPost): ChatPost? = synchronized(lock) {
        for ((c, list) in posts) {
            val i = list.indexOfFirst { it.id == id }
            if (i < 0) continue
            val old = list[i]
            posts[c] = list.toMutableList().also { it[i] = f(old) }
            return@synchronized old
        }
        null
    }

    /**
     * #2087 Sets my votes on the poll post [postId] to [choices] (option indexes; empty retracts): the results show at once, the bridge's
     * edit (the live frame) then replaces them. The bridge toggles per press, so only the changed options are pressed; a refused vote
     * puts the poll back as it was.
     */
    fun vote(postId: String, choices: List<Int>) {
        if (meName.isEmpty()) return   // not connected: there is no one to vote as
        val before = replacePoll(postId) { MattermostPolls.withMyVote(it, meName, choices) } ?: return
        publish()
        val presses = MattermostPolls.votePresses(before, meName, choices)
        scope.launch(io) {
            val sent = runCatching { presses.forEach { c -> backend.vote(postId, before.actionIds.getOrNull(c)?.takeIf { it.isNotEmpty() } ?: error("no action")) } }
            if (sent.isFailure) { replacePoll(postId) { before }; publish() }
        }
    }

    /** Full read: channels (markers decide the groups), the c3-bot direct chat, then the newest posts of each bound channel. Safe to repeat. */
    suspend fun refresh(): Unit = withContext(io) {
        when (val link = backend.connect()) {
            is ChatBackend.Link.Down -> { wasDown = true; synchronized(lock) { note = link.line; sourceNotes = backend.notes() }; publish() }
            is ChatBackend.Link.Up -> {
                runCatching { load(link.meId, link.meName) }.onFailure { synchronized(lock) { note = "The chat server did not answer"; sourceNotes = backend.notes() }; publish() }
            }
        }
        afterRefresh()
    }

    @Volatile private var note = ""

    private fun load(meId: String, meUsername: String) {
        val found = backend.publicChannels()
        val groups = TopicGroups.derive(found.map { ChannelInfo(it.id, it.name, it.purpose) }, decl)
        val bound = groups.flatMap { g -> g.topics.mapNotNull { it.channelId } }.toSet()
        val own = found.filter { it.id in bound }
        val direct = decl.dmUser.takeIf { it.isNotBlank() }?.let { runCatching { backend.directChannel(it) }.getOrNull() }
        val read = runCatching { backend.readCounts() }.getOrDefault(emptyMap())
        own.filter { it.id !in read }.forEach { c -> runCatching { backend.join(c.id) } }   // the mirror channels are public: join so their unread counts exist
        // #2092 every other conversation (plain chats): not a group topic, not the C3 Bot direct chat, not a marker (mirror) channel.
        val skip = bound + listOfNotNull(direct?.id)
        val plain = runCatching { backend.myChannels() }.getOrDefault(emptyList())
            .filter { it.id !in skip && TopicGroups.parseMarker(it.purpose, decl.prefix, decl.version) == null }.sortedByDescending { it.total }.take(MAX_OTHERS)
        val ids = own.map { it.id } + listOfNotNull(direct?.id) + plain.map { it.id }
        val loaded = ids.associateWith { c -> runCatching { backend.posts(c, if (c in plain.map { p -> p.id }) PER_OTHER else perChannel) }.getOrDefault(emptyList()) }
        val unknown = loaded.values.flatten().map { it.userId }.filter { it !in names }.toSet()
        val got = if (unknown.isEmpty()) emptyMap() else runCatching { backend.usernames(unknown) }.getOrDefault(emptyMap())
        synchronized(lock) {
            me = meId; meName = meUsername; channels = own; dm = direct; others = plain; note = ""; offline = false; sourceNotes = backend.notes()
            names += got; posts.clear(); posts += loaded
            reads.clear(); reads += read.filterKeys { it in ids }
            totals.clear(); totals += (own + listOfNotNull(direct) + plain).associate { it.id to it.total }
            if (wasDown) wasDown = false
            open.forEach { c -> totals[c]?.let { reads[c] = it } }
        }
        publish()
        save()
    }

    /** #2092 The saved copy first (the chats open with no network); the refresh then replaces it, or leaves it with the note. */
    private suspend fun restore() = withContext(io) {
        val snap = TopicsSnapshots.decode(runCatching { cache?.read() }.getOrNull()) ?: return@withContext
        synchronized(lock) {
            if (me.isNotEmpty()) return@withContext
            me = snap.me; meName = snap.meName; channels = snap.channels; dm = snap.dm; others = snap.others; offline = true
            posts.clear(); posts += snap.posts; names += snap.names; reads.clear(); reads += snap.reads; totals.clear(); totals += snap.totals
        }
        publish()
    }

    private fun save() {
        val c = cache ?: return
        val snap = synchronized(lock) {
            if (me.isEmpty() || offline) return
            TopicsSnapshot(me, meName, channels, dm, others, posts.toMap(), names.toMap(), reads.toMap(), totals.toMap(), now())
        }
        runCatching { c.write(TopicsSnapshots.encode(snap)) }
    }

    /** Opens the live streams, or reopens them when the set of sources that are up changed since they were opened. */
    private fun ensureLive() {
        if (synchronized(lock) { me.isEmpty() }) return
        val key = backend.liveKey()
        if (live != null && key == liveKey) return
        live?.let { runCatching { it.close() } }; live = null
        liveKey = key
        startLive()
    }

    private fun startLive() {
        if (live != null || synchronized(lock) { me.isEmpty() }) return
        live = runCatching {
            backend.live({ e ->
                when (e) {
                    is ChatLive.Posted -> add(e.post, mine = false)
                    is ChatLive.Edited -> edit(e.post)
                    ChatLive.ChannelsChanged -> scope.launch { refresh() }
                }
            }, { up -> onLink(up) })
        }.getOrNull()
    }

    private fun onLink(up: Boolean) {
        // #2103 P1c the note follows the live state (a stream that drops says so at once, and the note goes when it is back)
        synchronized(lock) { sourceNotes = backend.notes() }
        publish()
        if (!up) { wasDown = true; return }
        if (wasDown) scope.launch { refresh() }
    }

    private fun titleOf(channelId: String): String = synchronized(lock) {
        when {
            dm?.id == channelId -> decl.dmLabel
            else -> TopicGroups.derive(channels.map { ChannelInfo(it.id, it.name, it.purpose) }, decl).firstNotNullOfOrNull { g -> g.topics.firstOrNull { it.channelId == channelId }?.let { g.gn + " " + TopicsView.topicTag(it.marker) } }
                ?: others.firstOrNull { it.id == channelId }?.let { it.title.ifEmpty { it.name } }.orEmpty()
        }
    }

    private fun add(p: ChatPost, mine: Boolean) {
        var needName = false
        var fresh = false
        val track = synchronized(lock) {
            val known = channels.any { it.id == p.channelId } || dm?.id == p.channelId || others.any { it.id == p.channelId }
            if (known && posts[p.channelId].orEmpty().none { it.id == p.id }) {
                posts[p.channelId] = (posts[p.channelId].orEmpty() + p).sortedBy { it.atMs }
                totals[p.channelId] = (totals[p.channelId] ?: 0L) + 1
                if (mine || p.channelId in open) reads[p.channelId] = totals[p.channelId] ?: 0L
                needName = p.userId !in names
                fresh = true
            }
            known
        }
        if (!track) return
        publish()
        if (fresh && !mine && !p.system && p.userId != me && p.channelId !in open) {
            runCatching { notify(titleOf(p.channelId), names[p.userId] ?: p.userId.take(6), p.message.ifEmpty { p.files.firstOrNull()?.name.orEmpty() }, p.channelId) }
        }
        if (p.channelId in open) scope.launch(io) { runCatching { backend.markRead(p.channelId) } }
        if (needName) scope.launch(io) {
            val got = runCatching { backend.usernames(setOf(p.userId)) }.getOrDefault(emptyMap())
            synchronized(lock) { names += got }
            publish()
        }
    }

    /** Swaps the poll of post [postId] for [f] of it; returns the poll it had, or null when the post is not a known poll. */
    private fun replacePoll(postId: String, f: (MattermostPoll) -> MattermostPoll): MattermostPoll? = synchronized(lock) {
        for ((c, list) in posts) {
            val i = list.indexOfFirst { it.id == postId }
            val old = list.getOrNull(i)?.poll ?: continue
            posts[c] = list.toMutableList().also { it[i] = it[i].copy(poll = f(old)) }
            return@synchronized old
        }
        null
    }

    /** #2087 The post changed on the server (a poll's votes): the thread shows the new one in the old one's place. */
    private fun edit(p: ChatPost) {
        val known = synchronized(lock) {
            val list = posts[p.channelId].orEmpty()
            val i = list.indexOfFirst { it.id == p.id }
            if (i >= 0) posts[p.channelId] = list.toMutableList().also { it[i] = p }
            i >= 0
        }
        if (known) publish()
    }

    private fun publish() {
        data = synchronized(lock) {
            if (me.isEmpty()) TopicsAssembler.initial(decl, note, sourceNotes)
            else TopicsAssembler.build(decl, channels, dm, posts.toMap(), names.toMap(), me, reads.toMap(), totals.toMap(), note, meName, others, sourceNotes, offline)
        }
    }

    companion object {
        /** #2092 how many plain Cloud Chat conversations the list loads (the most active), and how many newest posts of each. */
        const val MAX_OTHERS = 40
        const val PER_OTHER = 30
    }
}
