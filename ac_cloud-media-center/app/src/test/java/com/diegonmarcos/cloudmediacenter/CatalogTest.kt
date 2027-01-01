package com.diegonmarcos.cloudmediacenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2526 the declaration, as baked into the app and read by its own parser. */
class CatalogTest {
    private val catalog = Catalog.parse(AppConfig.MEDIA)

    private fun names(tab: String, page: String): List<String> =
        catalog.tab(tab).pages.first { it.id == page }.let { p -> (p.groups.flatMap { it.sources } + p.engines).map { it.name } }

    @Test
    fun sevenTabsInOrder() {
        assertEquals(listOf("books", "gallery", "music", "feed", "videos", "docs", "movies"), catalog.tabs.map { it.id })
    }

    @Test
    fun everyTabOpensOnItsFavourites() {
        catalog.tabs.forEach { tab ->
            val state = MediaState.start(catalog).open(tab.id)
            assertEquals(MediaState.FAVOURITES, state.page())
            assertTrue(state.address(catalog).startsWith("cloud-media / ${tab.id} / "))
        }
        assertEquals("cloud-media / videos / my-videos", MediaState.start(catalog).open("videos").address(catalog))
    }

    @Test
    fun declaredPagesPerTab() {
        val pages = catalog.tabs.associate { tab -> tab.id to tab.pages.map { it.id } }
        assertEquals(listOf("search", "stores"), pages["books"])
        assertEquals(listOf("search", "pinterest"), pages["gallery"])
        assertEquals(listOf("search", "player", "identify"), pages["music"])
        assertEquals(emptyList<String>(), pages["feed"])
        listOf("videos", "docs", "movies").forEach { assertEquals(listOf("search", "player"), pages[it]) }
    }

    @Test
    fun declaredSources() {
        assertTrue(names("videos", "player").containsAll(listOf("YouTube", "Vimeo", "Twitch", "Kick", "Nebula", "PeerTube", "Odysee", "TED")))
        assertTrue(names("movies", "player").containsAll(listOf("Netflix", "Disney+", "MUBI", "Filmin", "Tubi", "YouTube Movies")))
        assertEquals(8, names("music", "identify").size)
        assertEquals(6, names("docs", "search").size)
        assertEquals(12, names("docs", "player").size)
        assertEquals(listOf("Books", "Music", "Videos", "Docs", "Movies", "Art"), catalog.tab("feed").newsTypes)
    }

    @Test
    fun engineSwitchIsPerTab() {
        assertEquals(listOf("web", "torrent", "selfhosted", "custom"), catalog.engines.map { it.id })
        val state = MediaState.start(catalog).open("movies").useEngine("torrent")
        assertEquals("torrent", state.engine())
        assertEquals("web", state.open("music").engine())
    }

    @Test
    fun playOnAlwaysEndsWithTheTrailingEntries() {
        val tail = listOf("Torrent", "Self-hosted", "Custom +")
        catalog.tabs.forEach { assertEquals(tail, catalog.playOn(it.playOn).takeLast(3)) }
        assertEquals(listOf("Netflix") + tail, catalog.playOn(listOf("Netflix", "Torrent")))
    }

    @Test
    fun deadAndApkOnlySourcesStayDeclaredAndFlagged() {
        val legal = catalog.engines.first { it.id == "torrent" }.groups.last().sources.associateBy { it.name }
        listOf("Public Domain Torrents", "Legit Torrents", "VODO").forEach { assertNotNull(unavailable(legal.getValue(it), web = false)) }
        val academic = legal.getValue("Academic Torrents")
        assertNull(unavailable(academic, web = false))
        assertNotNull(unavailable(academic, web = true))
        assertNull(unavailable(legal.getValue("Internet Archive"), web = true))
    }

    @Test
    fun drmServicesAreMarked() {
        val player = catalog.tab("movies").pages.first { it.id == "player" }
        assertTrue(player.groups.first().sources.all { it.drm })
        assertTrue(player.groups.last().sources.none { it.drm })
    }
}
