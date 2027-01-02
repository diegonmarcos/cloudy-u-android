package com.diegonmarcos.cloudme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2020 the CloudMeNav bridge: only our own declared sites may ask, and only for a `page:<section>/<page>` the declared nav holds. Robolectric only for org.json (the declaration is read from build.json). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WebNav2020Test {
    private val nav = setOf("pers/health", "pers/dd", "pers/by30", "pers/personal-hub")
    private val exists = { s: String, p: String -> "$s/$p" in nav }
    private val sites = listOf("https://site.example/mySocials/", "https://tree.example/")

    @org.junit.Before fun `no renames left over from another test`() = LegacyRoutes.install(LegacyRoutes.Renamed.EMPTY)

    @Test fun `the declared site origins may ask`() {
        assertTrue(WebNav.allowedOrigin("https://site.example/mySocials/portfolio.html?embed=1", sites))
        assertTrue(WebNav.allowedOrigin("https://tree.example/vcard-personal.html", sites))
    }

    @Test fun `a foreign origin, a look-alike host, plain http and a non-URL may not`() {
        for (u in listOf("https://example.com/mySocials/portfolio.html", "https://site.example.evil.example/mySocials/x", "https://evil.example/?u=https://site.example/mySocials/",
            "https://site.example@evil.example/mySocials/x", "http://site.example/mySocials/portfolio.html", "https://site.example/otherSite/page.html", "https://site.example/mySocialsEvil/x",
            "https://tree.example.evil.example/", "javascript:alert(1)", "about:blank", "", "not a url")) assertFalse(u, WebNav.allowedOrigin(u, sites))
        assertFalse(WebNav.allowedOrigin(null, sites))
    }

    @Test fun `no declared site means no page may ask, and a prefix that is not an https folder is ignored`() {
        assertFalse(WebNav.allowedOrigin("https://site.example/mySocials/portfolio.html", emptyList()))
        for (p in listOf("https://site.example", "http://site.example/mySocials/", "https:/", "", "site.example/")) assertFalse(p, WebNav.allowedOrigin("https://site.example/mySocials/portfolio.html", listOf(p)))
    }

    @Test fun `the declared embed sites of the app allow the portfolio page`() {
        // the real declaration: build.json::ui.lnktree_cache.embed_query (read like LnktreeCacheDeclTest reads it)
        val ui = org.json.JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
        val own = EmbedUrl.parse(ui.getJSONObject("lnktree_cache").optJSONObject("embed_query")).map { it.prefix }
        val hub = org.json.JSONArray(BuroLlcTestData.text("data/ui/pers/personal-hub.json")).getJSONObject(0).getString("url")
        assertTrue(hub, WebNav.allowedOrigin(hub, own))
        assertTrue(WebNav.allowedOrigin(EmbedUrl.apply(hub, EmbedUrl.parse(ui.getJSONObject("lnktree_cache").optJSONObject("embed_query"))), own))
        assertFalse(WebNav.allowedOrigin("https://www.instagram.com/x", own))
    }

    @Test fun `a declared page target is forwarded as it is`() {
        assertEquals("page:pers/health", WebNav.resolve("page:pers/health", exists))
        assertEquals("page:pers/by30", WebNav.resolve("page:pers/by30", exists))
    }

    @Test fun `a target that moved is forwarded to where it is now`() {
        LegacyRoutes.install(LegacyRoutes.Renamed(emptyMap(), mapOf("pers/pers-profiles" to "pers/health")))
        try { assertEquals("page:pers/health", WebNav.resolve("page:pers/pers-profiles", exists)) } finally { LegacyRoutes.install(LegacyRoutes.Renamed.EMPTY) }
    }

    @Test fun `a target the declared nav does not hold is dropped`() {
        assertNull(WebNav.resolve("page:pers/nope", exists))
        assertNull(WebNav.resolve("page:buro/health", exists))
    }

    @Test fun `anything that is not page section slash page is dropped and never reaches the nav lookup`() {
        var asked = 0
        val spy = { _: String, _: String -> asked++; true }
        for (t in listOf("extapp:terminal", "section:pers", "https://example.com", "http://example.com", "page:pers", "page:pers/", "page:/health", "page:pers/health/extra",
            "page:pers/health?x=1", " page:pers/health", "PAGE:pers/health", "page:pers/../buro", "intent://x", "")) assertNull(t, WebNav.resolve(t, spy))
        assertNull(WebNav.resolve(null, spy))
        assertEquals(0, asked)
    }
}
