package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.bottomnav.TopBarTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The shell's chrome, DRIVEN: the shared top bar over the page and the island, with this repository's own baked
 * declarations. The page is a stub, so what is asserted is the chrome: the bar (title, no hamburger, AI, Settings),
 * the drawer tree, the start page and the island's order.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class C3ShellComposeTest {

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

    private val opened = mutableListOf<C3Nav.Target>()
    private var accounts = 0
    private var configs = 0

    private fun show(tab: String? = C3Nav.start(Declarations.nav, Declarations.aliases)!!.section, page: String? = null) {
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                C3Chrome(
                    selectedTab = tab, selectedPage = page,
                    onOpen = { opened += it }, onAccount = { accounts++ }, onConfigs = { configs++ },
                    aiPanel = { Text("the shared chat", Modifier.testTag("ai_body")) },
                ) { Text("page body", Modifier.testTag("page_body")) }
            }
        }
        compose.waitForIdle()
    }

    /** A row inside the title dropdown's own scroll: brought into view first. */
    private fun tapIn(tag: String) { compose.onNodeWithTag(tag).performScrollTo().performClick(); compose.waitForIdle() }
    private fun tap(tag: String) { compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }
    private fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    // ── the top bar ──────────────────────────────────────────────────────────────────────

    @Test
    fun `the first row is the shared top bar, declared in build json`() {
        val decl = Declarations.topBar
        assertTrue("ui.top_bar must be baked", decl != null)
        assertTrue(decl!!.drawer && decl.ai)
        assertEquals(listOf("account", "configs"), decl.settings)
        assertTrue(decl.problems().isEmpty())
        show()
        // #1154 spec change: AI, Profile and Configs are three plain icons (no Settings dropdown any more)
        for (tag in listOf(TopBarTags.BAR, TopBarTags.TITLE, TopBarTags.AI, com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.HOME, TopBarTags.CONFIGS)) {
            compose.onNodeWithTag(tag).assertIsDisplayed()
        }
        assertFalse(exists(TopBarTags.SETTINGS))
        assertFalse("no hamburger: the drawer moved into the title dropdown", exists(TopBarTags.MENU))
        compose.onNodeWithTag("page_body").assertIsDisplayed()
    }

    @Test
    fun `AI opens the shared chat panel`() {
        show()
        assertFalse(exists("ai_body"))
        tap(TopBarTags.AI)
        compose.onNodeWithTag("ai_body").assertIsDisplayed()
    }

    @Test
    fun `Profile and Configs are plain icons and each is wired`() {
        show()
        tap(TopBarTags.CONFIGS)
        tap(com.diegonmarcos.superapp.fleetconfigs.FleetSettingsTags.parent(com.diegonmarcos.superapp.fleetconfigs.FleetSettingsPage.Profile))
        assertEquals(1, accounts)
        tap(TopBarTags.CONFIGS)
        tap(com.diegonmarcos.superapp.fleetconfigs.FleetSettingsTags.parent(com.diegonmarcos.superapp.fleetconfigs.FleetSettingsPage.AppsConfigs))
        assertEquals(1, configs)
    }

    @Test
    fun `the title island lists the open section's tree and a pick opens that place`() {
        val start = C3Nav.start(Declarations.nav, Declarations.aliases)!!.section
        show(start)
        val section = Declarations.nav.section(start)!!
        tap(TopBarTags.TITLE)
        compose.onNodeWithTag(com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.entry(section.id)).assertIsDisplayed()
        val page = section.pages.firstOrNull() ?: return
        tap(com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.entry(page.id))
        assertEquals(C3Nav.Target(section.id, page.id), opened.last())
    }

    // ── the island ───────────────────────────────────────────────────────────────────────

    /** libs:bottomnav's own tag for an island item (internal there, so spelled here). */
    private fun item(id: String) = "bottomnav_item_$id"

    @Test
    fun `the island reads Infra, Network, Projects, Home, Stores, Obsv left to right, with no Configs`() {
        show()
        val ids = listOf("infra", "network", "projects", "agi", "stores", "ops")
        assertEquals(ids, Declarations.nav.bottomNav)
        assertEquals(listOf("Infra", "Network", "Projects", "AGI", "Stores", "Obsv"), Declarations.tabs.map { it.label })
        val lefts = ids.map { compose.onNodeWithTag(item(it)).fetchSemanticsNode().boundsInRoot.left }
        assertEquals("island order", lefts.sorted(), lefts)
        assertEquals(6, lefts.toSet().size)
        assertFalse("#2499 Home is off the bar", exists(item("home")))
        assertFalse("Configs is off the bar", exists(item("configs")))
    }

    @Test
    fun `tapping an island item opens that tab`() {
        show()
        tap(item("infra"))
        assertEquals(listOf(C3Nav.Target("infra")), opened)
    }

    @Test
    fun `the app starts on Home`() {
        val start = C3Nav.start(Declarations.nav, Declarations.aliases)!!
        assertEquals("home", start.section)
        assertEquals("home", Declarations.defaultTab)
    }

    // ── the title dropdown (the former drawer) ───────────────────────────────────────────────────────────────────────

    // #1850 the generic drawer slot left the dropdown (it repeated the pages); every section is a Parent Page
    // (Url-Uri, Configs through Settings / Configs) and the open section's pages are its Siblings.
    private fun parentPage(sectionId: String) = com.diegonmarcos.superapp.navbartop1.UrlUriTags.entry(
        if (sectionId == com.diegonmarcos.superapp.bottomnav.UrlUriIds.CONFIGS) com.diegonmarcos.superapp.bottomnav.UrlUriIds.CONFIGS
        else com.diegonmarcos.superapp.bottomnav.UrlUriIds.section(sectionId))

    @Test
    fun `the title dropdown reaches every section and the open section's pages, tappable`() {
        val start = C3Nav.start(Declarations.nav, Declarations.aliases)!!.section
        show(start)
        assertFalse(exists(com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.DROPDOWN))
        tap(TopBarTags.TITLE)
        compose.onNodeWithTag(com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.DROPDOWN).assertIsDisplayed()
        // #2250 a section drawn inside a parent (Topology, under Infra > Diagrams) is listed there, not as a Parent Page of its own
        assertFalse(exists(parentPage("topology")))
        for (s in NavHierarchy.tree(Declarations.nav, Declarations.hierarchy)) assertTrue("section ${s.id} is a Parent Page", exists(parentPage(s.id)))
        for (p in Declarations.nav.section(start)!!.pages) assertTrue("page $start/${p.id} is in the open section's tree", exists(com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.entry(p.id)))
    }

    @Test
    fun `a tree page opens its section and page, and closes the dropdown`() {
        // the dropdown lists the children of the page shown: Diagrams holds the Topology pages
        show("infra", "infra_diagrams")
        tap(TopBarTags.TITLE)
        val page = Declarations.nav.section("topology")!!.pages.first()
        tapIn(com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.entry(page.id))
        assertEquals(C3Nav.Target("infra", page.id), opened.last())
        assertFalse("the dropdown closes after a tap", exists(com.diegonmarcos.superapp.navbartop1.TopFirstRowTags.DROPDOWN))
    }

    @Test
    fun `a Parent Page opens the section`() {
        show()
        tap(TopBarTags.TITLE)
        tapIn(parentPage("ops"))
        assertEquals(C3Nav.Target("ops"), opened.last())
    }

    @Test
    fun `Configs is reachable from the title dropdown though it is off the island`() {
        show()
        tap(TopBarTags.TITLE)
        assertTrue(exists(parentPage("configs")))
        tapIn(parentPage("configs"))
        assertTrue("Settings / Configs opens this app's Configs", configs == 1 || opened.lastOrNull() == C3Nav.Target("configs"))
    }
}
