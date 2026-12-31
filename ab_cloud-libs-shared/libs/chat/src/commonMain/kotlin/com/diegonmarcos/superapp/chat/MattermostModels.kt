package com.diegonmarcos.superapp.chat

/**
 * Plain Kotlin DTOs mirroring the Mattermost REST API v4 response
 * shapes for the surfaces the SuperApp's Comms/Mattermost page uses:
 * teams, categories, channels, and per-channel membership (for unread).
 *
 * Only the fields the UI actually reads are kept. The Mattermost
 * objects have ~20 fields each; carrying the full schema here would
 * just bloat the parser. Add fields when a new UI surface needs them.
 */

/** /api/v4/users/login response body. */
data class MattermostUser(
    val id: String,
    val username: String,
    val email: String,
    /** #2103 P9 a bot account (a chat with a bot stays readable) and the user props (the published device keys live in props.c3e2e_devices). */
    val isBot: Boolean = false,
    val props: Map<String, String> = emptyMap(),
)

/** /api/v4/users/me/teams entry. */
data class MattermostTeam(
    val id: String,
    val displayName: String,
    val name: String,
)

/** /api/v4/users/{user_id}/teams/{team_id}/channels/categories category.
 *  type is "favorites" | "channels" | "direct_messages" | "custom".
 *  channel_ids is the ordered list of channel IDs in this category. */
data class MattermostCategory(
    val id: String,
    val displayName: String,
    val type: String,
    val channelIds: List<String>,
)

/** /api/v4/users/{user_id}/teams/{team_id}/channels entry. */
data class MattermostChannel(
    val id: String,
    val teamId: String,
    /** "O"=public, "P"=private, "D"=DM, "G"=group DM. */
    val type: String,
    /** Display name (empty for DMs; the UI then resolves to the other user's name). */
    val displayName: String,
    val name: String,
    /** Cumulative message count posted to the channel since creation. */
    val totalMsgCount: Long,
    /** #2083 the channel purpose (Cloud SI reads the group marker line from it); empty when the server sends none. */
    val purpose: String = "",
    /** #2083 epoch ms of the last post (0 = none). */
    val lastPostAt: Long = 0L,
)

/** #2083 /api/v4/channels/{id}/posts entry (and the `post` of a websocket `posted` event). */
data class MattermostPost(
    val id: String,
    val channelId: String,
    val userId: String,
    val message: String,
    /** Epoch ms. */
    val createAt: Long,
    /** "" for a normal post, "system_*" for the server's own lines. */
    val type: String = "",
    /** #2087 the c3-bot poll the post carries (props.c3_poll), null for every other post and for an unknown poll version. */
    val poll: MattermostPoll? = null,
    /** #2092 the post this one replies to ("" = not a reply). */
    val rootId: String = "",
    /** #2092 reactions (metadata.reactions), one entry per user and emoji name. */
    val reactions: List<MattermostReaction> = emptyList(),
    /** #2092 attached files (metadata.files). */
    val files: List<MattermostFile> = emptyList(),
    /** #2103 P9 the end-to-end envelope (props.c3e2e, raw JSON, "" = a plain post) and a device-link re-share bundle (props.c3e2e_reshare). */
    val e2e: String = "",
    val reshare: String = "",
)

/** #2092 one user's reaction: [emoji] is the server's emoji name (`thumbsup`). */
data class MattermostReaction(val userId: String, val emoji: String)

/** #2092 an attached file's metadata; the bytes come from GET /api/v4/files/{id}. */
data class MattermostFile(val id: String, val name: String, val size: Long, val mime: String)

/** #2083 what the websocket tells: a new post, an edited post (#2087: a poll's votes), or "the channel list changed" (created / updated / joined). */
sealed class MattermostEvent {
    data class Posted(val post: MattermostPost) : MattermostEvent()
    data class Edited(val post: MattermostPost) : MattermostEvent()
    object ChannelsChanged : MattermostEvent()
}

/** /api/v4/users/{user_id}/teams/{team_id}/channels/members entry —
 *  carries the per-user view state needed to derive unread counts:
 *  unread = channel.totalMsgCount − member.msgCount. */
data class MattermostMember(
    val channelId: String,
    val userId: String,
    /** Number of messages the user has marked read in this channel. */
    val msgCount: Long,
    /** Direct mention count (for badge highlighting). */
    val mentionCount: Long,
)

/** Derived view-model: a single channel row in the UI, with its
 *  resolved unread count + mention count joined from the matching
 *  [MattermostMember]. */
data class ChannelRow(
    val channel: MattermostChannel,
    val unreadCount: Long,
    val mentionCount: Long,
)
