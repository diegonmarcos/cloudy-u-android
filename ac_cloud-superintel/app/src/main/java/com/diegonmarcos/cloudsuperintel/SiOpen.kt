package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.devtools.PageLink
import com.diegonmarcos.superapp.notificationcenter.AiUsageModel

/**
 * #1543 The place another app asked SuperIntel to open: `com.diegonmarcos.cloudsuperintel.OPEN` with the extras
 * `section` and `page` (the Cloud SuperApp Notify AI badge sends section = page = "cost"). The contract's words are
 * libs:ai-usage's [AiUsageModel.SuperIntelLink], so sender and receiver cannot drift. MainActivity sets [pending]; the
 * shell opens it once and clears it. An unknown section is ignored (the shell checks it against the nav declaration).
 */
object SiOpen {
    data class Target(val section: String, val page: String?)

    var pending by mutableStateOf<Target?>(null)

    /** #2093 The Topics row a tap on the SuperApp's Inboxes board asked for (`page:dm`, `page:group/<g>`, `page:topic/<g>/<t>`, `page:chat/<channelId>`). */
    data class Row(val key: String, val topic: String? = null)
    const val DM = "dm"
    const val GROUP = "group"
    const val TOPIC = "topic"
    const val CHAT = "chat"
    const val TOPICS = "topics"

    /** [TopicsScreen] opens it once and clears it. */
    var row by mutableStateOf<Row?>(null)

    /** Pure: the Topics row a row-tap link names (the list keys of TopicsView: DM_KEY, the group key, OTHER_PREFIX + channel id), or null. */
    fun rowOf(link: PageLink.Link?): Row? { val l = link ?: return null; return rowOfLink(l) }

    private fun rowOfLink(l: PageLink.Link): Row? = when (l.kind) {
        DM -> Row(TopicsView.DM_KEY)
        GROUP -> l.seg(0).takeIf { it.isNotBlank() }?.let { Row(it) }
        TOPIC -> l.seg(0).takeIf { it.isNotBlank() }?.let { Row(it, l.seg(1).takeIf { t -> t.isNotBlank() }) }
        CHAT -> l.seg(0).takeIf { it.isNotBlank() }?.let { Row(TopicsView.OTHER_PREFIX + it) }
        TOPICS -> Row("")
        else -> null
    }

    /** Pure: the target an intent's action and extras name, or null. */
    fun target(action: String?, section: String?, page: String?): Target? {
        if (action != AiUsageModel.SuperIntelLink.ACTION) return null
        val s = section?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 } ?: return null
        return Target(s, page?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 })
    }
}
