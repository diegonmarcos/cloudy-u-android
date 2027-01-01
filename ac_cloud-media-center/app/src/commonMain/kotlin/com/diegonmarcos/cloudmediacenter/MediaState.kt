package com.diegonmarcos.cloudmediacenter

/** Where the user is: the tab, the page each tab was left on, the player engine each tab uses. Immutable. */
data class MediaState(
    val tab: String,
    private val pages: Map<String, String> = emptyMap(),
    private val engines: Map<String, String> = emptyMap(),
) {
    /** The chosen page id, or [FAVOURITES]: every tab opens on its favourites. */
    fun page(tabId: String = tab): String = pages[tabId] ?: FAVOURITES

    fun engine(tabId: String = tab): String = engines[tabId] ?: WEB

    fun open(tabId: String): MediaState = copy(tab = tabId)

    fun openPage(pageId: String): MediaState = copy(pages = pages + (tab to pageId))

    fun useEngine(engineId: String): MediaState = copy(engines = engines + (tab to engineId))

    /** The address shown top left: cloud-media / tab / page. */
    fun address(catalog: Catalog): String {
        val current = catalog.tab(tab)
        val page = current.pages.firstOrNull { it.id == page() }?.label ?: current.favourites.label
        return "cloud-media / ${current.id} / ${page.lowercase().replace(' ', '-')}"
    }

    companion object {
        const val FAVOURITES = "favourites"
        const val WEB = "web"

        fun start(catalog: Catalog): MediaState = MediaState(catalog.defaultTab)
    }
}

/** Every Play on / Read-buy row ends with the declared Torrent, Self-hosted, Custom entries. */
fun Catalog.playOn(platforms: List<String>): List<String> = platforms.filter { it !in playOnTrailing } + playOnTrailing

/** Why [source] cannot be used here, or null when it can. The web build is [web] = true. */
fun unavailable(source: Source, web: Boolean): String? = when {
    source.dead.isNotEmpty() -> source.dead
    web && source.apkOnly -> "Android app only"
    else -> null
}
