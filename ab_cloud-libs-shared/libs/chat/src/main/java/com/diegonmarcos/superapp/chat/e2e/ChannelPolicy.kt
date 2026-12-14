package com.diegonmarcos.superapp.chat.e2e

/** #2103 P9 one member of a chat as the policy needs it: a bot or a person, and the device keys it published. */
data class Member(val userId: String, val name: String, val isBot: Boolean, val devices: List<DeviceKey>)

/**
 * The policy's answer for one chat: [available] = the chat may be encrypted at all, [encrypted] = its new messages are sealed now (available
 * and switched on), [reason] = the sentence the chat info shows.
 */
data class Decision(val available: Boolean, val encrypted: Boolean, val reason: String)

/**
 * #2103 P9 WHICH CHATS ARE END-TO-END ENCRYPTED (owner scope, recorded on the ticket): only person-to-person chats, i.e. Mattermost direct
 * (type D) and group (type G) messages with no bot member and a published key for every person; and only after an explicit choice per chat
 * (OFF by default: losing every device loses that chat's history, the chat info says so). C3 Bot chats (the feed) and any chat with a bot
 * stay readable, so sessions can read them. Pure.
 */
object ChannelPolicy {
    const val FEED = "The C3 Bot chats stay readable: they are never end-to-end encrypted"
    const val NOT_PERSON = "Only direct and group messages between people can be end-to-end encrypted"
    const val OFF = "Off: end-to-end encryption is switched on per chat. When it is on, losing every device loses this chat's encrypted history"
    const val ON = "On: new messages are end-to-end encrypted to every device of every member"
    fun bot(name: String) = "$name is a bot, so this chat stays readable"
    fun noKey(name: String) = "$name has no device key yet (Cloud SI publishes one when it signs in), so this chat cannot be encrypted"

    fun decide(channelType: String, members: List<Member>, optedIn: Boolean, isFeed: Boolean = false): Decision {
        if (isFeed) return Decision(false, false, FEED)
        if (channelType != "D" && channelType != "G") return Decision(false, false, NOT_PERSON)
        members.firstOrNull { it.isBot }?.let { return Decision(false, false, bot(it.name)) }
        members.firstOrNull { it.devices.isEmpty() }?.let { return Decision(false, false, noKey(it.name)) }
        if (members.isEmpty()) return Decision(false, false, NOT_PERSON)
        return if (optedIn) Decision(true, true, ON) else Decision(true, false, OFF)
    }
}

/**
 * #2103 P9 the safety number of a chat: SHA-256 over every member's sorted device keys (members sorted by id), stretched to 60 digits in
 * 12 groups of 5. The same on every device of every member, independent of the order keys were listed; a changed key changes it.
 */
object SafetyNumber {
    fun of(members: List<Member>): String {
        val canon = members.sortedBy { it.userId }.joinToString("|") { m -> m.userId + ":" + m.devices.map { it.pub }.sorted().joinToString(",") }
        val h1 = E2eCrypto.sha256(canon.toByteArray(Charsets.UTF_8)); val h2 = E2eCrypto.sha256(h1)
        val bytes = h1 + h2
        return (0 until 12).joinToString(" ") { g ->
            val v = (0 until 5).fold(0L) { acc, i -> (acc shl 8) or (bytes[g * 5 + i].toLong() and 0xff) }
            (v % 100_000).toString().padStart(5, '0')
        }
    }
}
