package com.diegonmarcos.cloudsuperintel

/**
 * #2092 THE TWO SOURCES OF THE TOPICS SCREEN, independent: the direct C3 Bot feed ([feed], no Mattermost) and Cloud Chat ([chat], the
 * Mattermost server through libs:chat). Each connects on its own and one being down never hides the other: Topics is up while either is,
 * and each source's one-line note ([notes]) belongs to its own entries only, so the Mattermost login note never shows on the C3 Bot.
 * The C3 Bot group of Cloud Chat (the mirror channels whose marker names a group the feed serves) is hidden while the feed is up (same
 * messages, one entry); with the feed down the mirror channels bind to the group as before. Every other Cloud Chat conversation stays.
 */
class CompositeBackend(private val feed: FeedBackend, private val chat: ChatBackend, private val decl: TopicsDecl) : ChatBackend {
    private var feedUp: Boolean by Guarded(false)
    private var chatUp: Boolean by Guarded(false)
    private var feedLine = ""
    private var chatLine = ""

    override fun connect(): ChatBackend.Link {
        val c = runCatching { chat.connect() }.getOrElse { ChatBackend.Link.Down("The chat server did not answer") }
        chatUp = c is ChatBackend.Link.Up
        chatLine = (c as? ChatBackend.Link.Down)?.line.orEmpty()
        if (c is ChatBackend.Link.Up) { feed.meId = c.meId; feed.meName = c.meName.ifEmpty { feed.meName } }
        val f = runCatching { feed.connect() }.getOrElse { ChatBackend.Link.Down("The ${decl.botName} feed did not answer") }
        feedUp = f is ChatBackend.Link.Up
        feedLine = (f as? ChatBackend.Link.Down)?.line.orEmpty()
        return when {
            c is ChatBackend.Link.Up -> c
            f is ChatBackend.Link.Up -> f
            else -> ChatBackend.Link.Down(feedLine.ifEmpty { chatLine })
        }
    }

    /** #2103 P1c the feed's note is its CURRENT one (its live loop updates it), so a fault that starts or ends after the connect shows. */
    override fun notes(): Map<String, String> = buildMap {
        val f = feed.note().ifEmpty { if (!feedUp) feedLine else "" }
        if (f.isNotEmpty()) put(Sources.FEED, f)
        if (!chatUp && chatLine.isNotEmpty()) put(Sources.CHAT, chatLine)
    }

    /** #2103 P1c the streams [live] opens: a source that was down at the last live start and is up now changes it, so the model restarts live. */
    override fun liveKey(): String = "feed=$feedUp;chat=$chatUp"

    private fun isFeed(channelId: String) = channelId.startsWith(FeedBackend.FEED_PREFIX)
    private fun of(channelId: String): ChatBackend = if (isFeed(channelId)) feed else chat

    /** A Cloud Chat channel whose marker names a group the feed serves: the feed carries it, so it is not listed twice while the feed is up. */
    private fun mirrored(c: ChatChannel): Boolean {
        if (!feedUp) return false
        val m = TopicGroups.parseMarker(c.purpose, decl.prefix, decl.version) ?: return false
        return decl.groups.any { it.g == m.g }
    }

    /**
     * #2200 the C3 Bot's declared channels are listed even while the feed is down or empty (they come from the declaration, not from the
     * network), so the groups are never "waiting for the server" because of a missing credential or a slow feed. Only when Cloud Chat is up
     * and carries its own mirror of the C3 Bot group (and the feed is down) do the mirror channels stand in for them, as before.
     */
    override fun publicChannels(): List<ChatChannel> {
        val chats = if (chatUp) chat.publicChannels() else emptyList()
        val mirrorOwnsGroup = !feedUp && chats.any { c -> TopicGroups.parseMarker(c.purpose, decl.prefix, decl.version)?.let { m -> decl.groups.any { it.g == m.g } } == true }
        return (if (feedUp || !mirrorOwnsGroup) feed.publicChannels() else emptyList()) + chats.filterNot { mirrored(it) }
    }

    override fun myChannels(): List<ChatChannel> = if (chatUp) chat.myChannels().filterNot { mirrored(it) } else emptyList()

    override fun directChannel(username: String): ChatChannel? =
        (if (feedUp) feed.directChannel(username) else null) ?: (if (chatUp) chat.directChannel(username) else null) ?: feed.directChannel(username)

    override fun readCounts(): Map<String, Long> = (if (feedUp) feed.readCounts() else emptyMap()) + (if (chatUp) runCatching { chat.readCounts() }.getOrDefault(emptyMap()) else emptyMap())
    override fun join(channelId: String) = of(channelId).join(channelId)
    override fun posts(channelId: String, limit: Int): List<ChatPost> = of(channelId).posts(channelId, limit)
    override fun send(channelId: String, text: String, replyTo: String): ChatPost = of(channelId).send(channelId, text, replyTo)
    override fun usernames(ids: Set<String>): Map<String, String> =
        (if (chatUp) runCatching { chat.usernames(ids) }.getOrDefault(emptyMap()) else emptyMap()) + (if (feedUp) feed.usernames(ids) else emptyMap())
    override fun markRead(channelId: String) = of(channelId).markRead(channelId)
    override fun vote(postId: String, actionId: String) { if (feed.owns(postId)) feed.vote(postId, actionId) else chat.vote(postId, actionId) }
    override fun react(postId: String, emoji: String, on: Boolean) { if (feed.owns(postId)) feed.react(postId, emoji, on) else chat.react(postId, emoji, on) }
    override fun attach(channelId: String, name: String, bytes: ByteArray, caption: String, replyTo: String): ChatPost = of(channelId).attach(channelId, name, bytes, caption, replyTo)
    override fun download(file: ChatFile): ByteArray = if (feed.owns(file.id)) feed.download(file) else chat.download(file)
    /** #2103 P6/P8 edit and delete go to the post's source (the feed: the relay's /feed/edit and /feed/delete, own items only); the search asks both servers (the feed's own search, Cloud Chat's), newest first. */
    override fun edit(postId: String, text: String): ChatPost = if (feed.owns(postId)) feed.edit(postId, text) else chat.edit(postId, text)
    override fun delete(postId: String) { if (feed.owns(postId)) feed.delete(postId) else chat.delete(postId) }
    /** #2103 P9 end-to-end state and switch go to the chat's source (the feed answers null: the C3 Bot chats stay readable); the device link is Cloud Chat's. */
    override fun e2e(channelId: String): E2eInfo? = of(channelId).e2e(channelId)
    override fun setE2e(channelId: String, on: Boolean): E2eInfo? = of(channelId).setE2e(channelId, on)
    override fun linkDevice(code: String): String = if (chatUp) chat.linkDevice(code) else "Cloud Chat is not connected: the device link needs it"
    override fun search(terms: String): List<ChatPost> =
        ((if (feedUp) runCatching { feed.search(terms) }.getOrDefault(emptyList()) else emptyList()) +
            (if (chatUp) runCatching { chat.search(terms) }.getOrDefault(emptyList()) else emptyList())).sortedByDescending { it.atMs }

    /** Both live streams; a source that cannot start does not stop the other; the state is "up" while any is. */
    override fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit): AutoCloseable {
        val up = HashMap<String, Boolean>()
        fun state(k: String, v: Boolean) { onState(locked(up) { up[k] = v; up.values.any { it } }) }
        val open = ArrayList<AutoCloseable>()
        if (feedUp) runCatching { feed.live(onEvent) { state(Sources.FEED, it) } }.getOrNull()?.let { open += it }
        if (chatUp) runCatching { chat.live(onEvent) { state(Sources.CHAT, it) } }.getOrNull()?.let { open += it }
        return object : AutoCloseable { override fun close() { open.forEach { runCatching { it.close() } } } }
    }
}
