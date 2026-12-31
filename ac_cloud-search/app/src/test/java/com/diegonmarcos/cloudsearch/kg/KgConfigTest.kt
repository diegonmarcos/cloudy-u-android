package com.diegonmarcos.cloudsearch.kg

import com.diegonmarcos.cloudsearch.kg.Data.arr
import com.diegonmarcos.cloudsearch.core.SearchConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The kg dataset (data/fleet/app/com.diegonmarcos.cloudkgstore/kg.json, served at runtime, #1547) held to build.json::ui, to Cloud Search's declaration and to the fleet declaration, each both ways. */
class KgConfigTest {
    private val kg = KgConfig.parse(Data.kgText)
    private val ui = Data.buildJson.getJSONObject("ui")

    private fun section(id: String): JSONObject = ui.arr("sections") { it }.first { it.getString("id") == id }
    private fun pageIds(id: String): List<String> = section(id).arr("pages") { it.getString("id") }

    /** #1640 rule 16: the reshape renamed web to API and took Phone off the nav; every page, label and icon of the previous nav is still declared. */
    @Test fun noFieldOfThePreviousNavIsLost() {
        assertEquals(listOf("News", "Media", "Shopping", "Real Estate", "Jobs", "Business"), section("api").arr("pages") { it.getString("label") })
        assertEquals(listOf("web_news", "web_media", "web_shopping", "web_realestate", "web_jobs", "web_business"), pageIds("api"))
        assertEquals(listOf("public"), listOf(section("api").getString("icon")))
        assertEquals(listOf("phone_apps"), pageIds("phone"))
        assertEquals("smartphone", section("phone").getString("icon"))
        assertEquals("cloud", section("cloud").getString("id"))
        assertEquals(13, pageIds("cloud").size)
    }

    @Test fun meDeclaresTheRepoToCloneAtRuntime() {
        val me = MeRepo.parse(ui.getJSONObject("me").toString())
        assertTrue(me.owner.isNotBlank() && me.repo.isNotBlank())
        assertFalse("no credential in the declaration", ui.getJSONObject("me").has("token"))
    }

    /** #1656 Me sources from the library repo cloned at runtime (diegonmarcos/Projects-Library-KG, #1867; GitHub redirects its former name lib-chronos), never from baked stub collections. */
    @Test fun meSourcesFromTheLibraryRepoNotBakedCollections() {
        val me = MeRepo.parse(ui.getJSONObject("me").toString())
        assertEquals("the live library repo (#1867 Projects-Library-KG)", "Projects-Library-KG", me.repo)
        assertEquals("diegonmarcos", me.owner)
        val cwd = java.io.File(System.getProperty("user.dir"))
        val main = java.io.File(if (java.io.File(cwd, "src/main").isDirectory) cwd else java.io.File(cwd, "app"), "src/main")
        val baked = main.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "json", "html", "xml") }
            .filter { f -> listOf("Science & Math", "Tech & Dev", "Saved collections").any { f.readText().contains(it) } }.map { it.name }.toList()
        assertTrue("no collection data is baked into the APK: $baked", baked.isEmpty())
    }

    @Test fun everyDataPageIsDeclaredByTheNavAndEveryDeclaredPageHasItsData() {
        val navPages = listOf("cloud", "phone", "api").flatMap { pageIds(it) }.toSet() - setOf(KgPages.ASK, KgPages.MODELS, KgPages.BACKEND)
        assertEquals("kg.json::pages and build.json::ui (cloud, phone, api) name the same pages", navPages, kg.pages.keys)
    }

    @Test fun cloudIsTwoRowsOfTwoGroups() {
        val cloud = section("cloud")
        assertEquals("horizontal_two_rows", cloud.getString("nav_mode"))
        val groups = cloud.arr("groups") { it }
        assertEquals(listOf("Application", "Repo", "Assistant"), groups.map { it.getString("label") })
        val pages = cloud.arr("pages") { it.getString("id") to it.getString("label") }.toMap()
        fun labels(g: JSONObject) = g.getJSONArray("pages").let { a -> (0 until a.length()).map { pages.getValue(a.getString(it)) } }
        assertEquals(listOf("Binary", "Web/Debug", "MCP", "API Data", "API Debug"), labels(groups[0]))
        assertEquals(listOf("Code", "CGC", "MCP", "API Semantic", "API GraphRAG"), labels(groups[1]))
        assertEquals(listOf("Ask", "Models", "Backend"), labels(groups[2]))
        assertEquals(pages.keys, groups.flatMap { g -> g.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getString(it) } } }.toSet())
    }

    @Test fun apiIsSixPagesAndPhoneIsTheAppsIndex() {
        assertEquals(listOf("News", "Media", "Shopping", "Real Estate", "Jobs", "Business"), section("api").arr("pages") { it.getString("label") })
        assertEquals(listOf("Apps"), section("phone").arr("pages") { it.getString("label") })
        assertEquals(KgConfig.KIND_PHONE_APPS, kg.page("phone_apps")?.kind)
    }

    @Test fun everyIconIsNamedAndTheIdsAreUniqueAcrossTheApp() {
        val ids = ArrayList<String>()
        for (s in ui.arr("sections") { it }.filter { it.getString("id") in KgPages.SECTIONS }) {
            ids += s.getString("id")
            for (p in (s.optJSONArray("pages") ?: org.json.JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }) { ids += p.getString("id"); assertTrue("page ${p.getString("id")} has an icon", p.getString("icon").isNotBlank()) }
        }
        assertEquals("section and page ids are unique", ids.size, ids.toSet().size)
        assertEquals(listOf("api", "me", "cloud", "phone"), KgPages.SECTIONS)
        val others = ui.arr("sections") { it }.filter { it.getString("id") !in KgPages.SECTIONS }.flatMap { s -> (s.optJSONArray("pages") ?: org.json.JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } } + s.getString("id") }
        assertEquals("no other section reuses one of these ids", emptySet<String>(), ids.toSet() intersect others.toSet())
    }

    @Test fun theWebPagesReadVerticalsCloudSearchDeclares() {
        val cfg = SearchConfig.parse(Data.searchJson.toString())
        val used = kg.pages.values.filter { it.kind == KgConfig.KIND_VERTICALS }
        assertEquals(setOf("web_media", "web_shopping", "web_realestate", "web_jobs", "web_business"), used.map { it.id }.toSet())
        for (p in used) for (v in p.verticals) {
            val vertical = cfg.vertical(v)
            assertNotNull("${p.id} names vertical $v, which Cloud Search does not declare", vertical)
            assertTrue("$v has a listing subpage", vertical!!.subpages.any { cfg.subpage(it)?.kind in setOf("listing", "things") })
        }
        assertTrue("News reads Cloud Search's declared news pages", cfg.newsPages.isNotEmpty() && kg.page("web_news")?.kind == KgConfig.KIND_NEWS)
    }

    @Test fun theRepoPagesReadTheCodeIndexesCloudSearchDeclares() {
        val cfg = SearchConfig.parse(Data.searchJson.toString())
        val ix = cfg.cgc!!.indexes
        assertEquals(setOf("cgc-pub-mcp", "cgc-pvt-mcp"), ix.map { it.service }.toSet())
        assertEquals(ix.map { it.service }.toSet(), kg.page("repo_mcp")!!.services.toSet())
        assertNotNull("Cloud Search declares the code search the Code page opens", cfg.cloud)
    }

    @Test fun everyFleetServiceAPageNamesIsInTheFleetDeclaration() {
        val declared = Data.accountJson.getJSONObject("fleet_endpoints").arr("services") { it.getString("id") }.toSet()
        val named = kg.pages.values.flatMap { it.services + listOfNotNull(it.service.takeIf { s -> s.isNotBlank() }, it.rerank?.service) }.toSet()
        assertTrue("the pages name fleet services", named.isNotEmpty())
        assertEquals("named but not declared", emptySet<String>(), named - declared)
    }

    @Test fun anEmptyServiceListCarriesTheHonestSentence() {
        for (p in kg.pages.values.filter { it.kind == KgConfig.KIND_MCP && it.services.isEmpty() }) {
            assertTrue("${p.id} says what is missing", p.missing.length > 40)
        }
        assertTrue("the app MCP page is the one with nothing declared (#1211)", kg.page("app_mcp")!!.services.isEmpty())
        assertTrue(kg.page("app_mcp")!!.missing.contains("#1211"))
    }

    @Test fun theConsolesAreGetAndPost() {
        for (id in listOf("app_api_data", "app_api_debug")) {
            val p = kg.page(id)!!
            assertEquals(listOf("GET", "POST"), p.methods)
            assertFalse(p.services.isEmpty())
        }
        assertEquals(listOf("c3-infra-api"), kg.page("app_api_debug")!!.services)
    }

    @Test fun anUnknownKindIsRefused() {
        val bad = JSONObject(Data.kgText)
        bad.getJSONObject("pages").getJSONObject("phone_apps").put("kind", "guess")
        assertTrue(runCatching { KgConfig.parse(bad.toString()) }.isFailure)
    }

    @Test fun theComposerDeclarationEnablesTheSharedControls() {
        val c = Data.composer
        assertEquals("cloud-search", c.getString("app"))
        val controls = c.getJSONArray("controls")
        assertEquals(listOf("plus", "task", "agent", "model", "effort", "mode", "mcp", "more"), (0 until controls.length()).map { controls.getString(it) })
    }

    @Test fun theAssistantIsDeclaredData() {
        assertEquals("ask", kg.ask.page)
        assertTrue(kg.ask.suggestions.size >= 3)
        assertTrue(kg.ask.system.isNotBlank())
    }
}
