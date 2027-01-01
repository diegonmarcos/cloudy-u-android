package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.MattermostPoll

/** #2092 Which source a conversation comes from: the direct C3 Bot feed, or Cloud Chat (Mattermost). */
object Sources {
    const val FEED = "feed"
    const val CHAT = "chat"
    /** Every channel id of the feed starts with this. */
    const val FEED_PREFIX = "feed:"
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
