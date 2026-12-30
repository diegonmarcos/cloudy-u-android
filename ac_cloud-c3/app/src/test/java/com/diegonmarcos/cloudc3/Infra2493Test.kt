package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.cloudc3.pages.C3PageState
import com.diegonmarcos.cloudc3.pages.C3PagedRows
import com.diegonmarcos.cloudc3.pages.C3ParentRows
import com.diegonmarcos.cloudc3.pages.FleetLiveState
import com.diegonmarcos.cloudc3.pages.InfraSectionScreen
import com.diegonmarcos.cloudc3.pages.InfraSections
import com.diegonmarcos.cloudc3.pages.asRows
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.superapp.navbartop2.SecondRowGroupTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.testshots.Shots
import java.io.File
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
 * #2493 Infra draws the picked parent's groups as the shared horizontal rows: every parent yields its declared groups in order, and Providers is
 * rendered at phone size (parents row, one row per group, the page under them) into app/build/c3-2493, a Ship artifact.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Infra2493Test {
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

    @Test
    fun `every row parent draws its declared groups as horizontal rows`() {
        val rows = C3ParentRows("infra")
        Declarations.hierarchy.parentsOf("infra").filter { it.hosts.isBlank() }.forEach { p ->
            rows.restore(p.id, hasSelection = true) {}
            assertEquals(p.label, p.groups, rows.section().asRows()!!.groups.map { it.id })
        }
    }

    @Test
    fun `providers is drawn under horizontal rows`() {
        val parents = C3ParentRows("infra")
        val state = C3PageState({ Declarations.infraPages }).apply { select(InfraSections.PROVIDERS) }
        val palette = c3KitPalette(RuntimeEnvironment.getApplication())
        compose.setContent {
            CloudKitTheme(palette) {
                Column(Modifier.fillMaxSize().background(palette.surface)) {
                    parents.Strip { state.select(it) }
                    C3PagedRows(declared = Declarations.infraPages, state = state, grouped = parents.section().asRows()) { id, _, _, _, modifier ->
                        Column(modifier) { InfraSectionScreen(id, FleetFixtures.slice(), FleetLiveState()) }
                    }
                }
            }
        }
        compose.waitForIdle()
        val out = File(FleetFixtures.moduleDir(), "app/build/c3-2493").apply { mkdirs() }
        compose.runOnUiThread { Shots.save(Shots.window(compose.activity.window.decorView), File(out, "infra-providers.png")) }
        assertTrue(File(out, "infra-providers.png").length() > 10_000)
        listOf("prov_services", "prov_domains", "prov_self").forEach { compose.onNodeWithTag(SecondRowGroupTags.row(it)).assertExists() }
        compose.onAllNodesWithTag(SecondRowGroupTags.row("hosts_users")).assertCountEquals(0)
    }
}
