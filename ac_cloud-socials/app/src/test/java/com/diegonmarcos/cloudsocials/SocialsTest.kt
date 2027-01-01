package com.diegonmarcos.cloudsocials

import java.io.File
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2527 the declared accounts, the three rows, the sign-in stores and the mySocials field set. */
class SocialsTest {
    private val s = Socials.parse(File("src/main/assets/socials/socials.json").readText())

    @Test fun everySeededAccountIsDeclared() {
        val declared = s.categories.associate { c -> c.id to c.apps.map { it.id } }
        assertEquals(listOf("instagram", "facebook", "pinterest", "youtube"), declared.getValue("media").take(4))
        assertEquals(
            listOf("@diegonmarcos", "@diegocmarcos_", "@diegocnmarcos_"),
            s.apps("media").first { it.id == "instagram" }.accounts.map { it.handle },
        )
        listOf("music" to "tidal", "music" to "vinyl", "books" to "shelf", "pro" to "linkedin", "food" to "bar-cellar", "food" to "menu",
            "food" to "theater", "others" to "orkut", "others" to "icq").forEach { (tab, app) -> assertTrue("$tab/$app", app in declared.getValue(tab)) }
        assertEquals("mysocials", declared.getValue("others").first())
        val unconfirmed = setOf("tiktok", "x", "threads", "bluesky", "mastodon", "pixelfed", "reddit", "spotify", "letterboxd", "github", "medium", "untappd", "vivino", "lemmy")
        s.categories.flatMap { it.apps }.forEach { a -> a.accounts.forEach { assertEquals(a.id, a.id !in unconfirmed, it.confirmed) } }
    }

    @Test fun rowsFavouritesAndTheCentredFeed() {
        val sel = Selection("media")
        assertEquals(Page.FAVOURITES, sel.page())
        assertEquals("instagram / @diegonmarcos", sel.address(s))
        assertEquals("instagram / @diegocmarcos_", sel.pickAccount("instagram", "diegocmarcos_").address(s))
        assertEquals("pinterest / diegonmarcos", sel.pickApp("pinterest").address(s))
        assertEquals("mysocials", Selection("others").app(s).id)
        assertEquals(listOf(Page.FAVOURITES, Page.SEARCH, Page.COMPOSE, Page.INSIGHTS), Page.of("feed"))
        assertEquals(Page.entries.toList(), Page.of("media"))
        assertEquals("all", s.apps("feed").first().id)
        assertEquals(s.categories.sumOf { it.apps.size } + 1, s.apps("feed").size)
        assertEquals("feed", Decl.bottomNav[Decl.bottomNav.size / 2])
        assertEquals(s.categories.map { it.id }, Decl.bottomNav - "feed")
    }

    @Test fun everyAccountHasItsOwnSignInStore() {
        val stores = s.categories.flatMap { c -> c.apps.flatMap { a -> a.accounts.map { storeName(a.id, it.id) } } }
        assertEquals(stores.size, stores.toSet().size)
        assertEquals("social-instagram-diegocmarcos_", storeName("instagram", "diegocmarcos_"))
    }

    @Test fun insightsHandOffExactlyTheMySocialsFields() {
        val script = "(function () { g.PORTAL_DATA[\"ig\"] = {\"profile\": {\"followers\": 1005, \"following\": 998, \"posts\": 63, \"photo\": \"p\"}," +
            " \"posts\": [{\"media\": \"https://x/1.jpg\"}]}\n;\n})();"
        val stats = Stats.parse(script)!!
        assertEquals(listOf("followers", "following", "posts"), s.statsFields)
        assertEquals(s.statsFields, stats.fields(s.statsFields).keys.toList())
        assertEquals("1005", stats.fields(s.statsFields).getValue("followers").jsonPrimitive.content)
        assertEquals(listOf("https://x/1.jpg"), stats.latest)
        assertEquals(listOf("followers"), Stats(886, null, null).fields(s.statsFields).keys.toList())
        assertNull(Stats.parse("not a data file"))
        assertEquals("1-Jan 1005 63", record("1-Jan 1 1", "1-Jan", stats))
    }

    @Test fun queriesAreEncoded() = assertEquals("a%20b%26%C3%A9", encode("a b&é"))

    private object Decl {
        val bottomNav: List<String> = Regex("\"bottom_nav\"\\s*:\\s*\\[([^\\]]*)]").find(File("../build.json").readText())!!
            .groupValues[1].split(',').map { it.trim().trim('"') }
    }
}
