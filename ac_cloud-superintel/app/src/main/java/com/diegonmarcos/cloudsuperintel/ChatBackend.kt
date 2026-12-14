package com.diegonmarcos.cloudsuperintel

import android.content.Context
import com.diegonmarcos.superapp.chat.ChatCredentials
import com.diegonmarcos.superapp.chat.MattermostChannel
import com.diegonmarcos.superapp.chat.MattermostClient
import com.diegonmarcos.superapp.chat.MattermostEvent
import com.diegonmarcos.superapp.chat.MattermostLive
import com.diegonmarcos.superapp.chat.MattermostPoll
import com.diegonmarcos.superapp.chat.MattermostPost
import com.diegonmarcos.superapp.chat.MattermostSession
import com.diegonmarcos.superapp.chat.e2e.DeviceKeys
import com.diegonmarcos.superapp.chat.e2e.DeviceKey
import com.diegonmarcos.superapp.chat.e2e.E2eDirectory
import com.diegonmarcos.superapp.chat.e2e.E2eMessenger
import com.diegonmarcos.superapp.chat.e2e.E2eOptIn
import com.diegonmarcos.superapp.chat.e2e.KeystoreDeviceKeyStore
import com.diegonmarcos.superapp.chat.e2e.Member
import com.diegonmarcos.superapp.chat.e2e.SealedFile
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient

/** #2092 Which source a conversation comes from: the direct C3 Bot feed, or Cloud Chat (Mattermost). */
object Sources {
    const val FEED = "feed"
    const val CHAT = "chat"
}

/** #2092 One emoji on a post: [emoji] is the server's name (`thumbsup`), [mine] = I reacted. */
data class ChatReaction(val emoji: String, val count: Int, val mine: Boolean)

/** #2092 An attachment of a post (its bytes come from [ChatBackend.download]). */
data class ChatFile(val id: String, val name: String, val size: Long, val mime: String,
    /** #2103 P5 the server no longer keeps the bytes (the feed keeps its newest files only): shown as expired, never opened. */
    val expired: Boolean = false)

data class ChatPost(
    val id: String, val channelId: String, val userId: String, val message: String, val atMs: Long, val system: Boolean = false, val poll: MattermostPoll? = null,
    /** #2092 the post this one replies to ("" = none). */
    val replyTo: String = "", val reactions: List<ChatReaction> = emptyList(), val files: List<ChatFile> = emptyList(),
    /** #2103 P6 the author edited it after sending (the feed keeps every earlier text; Cloud Chat marks edit_at). */
    val edited: Boolean = false,
    /** #2103 P9 it arrived end-to-end encrypted (its text was opened on this device, or could not be: then the text says so). */
    val encrypted: Boolean = false,
)

/**
 * #2103 P9 a chat's end-to-end state for its info sheet: whether it may be encrypted at all, whether it is now, the sentence why, the safety
 * number to compare with the other person, and this device's link code (a new device shows it as a QR code).
 */
data class E2eInfo(val available: Boolean, val encrypted: Boolean, val reason: String, val safetyNumber: String = "", val linkCode: String = "")

/** [kind] is `channel` (public), `private`, `dm`, `group` (a group DM) or `feed` (the C3 Bot feed's chats); [title] is the name to show ("" = [name]). */
data class ChatChannel(val id: String, val name: String, val purpose: String, val total: Long, val source: String = Sources.CHAT, val kind: String = "channel", val title: String = "")

sealed interface ChatLive {
    data class Posted(val post: ChatPost) : ChatLive
    /** #2087 the post changed (a poll's votes). */
    data class Edited(val post: ChatPost) : ChatLive
    object ChannelsChanged : ChatLive
}

/** What Topics needs from the chat server, as plain data: libs:chat behind it in the app, a fake in the JVM tests. Every call BLOCKS. */
interface ChatBackend {
    sealed interface Link {
        /** [meName] is my username: a poll lists its voters by username. */
        data class Up(val meId: String, val meName: String = "") : Link
        /** One sentence naming what is missing or wrong, never a credential. */
        data class Down(val line: String) : Link
    }

    fun connect(): Link
    /** #2092 One sentence per source that is down (never a credential): shown on that source's entries only, never on another's. */
    fun notes(): Map<String, String> = emptyMap()
    /** #2092 Every conversation I am in (public, private, direct, group), for the plain chats of the list. */
    fun myChannels(): List<ChatChannel> = emptyList()
    fun publicChannels(): List<ChatChannel>
    /** The direct channel with [username] (created when missing), or null when that user does not exist. */
    fun directChannel(username: String): ChatChannel?
    /** Messages the signed-in user has read, per channel. */
    fun readCounts(): Map<String, Long>
    fun join(channelId: String)
    fun posts(channelId: String, limit: Int): List<ChatPost>
    /** [replyTo] = the id of the post answered ("" = none). */
    fun send(channelId: String, text: String, replyTo: String = ""): ChatPost
    fun usernames(ids: Set<String>): Map<String, String>
    fun markRead(channelId: String)
    /** #2087 Presses the interactive button [actionId] of [postId] as me (a poll vote). */
    fun vote(postId: String, actionId: String)
    /** #2092 Puts my reaction [emoji] on the post ([on]) or takes it back. */
    fun react(postId: String, emoji: String, on: Boolean): Unit = error("Reactions are not available in this chat")
    /** #2092 Posts [bytes] as the file [name] with [caption] under it. */
    fun attach(channelId: String, name: String, bytes: ByteArray, caption: String, replyTo: String = ""): ChatPost = error("Attachments cannot be sent to this chat")
    /** #2092 The bytes of an attachment of a post. */
    fun download(file: ChatFile): ByteArray = error("This attachment cannot be downloaded")
    fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit): AutoCloseable
    /** #2103 P1c which live streams [live] would open now: the model restarts the live streams when it changes (a source that came up later). */
    fun liveKey(): String = ""
    /** #2103 P6 edit my post's text (returns it as the server has it) and delete my post; a source without the route says so. */
    fun edit(postId: String, text: String): ChatPost = error("Editing is not available in this chat")
    fun delete(postId: String): Unit = error("Deleting is not available in this chat")
    /** #2103 P8 the server's search over the whole history (newest first); a source without one answers nothing. */
    fun search(terms: String): List<ChatPost> = emptyList()
    /** #2103 P9 the chat's end-to-end state (null = this source never encrypts: the C3 Bot feed stays readable). */
    fun e2e(channelId: String): E2eInfo? = null
    /** #2103 P9 switch the chat's end-to-end encryption on (only where allowed) or off; returns the state now in force. */
    fun setE2e(channelId: String, on: Boolean): E2eInfo? = null
    /** #2103 P9 the device link: re-share the history keys to the new device whose code was scanned or pasted; returns the sentence to show. */
    fun linkDevice(code: String): String = "Device links are not available in this chat"
}

/**
 * The real backend: libs:chat's Mattermost client. The server is libs:chat's own (MATTERMOST_DEFAULT_SERVER, the SuperApp's), tried
 * after the fleet's mesh address when the catalogue declares one; the login and password are Cloud Account's App credentials (read
 * over its provider on demand, never stored here); the session token lives in libs:chat's encrypted prefs.
 */
class MattermostBackend(private val ctx: Context) : ChatBackend {
    private var ready: MattermostSession.Result.Ready? = null
    private var teamId: String = ""

    // #2103 P9 end-to-end encryption of direct and group messages: this device's keys (Android Keystore, no backup), the per-chat switch
    // (OFF by default), and the members' published device keys read from their Mattermost user props.
    private val crypto: E2eMessenger by lazy {
        E2eMessenger(DeviceKeys(KeystoreDeviceKeyStore(ctx), { KeystoreDeviceKeyStore.newDeviceId() }), Directory(), E2eOptIn.Prefs(ctx), { it.startsWith(FeedBackend.FEED_PREFIX) })
    }
    /** File keys of the encrypted posts opened on this device (file id to its sealed key): a download is decrypted with them. */
    private val fileKeys = java.util.concurrent.ConcurrentHashMap<String, SealedFile>()

    /** Who is in a chat and which keys they published; cached a minute per chat (a send needs it every time). */
    private inner class Directory : E2eDirectory {
        private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Pair<String, List<Member>>>>()
        private fun load(channelId: String): Pair<String, List<Member>> {
            cache[channelId]?.let { (at, v) -> if (System.currentTimeMillis() - at < 60_000) return v }
            val c = session().client
            val type = c.channel(channelId).type
            val members = if (type == "D" || type == "G") c.users(c.channelMemberIds(channelId)).map { u -> Member(u.id, u.username, u.isBot, DeviceKey.parseList(u.props[DeviceKey.PROP])) } else emptyList()
            return (type to members).also { cache[channelId] = System.currentTimeMillis() to it }
        }
        override fun channelType(channelId: String) = load(channelId).first
        override fun members(channelId: String) = load(channelId).second
        fun forget(channelId: String) { cache.remove(channelId) }
    }

    /** #2103 P9 this device's public key joins my published list (user props c3e2e_devices) when it is not there yet. */
    private fun publishDeviceKey() {
        val c = session().client
        val now = c.me().props[DeviceKey.PROP]
        val next = crypto.publishable(now)
        if (next != now && DeviceKey.parseList(next) != DeviceKey.parseList(now)) c.setMyProp(DeviceKey.PROP, next)
    }

    init {
        // The same hooks the SuperApp wires (App.kt): the credentials come from Cloud Account, and a missing one says where to enter it.
        ChatCredentials.read = { c, id -> AccountClient.credential(c, id).let { ChatCredentials.Cred(it.value, it.line) } }
        ChatCredentials.open = { c -> AccountClient.openCredentials(c) }
    }

    private fun session(): MattermostSession.Result.Ready = checkNotNull(ready) { "not connected" }

    override fun connect(): ChatBackend.Link {
        return when (val r = MattermostSession.connect(ctx, listOf(BuildConfig.CHAT_MESH_URL))) {
            is MattermostSession.Result.Failed -> ChatBackend.Link.Down(r.line)
            is MattermostSession.Result.Ready -> runCatching {
                teamId = r.client.listMyTeams().firstOrNull()?.id.orEmpty()
                check(teamId.isNotEmpty()) { "no team" }
                ready = r
                runCatching { publishDeviceKey() }   // #2103 P9 never blocks the sign-in
                ChatBackend.Link.Up(r.user.id, r.user.username) as ChatBackend.Link
            }.getOrElse { ChatBackend.Link.Down("The chat server answered, but this account is in no team") }
        }
    }

    override fun publicChannels(): List<ChatChannel> = session().client.listPublicChannels(teamId).filter { it.type == "O" }.map { channel(it) }

    override fun directChannel(username: String): ChatChannel? {
        val s = session()
        val other = runCatching { s.client.userByUsername(username) }.getOrNull() ?: return null
        return runCatching { channel(s.client.directChannel(s.user.id, other.id)) }.getOrNull()
    }

    override fun readCounts(): Map<String, Long> =
        session().let { s -> s.client.listChannelMembers(s.user.id, teamId).associate { it.channelId to it.msgCount } }

    override fun join(channelId: String) { session().let { it.client.joinChannel(channelId, it.user.id) } }
    override fun posts(channelId: String, limit: Int): List<ChatPost> = session().client.channelPosts(channelId, limit).map { post(it) }
    override fun send(channelId: String, text: String, replyTo: String): ChatPost {
        // #2103 P9 an encrypted chat: the server gets the placeholder and the envelope; this device keeps the content key
        val out = crypto.outgoing(channelId, text)
        val p = session().client.createPost(channelId, out.message, replyTo, props = out.envelope)
        crypto.sent(p.id, channelId, p.createAt, out.contentKey)
        return post(p)
    }
    override fun usernames(ids: Set<String>): Map<String, String> = session().client.usernames(ids)
    override fun markRead(channelId: String) { session().client.markViewed(channelId) }
    override fun vote(postId: String, actionId: String) { session().client.doPostAction(postId, actionId) }

    override fun react(postId: String, emoji: String, on: Boolean) {
        val s = session()
        if (on) s.client.addReaction(s.user.id, postId, emoji) else s.client.removeReaction(s.user.id, postId, emoji)
    }

    override fun attach(channelId: String, name: String, bytes: ByteArray, caption: String, replyTo: String): ChatPost {
        val s = session()
        if (crypto.decision(channelId).encrypted) {
            // #2103 P9 the file is encrypted on the device; the server stores ciphertext; its key, name and type ride inside the envelope
            val (ct, sealed) = crypto.sealFile(bytes, name, FeedBackend.mimeOf(name))
            val sf = sealed(s.client.uploadFile(channelId, "encrypted.bin", ct))
            val out = crypto.outgoing(channelId, caption, listOf(sf))
            val p = s.client.createPost(channelId, out.message, replyTo, listOf(sf.id), out.envelope)
            crypto.sent(p.id, channelId, p.createAt, out.contentKey)
            return post(p)
        }
        return post(s.client.createPost(channelId, caption, replyTo, listOf(s.client.uploadFile(channelId, name, bytes))))
    }

    override fun download(file: ChatFile): ByteArray {
        val bytes = session().client.fileBytes(file.id)
        return fileKeys[file.id]?.let { crypto.openFile(bytes, it) } ?: bytes   // #2103 P9 an encrypted file opens on this device only
    }
    override fun edit(postId: String, text: String): ChatPost {
        val s = session()
        val old = s.client.post(postId)
        // #2103 P9 an edit in an encrypted chat is a NEW envelope (a new content key); an encrypted message is never edited into plain text
        val out = crypto.outgoing(old.channelId, text)
        if (old.e2e.isNotEmpty() && out.envelope == null) error("This message was sent end-to-end encrypted: switch encryption on for this chat to edit it")
        val p = s.client.patchPost(postId, out.message, out.envelope)
        crypto.sent(p.id, p.channelId, p.createAt, out.contentKey)
        return post(p)
    }
    override fun delete(postId: String) { session().client.deletePost(postId) }
    override fun search(terms: String): List<ChatPost> = session().client.searchPosts(teamId, terms).map { post(it) }

    // #2103 P9 the chat info sheet: state, the switch, the safety number, the device link.
    override fun e2e(channelId: String): E2eInfo? = runCatching {
        val d = crypto.decision(channelId)
        E2eInfo(d.available, d.encrypted, d.reason, if (d.available) crypto.safetyNumber(channelId) else "", crypto.linkOffer())
    }.getOrNull()

    override fun setE2e(channelId: String, on: Boolean): E2eInfo? = runCatching { crypto.set(channelId, on); e2e(channelId) }.getOrNull()

    /** Seals the history keys to the new device and posts the bundle to my own direct chat (the new device picks it up there). */
    override fun linkDevice(code: String): String = runCatching {
        val s = session()
        val bundle = crypto.reshare(code.trim()) ?: return "This is not a device link code"
        val self = s.client.directChannel(s.user.id, s.user.id)
        s.client.createPost(self.id, "[device link]", props = org.json.JSONObject().put(com.diegonmarcos.superapp.chat.e2e.DeviceLink.PROP, bundle))
        "The history keys of the last ${com.diegonmarcos.superapp.chat.e2e.DeviceLink.DEFAULT_DAYS} days were sealed to the new device (${bundle.optInt("n")} messages)"
    }.getOrElse { "The device link could not be sent" }

    /** Every conversation of mine: a direct chat is titled with the other person's username, others with their display name. */
    override fun myChannels(): List<ChatChannel> {
        val s = session()
        val mine = s.client.listChannels(s.user.id, teamId)
        val others = mine.filter { it.type == "D" }.mapNotNull { c -> c.name.split("__").firstOrNull { it != s.user.id } }.toSet()
        val names = if (others.isEmpty()) emptyMap() else runCatching { s.client.usernames(others) }.getOrDefault(emptyMap())
        return mine.map { c ->
            val title = when (c.type) {
                "D" -> c.name.split("__").firstOrNull { it != s.user.id }?.let { names[it] }.orEmpty()
                else -> c.displayName
            }
            ChatChannel(c.id, c.name, c.purpose, c.totalMsgCount, Sources.CHAT, when (c.type) { "D" -> "dm"; "G" -> "group"; "P" -> "private"; else -> "channel" }, title)
        }
    }

    override fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit): AutoCloseable {
        val s = session()
        return MattermostLive(s.serverUrl, s.token, { e ->
            when (e) {
                is MattermostEvent.Posted -> onEvent(ChatLive.Posted(post(e.post)))
                is MattermostEvent.Edited -> onEvent(ChatLive.Edited(post(e.post)))
                MattermostEvent.ChannelsChanged -> onEvent(ChatLive.ChannelsChanged)
            }
        }, onState).start()
    }

    private fun channel(c: MattermostChannel) = ChatChannel(c.id, c.name, c.purpose, c.totalMsgCount)
    private fun post(p: MattermostPost): ChatPost {
        val me = ready?.user?.id.orEmpty()
        // #2103 P9 a device-link bundle in my own chat: taken when it is for this device, never shown as a message
        if (p.reshare.isNotEmpty()) {
            runCatching { crypto.acceptReshare(org.json.JSONObject(p.reshare)) }
            return ChatPost(p.id, p.channelId, p.userId, "", p.createAt, system = true)
        }
        // #2103 P9 an encrypted post is opened here; one that cannot be opened says so (never its ciphertext, never the placeholder)
        val opened = if (p.e2e.isEmpty()) null else runCatching {
            crypto.incoming(p.channelId, p.id, p.createAt, p.message, org.json.JSONObject().put(com.diegonmarcos.superapp.chat.e2e.Envelope.PROP, org.json.JSONObject(p.e2e)))
        }.getOrElse { E2eMessenger.Incoming(E2eMessenger.CANNOT, emptyList(), true, true) }
        opened?.files?.forEach { fileKeys[it.id] = it }
        val files = if (opened != null && opened.files.isNotEmpty()) opened.files.map { ChatFile(it.id, it.name, it.size, it.mime) } else p.files.map { ChatFile(it.id, it.name, it.size, it.mime) }
        return ChatPost(
            p.id, p.channelId, p.userId, opened?.text ?: p.message, p.createAt, p.type.startsWith("system_"), p.poll, p.rootId,
            p.reactions.groupBy { it.emoji }.map { (e, rs) -> ChatReaction(e, rs.size, rs.any { it.userId == me }) },
            files, encrypted = opened != null,
        )
    }
}
