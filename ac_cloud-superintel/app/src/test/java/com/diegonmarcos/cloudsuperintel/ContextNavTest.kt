package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2523 The Context redesign (two rows: MCPs | Agents) removes nothing. The fixture is the section and its data pages as they were
 * declared before it: every old page (CGC experts included) is still a page, every old data group is still shown.
 */
class ContextNavTest {
    private val old = JSONObject(File("../test/fixtures/context-parity-2523.json").readText())
    private val pages = AiData.pages(Data.ai("pages.json"))
    private val dir = McpDirectory.parse(Data.ai("directory.json"))!!
    private fun context(json: String) = NavDecl.parse(json).section("context")!!

    private fun ids(a: JSONArray): List<String> = (0 until a.length()).map { a.getJSONObject(it) }
        .flatMap { listOf(it.getString("id")) + (it.optJSONArray("pages")?.let(::ids).orEmpty()) }

    /** Every old page id and data group missing from the declaration [json] and the data [now]. */
    private fun lost(json: String, now: Map<String, AiPageSpec>): List<String> {
        val s = context(json)
        val gone = ids(old.getJSONObject("section").getJSONArray("pages")).filter { s.path(it).isEmpty() }.map { "page $it" }
        fun shown(p: Map<String, AiPageSpec>) = p.values.flatMap { spec ->
            spec.sources.flatMap { src -> AiData.groups(Data.ai(src.asset.removePrefix("ai/")), src.groups).map { src.asset + ": " + it.title } }
        }.toSet()
        val before = AiData.pages(JSONObject().put("pages", old.getJSONObject("pages")).toString())
        // the old kg page still has its kind: the composer's KG homes are drawn by it
        val kg = if (before.values.any { it.kind == AiData.KIND_KG } && now.values.none { it.kind == AiData.KIND_KG }) listOf("the KG homes") else emptyList()
        return gone + (shown(before) - shown(now)).map { "group $it" } + kg
    }

    @Test fun nothingTheOldContextShowedIsGone() = assertEquals(emptyList<String>(), lost(Data.sectionsJson(), pages))

    @Test fun aDroppedEntryIsCaught() {
        val mutant = JSONArray(Data.sectionsJson())
        val section = (0 until mutant.length()).map { mutant.getJSONObject(it) }.first { it.getString("id") == "context" }
        val all = section.getJSONArray("pages")
        val kgs = (0 until all.length()).map { all.getJSONObject(it) }.first { it.getString("id") == "mcp_kg" }
        kgs.getJSONArray("pages").getJSONObject(0).getJSONArray("pages").remove(0)
        assertEquals(listOf("page math"), lost(mutant.toString(), pages))
        assertTrue(lost(Data.sectionsJson(), pages - "hooks").isNotEmpty())
        assertTrue(lost(Data.sectionsJson(), pages - "mcp_kg").contains("the KG homes"))
    }

    @Test fun theTwoRowsAreMcpsThenAgents() {
        val s = context(Data.sectionsJson())
        assertEquals(SecondRowMode.ManyRows, s.rows)
        assertEquals(listOf("MCPs", "Agents"), s.rowGroups().map { it.label })
        assertEquals(
            listOf("Cloudy Router", "Public MCP Tools", "Public MCP KGs", "Cloudy MCP Tools", "Cloudy MCP KGs", "Me MCP KGs"),
            s.rowGroups()[0].pages.map { it.label },
        )
        assertEquals(listOf("Profiles", "Plugins", "Skills", "Hooks"), s.rowGroups()[1].pages.map { it.label })
        assertTrue("every tab has its page", s.pages.all { it.id in pages })
    }

    @Test fun everyTabOpensItsOwnPageAndDeepLinksStillLand() {
        val s = context(Data.sectionsJson())
        for (p in s.pages) assertEquals(p.id, s.shownPage(p.id, pages.keys))
        assertEquals("mcp_router", s.shownPage(null, pages.keys))
        assertEquals("math", s.shownPage("cgcs", pages.keys))
        assertEquals("lawyer", s.shownPage("lawyer", pages.keys))
        assertEquals("mcp_router", s.shownPage("gone", pages.keys))
    }

    @Test fun theStatusComesFromTheProbeAndDenialWins() {
        val report = """{"ok":false,"report":{"servers":{"google-workspace-mcp":{"urls":[{"ok":false},{"ok":true}]},"services":{"urls":[{"ok":false}]}}}}"""
        val up = McpDirectory.probed(report, "cloudy-all-mcp")!!
        assertEquals(setOf("google-workspace-mcp", "cloudy-all-mcp"), up)
        assertEquals(null, McpDirectory.probed(null, "cloudy-all-mcp"))
        assertEquals(null, McpDirectory.probed("Unauthorized", "cloudy-all-mcp"))
        val gmail = McpEntry("Gmail", "", via = "google-workspace-mcp")
        assertEquals(LinkState.CONNECTED, dir.state(gmail, up))
        assertEquals(LinkState.UNKNOWN, dir.state(gmail, null))
        assertEquals(LinkState.NOT_CONNECTED, dir.state(McpEntry("x", "", via = "services"), up))
        assertEquals(LinkState.NOT_CONNECTED, dir.state(McpEntry("Slack", ""), up))
        assertEquals(LinkState.DENIED, dir.state(McpEntry("GitHub", "", via = "google-workspace-mcp"), up))
        assertEquals(LinkTotals(1, 0, 1, 0, 2), dir.totals(listOf(gmail, McpEntry("GitHub", "")), up))
    }

    @Test fun theRouterSaysWhyAViaIsNotUp() {
        val report = """{"ok":true,"report":{"servers":{},"via":{"public-tools/slack":"needs_login","public-tools/zoho-crm":"no_endpoint","public-kgs/wikidata":"connected","agents-memory":"down"}}}"""
        val up = McpDirectory.probed(report, "cloudy-all-mcp")!!
        val why = McpDirectory.vias(report)
        fun of(via: String) = dir.state(McpEntry("x", "", via = via), up, why)
        assertEquals(LinkState.NEEDS_LOGIN, of("public-tools/slack"))
        assertEquals(LinkState.NO_ENDPOINT, of("public-tools/zoho-crm"))
        assertEquals(LinkState.CONNECTED, of("public-kgs/wikidata"))
        assertEquals(LinkState.NOT_CONNECTED, of("agents-memory"))
        assertEquals(1, dir.totals(listOf(McpEntry("x", "", via = "public-tools/slack")), up, why).needsLogin)
        assertEquals("HTTP 401", McpDirectory.failure("!HTTP 401"))
        assertEquals("", McpDirectory.failure(report))
        assertTrue("every entry names its router backend", dir.areas.flatMap { dir.entries(it.page, listOf("math")) }.all { it.via.isNotEmpty() })
    }

    @Test fun theListingSplitsIntoConnectedAndMarketplace() {
        val report = """{"report":{"servers":{"c":{"urls":[{"ok":true},{"ok":false}]}}},"list":{"total_tools":3,
            "servers":[{"name":"c","aliases":["x"],"description":"d","catalogued_tools":3}],
            "marketplace":[{"name":"Slack","via":"public-tools/slack","category":"Communication & Email","description":"chat","state":"needs_login","connect":"store it","source":"https://s"},
                           {"name":"NASA ADS","via":"public-kgs/nasa-ads","category":"Public KGs: physics","description":"astro","state":"needs_login","connect":"store it"},
                           {"name":"GitHub","via":"public-tools/github","category":"Developer Tools & Cloud","description":"git","state":"denied","connect":"no"}]}}"""
        val l = McpDirectory.listing(report)!!
        assertEquals(1 to 2, l.servers.single().down to l.servers.single().addresses)
        assertEquals(listOf("Slack", "NASA ADS"), l.offered.map { it.name })
        val shelves = dir.shelves(l, "", "")
        assertEquals(listOf("Communication & Email", "Public KGs: physics"), shelves.map { it.name })
        assertEquals(listOf("Slack"), dir.shelves(l, "chat", "needs_login").flatMap { s -> s.entries.map { it.first.name } })
        assertTrue(dir.shelves(l, "", "down").isEmpty())
        assertEquals(null, McpDirectory.listing("""{"report":{"servers":{}}}"""))
    }

    @Test fun theDirectoryIsTheOwnersListWithoutTheExcludedCategory() {
        assertEquals(9, dir.categories.size)
        assertEquals(110, dir.categories.sumOf { it.companies.size })
        assertTrue(dir.categories.none { it.name == "Build with Google" })
        assertTrue(dir.categories.all { it.services.isNotEmpty() && it.companies.all { c -> c.desc.isNotBlank() } })
        assertTrue("no Cloudy wrapper entry", dir.categories.flatMap { it.companies }.none { it.name.startsWith("Cloudy") })
        val cgcs = CgcLayout.section(Data.sectionsJson())!!
        assertEquals(cgcs.pages.map { it.id }.toSet(), dir.publicKgs.keys)
        assertEquals(24, dir.publicKgs.values.sumOf { it.size })
        assertEquals(dir.areas.map { it.page }, context(Data.sectionsJson()).rowGroups()[0].pages.map { it.id } - "mcp_router")
        for (a in dir.areas) assertTrue(a.page, dir.entries(a.page, cgcs.pages.map { it.id }).isNotEmpty())
        assertEquals(listOf("Developer Tools & Cloud"), dir.filter("vercel").map { it.name })
    }
}
