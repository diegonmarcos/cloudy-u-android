package com.diegonmarcos.cloudagenda.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** One tile of the trip section (a link of the "Trip management" grid, or a checklist card): label, subtitle, icon, accent and target are the Cloud Me block's fields. */
data class TripLink(val label: String, val subtitle: String, val icon: String, val accent: String, val target: String)

sealed class TripBlock {
    data class Grid(val title: String, val subtitle: String, val links: List<TripLink>) : TripBlock()
    data class Note(val title: String, val body: String) : TripBlock()
    data class Cards(val items: List<TripLink>) : TripBlock()
}

/** Where a tile leads: a Cloud Me page (deep link), a page of this app, or another app. */
sealed class TripTarget {
    data class CloudMe(val page: String) : TripTarget()
    data class Here(val section: String, val page: String) : TripTarget()
    data class App(val id: String) : TripTarget()

    companion object {
        fun parse(t: String): TripTarget? = when {
            t.startsWith("cloudme:page:") -> CloudMe(t.removePrefix("cloudme:"))
            t.startsWith("tasks:") -> t.removePrefix("tasks:").split('/').takeIf { it.size == 2 }?.let { Here(it[0], it[1]) }
            t.startsWith("extapp:") -> App(t.removePrefix("extapp:"))
            else -> null
        }
    }
}

/** #1975 Files > RoadMap > Trip roadmap: assets/trip-roadmap.json (moved from Cloud Me's Geo page). Pure parsing. */
class TripRoadmap(val blocks: List<TripBlock>, val apps: Map<String, String>) {
    companion object {
        const val ASSET = "trip-roadmap.json"
        val EMPTY = TripRoadmap(emptyList(), emptyMap())

        private fun link(o: JsonObject) = TripLink(o.optString("label").ifBlank { o.optString("title") }, o.optString("subtitle"), o.optString("icon"), o.optString("accent"), o.optString("target"))

        fun parse(json: String): TripRoadmap {
            val root = dataObject(json)
            val apps = root.optObject("apps")?.let { a -> a.keys.associateWith { a.optString(it) } }.orEmpty()
            val blocks = root.optArray("blocks").objects().mapNotNull { b ->
                when (b.optString("kind")) {
                    "link_grid" -> TripBlock.Grid(b.optString("title"), b.optString("subtitle"), b.optArray("links")?.map { link(it.jsonObject) }.orEmpty())
                    "note" -> TripBlock.Note(b.optString("title"), b.optString("body"))
                    "cards" -> TripBlock.Cards(b.optArray("items")?.map { link(it.jsonObject) }.orEmpty())
                    else -> null
                }
            }
            return TripRoadmap(blocks, apps)
        }
    }
}
