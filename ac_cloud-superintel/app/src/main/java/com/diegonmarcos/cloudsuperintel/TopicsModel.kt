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
        /** #2103 P3 the outbox (shown in its chat as mine, with its state) and the chats that may have older messages. */
        pending: List<TopicsOutbox.Item> = emptyList(), older: Set<String> = emptySet(),
    ): TopicsData {
        val all = channels + listOfNotNull(dm) + others
        val total = all.associate { it.id to (totals[it.id] ?: it.total) }
        val sent = posts.mapValues { (c, ps) ->
            ps.filter { !it.system }.map { TopicMessage(it.id, c, names[it.userId] ?: it.userId.take(6), it.message, it.atMs, it.userId == me, it.poll, it.replyTo, it.reactions, it.files, edited = it.edited, encrypted = it.encrypted) }
        }
        val waiting = pending.groupBy { it.channelId }.mapValues { (c, os) -> os.map { o -> TopicMessage(o.id, c, meName.ifEmpty { me }, o.text, o.atMs, true, replyTo = o.replyTo, pending = o.state) } }
        val msgs = (sent.keys + waiting.keys).associateWith { c -> (sent[c].orEmpty() + waiting[c].orEmpty()).sortedBy { it.atMs } }
        return TopicsData(
            decl, DmChat(dm?.id, decl.dmLabel), TopicGroups.derive(channels.map { ChannelInfo(it.id, it.name, it.purpose) }, decl),
            last = msgs.mapNotNull { (c, ms) -> ms.lastOrNull()?.let { c to LastPost(it.sender, it.text, it.atMs) } }.toMap(),
            unread = reads.mapNotNull { (c, read) -> total[c]?.let { c to (it - read).coerceAtLeast(0L).toInt() } }.toMap(),
            messages = msgs, totals = total.mapValues { it.value.toInt() }.filterValues { it > 0 }, note = note, meName = meName,
            others = others.map { OtherChat(it.id, it.title.ifEmpty { it.name }, it.kind, it.source) }, sourceNotes = sourceNotes, offline = offline,
            older = older,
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
    /** #2103 P3 where the outbox survives a restart (null = memory only). */
    private val outboxStore: TopicsCache? = null,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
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
    /** #2103 P3 the messages written but not yet taken by their server, and how many posts each chat shows (raised by [loadOlder]). */
    private val outbox = mutableListOf<TopicsOutbox.Item>()
    private val limits = mutableMapOf<String, Int>()
    private var live: AutoCloseable? = null
    private var wasDown = false
    /** #2103 P1c the streams the open [live] serves ([ChatBackend.liveKey]); the started flag, and the one pending retry. */
    private var liveKey: String? = null
    @Volatile private var started = false
    @Volatile private var retryJob: Job? = null
    @Volatile private var retryN = 0

    fun start() { started = true; scope.launch { restore(); restoreOutbox(); refresh() } }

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
    private fun afterRefresh(flush: Boolean = true) {
        if (!started) return
        ensureLive()
        // #2103 P3 an outbox message that was not taken is sent again after every successful refresh, and keeps the retry going
        if (flush && synchronized(lock) { me.isNotEmpty() && outbox.any { it.state == TopicsOutbox.FAILED } }) flushOutbox()
        val degraded = synchronized(lock) { me.isEmpty() || note.isNotEmpty() || sourceNotes.isNotEmpty() || outbox.any { it.state == TopicsOutbox.FAILED } }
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

    /**
     * Posts [text] to [channelId]. #2103 P3 through the OUTBOX: the thread shows it at once as "sending"; when the server takes it the
     * outbox entry gives way to the server's post (the live frame for it is ignored as a duplicate); when it fails it stays as "not sent"
     * (saved, so a restart keeps it) and is sent again when a source comes back, on a network change and with the refresh backoff.
     */
    fun send(channelId: String, text: String, replyTo: String = "") {
        val o = TopicsOutbox.Item("out-" + newId(), channelId, text, replyTo, now(), 0, TopicsOutbox.SENDING)
        synchronized(lock) { outbox += o }
        saveOutbox(); publish()
        scope.launch(io) { deliver(o) }
    }

    private fun deliver(o: TopicsOutbox.Item) {
        val r = runCatching { backend.send(o.channelId, o.text, o.replyTo) }
        synchronized(lock) {
            val i = outbox.indexOfFirst { it.id == o.id }
            if (i >= 0) { if (r.isSuccess) outbox.removeAt(i) else outbox[i] = outbox[i].copy(attempts = outbox[i].attempts + 1, state = TopicsOutbox.FAILED) }
        }
        saveOutbox()
        r.onSuccess { add(it, mine = true) }
        publish()
        if (r.isFailure && started) afterRefresh(flush = false)
    }

    /** #2103 P3 sends every outbox message that is not on its way again (oldest first). */
    fun flushOutbox() {
        val due = synchronized(lock) {
            outbox.filter { it.state == TopicsOutbox.FAILED }.also { d -> d.forEach { o -> outbox[outbox.indexOf(o)] = o.copy(state = TopicsOutbox.SENDING) } }
        }
        if (due.isEmpty()) return
        saveOutbox(); publish()
        scope.launch(io) { due.forEach { deliver(it) } }
    }

    /** #2103 P3 drops a message that was not sent (the owner gives up on it). */
    fun discard(outboxId: String) {
        synchronized(lock) { outbox.removeAll { it.id == outboxId && it.state == TopicsOutbox.FAILED } }
        saveOutbox(); publish()
    }

    /** The outbox as it is now (tests, the screen). */
    fun outboxNow(): List<TopicsOutbox.Item> = synchronized(lock) { outbox.toList() }

    private fun restoreOutbox() {
        val kept = TopicsOutbox.decode(runCatching { outboxStore?.read() }.getOrNull())
        if (kept.isEmpty()) return
        // a message that was "sending" when the app stopped is not known to be taken: it is retried like a failed one
        synchronized(lock) { kept.forEach { k -> if (outbox.none { it.id == k.id }) outbox += k.copy(state = TopicsOutbox.FAILED) } }
        publish()
    }

    private fun saveOutbox() {
        val s = outboxStore ?: return
        val json = TopicsOutbox.encode(synchronized(lock) { outbox.toList() })
        runCatching { s.write(json) }
    }

    /**
     * #2103 P3 LOAD OLDER: [channelIds] show [OLDER_PAGE] more of their history (the feed's from its durable copy on the phone, Cloud Chat's
     * from the server). A chat that returned fewer than it was asked for has no older messages and loses its "Load older" row.
     */
    fun loadOlder(channelIds: List<String>) {
        scope.launch(io) {
            for (c in channelIds) {
                val want = synchronized(lock) { (limits[c] ?: limitOf(c)) + OLDER_PAGE }
                val got = runCatching { backend.posts(c, want) }.getOrNull() ?: continue
                synchronized(lock) { limits[c] = want; posts[c] = got.sortedBy { it.atMs } }
            }
            publish()
        }
    }

    private fun limitOf(c: String): Int = synchronized(lock) { limits[c] } ?: if (others.any { it.id == c }) PER_OTHER else perChannel

    /** The chats whose thread is as long as it was asked to be: there may be older messages. */
    private fun olderNow(): Set<String> = posts.filter { (c, ps) -> ps.size >= (limits[c] ?: limitOf(c)) }.keys

    /** #2092 Sends [bytes] as the file [name] (with [caption] under it) to [channelId]; [onDone] says whether the server took it. */
    fun attach(channelId: String, name: String, bytes: ByteArray, caption: String = "", replyTo: String = "", onDone: (Boolean) -> Unit = {}) {
        scope.launch(io) {
            val r = runCatching { backend.attach(channelId, name, bytes, caption, replyTo) }
            r.onSuccess { add(it, mine = true) }
            onDone(r.isSuccess)
        }
    }

    /** #2103 P6 edits my post [postId] to [text]: shown at once, put back when the server refuses; [onDone] says which. */
    fun edit(postId: String, text: String, onDone: (Boolean) -> Unit = {}) {
        val before = replacePost(postId) { it.copy(message = text) } ?: return onDone(false)
        publish()
        scope.launch(io) {
            val r = runCatching { backend.edit(postId, text) }
            r.onSuccess { p -> replacePost(postId) { p } }.onFailure { replacePost(postId) { before } }
            publish(); onDone(r.isSuccess)
        }
    }

    /** #2103 P6 deletes my post [postId]: gone at once, put back when the server refuses; [onDone] says which. */
    fun delete(postId: String, onDone: (Boolean) -> Unit = {}) {
        val removed = synchronized(lock) {
            posts.entries.firstNotNullOfOrNull { (c, l) -> l.firstOrNull { it.id == postId }?.let { c to it } }?.also { (c, _) -> posts[c] = posts[c].orEmpty().filter { it.id != postId } }
        } ?: return onDone(false)
        publish()
        scope.launch(io) {
            val r = runCatching { backend.delete(postId) }
            if (r.isFailure) { synchronized(lock) { posts[removed.first] = (posts[removed.first].orEmpty() + removed.second).sortedBy { it.atMs } }; publish() }
            onDone(r.isSuccess)
        }
    }

    /** #2103 P6 forwards the text of [postId] (and the names of its files) to [toChannelId], through the outbox like any message. */
    fun forward(postId: String, toChannelId: String) {
        val p = synchronized(lock) { postOf(postId) } ?: return
        val who = synchronized(lock) { names[p.userId] ?: p.userId }
        val body = listOf(p.message, p.files.joinToString(", ") { it.name }).filter { it.isNotBlank() }.joinToString("\n")
        if (body.isNotBlank()) send(toChannelId, TopicsMessenger.forwarded(who, body))
    }

    /** #2103 P7 opens (creates when missing) the direct chat with [username] on Cloud Chat; [onDone] gets its channel id, null when there is no such user. */
    fun startDm(username: String, onDone: (String?) -> Unit = {}) {
        val u = username.trim().removePrefix("@")
        if (u.isEmpty()) return onDone(null)
        scope.launch(io) {
            val c = runCatching { backend.directChannel(u) }.getOrNull()
            if (c != null) refresh()
            onDone(c?.id)
        }
    }

    /** #2103 P8 the server's search over the whole history (Cloud Chat), as hits that open their chat; nothing when no source can search. */
    /** #2103 P9 the chat's end-to-end state (null = this chat never encrypts: the C3 Bot feed), read off the main thread. */
    fun e2e(channelId: String, onDone: (E2eInfo?) -> Unit) { scope.launch(io) { onDone(runCatching { backend.e2e(channelId) }.getOrNull()) } }

    /** #2103 P9 switch the chat's encryption on (only where allowed: no bot, every person has a device key) or off. */
    fun setE2e(channelId: String, on: Boolean, onDone: (E2eInfo?) -> Unit) { scope.launch(io) { onDone(runCatching { backend.setE2e(channelId, on) }.getOrNull()) } }

    /** #2103 P9 the device link: the history keys are re-shared to the new device whose code was scanned or pasted. */
    fun linkDevice(code: String, onDone: (String) -> Unit) { scope.launch(io) { onDone(runCatching { backend.linkDevice(code) }.getOrElse { "The device link could not be sent" }) } }

    fun searchServer(query: String, onDone: (List<MessageHit>) -> Unit) {
        if (query.trim().length < 2) return onDone(emptyList())
        scope.launch(io) {
            val found = runCatching { backend.search(query.trim()) }.getOrDefault(emptyList()).filter { !it.system }
            val unknown = found.map { it.userId }.filter { synchronized(lock) { it !in names } }.toSet()
            if (unknown.isNotEmpty()) runCatching { backend.usernames(unknown) }.getOrNull()?.let { synchronized(lock) { names += it } }
            val d = data
            onDone(found.map { p -> TopicsMessenger.hit(d, p, synchronized(lock) { names[p.userId] } ?: p.userId.take(6), p.userId == synchronized(lock) { me }) })
        }
    }

    /** #2092 The bytes of an attachment ([onDone] gets null when it cannot be fetched). #2103 P5 a file its server no longer keeps is shown as expired. */
    fun download(file: ChatFile, onDone: (ByteArray?) -> Unit) {
        scope.launch(io) {
            val r = runCatching { backend.download(file) }
            val code = (r.exceptionOrNull() as? com.diegonmarcos.superapp.chat.FeedException)?.code
            if (code == 404 || code == 410) { markExpired(file.id); publish() }
            onDone(r.getOrNull())
        }
    }

    private fun markExpired(fileId: String) = synchronized(lock) {
        for ((c, list) in posts) if (list.any { p -> p.files.any { it.id == fileId } })
            posts[c] = list.map { p -> if (p.files.none { it.id == fileId }) p else p.copy(files = p.files.map { if (it.id == fileId) it.copy(expired = true) else it }) }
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
            is ChatBackend.Link.Down -> {
                wasDown = true
                // #2200 the declared channels (the C3 Bot group's topics, the direct chat) still list while every source is down, so the groups are
                // not "waiting for the server"; what the phone already holds (the saved copy) stays.
                val declared = runCatching { backend.publicChannels() }.getOrDefault(emptyList())
                val direct = decl.dmUser.takeIf { it.isNotBlank() }?.let { runCatching { backend.directChannel(it) }.getOrNull() }
                synchronized(lock) {
                    note = link.line; sourceNotes = backend.notes()
                    val have = channels.map { it.id }.toSet()
                    channels = channels + declared.filter { it.id !in have }
                    if (dm == null) dm = direct
                }
                publish()
            }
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
        val loaded = ids.associateWith { c -> runCatching { backend.posts(c, synchronized(lock) { limits[c] } ?: if (c in plain.map { p -> p.id }) PER_OTHER else perChannel) }.getOrDefault(emptyList()) }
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
            // #2200 no identity yet (every source down) but the declared channels are listed: build from them, never the bare waiting default
            if (me.isEmpty() && channels.isEmpty() && dm == null) TopicsAssembler.initial(decl, note, sourceNotes)
            else TopicsAssembler.build(decl, channels, dm, posts.toMap(), names.toMap(), me, reads.toMap(), totals.toMap(), note, meName, others, sourceNotes, offline, outbox.toList(), olderNow())
        }
    }

    companion object {
        /** #2092 how many plain Cloud Chat conversations the list loads (the most active), and how many newest posts of each. */
        const val MAX_OTHERS = 40
        const val PER_OTHER = 30
        /** #2103 P3 how many more messages one "Load older" shows. */
        const val OLDER_PAGE = 60
    }
}
