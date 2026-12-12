package com.diegonmarcos.cloudsuperintel

/** #2103 P6-P8 the pure parts of the messenger actions: a forwarded message's text, the chats a message can go to, a server hit's row. */
object TopicsMessenger {
    /** The text a forward sends: who wrote it, then the words (and file names). */
    fun forwarded(sender: String, body: String): String = "Forwarded from $sender:\n$body"

    /** Every chat a message can be forwarded to, as (label, channel id): the direct chat, each bound topic of each group, every other chat. */
    fun targets(d: TopicsData): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        d.dm?.let { dm -> dm.channelId?.let { out += dm.label to it } }
        for (g in d.groups) for (t in g.topics) t.channelId?.let { out += "${g.gn} ${t.marker.l.ifBlank { t.marker.t }}" to it }
        for (o in d.others) out += o.title to o.channelId
        return out.distinctBy { it.second }
    }

    /** Which row of the list opens [channelId]: the direct chat, the group of a topic, or the other chat. */
    fun rowKey(d: TopicsData, channelId: String): String = when {
        d.dm?.channelId == channelId -> TopicsView.DM_KEY
        else -> d.groups.firstOrNull { g -> g.topics.any { it.channelId == channelId } }?.g ?: (TopicsView.OTHER_PREFIX + channelId)
    }

    /** A post the server's search found, as a hit of the list's search. */
    fun hit(d: TopicsData, p: ChatPost, sender: String, mine: Boolean): MessageHit {
        val key = rowKey(d, p.channelId)
        val chat = targets(d).firstOrNull { it.second == p.channelId }?.first ?: d.others.firstOrNull { it.channelId == p.channelId }?.title ?: p.channelId
        return MessageHit(key, chat, TopicMessage(p.id, p.channelId, sender, p.message, p.atMs, mine, p.poll, p.replyTo, p.reactions, p.files))
    }
}
