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

/** The declarations of Buro and LLC: sections, many_rows groups, page files and the ledger blocks they carry. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BuroLlcDeclTest {
    private val sections = BuroLlcTestData.text("build.json").let { JSONObject(it).getJSONObject("ui").getJSONArray("sections") }
        .let { a -> (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.getString("id") } }

    private fun ids(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it).getString("id") }
    private fun groups(s: String) = sections.getValue(s).getJSONArray("groups").let { g ->
        (0 until g.length()).associate { i -> g.getJSONObject(i).getString("id") to g.getJSONObject(i).getJSONArray("pages").let { p -> (0 until p.length()).map { p.getString(it) } } }
    }
    private fun page(s: String, p: String) = JSONArray(BuroLlcTestData.text("data/ui/$s/$p.json"))

    /** #2050 every LEAF page of section [s] at any depth, with its file under data/ui (a container holds no file: ID & DD > DD is one). */
    private fun leaves(s: String): List<Pair<String, String>> {
        fun walk(a: JSONArray, dir: String): List<Pair<String, String>> = (0 until a.length()).map { a.getJSONObject(it) }.flatMap { o ->
            val id = o.getString("id")
            o.optJSONArray("pages")?.let { walk(it, "$dir/$id") } ?: listOf(id to "$dir/$id")
        }
        return walk(sections.getValue(s).getJSONArray("pages"), s)
    }
    private fun file(rel: String) = JSONArray(BuroLlcTestData.text("data/ui/$rel.json"))

    /** #2050 the sections whose ledgers write a store: Buro and LLC, and ID (the Personal DD ledger moved there with ID & DD). */
    private val ledgerSections: Map<String, String> get() =
        mapOf("buro" to LedgerStore.BURO, "llc" to LedgerStore.LLC) + (if ("id" in sections) mapOf("id" to LedgerStore.BURO) else emptyMap())

    @Test fun `the bar is Pers Prof Proj Inventory Buro LLC and House, Work, RoadMap, Duties and the Lnktree section are gone`() {
        val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
        val bar = ui.getJSONArray("bottom_nav").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(listOf("prof", "lnktree", "pers", "inventory", "buro", "llc", "id", "pay", "secrets", "text", "media", "bin", "cfg-android", "cfg-desktop", "cfg-infra", "me-connect", "me-repos", "me-sync"), bar)   // #2050; #2058 Data (Text, Media, Bin)
        assertFalse("#2048 Proj left the bar", "proj" in sections)
        assertEquals(listOf("Prof", "Lnktree", "Pers", "Inventory", "Buro", "LLC", "ID", "Pay", "Secrets", "Text", "Media", "Bin", "Android", "Desktop", "Infra", "Connect", "Repos", "Sync"), bar.map { sections.getValue(it).getString("label") })
        assertFalse("house" in sections); assertFalse("work" in sections); assertFalse("roadmap" in sections); assertFalse("duties" in sections)
        for (gone in listOf("health", "experiences", "socials")) assertFalse("$gone is a section of the layout before #1901", gone in sections)
        assertEquals("lnktree", ui.getString("default_section"))   // #1901 correction: the app opens on the restored Lnktree entry
        assertEquals(listOf("pj-home", "pj-repos", "pj-unix", "pj-cg", "pj-capital", "pj-hardtech", "pj-wiki", "pj-projects", "pj-lecole42"), ids(sections.getValue("lnktree").getJSONArray("pages")).filter { it.startsWith("pj-") })   // #2048 the Proj pages are Lnktree > Projects
        assertEquals(listOf("roadmaps", "backlogs"), ids(sections.getValue("tasks").getJSONArray("pages")))
        assertEquals("tasks", page("tasks", "backlogs").getJSONObject(0).getString("id"))
    }

    @Test fun `#1901 the Socials tabs live on in Prof and Pers on the mysocials pages, and Tasks stays declared off the bar`() {
        val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui")
        val bar = ui.getJSONArray("bottom_nav").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertFalse("tasks" in bar)
        assertEquals("https://diegonmarcos.github.io/mySocials/instagram-diegocnmarcos_.html", page("pers/pers-profiles", "ig0").getJSONObject(0).getString("url"))
        for ((d, p) in listOf("pers/pers-profiles" to "ig0")) assertEquals("web", page(d, p).getJSONObject(0).getString("id"))
        // nothing dropped: Pers keeps Personal, Tasks keeps Tree and Due with their groups (#1937: Prof > More, with Professional, was removed by owner order)
        val profiles = { s: String -> sections.getValue(s).getJSONArray("pages").getJSONObject(if (s == "pers") 1 else 0).getJSONArray("pages") }   // #1999 #2005 personal-hub is page 0, Media is page 1 (#2514 DMs left)
        assertTrue("personal" in ids(profiles("pers")))
        assertEquals(listOf("roadmaps", "backlogs"), ids(sections.getValue("tasks").getJSONArray("pages")))
        assertEquals(setOf("backlogs", "roadmaps"), groups("tasks").keys)
    }

    @Test fun `Buro follows the owner hierarchy ID&DD, Secrets Web, Secrets CLI, Configs, Financial, Portfolio, Events and Docs is gone`() {
        assertEquals("horizontal_two_rows", sections.getValue("buro").getString("nav_mode"))
        assertEquals(mapOf(
            // #2050 ID & DD (as ID), Secrets Web + CLI (as Secrets) and Money (Pay since #2529) moved to their own bar sections on the Vault page
            "financial" to listOf("accounts", "cards", "statements", "ir", "cashflow", "budgeting", "services"),
            "portfolio" to listOf("assets", "liabilities", "nav-value", "performance"),
            "events" to listOf("events-list", "calendar"),
            "repo" to listOf("buro-repo"),   // #2172 the Buro repo viewer
        ), groups("buro"))
        assertFalse("docs" in groups("buro"))
        val flat = ids(sections.getValue("buro").getJSONArray("pages"))
        assertTrue(listOf("assets", "liabilities").all { it in flat })
        assertTrue("services" in flat)
        // #2050 the Vault page: ID, Secrets (the same two rows) and Money, every page id kept
        assertEquals(listOf("id-scroll", "ids", "id-vcards", "due-diligence", "id-tickets", "id-bookings", "id-passes", "id-cal", "id-self", "id-education", "id-professional", "id-health",
            "id-emergency", "id-addresses", "autocomplete", "acct-autocomplete"), ids(sections.getValue("id").getJSONArray("pages")))   // #2536 Docs, Events, Records, Forms
        assertEquals(mapOf("sec-web" to listOf("sec-scroll", "logins", "totp", "passkeys", "sec-recovery"), "sec-cli" to listOf("ssh", "apitokens", "jwt", "certs", "sec-gpg", "sec-sops"),
            // #2091 P6 Cloud Account's vault pages sit beside them
            "sec-fleet" to listOf("acct-providers", "acct-keys", "acct-tokens", "acct-grants", "acct-entries", "acct-import"), "sec-devices" to listOf("sec-wifi", "sec-pins", "sec-auth")), groups("secrets"))
        assertEquals(listOf("pay-scroll", "pay-revolut", "pay-wise", "pay-santander", "paycards", "pay-loyalty", "pay-transfers", "pay-banks", "pay-brokers"), ids(sections.getValue("pay").getJSONArray("pages")))
        // #2050 correction: Buro's Configs row (the declarative files) is bottom-nav page 4, the app's Configs screen is off the bar
        // #2098 Memory added at the end of Configs; every earlier page kept in order
        val decl = sections.getValue("declarative")
        val order = decl.getJSONArray("page_order").let { a -> (0 until a.length()).map { a.getString(it) } }
        assertEquals(order, ids(decl.getJSONArray("pages")))
        assertEquals(listOf("repos", "android", "desktop", "c3", "backup", "fleet-configs", "devices"), order.take(7))
        for (gone in listOf("ids", "paycards", "logins", "certs", "account", "repos", "backup")) assertFalse("$gone left Buro (#2050)", gone in flat)
    }

    @Test fun `the removed Docs route still lands on a kept page`() {
        val (s, p) = LegacyRoutes.resolve("buro", "docs")
        assertEquals("buro", s); assertTrue(p == "assets" || p == "liabilities")
    }

    @Test fun `each Secrets page hosts the secrets fragment bound to the me-secrets pack`() {
        for (p in listOf("logins", "totp", "passkeys", "ssh", "apitokens", "jwt", "certs")) {
            val frag = page("secrets", p).let { st -> (0 until st.length()).map { st.getJSONObject(it) } }
                .single { it.optString("kind") == "fragment" }
            assertEquals("secrets", frag.getString("id"))
            assertEquals("me-secrets", frag.getString("pack"))
            assertTrue("secret_type set", frag.getString("secret_type").isNotBlank())
        }
    }

    @Test fun `LLC follows the hierarchy Employed, Side hustles, Assets and Portfolio, Calendar`() {
        assertEquals("horizontal_two_rows", sections.getValue("llc").getString("nav_mode"))
        assertEquals(mapOf("income" to listOf("employed", "side-hustles"), "manage" to listOf("company-assets", "portfolio"), "calendar" to listOf("llc-calendar")), groups("llc"))
    }

    @Test fun `every page is in exactly one group and has a data file`() {
        for (s in listOf("buro", "llc")) {
            val flat = ids(sections.getValue(s).getJSONArray("pages"))
            val all = groups(s).values.flatten()
            assertEquals("$s: a page is in two groups", all.size, all.toSet().size)
            assertEquals("$s: every page is in a group", flat.toSet(), all.toSet())
            for ((p, rel) in leaves(s)) assertTrue("$s/$p has no file", file(rel).length() > 0)
        }
    }

    @Test fun `no page file is left for the retired sections`() {
        for (rel in listOf("data/ui/work/employed.json", "data/ui/house/manage.json", "data/ui/buro/summary.json", "data/ui/me/tasks.json")) {
            val found = runCatching { BuroLlcTestData.text(rel) }.isSuccess
            assertFalse("$rel is back", found)
        }
    }

    @Test fun `every ledger block names its section's store, typed fields, a known report and no seeded rows`() {
        val known = setOf(LedgerReports.BUDGET_VS_ACTUAL, LedgerReports.ACCOUNTS_VS_CASHFLOW, LedgerReports.PORTFOLIO, LedgerReports.INCOME)
        var ledgers = 0
        for ((s, store) in ledgerSections) for ((p, rel) in leaves(s)) {
            val stack = file(rel)
            for (b in (0 until stack.length()).map { stack.getJSONObject(it) }.filter { it.optString("kind") == "ledger" }) {
                assertEquals("$s/$p store", store, b.getString("store"))
                for (r in (b.optJSONArray("reports") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } }) assertTrue("$s/$p report $r", r in known)
                val defs = b.getJSONArray("ledgers")
                for (i in 0 until defs.length()) {
                    ledgers++
                    val def = LedgerDef.parse(defs.getJSONObject(i))
                    assertTrue("$s/$p ${def.collection} has fields", def.fields.isNotEmpty())
                    assertTrue("$s/$p ${def.collection} first field is required text (the row title)", def.fields.first().let { it.required && it.type == "text" })
                    assertTrue("$s/$p ${def.collection} says what empty means", def.empty.isNotBlank())
                    for (f in def.fields) assertTrue("${f.id} type", f.type in setOf("text", "money", "date", "choice"))
                    assertFalse("seeded rows", defs.getJSONObject(i).has("rows") || defs.getJSONObject(i).has("seed"))
                }
            }
        }
        assertEquals("the declared ledgers: 11 in Buro (#2050: 10, and Personal DD's in ID), 4 in LLC", 15, ledgers)
    }

    @Test fun `the reports read collections the pages really declare`() {
        fun collections(s: String) = leaves(s).flatMap { (_, rel) ->
            file(rel).let { st -> (0 until st.length()).map { st.getJSONObject(it) } }.filter { it.optString("kind") == "ledger" }
                .flatMap { b -> b.getJSONArray("ledgers").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("collection") } } }
        }.toSet()
        assertTrue(collections("buro").containsAll(listOf("budget", "cashflow", "accounts")))
        assertTrue(collections("llc").containsAll(listOf("employment", "side_income", "holdings")))
    }

    @Test fun `the calendar pages host the calendar engine tasks view filtered to their subject, and writing is Cloud Tasks`() {
        for ((s, pg, subject) in listOf(Triple("buro", "calendar", "Buro"), Triple("llc", "llc-calendar", "LLC"))) {
            val b = page(s, pg).getJSONObject(0)
            assertEquals("fragment", b.getString("kind")); assertEquals("tasks", b.getString("id"))
            assertEquals(subject, b.getString("subject")); assertEquals("extapp:cloud-tasks", b.getString("open"))
        }
    }

    @Test fun `the user data stores are declared in fleet-config so the backup carries them`() {
        val stores = JSONObject(BuroLlcTestData.text("../fleet-private-data/fleet-config.json")).getJSONObject("stores")
        for (s in listOf(LedgerStore.BURO, LedgerStore.LLC)) {
            val st = stores.getJSONObject(s)
            assertEquals("config", st.getString("class")); assertEquals("prefs", st.getString("kind"))
            assertTrue("ac_cloud-me" in st.getJSONArray("used_by").let { a -> (0 until a.length()).map { a.getString(it) } })
        }
    }

    @Test fun `the Work history moved into LLC`() {
        val employed = page("llc", "employed"); val side = page("llc", "side-hustles")
        assertEquals("ledger", employed.getJSONObject(0).getString("kind"))
        assertEquals("ledger", side.getJSONObject(0).getString("kind"))
        val cards = { a: JSONArray -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("kind") == "cards" }.sumOf { it.getJSONArray("items").length() } }
        assertTrue("the LinkedIn roles are still there", cards(employed) >= 1)
        assertTrue("the own ventures are still there", cards(side) >= 1)
    }

    @Test fun `Proj is two rows, Lnktree then the areas, and Prof is Profiles then the three company sites`() {
        // #1914 Proj is one row: Home | Unix, CG, Capital, Hardtech, Wiki, Projects, 42; the Lnktree bottom-nav section holds the Lnktree row, first and default
        // #2048 the Proj pages are the Lnktree Projects row, opening on Home
        assertEquals("pj-home", groups("lnktree").getValue("projects").first())
        assertEquals(mapOf("lnktree" to listOf("lt-lnktree-site")), groups("lnktree").filterKeys { it == "lnktree" })
        assertEquals("lt-lnktree-site", ids(sections.getValue("lnktree").getJSONArray("pages")).first())
        assertEquals(mapOf("profiles" to listOf("prof-professional", "prof-linkedin", "prof-portfolio", "prof-developer", "prof-cv"), "companies" to listOf("leafy", "nexus", "stark"), "products" to listOf("terrariumsai", "kombuchaspirits"), "experiences" to listOf("wellness-retreats", "creativelab-sauna"), "ngo" to listOf("education-sustainability"), "contact" to listOf("contact-vcard-professional")), groups("prof"))   // #2022 two rows, direct tabs
        assertEquals(listOf("prof-professional", "prof-linkedin", "prof-portfolio", "prof-developer", "prof-cv", "leafy", "nexus", "stark", "terrariumsai", "kombuchaspirits", "wellness-retreats", "creativelab-sauna", "education-sustainability", "contact-vcard-professional"), ids(sections.getValue("prof").getJSONArray("pages")))   // #2035 + the Contact row pages
    }

    @Test fun `the six embedded sites open by their https URL, each declared in its own page file`() {
        val want = mapOf("prof" to "leafy" to "https://diegonmarcos.github.io/leafy/", "prof" to "nexus" to "https://diegonmarcos.github.io/nexus/",
            "prof" to "stark" to "https://diegonmarcos.github.io/stark/", "pers" to "astro" to "https://diegonmarcos.github.io/myAstro/", "pers" to "prakriti" to "https://diegonmarcos.github.io/pakriti/",
            "pers/pers-profiles" to "personal" to "https://diegonmarcos.github.io/mySocials/", "lnktree" to "lt-lnktree-site" to "https://linktree.diegonmarcos.com/")
        for (entry in want) {
            val (loc, url) = entry.key to entry.value
            val b = page(loc.first, loc.second).getJSONObject(0)
            assertEquals("fragment", b.getString("kind")); assertEquals("web", b.getString("id")); assertEquals(url, b.getString("url"))
        }
    }

    @Test fun `the Achieves store experiences_user is a declared config store, so the backup carries every tab`() {
        val fc = JSONObject(BuroLlcTestData.text("../fleet-private-data/fleet-config.json"))
        assertEquals("config", fc.getJSONObject("stores").getJSONObject(LedgerStore.EXP).getString("class"))
    }
}
