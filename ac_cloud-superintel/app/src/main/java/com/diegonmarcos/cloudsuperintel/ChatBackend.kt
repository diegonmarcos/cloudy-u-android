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
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient

data class ChatPost(val id: String, val channelId: String, val userId: String, val message: String, val atMs: Long, val system: Boolean = false, val poll: MattermostPoll? = null)
data class ChatChannel(val id: String, val name: String, val purpose: String, val total: Long)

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
    fun publicChannels(): List<ChatChannel>
    /** The direct channel with [username] (created when missing), or null when that user does not exist. */
    fun directChannel(username: String): ChatChannel?
    /** Messages the signed-in user has read, per channel. */
    fun readCounts(): Map<String, Long>
    fun join(channelId: String)
    fun posts(channelId: String, limit: Int): List<ChatPost>
    fun send(channelId: String, text: String): ChatPost
    fun usernames(ids: Set<String>): Map<String, String>
    fun markRead(channelId: String)
    /** #2087 Presses the interactive button [actionId] of [postId] as me (a poll vote). */
    fun vote(postId: String, actionId: String)
    fun live(onEvent: (ChatLive) -> Unit, onState: (Boolean) -> Unit): AutoCloseable
}

/**
 * The real backend: libs:chat's Mattermost client. The server is libs:chat's own (MATTERMOST_DEFAULT_SERVER, the SuperApp's), tried
 * after the fleet's mesh address when the catalogue declares one; the login and password are Cloud Account's App credentials (read
 * over its provider on demand, never stored here); the session token lives in libs:chat's encrypted prefs.
 */
class MattermostBackend(private val ctx: Context) : ChatBackend {
    private var ready: MattermostSession.Result.Ready? = null
    private var teamId: String = ""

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
    override fun send(channelId: String, text: String): ChatPost = post(session().client.createPost(channelId, text))
    override fun usernames(ids: Set<String>): Map<String, String> = session().client.usernames(ids)
    override fun markRead(channelId: String) { session().client.markViewed(channelId) }
    override fun vote(postId: String, actionId: String) { session().client.doPostAction(postId, actionId) }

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
    private fun post(p: MattermostPost) = ChatPost(p.id, p.channelId, p.userId, p.message, p.createAt, p.type.startsWith("system_"), p.poll)
}
