package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.devtools.PageLink
import com.diegonmarcos.superapp.notificationcenter.AiUsageModel

/* The Android half of [SiOpen]: what an intent or a page link names. */

/** Pure: the Topics row a row-tap link names (the list keys of TopicsView: DM_KEY, the group key, OTHER_PREFIX + channel id), or null. */
fun SiOpen.rowOf(link: PageLink.Link?): SiOpen.Row? { val l = link ?: return null; return rowOfLink(l) }

private fun SiOpen.rowOfLink(l: PageLink.Link): SiOpen.Row? = when (l.kind) {
    DM -> SiOpen.Row(TopicsView.DM_KEY)
    GROUP -> l.seg(0).takeIf { it.isNotBlank() }?.let { SiOpen.Row(it) }
    TOPIC -> l.seg(0).takeIf { it.isNotBlank() }?.let { SiOpen.Row(it, l.seg(1).takeIf { t -> t.isNotBlank() }) }
    CHAT -> l.seg(0).takeIf { it.isNotBlank() }?.let { SiOpen.Row(TopicsView.OTHER_PREFIX + it) }
    TOPICS -> SiOpen.Row("")
    else -> null
}

/** Pure: the target an intent's action and extras name, or null. */
fun SiOpen.target(action: String?, section: String?, page: String?): SiOpen.Target? {
    if (action != AiUsageModel.SuperIntelLink.ACTION) return null
    val s = section?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 } ?: return null
    return SiOpen.Target(s, page?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 })
}
