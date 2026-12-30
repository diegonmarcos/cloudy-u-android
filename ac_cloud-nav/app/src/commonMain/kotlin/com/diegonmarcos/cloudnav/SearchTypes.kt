package com.diegonmarcos.cloudnav

import com.diegonmarcos.cloudnav.maps.SearchHit

/** One row of the Places POI detail sheet. [tag]/[alt] are OSM tag keys tried in
 *  order; [kind] = text | url | phone | email (controls the tap action). */
data class PoiField(val tag: String, val alt: List<String>, val label: String, val emoji: String, val kind: String)
/** The candidates a forward search offers: the top `ui.search_choices`, never fewer than one. */
object SearchChoices {
    fun top(hits: List<SearchHit>, n: Int): List<SearchHit> = hits.take(n.coerceAtLeast(1))

    /** A candidate's line in the picker: the title, over the subtitle when there is one. */
    fun label(h: SearchHit): String = if (h.subtitle.isNullOrBlank()) h.title else "${h.title}\n${h.subtitle}"
}
