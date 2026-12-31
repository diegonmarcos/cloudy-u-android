package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import com.diegonmarcos.superapp.fleetconfigs.FleetArch
import com.diegonmarcos.superapp.fleetconfigs.FleetBuildKind
import com.diegonmarcos.superapp.fleetconfigs.FleetBuildOption
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import com.diegonmarcos.superapp.fleetconfigs.FleetHost
import com.diegonmarcos.superapp.fleetconfigs.FleetOs
import com.diegonmarcos.superapp.fleetconfigs.FleetReply
import com.diegonmarcos.superapp.fleetconfigs.FleetSourcePage
import com.diegonmarcos.superapp.fleetconfigs.FleetSourceTags
import com.diegonmarcos.superapp.fleetconfigs.UpdateDecl
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.testshots.Shots
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.Json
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

/**
 * #2497 the Html-Js source is the owner's page byte for byte and is what build.json::web_js publishes; Settings > Source over a fixture
 * release shows every published asset's commit and version and offers Launch (rendered into app/build/c3-2497, a Ship artifact).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SourceShots2497Test {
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

    @Test fun `the Html-Js source is the owner's page and build json publishes it`() {
        val web = Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "build.json").readText()).jsonObject.getValue("web_js").jsonObject
        assertEquals("Cloud-C3.html.zip", web.getValue("gh_asset").jsonPrimitive.content)
        val page = File(FleetFixtures.moduleDir(), web.getValue("dir").jsonPrimitive.content + "/" + web.getValue("entry").jsonPrimitive.content)
        // the owner's file (ticket #2497); a later change of the page moves this pin with it
        val sha = MessageDigest.getInstance("SHA-256").digest(page.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals("b5c625be3d9e48ff8c75bbfa805dc1acd2e435695ae678770bebb86cf2095381", sha)
    }

    @Test fun `Source shows the commit and version of every published asset`() {
        val decl = FleetConfigs.parse("""{"sha":"85fb17c4bd3a","version":"0.3.0-dev","app":"ac_cloud-c3"}""")
            .copy(update = UpdateDecl("diegonmarcos/cloudy-u-android", "latest", mapOf("arm64-v8a" to "Cloud-C3.apk"), "ac_cloud-c3"))
        val names = listOf("Cloud-C3.apk", "Cloud-C3.wasm.zip", "Cloud-C3.html.zip")
        val release = (names + names.map { "$it.source" }).joinToString(",", "{\"assets\":[", "]}") {
            "{\"name\":\"$it\",\"updated_at\":\"2026-12-30T09:37:13Z\",\"browser_download_url\":\"https://x/$it\"}"
        }
        compose.setContent {
            val c = ThemeBackground.colors(true)
            Box(Modifier.fillMaxSize().background(c.top)) {
                FleetSourcePage(
                    decl, c, FleetHost(FleetOs.Android, FleetArch.Arm),
                    get = { if ("releases/tags" in it) release else """{"android":{"version_name":"0.3.0-dev"}}""" },
                    commitOf = { "85fb17c4bd3a54c360ce21eecf5d152cf3c4dcd5" },
                    // on Android each asset's own sidecar is asked (no release JSON): the three published ones answer, every other one is a 404
                    probe = { url -> if (names.any { url.endsWith("/$it.source") }) FleetReply(200, "85fb17c4bd3a54c360ce21eecf5d152cf3c4dcd5") else FleetReply(404) },
                )
            }
        }
        compose.waitForIdle()
        val png = File(FleetFixtures.moduleDir(), "app/build/c3-2497").apply { mkdirs() }.resolve("source.png")
        compose.runOnUiThread { Shots.save(Shots.window(compose.activity.window.decorView), png) }
        assertTrue(png.length() > 5_000)
        assertEquals(3, compose.onAllNodesWithText("85fb17c4bd3a").fetchSemanticsNodes().size)
        for (kind in listOf(FleetBuildKind.HtmlWasm, FleetBuildKind.HtmlJs)) {
            assertEquals(1, compose.onAllNodesWithTag(FleetSourceTags.launch(FleetBuildOption(kind, null))).fetchSemanticsNodes().size)
        }
    }
}
