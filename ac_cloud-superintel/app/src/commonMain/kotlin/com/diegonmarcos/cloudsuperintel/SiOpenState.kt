package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * #1543 The place another app asked SuperIntel to open: `com.diegonmarcos.cloudsuperintel.OPEN` with the extras
 * `section` and `page` (the Cloud SuperApp Notify AI badge sends section = page = "cost"). The contract's words are
 * libs:ai-usage's AiUsageModel.SuperIntelLink, so sender and receiver cannot drift. MainActivity sets [pending]; the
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
}
