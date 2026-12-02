package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2023 the embed convention is declared once (build.json::ui.lnktree_cache.embed_query) and applied in one place (EmbedUrl.apply): every mySocials page the app
 * shows is loaded, and cached, with embed=1; the Refs pages resolve to their own page file and URL; a kept WebView that comes back empty is loaded again.
 * test/test-refs-2023.sh holds the same declaration checks with their mutations.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmbedUrl2023Test {
    private val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
    private val cfg = LnktreeCacheConfig.parse(ui.getJSONObject("lnktree_cache"))
    private val my = "https://diegonmarcos.github.io/mySocials/"

    @Test fun `the rule is parsed from the declaration`() {
        assertEquals(listOf(EmbedUrl.Rule(my, "embed", "1")), cfg.embedQuery)
        assertTrue(LnktreeCacheConfig.parse(JSONObject("""{"enabled":true}""")).embedQuery.isEmpty())
        // a rule that could not apply to an https page, or names no parameter, is dropped
        assertTrue(EmbedUrl.parse(JSONObject("""{"rules":[{"prefix":"mysocials/","param":"embed","value":"1"},{"prefix":"https://x/","param":"","value":"1"}]}""")).isEmpty())
    }

    @Test fun `apply adds the parameter once, after an existing query and before a fragment, and leaves every other URL alone`() {
        val r = cfg.embedQuery
        assertEquals(my + "menu.html?embed=1", EmbedUrl.apply(my + "menu.html", r))
        assertEquals(my + "?embed=1", EmbedUrl.apply(my, r))
        assertEquals(my + "dms.html?nav=profiles&embed=1", EmbedUrl.apply(my + "dms.html?nav=profiles", r))
        assertEquals(my + "shelf.html?embed=1#top", EmbedUrl.apply(my + "shelf.html#top", r))
        assertEquals(my + "a.html?x=1&embed=1#f", EmbedUrl.apply(my + "a.html?x=1#f", r))
        // already there, whatever its value: not added twice
        for (u in listOf(my + "menu.html?embed=1", my + "menu.html?a=b&embed=0", my + "menu.html?embed")) assertEquals(u, EmbedUrl.apply(u, r))
        assertEquals(my + "a.html?embedded=1&embed=1", EmbedUrl.apply(my + "a.html?embedded=1", r))   // another parameter that only starts alike
        // other sites and the bundled pages keep their URL
        for (u in listOf("https://linktree.diegonmarcos.com/vcard-personal.html", "https://diegonmarcos.github.io/leafy/", "https://github.com/diegonmarcos", "mysocials/linkedin.html", ""))
            assertEquals(u, EmbedUrl.apply(u, r))
        assertEquals(my + "menu.html", EmbedUrl.apply(my + "menu.html", emptyList()))
    }

    @Test fun `every declared mySocials page is loaded and cached with embed=1`() {
        val urls = ArrayList<String>()
        fun walk(section: String, pages: JSONArray, chain: List<String>) {
            for (i in 0 until pages.length()) {
                val p = pages.getJSONObject(i); val c = chain + p.getString("id")
                val kids = p.optJSONArray("pages")
                if (kids != null && kids.length() > 0) { walk(section, kids, c); continue }
                val stack = runCatching { JSONArray(BuroLlcTestData.text("data/ui/$section/${c.joinToString("/")}.json")) }.getOrNull() ?: continue
                val declared = stack.optJSONObject(0)?.optString("url").orEmpty()
                if (!declared.startsWith(my)) continue
                val page = LnktreePages.fromStack(p.getString("id"), stack, cfg)
                assertTrue("$section/${c.joinToString("/")} is not a cached web page", page != null)
                assertEquals(EmbedUrl.apply(declared, cfg.embedQuery), page!!.url)
                assertTrue("${page.url} lacks embed=1", Regex("[?&]embed=1(&|#|$)").containsMatchIn(page.url))
                urls += page.url
            }
        }
        val sections = ui.getJSONArray("sections")
        for (i in 0 until sections.length()) sections.getJSONObject(i).let { s -> s.optJSONArray("pages")?.let { walk(s.getString("id"), it, emptyList()) } }
        assertTrue("only ${urls.size} mySocials pages found", urls.size >= 20)
    }

    @Test fun `the six Refs pages resolve to their own page file and their own mySocials page`() {
        val want = linkedMapOf("shelf" to "shelf.html", "vinyl" to "vinyl.html", "bar" to "bar-cellar.html", "menu" to "menu.html", "theater" to "theater.html", "articles" to "articles.html")
        val pers = Sections.byId("pers")!!
        assertEquals(want.keys.toList(), pers.nav.rowGroups().first { it.label == "Refs" }.pages.map { it.id })
        for ((id, file) in want) {
            assertEquals("$id is a top-level page of Pers", listOf(id), pers.path(id).map { it.id })   // Sections.stack reads data/ui/pers/<id>.json
            val page = LnktreePages.fromStack(id, JSONArray(BuroLlcTestData.text("data/ui/pers/$id.json")), cfg)
            assertEquals(id, "$my$file?embed=1", page?.url)
            assertTrue("$id is not in a cached section", "pers" in cfg.cachedSections() && cfg.caches(id))
        }
    }

    @Test fun `a kept WebView is reloaded only when it settled on an empty document`() {
        assertTrue(WebLoadState.keptNeedsReload(100, "0"))
        assertTrue(WebLoadState.keptNeedsReload(100, "null"))
        assertTrue(WebLoadState.keptNeedsReload(100, null))
        assertFalse("a page with content stays as it was left", WebLoadState.keptNeedsReload(100, "1401"))
        assertFalse("a page still loading is left alone", WebLoadState.keptNeedsReload(40, "0"))
    }
}
