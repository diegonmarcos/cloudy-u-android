package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #1901 Health became Pers, Experiences became Prof, Socials became Proj and the Lnktree section was spread over them. Three tests on the
 * BAKED tree (what the app reads): the navigation tree (labels, order, defaults), the rename map (every id of the old tree still lands on
 * a page, so deep links and the SuperApp Me row resolve) and the embedded URLs (each tile opens its own site, declared in its page file).
 * The field parity against the baseline tree is test/test-nav-reorg.sh (mutation-proven).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavReorgTest {
    init { BuroLlcTestData.installRenamed() }
    private fun arr(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
    private val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
    private val baseline = JSONObject(BuroLlcTestData.text("test/fixtures/nav-baseline-1901.json"))
    private fun ids(pages: List<Page>) = pages.map { it.id }
    private fun leafOf(section: String, page: String?) = Sections.byId(section)!!.page(page)?.leaf()?.id

    // ---- the navigation tree

    @Test fun `the bar is Pers Prof Proj Lnktree Inventory Buro LLC and the app opens on Lnktree`() {
        assertEquals(listOf("Prof", "Lnktree", "Pers", "Inventory", "Buro", "LLC", "ID", "Pay", "Secrets", "Text", "Media", "Bin", "Android", "Desktop", "Infra", "Connect", "Repos", "Sync"), Sections.bottom().map { it.label })   // #2050; #2058
        assertEquals(listOf("prof", "lnktree", "pers", "inventory", "buro", "llc", "id", "pay", "secrets", "text", "media", "bin", "cfg-android", "cfg-desktop", "cfg-infra", "me-connect", "me-repos", "me-sync"), Sections.bottom().map { it.id })
        assertEquals("lnktree", Sections.default()?.id)
        // #1901 correction: the Lnktree bottom-nav entry is not removed; #2048 it is the site, the nine former Proj pages and the six area trees
        assertEquals(16, Sections.byId("lnktree")!!.pages.size)
        assertNull("#2048 Proj left the bar, it is no section", Sections.byId("proj"))
        assertEquals("lt-lnktree-site", leafOf("lnktree", null))
        for (gone in listOf("health", "experiences", "socials")) assertEquals("$gone moved, it is no section", null, Sections.byId(gone))
    }

    @Test fun `Pers is the rows Profiles, Socials, Scanners, Achieves, Trackers, Refs and Connect, with Health holding the whole former Health section`() {
        val pers = Sections.byId("pers")!!
        // #1976 one flat strip of pages, drawn as the two declared rows (nav_mode horizontal_two_rows, groups)
        assertEquals(listOf("Personal", "Personal Cards", "MySocials", "Story", "ig0", "ig1", "ig2", "face0", "Pinterest", "YouTube", "Tidal", "LinkedIn", "Orkut", "ICQ", "DMs", "Social", "BioMed", "Prakriti", "Astro", "Heritage", "Geo", "Endurance", "Personal Growth", "Community", "By 30", "By 40", "By 50", "Nav", "Health", "Money", "Media", "Shelf", "Vinyl", "Bar", "Menu", "Theater", "Articles", "VCard Personal", "EU Spain ID", "Brasil ID")   /* #2048 the Connect pages */, pers.pages.map { it.label })
        assertEquals(listOf(listOf("Profiles", "personal-hub", "pers-cards"), listOf("Socials", "personal", "story", "ig0", "ig1", "ig2", "face0", "pinterest", "youtube", "tidal", "linkedin", "orkut", "icq", "dms", "social"), listOf("Scanners", "biomed", "prakriti", "astro", "heritage"), listOf("Achieves", "geo", "endurance", "growth", "community", "by30", "by40", "by50"), listOf("Trackers", "trk-nav", "trk-health", "trk-money", "trk-media"), listOf("Refs", "shelf", "vinyl", "bar", "menu", "theater", "articles"), listOf("Connect", "pers-vcard-personal", "pers-id-es", "pers-id-br")),   // #2022 DMs moved to the Connect row; #2048 VCard Personal | DMs | Websites | QR Codes
            pers.nav.rowGroups().map { g -> listOf(g.label) + g.pages.map { it.id } })
        // #2538 Media is dissolved: its pages are pages of the Socials row, each still a leaf, MySocials (the home of the others) first
        assertTrue("the dissolved Media container is still a page", pers.path("pers-profiles").isEmpty())
        assertTrue(pers.nav.rowGroups()[1].pages.all { it.pages.isEmpty() })
        for (p in ids(pers.nav.rowGroups()[1].pages).dropLast(1)) assertEquals("pers" to p, LegacyRoutes.resolve("pers", "pers-profiles/$p"))
        // #2013 Refs is the third row (after Achieves): the five moved Media pages + Articles; Media lists none of the five; the old Media paths resolve through ui.renamed
        val refs = listOf("shelf", "vinyl", "bar", "menu", "theater", "articles")
        assertEquals(refs, pers.nav.rowGroups()[5].pages.map { it.id })
        assertTrue(pers.nav.rowGroups()[1].pages.none { it.id in refs })
        for (r in refs) assertEquals(listOf(r), pers.path(r).map { it.id })
        for (r in refs.dropLast(1)) assertEquals("pers" to r, LegacyRoutes.resolve("pers", "pers-profiles/$r"))
        // #2403 the Trackers row is the four pages themselves; Health is ONE page whose sections are the section's details
        assertEquals(listOf("trk-nav", "trk-health", "trk-money", "trk-media"), pers.nav.rowGroups()[4].pages.map { it.id })
        assertTrue(pers.nav.rowGroups()[4].pages.all { it.pages.isEmpty() })
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val health = Sections.details(app, "pers").filter { it.tab == "trk-health" }
        assertEquals(listOf("tracked", "activities", "bodycomp", "hr", "sleep"), health.filter { it.group == "Trackers" }.map { it.id })
        assertEquals(14, health.count { it.group == "Plan" })
        assertEquals(listOf("gym", "health-profile"), health.filter { it.group == "Performance" }.map { it.id })   // #2471 Record is now Performance
        assertEquals(listOf("geo"), pers.path("geo").map { it.id })
        assertEquals(listOf("ig0"), pers.path("ig0").map { it.id })
        // each container opens its first leaf; Pers opens on DMs (#1999, first of the Profiles row), Health on Tracked
        assertEquals("personal-hub", leafOf("pers", null))
        assertEquals("trk-health", leafOf("pers", "trk-health"))
        assertEquals("pers" to "trk-health", LegacyRoutes.resolve("pers", "health")); assertEquals("pers" to "trk-nav", LegacyRoutes.resolve("pers", "geo-timeline"))
        // the retired container ids resolve through ui.renamed
        assertEquals("pers" to "personal", LegacyRoutes.resolve("pers", "pers-profiles"))   // the SuperApp Me-Pers tile target forwards to MySocials
        assertEquals("pers" to "ig0", LegacyRoutes.resolve("pers", "pers-instagram")); assertEquals("pers" to "face0", LegacyRoutes.resolve("pers", "pers-social"))
        assertEquals("pers" to "geo", LegacyRoutes.resolve("pers", "achieves"))
    }

    @Test fun `Prof is Profiles then Leaf y Nexus z Stark x and Proj is Lnktree then the areas, Lnktree first and default`() {
        val prof = Sections.byId("prof")!!
        assertEquals(listOf("Professional", "LinkedIn", "Portfolio", "Developer", "CV", "Leaf.y", "Nexus.z", "Stark.x", "TerrariumSai", "KOMbucha&Spirits", "Wellness&Retreats", "CreativeLab&Sauna", "Education & Sustainability", "VCard Professional"), prof.pages.map { it.label })   // #2022 the Profiles container is surfaced as direct tabs   // #1937 More (and Professional, Work, Study) removed by owner order
        assertEquals(listOf("prof-professional", "prof-linkedin", "prof-portfolio", "prof-developer", "prof-cv") + listOf("leafy", "nexus", "stark", "terrariumsai", "kombuchaspirits", "wellness-retreats", "creativelab-sauna", "education-sustainability") + listOf("contact-vcard-professional"), ids(prof.pages))
        assertEquals(listOf(listOf("Profiles") + listOf("prof-professional", "prof-linkedin", "prof-portfolio", "prof-developer", "prof-cv"), listOf("Designers", "leafy", "nexus", "stark"), listOf("Products", "terrariumsai", "kombuchaspirits"), listOf("Experiences", "wellness-retreats", "creativelab-sauna"), listOf("NGO", "education-sustainability"), listOf("Contact", "contact-vcard-professional")), prof.nav.rowGroups().map { g -> listOf(g.label) + g.pages.map { it.id } })   // #2022
        assertEquals("prof-web still resolves (old container route)", "prof" to "prof-professional", LegacyRoutes.resolve("prof", "prof-web"))
        for (gone in listOf("prof-profiles", "professional", "work", "study", "cv", "roadmap")) assertTrue("$gone is removed", prof.path(gone).isEmpty())
        assertEquals("prof-professional", leafOf("prof", null))   // #1948 Prof opens on Profiles > Professional
        // #2048 the Proj pages are Lnktree > Projects (same pages, same order, same subpages); page:proj/<id> resolves there
        val proj = Sections.byId("lnktree")!!.pages.filter { it.id.startsWith("pj-") }
        assertEquals(listOf("pj-home", "pj-repos", "pj-unix", "pj-cg", "pj-capital", "pj-hardtech", "pj-wiki", "pj-projects", "pj-lecole42"), ids(proj))
        assertEquals(listOf("Home", "Repos", "Unix", "CG", "Capital", "Hardtech", "Wiki", "Projects", "42"), proj.map { Regex("^[^\\p{L}\\p{N}]+ ").replace(it.label, "") })   // #1918 each label carries its Linktree emoji
        assertEquals("page:proj opens Lnktree", "lnktree" to null, LegacyRoutes.resolve("proj", null))
        assertEquals("the Projects row opens on its Home grid", "pj-home", leafOf("lnktree", "pj-home"))
        assertEquals("the Lnktree bottom-nav entry opens on the Lnktree site", "lt-lnktree-site", leafOf("lnktree", null))
        // the groups are the declared rows: Prof is `Profiles | Leaf.y, Nexus.z, Stark.x`, Proj is `Lnktree` over the areas
        fun groups(s: String) = arr(ui.getJSONArray("sections")).first { it.getString("id") == s }.getJSONArray("groups").let { g -> arr(g).associate { it.getString("id") to (0 until it.getJSONArray("pages").length()).map { i -> it.getJSONArray("pages").getString(i) } } }
        assertEquals(mapOf("profiles" to listOf("prof-professional", "prof-linkedin", "prof-portfolio", "prof-developer", "prof-cv"), "companies" to listOf("leafy", "nexus", "stark"), "products" to listOf("terrariumsai", "kombuchaspirits"), "experiences" to listOf("wellness-retreats", "creativelab-sauna"), "ngo" to listOf("education-sustainability"), "contact" to listOf("contact-vcard-professional")), groups("prof"))   // #2035 the Contact row after LLCs
        // #2048 owner order: Lnktree is the rows Lnktree (the site) and Projects (the former Proj pages, then the six registry area trees)
        assertEquals(listOf("lnktree", "projects"), groups("lnktree").keys.toList())
        val areas = listOf("lt-area-unix", "lt-area-cg", "lt-area-capital", "lt-area-hardtech", "lt-area-lecole42", "lt-area-front")
        assertEquals(ids(proj) + areas, groups("lnktree").getValue("projects"))
        assertEquals(listOf("Lnktree", "Projects"), Sections.byId("lnktree")!!.nav.rowGroups().map { it.label })
        assertEquals("the flat strip follows the rows", areas, ids(Sections.byId("lnktree")!!.pages).takeLast(6))
        assertEquals(listOf("lt-lnktree-site"), groups("lnktree").getValue("lnktree"))
    }

    // ---- the rename map

    @Test fun `every page of the old tree still resolves to a page of the new one`() {
        val pages = baseline.getJSONObject("pages")
        var moved = 0
        for (key in pages.keys()) {
            val old = key.substringBefore('/'); val page = key.substringAfter('/')
            val (s, p) = LegacyRoutes.resolve(old, page)
            val section = Sections.byId(s)
            assertNotNull("$key -> $s/$p: the section is gone", section)
            if (Sections.byId(old) == null) moved++
            // #2403 a former subpage is a detail of its tab's page
            assertTrue("$key -> $s/$p: the page is gone", p == null || section!!.path(p).isNotEmpty() || Sections.detail(org.robolectric.RuntimeEnvironment.getApplication(), s, p) != null)
        }
        assertEquals("the baseline holds the 19 + 12 + 2 pages of the three moved sections", 33, moved)
        for (old in listOf("health", "experiences", "socials", "lnktree", "me", "study", "achieves")) {
            val (s, _) = LegacyRoutes.resolve(old, null)
            assertNotNull("$old -> $s: the section is gone", Sections.byId(s))
        }
    }

    @Test fun `deep links of the old ids land where the content went, the SuperApp Me row among them`() {
        val want = mapOf(
            ("health" to "home") to ("pers" to "home"), ("health" to "tracked") to ("pers" to "tracked"), ("health" to "workout") to ("pers" to "workout"),
            ("health" to null) to ("pers" to null),
            ("experiences" to "work") to ("prof" to "prof-professional"), ("experiences" to "cv") to ("prof" to "prof-professional"), ("prof" to "prof-profiles") to ("prof" to "prof-professional"), ("prof" to "study") to ("prof" to "prof-professional"), ("experiences" to "achieves") to ("pers" to "geo"),
            ("experiences" to "geo") to ("pers" to "geo"), ("experiences" to "by50") to ("pers" to "by50"),
            ("socials" to "socials-professional") to ("prof" to "prof-professional"), ("socials" to "socials-personal") to ("pers" to "ig0"), ("pers" to "instagram") to ("pers" to "ig0"), ("pers" to "social") to ("pers" to "social"),
            // #2048 the pages of the removed Lnktree rows land in their own section; the Proj pages in Lnktree > Projects
            ("lnktree" to "professional") to ("prof" to "prof-linkedin"), ("lnktree" to "personal") to ("pers" to "ig0"),
            ("lnktree" to "leafy") to ("prof" to "leafy"), ("lnktree" to "dd") to ("id" to "due-diligence"), ("pers" to "dd") to ("id" to "due-diligence"),
            // #2050 the Buro pages that moved to the Vault sections ID, Secrets and Money (the SuperApp and older links name buro/<id>)
            ("buro" to "ids") to ("id" to "ids"), ("buro" to "personal-dd") to ("id" to "personal-dd"), ("buro" to "summary") to ("id" to "ids"), ("buro" to "dd") to ("id" to "personal-dd"),
            ("buro" to "totp") to ("secrets" to "totp"), ("buro" to "certs") to ("secrets" to "certs"), ("buro" to "paycards") to ("pay" to "paycards"), ("money" to "paycards") to ("pay" to "paycards"), ("money" to null) to ("pay" to null), ("id" to "acct-cards") to ("pay" to "paycards"), ("pay" to "acct-cards") to ("pay" to "paycards"), ("buro" to "repos") to ("declarative" to "repos"), ("buro" to "backup") to ("declarative" to "backup"), ("buro" to "account") to ("id" to "ids"), ("lnktree" to "health") to ("pers" to "health-profile"),
            ("lnktree" to "lt-professional") to ("prof" to "prof-linkedin"), ("lnktree" to "lt-astro") to ("pers" to "astro"), ("lnktree" to "lt-social") to ("pers" to "social"),
            ("lnktree" to "lt-vcard-professional") to ("prof" to "contact-vcard-professional"), ("lnktree" to "lt-vcard-personal") to ("pers" to "pers-vcard-personal"), ("lnktree" to "lt-qrcode") to ("pers" to "pers-vcard-personal"), ("lnktree" to "qrcode") to ("pers" to "pers-vcard-personal"),
            ("pers" to "dms-top") to ("pers" to "pers-vcard-personal"), ("pers" to "pers-websites") to ("pers" to "pers-vcard-personal"), ("pers" to "pers-qrcode") to ("pers" to "pers-vcard-personal"), ("prof" to "contact-websites") to ("prof" to "contact-vcard-professional"),
            ("proj" to "pj-home") to ("lnktree" to "pj-home"), ("proj" to "pj-cg-omniverse") to ("lnktree" to "pj-cg-omniverse"),
            ("lnktree" to "lnktree-site") to ("lnktree" to "lt-lnktree-site"), ("proj" to "lnktree-site") to ("lnktree" to "lt-lnktree-site"), ("proj" to "area-unix") to ("lnktree" to "pj-unix"), ("proj" to "area-front") to ("lnktree" to "pj-projects"), ("lnktree" to "area-unix") to ("lnktree" to "lt-area-unix"),
            ("lnktree" to null) to ("lnktree" to null), ("socials" to null) to ("lnktree" to null), ("proj" to null) to ("lnktree" to null),
            // ids of the layouts before the previous one chain through both tables
            ("me" to "leafy") to ("prof" to "leafy"), ("me" to "lnktree") to ("lnktree" to "lt-lnktree-site"), ("study" to "cv") to ("prof" to "prof-professional"),
            ("achieves" to "personal") to ("pers" to "growth"),
        )
        for ((old, to) in want) assertEquals("${old.first}/${old.second}", to, LegacyRoutes.resolve(old.first, old.second))
        // the live ids pass through untouched
        for (live in listOf("pers" to "geo", "prof" to "prof-professional", "lnktree" to "pj-home", "buro" to "accounts", "declarative" to "repos", "id" to "ids", "secrets" to "totp", "pay" to "paycards", "tasks" to "backlogs")) assertEquals(live, LegacyRoutes.resolve(live.first, live.second))
    }

    @Test fun `ui renamed names only pages and sections of the live tree and the asset the app reads is build json's`() {
        val ren = ui.getJSONObject("renamed")
        // app/build.gradle writes build.json::ui.renamed to the renamed.json asset; LegacyRoutes.load reads it at start-up
        val baked = LegacyRoutes.Renamed.fromAsset(org.robolectric.RuntimeEnvironment.getApplication())
        assertEquals(BuroLlcTestData.renamed(), baked)
        assertEquals(ren.getJSONObject("pages").length(), baked.pages.size)
        assertEquals(ren.getJSONObject("sections").length(), baked.sections.size)
        for ((old, to) in baked.pages) {
            assertTrue("a renamed page is no live page: $old", Sections.byId(old.substringBefore('/'))?.path(old.substringAfter('/')).isNullOrEmpty())
            // #2153 a target may also be a detail view of its section (Profile's views are opened from a row, they are not tabs)
            assertTrue("$old -> $to", Sections.byId(to.substringBefore('/'))?.path(to.substringAfter('/'))?.isNotEmpty() == true ||
                Sections.detail(org.robolectric.RuntimeEnvironment.getApplication(), to.substringBefore('/'), to.substringAfter('/')) != null)
        }
        for ((old, to) in baked.sections) { assertEquals("$old is a live section", null, Sections.byId(old)); assertNotNull(to, Sections.byId(to)) }
        assertFalse(LegacyRoutes.Renamed.EMPTY == baked)
        LegacyRoutes.install(baked)   // the same table drives the app: every old id still resolves with it
        assertEquals("pers" to "home", LegacyRoutes.resolve("health", "home"))
    }

    // ---- the embedded URLs

    @Test fun `each tile opens its own site and the URL is declared data in its page file`() {
        val want = listOf(
            Triple("prof", "leafy", "https://diegonmarcos.github.io/leafy/"), Triple("prof", "nexus", "https://diegonmarcos.github.io/nexus/"),
            Triple("prof", "stark", "https://diegonmarcos.github.io/stark/"), Triple("prof", "terrariumsai", "https://diegonmarcos.github.io/terrariumsai/"), Triple("prof", "kombuchaspirits", "https://diegonmarcos.github.io/kombuchaspirits/"), Triple("prof", "wellness-retreats", "https://diegonmarcos.github.io/wellness-retreats/"), Triple("prof", "creativelab-sauna", "https://diegonmarcos.github.io/creativelab-sauna/"), Triple("prof", "education-sustainability", "https://diegonmarcos.github.io/education-sustainability/"),
            Triple("pers", "personal", "https://diegonmarcos.github.io/mySocials/"), Triple("pers", "ig0", "https://diegonmarcos.github.io/mySocials/instagram-diegocnmarcos_.html"),
            Triple("pers", "astro", "https://diegonmarcos.github.io/myAstro/"), Triple("pers", "prakriti", "https://diegonmarcos.github.io/pakriti/"), Triple("lnktree", "lt-lnktree-site", "https://linktree.diegonmarcos.com/"),
        )
        for ((section, page, url) in want) {
            val chain = Sections.byId(section)!!.path(page).map { it.id }
            assertTrue("$section/$page is not declared", chain.isNotEmpty())
            val stack = JSONArray(BuroLlcTestData.text("data/ui/$section/${chain.joinToString("/")}.json"))
            assertEquals(1, stack.length())
            val b = stack.getJSONObject(0)
            assertEquals("fragment", b.getString("kind")); assertEquals("web", b.getString("id")); assertEquals("$section/$page", url, b.getString("url"))
        }
        // the https sites are exactly the pages the cache holds (prefetch and the stale-while-revalidate disk cache)
        val cfg = LnktreeCacheConfig.parse(ui.getJSONObject("lnktree_cache"))
        val cached = want.mapNotNull { (s, p, _) ->
            val chain = Sections.byId(s)!!.path(p).map { it.id }
            LnktreePages.fromStack(p, JSONArray(BuroLlcTestData.text("data/ui/$s/${chain.joinToString("/")}.json")), cfg)
        }
        assertEquals(setOf("leafy", "nexus", "stark", "terrariumsai", "kombuchaspirits", "wellness-retreats", "creativelab-sauna", "education-sustainability", "personal", "ig0", "astro", "prakriti", "lt-lnktree-site"), cached.map { it.id }.toSet())
        assertTrue(cfg.cachedSections().containsAll(listOf("pers", "prof", "lnktree")))   // #1951 every section with https pages is cached
    }
}
