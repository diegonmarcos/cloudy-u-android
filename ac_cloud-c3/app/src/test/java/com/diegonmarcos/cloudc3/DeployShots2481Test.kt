package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.DeployActions
import com.diegonmarcos.cloudc3.pages.DeployActionsScreen
import com.diegonmarcos.cloudc3.pages.DeployBins
import com.diegonmarcos.cloudc3.pages.DeployOverview
import com.diegonmarcos.cloudc3.pages.DeployWebapps
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.DeploysPage
import com.diegonmarcos.cloudc3.pages.DeploysScreen
import com.diegonmarcos.cloudc3.pages.DeploysTags
import com.diegonmarcos.cloudc3.pages.DeploysUi
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.testshots.Shots
import java.io.File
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

/** #2481 a screenshot of every Deploys page over seeded sources, drawn by the shared screens; written to app/build/c3-2481 (a Ship artifact). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeployShots2481Test {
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

    private val now = Deploys2481Fixture.NOW

    private fun shoot(name: String, content: @Composable () -> Unit, act: () -> Unit = {}) {
        val palette = c3KitPalette(RuntimeEnvironment.getApplication())
        compose.setContent { CloudKitTheme(palette) { Box(Modifier.fillMaxSize().background(palette.surface)) { content() } } }
        compose.waitForIdle()
        act()
        compose.waitForIdle()
        val out = File(FleetFixtures.moduleDir(), "app/build/c3-2481")
        compose.runOnUiThread { Shots.save(Shots.window(compose.activity.window.decorView), File(out, "$name.png")) }
    }

    @Composable
    private fun Table(ui: DeploysUi) = DeploysScreen(ui, "host", {}, {}, { "" }, {}, detailHost = { _, c -> c() })

    private fun ui(page: DeploysModel.Page) = DeploysPage.ui(page, Deploys2481Fixture.input(), Deploys2481Fixture.containerReads(), false)

    @Test
    fun `containers overview`() = shoot("containers-overview", { DeployOverview(DeploysPage.compareUi(Deploys2481Fixture.input(), Deploys2481Fixture.containerReads(), false)) {} })

    @Test
    fun `containers declared vs deployed, sorted by a column and a row expanded`() {
        val ui = DeploysPage.compareUi(Deploys2481Fixture.input(), Deploys2481Fixture.containerReads(), false)
        val key = ui.items.first { it.name == "alpha" }.key
        shoot("containers-compare", { Table(ui) }) {
            compose.onNodeWithTag(DeploysTags.sort("name")).performClick()
            compose.onNodeWithTag(DeploysTags.expand(key)).performClick()
            compose.onNodeWithTag(DeploysTags.panel(key)).assertExists()
        }
    }

    @Test
    fun `containers declared`() = shoot("containers-declared", { Table(ui(DeploysModel.Page.DECLARED)) })

    @Test
    fun `containers deployed`() = shoot("containers-deployed", { Table(ui(DeploysModel.Page.DEPLOYED)) })

    @Test
    fun actions() {
        val engines = DeployActions.parse(File(FleetFixtures.moduleDir(), "data/deploy_engines.json").readText())
        val reads = mapOf(StoresBoard.ghRuns("cloudy-u-android") to Deploys2481Fixture.binReads().getValue(StoresBoard.ghRuns("cloudy-u-android")))
        shoot("actions", { DeployActionsScreen(DeployActions.rows(engines, reads, now), emptyList(), now, "", false, {}, {}, {}) })
    }

    private fun webapps(shelf: DeployWebapps.Shelf) {
        val doc = DeployWebapps.parse(File(FleetFixtures.moduleDir(), "data/webapps_declared.json").readText())
        val items = DeployWebapps.items(DeploysModel.Page.DEPLOYED, shelf, doc, emptyMap())
        shoot("webapps-${shelf.id}", { Table(DeploysUi(DeploysModel.Page.DEPLOYED, items, DeployWebapps.summary(DeploysModel.Page.DEPLOYED, items), "06:41", "seeded", "", shelf = shelf, nowS = now / 1000)) })
    }

    @Test
    fun `webapps js`() = webapps(DeployWebapps.Shelf.JS)

    @Test
    fun `webapps wasm`() = webapps(DeployWebapps.Shelf.WASM)

    private fun bins(kind: DeployBins.Kind) {
        val items = DeployBins.items(kind, Deploys2481Fixture.binReads(), now)
        shoot("bin-${kind.id}", { Table(DeploysUi(DeploysModel.Page.DEPLOYED, items, DeployBins.summary(kind, items, now), "06:41", "seeded", "",
            cols = DeployBins.columns(kind), chips = DeployBins.chips(kind), title = kind.title, nowS = now / 1000, map = false)) })
    }

    @Test
    fun `bin apk`() = bins(DeployBins.Kind.APK)

    @Test
    fun `bin deb`() = bins(DeployBins.Kind.DEB)
}
