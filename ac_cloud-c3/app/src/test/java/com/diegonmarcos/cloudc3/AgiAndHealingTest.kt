package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import com.diegonmarcos.cloudc3.pages.AgiScreen
import com.diegonmarcos.superapp.fleetdata.MlCatalog
import com.diegonmarcos.cloudc3.pages.AgiSources
import com.diegonmarcos.cloudc3.pages.agiMl
import com.diegonmarcos.cloudc3.pages.AgiTags
import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.HealingTags
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.SelfHealingScreen
import com.diegonmarcos.cloudc3.pages.healingState
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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

/** #2270 the AGI bottom tab (Models | Apps | Context) and the Self Healing System page, on the repository's own build.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h2000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgiAndHealingTest {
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
    private val ui = Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
    private val index = ProjectsNav.index(ui["sections"]!!.jsonArray)
    private fun section(id: String) = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == id }
    private fun str(o: JsonObject, k: String) = o[k]!!.jsonPrimitive.content

    @Test fun `AGI sits between Projects and Stores with the four declared rows`() {
        val bar = ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("projects", "agi", "stores"), bar.subList(bar.indexOf("projects"), bar.indexOf("projects") + 3))
        val rows = section("agi")["groups"]!!.jsonArray.map { it.jsonObject }.map { g -> str(g, "label") to g["pages"]!!.jsonArray.map { str(index.getValue(it.jsonPrimitive.content), "label") } }
        assertEquals(
            listOf(
                "Models" to listOf("C3 ML Router", "Claude", "Gemini", "Lite", "Tiny"),
                "Apps" to listOf("C3 ML Router App", "Self Healing System"),
                "Context" to listOf("Plugins", "Agents", "Skills", "Rules", "MCPs", "Hooks", "Memory"),
                "Agents" to listOf("Active", "Idle", "History"),
            ), rows,
        )
    }

    @Test fun `every AGI page draws from the declarations and says no data for what none declares`() {
        val entries = ContainersModel.parse(File(FleetFixtures.moduleDir(), "data/containers_declared.json").readText())!!.entries
        val data = section("agi")["agi_data"] as JsonObject
        assertTrue((data["models"] as JsonArray).map { str(it.jsonObject, "tier") }.containsAll(listOf("lite", "tiny")))
        var id by mutableStateOf("agi_lite")
        compose.setContent { CloudKitTheme(palette) { AgiScreen(id, index.getValue(id), AgiSources(entries, emptyList(), emptyList(), emptyList(), data)) {} } }
        section("agi")["pages"]!!.jsonArray.map { it.jsonObject }.filter { "kind" in it }.map { str(it, "id") }.filter { it != "agi_self_healing" }.forEach {
            id = it
            compose.waitForIdle()
            compose.onNodeWithTag(AgiTags.page(it)).assertExists()
        }
        id = "agi_gemini"
        compose.waitForIdle()
        compose.onNodeWithTag(AgiTags.NO_DATA).assertExists()
    }

    /** #2328 Stores keeps its Agents row, AGI has the same one: same labels, same datasets, the same board dispatched, every deep link resolving. */
    @Test fun `AGI Agents is the Stores Agents row on the same board and c3 agi agents links resolve`() {
        fun agents(section: String) = section(section)["groups"]!!.jsonArray.map { it.jsonObject }.single { str(it, "id") == "agents" }["pages"]!!.jsonArray
            .map { id -> section(section)["pages"]!!.jsonArray.map { it.jsonObject }.first { str(it, "id") == id.jsonPrimitive.content } }
        fun shape(section: String) = agents(section).map { str(it, "label") to it["datasets"].toString() }
        assertEquals(listOf("Active", "Idle", "History"), shape("stores").map { it.first })
        assertEquals(shape("stores"), shape("agi"))
        val dir = File(FleetFixtures.moduleDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages")
        val agi = File(dir, "AgiPages.kt").src().readText()
        val stores = File(dir, "TabFragments.kt").src().readText()
        fun board(src: String, page: String) = Regex("\"$page\" -> (StoresBoardFragment\\.newInstance\\(\"\\w+\"\\))").find(src)!!.groupValues[1]
        listOf("active", "idle", "history").forEach { assertEquals(board(stores, "stores_agents_$it"), board(agi, "agi_agents_$it")) }
        val nav = com.diegonmarcos.superapp.bottomnav.NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, str(ui, "default_section"))
        val aliases = Declarations.parseAliases(ui["aliases"]!!.toString())
        mapOf("agi/agents" to "active", "agi/agents/active" to "active", "agi/agents/idle" to "idle", "agi/agents/history" to "history").forEach { (path, page) ->
            assertEquals(path, C3Nav.Target("agi", "agi_agents_$page"), C3Nav.resolvePath(nav, aliases, path))
        }
        val entry = section("agi")["pages"]!!.jsonArray.map { it.jsonObject }.first { str(it, "id") == "agi_ctx_agents" }
        assertTrue(entry["links"]!!.jsonArray.map { str(it.jsonObject, "target") }.contains("page:agi/agi_agents_active"))
        assertTrue(File(FleetFixtures.moduleDir(), "app/src/main/AndroidManifest.xml").readText().contains("android:scheme=\"c3\""))
    }

    /** #2336 the same file Cloud SI's SpecialistsViewTest draws: every row of each tier is on C3's page of that tier. */
    @Test fun `AGI Lite and Tiny draw every row of the ML catalogue`() {
        val catalog = MlCatalog.parse(File(FleetFixtures.moduleDir(), "../data/fleet/ml-catalog.json").readText())
        var id by mutableStateOf("agi_lite")
        compose.setContent { CloudKitTheme(palette) { AgiScreen(id, index.getValue(id), AgiSources(emptyList(), emptyList(), emptyList(), emptyList(), null, agiMl(File(FleetFixtures.moduleDir(), "../data/fleet/ml-catalog.json").readText()))) {} } }
        mapOf("agi_lite" to "lite", "agi_tiny" to "tiny").forEach { (page, tier) ->
            id = page
            compose.waitForIdle()
            assertTrue(catalog.tier(tier).isNotEmpty())
            catalog.tier(tier).forEach {
                compose.onNodeWithTag(AgiTags.page(page)).performScrollToNode(hasTestTag(AgiTags.row("model_${it.id}")))
                compose.onNodeWithTag(AgiTags.row("model_${it.id}")).assertExists()
            }
        }
    }

    @Test fun `the Self Healing System draws every part of the design and never invents a live state`() {
        val doc = index.getValue("self_healing")["doc"] as JsonObject
        fun names(k: String, field: String = "name") = (doc[k] as JsonArray).map { str(it.jsonObject, field) }
        assertEquals(listOf("Detect", "Correlate", "Ticket", "Guardrail gate", "Execute", "Verify"), names("flow"))
        (doc["fleet"] as JsonArray).map { it.jsonObject }.filter { str(it, "live").isNotBlank() }.forEach { assertTrue(healingState(it, emptyMap()).startsWith("no data")) }
        compose.setContent { CloudKitTheme(palette) { SelfHealingScreen(doc, emptyMap()) {} } }
        val tags = names("fleet").map { HealingTags.fleet(it) } + HealingTags.GRAPH + HealingTags.DETAIL + HealingTags.LEGEND +
            names("nodes", "label").map { HealingTags.node(it) } + names("tiers").map { HealingTags.tier(it) } + names("bands").map { HealingTags.band(it) } +
            names("flow").map { HealingTags.step(it) } + names("risk").map { HealingTags.risk(it) } + HealingTags.MEMORY + names("guardrails").map { HealingTags.guardrail(it) }
        tags.forEach {
            compose.onNodeWithTag(HealingTags.PAGE).performScrollToNode(hasTestTag(it))
            compose.onNodeWithTag(it).assertExists()
        }
    }
}
