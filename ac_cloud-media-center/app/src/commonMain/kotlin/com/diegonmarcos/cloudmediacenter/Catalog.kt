package com.diegonmarcos.cloudmediacenter

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** #2526 the one declaration (build.json::media, baked as AppConfig.MEDIA): tabs, pages, sources, player engines. */
@Serializable
data class Catalog(
    val version: Int,
    val defaultTab: String,
    val tabs: List<Tab>,
    val playOnTrailing: List<String>,
    val engines: List<Engine>,
) {
    fun tab(id: String): Tab = tabs.firstOrNull { it.id == id } ?: tabs.first { it.id == defaultTab }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Catalog = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class Tab(
    val id: String,
    val label: String,
    val favourites: Favourites,
    val pages: List<Page>,
    val playOn: List<String> = emptyList(),
    val newsTypes: List<String> = emptyList(),
)

/** The page every tab opens on. [rows] are the declared sample topic rows, [views] the view switch. */
@Serializable
data class Favourites(
    val label: String,
    val rows: List<Row> = emptyList(),
    val views: List<String> = emptyList(),
)

@Serializable
data class Row(val label: String, val items: List<String>)

/** [groups] is a Player / Stores page; [engines] is a Search or Identify page. */
@Serializable
data class Page(
    val id: String,
    val label: String,
    val groups: List<Group> = emptyList(),
    val engines: List<Source> = emptyList(),
)

@Serializable
data class Group(val label: String, val sources: List<Source>)

@Serializable
data class Source(
    val name: String,
    val url: String = "",
    val note: String = "",
    val drm: Boolean = false,
    val dead: String = "",
    val apkOnly: Boolean = false,
)

@Serializable
data class Engine(val id: String, val label: String, val groups: List<Group>)
