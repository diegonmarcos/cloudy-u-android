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
import com.diegonmarcos.cloudc3.pages.AgiSources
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

    @Test fun `AGI sits between Home and Stores with the three declared rows`() {
        val bar = ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("home", "agi", "stores"), bar.subList(bar.indexOf("home"), bar.indexOf("home") + 3))
        val rows = section("agi")["groups"]!!.jsonArray.map { it.jsonObject }.map { g -> str(g, "label") to g["pages"]!!.jsonArray.map { str(index.getValue(it.jsonPrimitive.content), "label") } }
        assertEquals(
            listOf(
                "Models" to listOf("C3 ML Router", "Claude", "Gemini", "Lite", "Tiny"),
                "Apps" to listOf("C3 ML Router", "Self Healing System", "Agents"),
                "Context" to listOf("Plugins and Skills", "MCPs"),
            ), rows,
        )
    }

    @Test fun `every AGI page draws from the declarations and says no data for what none declares`() {
        val entries = ContainersModel.parse(File(FleetFixtures.moduleDir(), "data/containers_declared.json").readText())!!.entries
        val data = section("agi")["agi_data"] as JsonObject
        assertTrue((data["models"] as JsonArray).map { str(it.jsonObject, "tier") }.containsAll(listOf("lite", "tiny")))
        var id by mutableStateOf("agi_lite")
        compose.setContent { CloudKitTheme(palette) { AgiScreen(id, index.getValue(id), AgiSources(entries, emptyList(), emptyList(), emptyList(), data)) {} } }
        section("agi")["pages"]!!.jsonArray.map { str(it.jsonObject, "id") }.filter { it != "agi_self_healing" }.forEach {
            id = it
            compose.waitForIdle()
            compose.onNodeWithTag(AgiTags.page(it)).assertExists()
        }
        id = "agi_gemini"
        compose.waitForIdle()
        compose.onNodeWithTag(AgiTags.NO_DATA).assertExists()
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
