package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.diegonmarcos.cloudc3.pages.AgiCatalog
import com.diegonmarcos.cloudc3.pages.AgiContextTags
import com.diegonmarcos.cloudc3.pages.AgiScreen
import com.diegonmarcos.cloudc3.pages.AgiSources
import com.diegonmarcos.cloudc3.pages.AgiTags
import com.diegonmarcos.cloudc3.pages.C3Mcp
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.StoresAgents
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #2333 AGI > Context: the six subpages over the generated catalog, their profile filter, and the parity with the pages they replace. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h2000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgiContextTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)
    private val root = FleetFixtures.moduleDir().parentFile
    private val catalog = AgiCatalog.parse(File(root, "data/fleet/agi-context.json").readText())!!
    private val ui = Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
    private val index = ProjectsNav.index(ui["sections"]!!.jsonArray)
    private val mcp = C3Mcp.parse(File(FleetFixtures.moduleDir(), "data/api_providers.json").readText()).servers
    private val before = Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "app/src/test/resources/agi-context-before.json").readText()).jsonObject
    private val pages = listOf("agi_plugins", "agi_ctx_agents", "agi_skills", "agi_rules", "agi_mcps", "agi_hooks")

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.o(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }
    private fun items(kind: String) = catalog.o("items").filter { it.s("kind") == kind }

    private var page by mutableStateOf("agi_plugins")
    private var doc by mutableStateOf(catalog)

    private fun show(first: String, sessions: List<StoresAgents.Session>? = null) {
        page = first
        compose.setContent { CloudKitTheme(palette) { AgiScreen(page, index.getValue(page), AgiSources(emptyList(), emptyList(), emptyList(), mcp, null, context = doc, sessions = sessions)) {} } }
    }

    private fun seen(tag: String) {
        compose.onNodeWithTag(AgiTags.page(page)).performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).assertExists()
    }

    private fun tap(tag: String) {
        seen(tag)
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    @Test fun `the deep links of the six subpages and the old Agents links resolve`() {
        val nav = com.diegonmarcos.superapp.bottomnav.NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui.s("default_section"))
        val aliases = Declarations.parseAliases(ui["aliases"]!!.toString())
        listOf("plugins" to "agi_plugins", "agents" to "agi_ctx_agents", "skills" to "agi_skills", "rules" to "agi_rules", "mcps" to "agi_mcps", "hooks" to "agi_hooks").forEach { (path, id) ->
            assertEquals(path, C3Nav.Target("agi", id), C3Nav.resolvePath(nav, aliases, "agi/context/$path"))
        }
        listOf("agi/apps/agents", "agi/agi_agents", "agi_agents").forEach { assertEquals(it, C3Nav.Target("agi", "agi_ctx_agents"), C3Nav.resolvePath(nav, aliases, it)) }
    }

    @Test fun `every subpage renders from the catalog with its profile tabs and search`() {
        assertEquals(setOf("shared", "orchestration", "agent", "packs"), catalog.o("items").map { it.s("profile") }.toSet())
        show("agi_plugins")
        pages.forEach { id ->
            page = id
            compose.waitForIdle()
            compose.onNodeWithTag(AgiTags.page(id)).assertExists()
            seen(AgiContextTags.SEARCH)
            AgiCatalog.PROFILE_TABS.forEach { seen(AgiContextTags.tab(it.first)) }
        }
    }

    @Test fun `the profile tabs filter and count`() {
        val skills = items("skill")
        val counts = AgiCatalog.counts(skills, "")
        assertEquals(skills.size, counts.getValue("all"))
        assertEquals(skills.size, listOf("shared", "orchestration", "agent", "packs").sumOf { counts.getValue(it) })
        assertTrue(AgiCatalog.filter(skills, "agent", "").map { it.s("name") } == listOf("c3-worker"))
        assertTrue(AgiCatalog.filter(skills, "all", "worktree").any { it.s("name") == "c3-worker" })
        show("agi_skills")
        compose.onNodeWithTag(AgiContextTags.tab("agent")).assertTextContains("Agent ${counts.getValue("agent")}")
        tap(AgiContextTags.tab("agent"))
        seen(AgiContextTags.row("c3-worker"))
        compose.onNodeWithTag(AgiContextTags.row("claude-api")).assertDoesNotExist()
    }

    @Test fun `plugins show the sync line and the archived ones with what they became`() {
        show("agi_plugins")
        seen(AgiContextTags.row(AgiContextTags.SYNC))
        catalog.o("plugins").forEach { seen(AgiContextTags.row("${it.s("name")}_${it.s("profile")}")) }
        tap(AgiContextTags.row(AgiContextTags.ARCHIVED))
        catalog.o("archived").forEach { seen(AgiContextTags.row("archived_${it.s("name")}")) }
        assertEquals("repos in sync: no check has run", AgiCatalog.syncLine(JsonObject(catalog - "mirror_sync")))
    }

    @Test fun `the declared tools are on the Plugins page`() {
        assertEquals(setOf("C3 MCP Router", "Profiles"), items("tool").map { it.s("name") }.toSet())
        show("agi_plugins")
        items("tool").forEach { seen(AgiContextTags.row(it.s("id"))) }
    }

    @Test fun `the Agents page lists every agent container of the declarations, a new one included`() {
        val added = Json.parseToJsonElement("""{"id":"brand-new-agent","name":"brand-new-agent","harness":"not declared","profile":"agent","agent_key":"new","tracker":{"covered":false,"evidence":"none"}}""")
        doc = JsonObject(catalog + ("fleet_agents" to JsonArray(catalog["fleet_agents"]!!.jsonArray + added)))
        show("agi_ctx_agents")
        val ids = doc.o("fleet_agents").map { it.s("id") }
        assertTrue(ids.toString(), ids.containsAll(listOf("claude-cloud", "claude-local", "cloudy-ai-claude-api", "hermes-agent", "openclaw", "cloudy-ai-agents-api", "antigravity", "db-agent", "brand-new-agent")))
        ids.forEach { seen(AgiContextTags.row(it)) }
        items("agent").forEach { seen(AgiContextTags.row(it.s("id"))) }
    }

    @Test fun `live counts come from the agent sessions and are never zero before they are read`() {
        assertEquals("live: not read yet", AgiCatalog.liveLine(null, "claude", 100))
        val read = StoresAgents.parse("""{"sessions":[{"session_id":"s1","agent":"claude","state":"active","last_activity":90,"subagents":[{"agent_id":"a","state":"idle"}]}]}""")
        assertTrue(AgiCatalog.liveLine(read, "claude", 100).startsWith("live (claude): 1 active \u00B7 1 idle"))
        assertTrue(AgiCatalog.liveLine(read, "hermes", 100).contains("no hermes session"))
    }

    @Test fun `every hook is grouped under a declared category and an uncategorised one shows`() {
        val hooks = items("hook")
        val groups = AgiCatalog.hookGroups(catalog, hooks)
        assertEquals(hooks.size, groups.sumOf { it.second.size })
        assertTrue(groups.none { it.first.first == AgiCatalog.UNCATEGORISED })
        val stray = JsonObject(hooks.first() + ("category" to JsonPrimitive("")))
        assertEquals(AgiCatalog.UNCATEGORISED, AgiCatalog.hookGroups(catalog, listOf(stray)).single().first.first)
        show("agi_hooks")
        groups.forEach { seen(AgiContextTags.row(AgiContextTags.group(it.first.first))) }
        hooks.forEach { seen(AgiContextTags.row(it.s("id"))) }
    }

    @Test fun `parity - every plugin, skill, description and agent type of the old pages is still shown`() {
        val names = (catalog.o("plugins") + catalog.o("archived")).map { it.s("name") }.toSet()
        before["plugins"]!!.jsonArray.forEach { assertTrue(it.jsonPrimitive.content, it.jsonPrimitive.content in names) }
        fun kept(old: String, kind: String) = before.o(old).forEach { o ->
            val now = items(kind).firstOrNull { it.s("name") == o.s("name") }
            assertTrue("$kind ${o.s("name")} is gone", now != null)
            val was = o.s("description").removePrefix("\"")
            if (was != ">") assertTrue("$kind ${o.s("name")}: ${now!!.s("description")}", now.s("description").startsWith(was))
            else assertTrue(o.s("name"), now!!.s("description").length > 100)
        }
        kept("skills", "skill")
        kept("agents", "agent")
        show("agi_skills")
        before.o("skills").forEach { seen(AgiContextTags.row(it.s("name"))) }
        page = "agi_mcps"
        compose.waitForIdle()
        assertTrue(mcp.isNotEmpty())
        mcp.forEach { seen(AgiContextTags.row("mcp_${it.name}")) }
    }
}
