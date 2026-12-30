package com.diegonmarcos.cloudc3

import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.diegonmarcos.cloudc3.agents.MorpheusScreen
import com.diegonmarcos.cloudc3.agents.MorpheusState
import com.diegonmarcos.cloudc3.agents.MorpheusTab
import com.diegonmarcos.cloudc3.agents.Surfaces
import com.diegonmarcos.cloudc3.agents.WatchdogScreen
import com.diegonmarcos.cloudc3.agents.WatchtowerScreen
import com.diegonmarcos.cloudc3.agents.registryHtml
import com.diegonmarcos.cloudc3.pages.C3NestedRows
import com.diegonmarcos.cloudc3.pages.C3PageState
import com.diegonmarcos.cloudc3.pages.C3PagedRows
import com.diegonmarcos.cloudc3.pages.SelfHealingScreen
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.asRows
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.watchdog.BridgeReceiver
import com.diegonmarcos.superapp.watchdog.Store
import com.diegonmarcos.testshots.Shots
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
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

/**
 * #2495 AGI > Apps > Self Healing holds the former c3-morpheus, c3-watchdog and c3-watchtower: field parity against the frozen inventory of the
 * three apps (app/src/test/resources/agents-2495.json) with mutants, the old ids resolving, the watchdog env's broadcast contract arriving in
 * THIS app, and every subpage rendered into app/build/c3-2495 (a Ship artifact).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SelfHealingAgents2495Test {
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

    /** The app and the block of its page that holds its data. */
    private val DATA = listOf("morpheus" to "surfaces", "watchtower" to "analytics")
    private val was = Json.parseToJsonElement(javaClass.getResource("/agents-2495.json")!!.readText()).jsonObject
    private val build = Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "build.json").readText()).jsonObject
    private val strings = File(FleetFixtures.moduleDir(), "app/src/main/res/values/watchtower.xml").readText()

    private fun JsonObject.obj(k: String) = getValue(k).jsonObject
    private fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content

    private fun surfaces() = was.obj("morpheus").let {
        Surfaces(it.text("dagu_url"), it.text("paca_url"), it.text("paca_direct"), BuildConfig.AUTH_HOST, it.text("superapp_package"))
    }

    /** Every field of the inventory that build.json [b] and the strings [s] no longer carry. */
    private fun missing(b: JsonObject, s: String): List<String> {
        val out = mutableListOf<String>()
        val ui = b.obj("ui")
        val agi = ui.getValue("sections").jsonArray.map { it.jsonObject }.first { it.text("id") == "agi" }
        fun page(pages: JsonArray?, id: String): JsonObject? = pages?.map { it.jsonObject }?.firstNotNullOfOrNull {
            if (it.text("id") == id) it else page(it["pages"] as? JsonArray, id)
        }
        was.obj("pages").forEach { (id, labels) ->
            val now = (page(agi["pages"] as JsonArray, id)?.get("pages") as? JsonArray)?.map { it.jsonObject.text("label") }
            if (now != labels.jsonArray.map { it.jsonPrimitive.content }) out += "pages $id"
        }
        for ((app, block) in DATA) {
            val now = page(agi["pages"] as JsonArray, "agi_healing_$app")?.get(block) as? JsonObject
            was.obj(app).forEach { (k, v) -> if (now?.get(k) != v) out += "$app.$k" }
        }
        was.obj("watchtower_strings").forEach { (k, v) ->
            val now = Regex("<string name=\"$k\"[^>]*>(.*?)</string>").find(s)?.groupValues?.get(1)?.replace("\\'", "'")
            if (now != (v as JsonPrimitive).content) out += "string $k"
        }
        if (b["watchdog"] != was.obj("watchdog")["block"]) out += "watchdog block"
        if (b.obj("build")["external_inputs"] != was.obj("watchdog")["external_inputs"]) out += "external_inputs"
        if ("libs:watchdog" !in b.obj("modules").obj("app").getValue("depends_on").jsonArray.map { it.jsonPrimitive.content }) out += "libs:watchdog"
        return out
    }

    private fun JsonObject.with(vararg path: String, change: (JsonObject) -> JsonObject): JsonObject =
        if (path.isEmpty()) change(this) else JsonObject(this + (path[0] to obj(path[0]).with(*path.drop(1).toTypedArray(), change = change)))

    /** [e] with [key] gone from the [block] of the page [page], wherever that page is declared. */
    private fun without(e: JsonElement, page: String, block: String, key: String): JsonElement = when (e) {
        is JsonArray -> JsonArray(e.map { without(it, page, block, key) })
        is JsonObject -> if ((e["id"] as? JsonPrimitive)?.content == page && block in e) JsonObject(e + (block to JsonObject(e.obj(block) - key)))
            else JsonObject(e.mapValues { without(it.value, page, block, key) })
        else -> e
    }

    @Test fun `every field of the three apps is in Cloud C3`() = assertEquals(emptyList<String>(), missing(build, strings))

    @Test fun `mutant - a dropped field is red`() {
        DATA.forEach { (app, block) ->
            was.obj(app).keys.forEach { k -> assertEquals(listOf("$app.$k"), missing(without(build, "agi_healing_$app", block, k).jsonObject, strings)) }
        }
        assertEquals(listOf("string err_empty"), missing(build, strings.replace("name=\"err_empty\"", "name=\"gone\"")))
        assertEquals(listOf("watchdog block"), missing(build.with("watchdog") { JsonObject(it - "tools") }, strings))
    }

    @Test fun `the Spanish texts came along`() {
        val es = File(FleetFixtures.moduleDir(), "app/src/main/res/values-es/watchtower.xml").readText()
        was.getValue("watchtower_strings_es").jsonArray.forEach { assertTrue(it.jsonPrimitive.content, "name=\"${it.jsonPrimitive.content}\"" in es) }
    }

    @Test fun `the old ids open the subpages`() {
        was.obj("aliases").forEach { (id, page) ->
            assertEquals(id, C3Nav.Target("agi", (page as JsonPrimitive).content), C3Nav.resolve(Declarations.nav, Declarations.aliases, id))
        }
    }

    @Test fun `every field of the probe registry is drawn, and a page that will not load says why`() {
        val html = registryHtml(
            """{"endpoint_probes":[{"name":"n<1","reach":"mesh","url":"u&1","description":"d1","topic":"t1"}],
                "script_probes":[{"name":"s1","description":"d2","dag":"g1","topic":"t2","known_defect":"k1"}]}""",
        )
        for (part in listOf("n&lt;1", "mesh", "u&amp;1", "d1", "ntfy: t1", "s1", "d2", "dag: g1", "KNOWN DEFECT — k1", "DECLARATIONS ONLY", "<h2>Not wired</h2>")) assertTrue(part, part in html)
        assertThrows(IllegalArgumentException::class.java) { registryHtml("not json {") }
        val s = surfaces()
        assertTrue(s.pacaDirect in MorpheusState(MorpheusTab.BOARDS, s).apply { showUnreachable("x") }.notice!!)
        assertTrue(s.authHost in MorpheusState(MorpheusTab.WORKFLOWS, s).apply { showUnreachable("x") }.notice!!)
    }

    /** What the env's loop (cloudy-u-linux da_c3-watchdog android_bridge.rs) sends: an explicit broadcast of these actions to <this app>/<receiver>. */
    @Test fun `the watchdog env's broadcasts arrive in Cloud C3`() {
        val w = was.obj("watchdog")
        val app = RuntimeEnvironment.getApplication()
        assertEquals(w.text("application_id"), BuildConfig.APPLICATION_ID)
        w.getValue("actions").jsonArray.map { it.jsonPrimitive.content }.forEach { action ->
            val found = app.packageManager.queryBroadcastReceivers(Intent(action).setPackage(app.packageName), 0).map { it.activityInfo.name }
            assertEquals(action, listOf(w.text("receiver")), found)
        }
        val gz = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write("""{"host":"x"}""".toByteArray()) } }
        val push = Intent(BridgeReceiver.ACTION_PUSH).putExtra("alias", "oci-apps").putExtra("id", "1").putExtra("part", 0).putExtra("parts", 1)
            .putExtra("gz", Base64.encodeToString(gz.toByteArray(), Base64.NO_WRAP))
        app.sendOrderedBroadcast(push.setClassName(app, w.text("receiver")), null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("""{"host":"x"}""", Store.file(app, "oci-apps").readText())
    }

    @Test fun `every subpage is rendered`() {
        val palette = c3KitPalette(RuntimeEnvironment.getApplication())
        val runs = """{"workflow_runs":[{"id":2,"name":"Ship","event":"push","head_sha":"a","conclusion":"success","status":"completed","created_at":"2026-01-01T00:00:00Z"},
            {"id":1,"name":"Lint","event":"schedule","head_sha":"a","conclusion":"failure","status":"completed","created_at":"2025-12-31T00:00:00Z"}]}"""
        val cfg = was.obj("watchtower")
        val replies = cfg.getValue("repos").jsonArray.map { it.jsonObject }.associate {
            "https://api.github.com/repos/${it.text("owner")}/${it.text("repo")}/actions/runs?per_page=${cfg.text("window_runs")}" to FleetReply(200, runs)
        }
        val platform = FixtureAppPlatform(replies)
        val agi = Declarations.nav.section("agi")!!
        val state = C3PageState({ agi.pages })
        var shown by mutableStateOf("agi_healing_system")
        val web = object : WebHost { override fun create(context: Any): Any = error("a fixture builds no web view") }
        state.select(shown)
        compose.setContent {
            CompositionLocalProvider(LocalAppPlatform provides platform) {
                CloudKitTheme(palette) {
                    Column(Modifier.fillMaxSize().background(palette.surface)) {
                        C3PagedRows(declared = agi.pages, state = state, grouped = agi.asRows()) { _, leaf, leafPage, _, modifier ->
                            Column(modifier) {
                                @androidx.compose.runtime.Composable
                                fun page(id: String) {
                                    when (id) {
                                        "agi_healing_system" -> SelfHealingScreen(ProjectsNav.attrs("self_healing")!!["doc"] as JsonObject, emptyMap()) {}
                                        "agi_healing_watchdog" -> WatchdogScreen { _, _ -> web }
                                        "agi_healing_watchtower" -> WatchtowerScreen(cfg.toString())
                                        else -> MorpheusScreen(MorpheusTab.entries.first { it.page == id }, surfaces(), { null }, { null }) { _, _, _ -> web }
                                    }
                                }
                                if (leafPage != null && leafPage.pages.isNotEmpty()) {
                                    key(shown) { C3NestedRows(leafPage.pages, leafPage.id, shown.takeIf { it != leaf }, onShown = {}) { cur, m -> Column(m) { page(cur.id) } } }
                                } else page(leaf!!)
                            }
                        }
                    }
                }
            }
        }
        val out = File(FleetFixtures.moduleDir(), "app/build/c3-2495").apply { mkdirs() }
        val pages = listOf("agi_healing_system") + MorpheusTab.entries.map { it.page } + listOf("agi_healing_watchdog", "agi_healing_watchtower")
        for (id in pages) {
            compose.runOnUiThread { shown = id; state.select(id) }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(2_000)
            compose.waitForIdle()
            val png = File(out, "$id.png")
            compose.runOnUiThread { Shots.save(Shots.window(compose.activity.window.decorView), png) }
            assertTrue(id, png.length() > 5_000)
        }
        compose.onAllNodesWithText("By workflow · worst first").fetchSemanticsNodes().let { assertNotEquals(0, it.size) }
    }
}
