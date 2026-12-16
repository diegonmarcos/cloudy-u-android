package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2148 - Cloud ▸ WebApps is ONLY the Kotlin/Wasm web builds of the Cloud APKs, as the Cloud ▸ Apps icon grid, with no child pages and no
 * second tab row. Phone ▸ WebApps is a different page (the site route phone/webapps/) and declares the same "no child pages".
 *
 *   G1 field parity with the pre-regression list: all 17 web builds, each with the label and glyph of its Apps tile and its web link
 *   G2 the page is drawn by GroupedTilesFragment from its own group: every icon present, no Quickmarks banner, no Actions, no All Apps
 *   G3 no second tab row: the page itself draws no tab strip, and Sections parses it (and Phone WebApps) with no child pages, no tabs, no hub
 *   G4 Cloud ▸ WebApps and Phone ▸ WebApps are different pages with different sources: no phone-web link in the Cloud grid, Phone keeps its site route
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class WebAppsGridTest : KitPageHarness() {

    /** (app id, label, glyph): the Cloud APKs with a Kotlin/Wasm web build (the cloud-webapps site's wasm list, pre-regression). */
    private val expected = listOf(
        Triple("cloud-dialer", "Dialer", "ic_p_dialer"), Triple("cloud-myterminal", "MyTerm.", "ic_code"), Triple("cloud-code", "Code", "ic_ide"),
        Triple("cloud-nav", "Navigation", "ic_nav"), Triple("cloud-news", "News", "ic_rss"), Triple("cloud-wallet", "Wallet", "ic_wallet"),
        Triple("cloud-me", "Me", "ic_vcard"), Triple("cloud-browser", "Browser", "ic_world"), Triple("cloud-vault", "Vault", "ic_vault"),
        Triple("cloud-office", "Office", "ic_sheets"), Triple("cloud-camera", "Camera", "ic_camera"), Triple("cloud-notes", "Notes", "ic_notes"),
        Triple("cloud-search", "Search", "ic_cloud_search"), Triple("cloud-tools-small-llms", "Tools", "ic_tools_small_llms"),
        Triple("cloud-store", "Store", "ic_refresh"), Triple("cloud-account", "Account", "ic_p_accounts"), Triple("cloud-drive", "Drive", "ic_drive"),
    )
    private val base = "https://diegonmarcos.github.io/cloud-web/apps/"
    private val cloud get() = Sections.byId("cloud")!!
    private val groups get() = cloud.tileGroupsByPage["webapps"].orEmpty()
    private val tiles get() = groups.flatMap { it.tiles }

    @Test fun `G1 every Cloud APK web build is there with its Apps label, glyph and link`() {
        assertEquals("one group", 1, groups.size)
        assertEquals("exactly the Cloud APK web builds", expected.map { "webapp-${it.first}" }, tiles.map { it.id })
        val apps = cloud.tileGroups.flatMap { it.destinations }.filter { it.target.startsWith("extapp:") && '#' !in it.target }.groupBy { it.target.removePrefix("extapp:") }.mapValues { it.value.first() }   // an app may have several tiles (Account and Profile): the grid takes the FIRST, as Sections does
        for ((app, label, icon) in expected) {
            val t = tiles.first { it.id == "webapp-$app" }
            assertEquals("$app label", label, t.label)
            assertEquals("$app glyph", icon, t.iconName)
            assertEquals("$app link", "$base$app/", t.target)
            assertEquals("$app has the label of its Cloud Apps tile", apps[app]!!.label, t.label)
            assertEquals("$app has the glyph of its Cloud Apps tile", apps[app]!!.iconName, t.iconName)
        }
    }

    @Test fun `G2 the page draws every web build icon as the Cloud Apps grid and nothing of the Apps page extras`() {
        show(GroupedTilesFragment.newInstance("cloud", pageId = "webapps"))
        compose.onNodeWithTag(GroupedTilesFragment.TAG_LIST).assertExists()
        compose.onNodeWithTag(GroupedTilesFragment.groupTag("WebApps")).assertExists()
        for (t in tiles) compose.onNodeWithTag(GroupedTilesFragment.tileTag(t.target)).assertExists()
        compose.onAllNodesWithTag(GroupedTilesFragment.groupTag("Quickmarks")).assertCountEquals(0)
        compose.onAllNodesWithTag(GroupedTilesFragment.groupTag("Actions")).assertCountEquals(0)
        compose.onAllNodesWithTag(GroupedTilesFragment.groupTag("All Apps")).assertCountEquals(0)
        compose.onAllNodesWithTag(GroupedTilesFragment.TAG_RECENT_EMPTY).assertCountEquals(0)
    }

    @Test fun `G3 no second tab row on Cloud or Phone WebApps`() {
        show(GroupedTilesFragment.newInstance("cloud", pageId = "webapps"))
        compose.onAllNodesWithTag(PageTabsTags.STRIP).assertCountEquals(0)
        for ((sec, expectedFlag) in listOf("cloud" to true, "phone" to true)) {
            val p = Sections.byId(sec)!!.allPages.first { it.id == "webapps" }
            assertEquals("$sec/webapps declares no_subtabs", expectedFlag, p.noSubtabs)
            assertTrue("$sec/webapps has no child pages", p.subPages.isEmpty())
            assertTrue("$sec/webapps has no tab strip of its own", p.tabs.isEmpty())
            assertTrue("$sec/webapps has no hub", p.hubSections.isEmpty())
        }
        // the Cloud tab row is the section's own, one row of App | WebApps | Setup
        assertEquals(listOf("apps", "webapps", "configs"), cloud.pages.map { it.id })
        assertEquals(listOf("App", "WebApps", "Setup"), cloud.pages.map { it.label })
        assertTrue("Cloud WebApps is the native grid, not a site pane", cloud.pages.first { it.id == "webapps" }.let { it.url.isBlank() && it.facet })
    }

    @Test fun `G4 Cloud WebApps and Phone WebApps are different pages with different sources`() {
        val phone = Sections.byId("phone")!!.pages.first { it.id == "webapps" }
        assertEquals("https://diegonmarcos.github.io/cloud-webapps/phone/webapps/?embed=1", phone.url)
        assertFalse("Phone WebApps is not the native Cloud grid", phone.facet)
        assertTrue("Phone declares no group of the Cloud grid", Sections.byId("phone")!!.tileGroupsByPage["webapps"].isNullOrEmpty())
        val phoneApps = Sections.byId("phone")!!.pages.map { it.id }
        assertEquals(listOf("apps", "webapps", "configs"), phoneApps)
        assertTrue("every Cloud WebApps link is a Cloud APK web build", tiles.all { it.target.startsWith(base) })
        assertTrue("the Cloud WebApps page does not carry the phone site route", cloud.pages.first { it.id == "webapps" }.url.isBlank())
    }
}
