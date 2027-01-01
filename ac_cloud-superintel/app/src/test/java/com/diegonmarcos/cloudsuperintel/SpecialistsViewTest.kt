package com.diegonmarcos.cloudsuperintel

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.cloudsuperintel.forum.ForumFixture
import com.diegonmarcos.cloudsuperintel.ui.SpecialistsTags
import com.diegonmarcos.cloudsuperintel.ui.SpecialistsView
import com.diegonmarcos.superapp.fleetdata.MlCatalog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** #2336 Cloud SI draws every row of the catalogue (the same file Cloud C3's AgiAndHealingTest renders). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-420dpi")
class SpecialistsViewTest {
    @get:org.junit.Rule val resourcesContext = com.diegonmarcos.cloudsuperintel.ComposeResourcesContext()
    @get:Rule val compose = createComposeRule()

    private val catalog = MlCatalog.parse(File("../../data/fleet/ml-catalog.json").readText())

    private fun draws(tier: String) {
        val rows = Specialists.page(tier, catalog, null) { false }
        compose.setContent { SpecialistsView(tier = tier, theme = ForumFixture.theme(dark = true), catalog = catalog, rows = rows, gatewayKnown = false) }
        catalog.tier(tier).forEach { compose.onNodeWithTag(SpecialistsTags.ROW + it.id).assertExists() }
        compose.onNodeWithTag(SpecialistsTags.VERB + "install").assertExists()
    }

    @Test fun everyLiteRowIsDrawn() = draws(Specialists.LITE)

    @Test fun everyTinyRowIsDrawn() = draws(Specialists.TINY)
}
