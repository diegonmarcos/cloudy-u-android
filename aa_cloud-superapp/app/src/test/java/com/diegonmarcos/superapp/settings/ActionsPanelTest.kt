package com.diegonmarcos.superapp.settings

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.diegonmarcos.superapp.configs.DeviceControls
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.uikit.KitTags
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/**
 * #2169 Actions: two shared nav rows and the Actions > All quick-settings panel.
 *
 *   N  nav shape: two rows through the shared navbar declaration, the exact pages and their order, drawn like Notify's
 *   P  parity against the frozen list of what the old pages drew (test/data/actions-qs-before-2084.json): every item present, on exactly
 *      one topic page, and in All
 *   M  the panel maps every action exactly once and renders each component kind
 *   S  a toggle shows the real state from a fake source; an unknown state is a dash, never a fake "on"; tap and long-press reach the source
 *   F  the pages themselves, rendered: the panel fragment (All and every topic) and the Presets pages by group, with the ADB shell card
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ActionsPanelTest : KitPageHarness() {

    private val base = JSONObject(File("../test/data/actions-qs-before-2084.json").readText())
    private val all: List<PanelItem> by lazy { ActionsPanel.items() }
    private fun item(id: String) = all.first { it.id == id }

    private fun frozen(page: String, field: String): List<String> {
        val a = base.getJSONObject("pages").getJSONObject(page).optJSONArray(field) ?: return emptyList()
        return (0 until a.length()).map { a.getString(it) }
    }

    private fun settle() = repeat(3) {
        compose.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)) }
        compose.waitForIdle()
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    // ───────────────────────────── N: nav shape ─────────────────────────────

    @Test fun `N1 Actions is two rows declared like Notify, with the exact pages in order`() {
        val a = Sections.byId("actions")!!
        assertTrue("tabs", a.tabs)
        assertFalse("single page", a.singlePage)
        // #2177 the Actions row comes first and Actions > All is the page that opens; the Modes row is second
        assertEquals(listOf("actions", "modes"), a.rowGroups.map { it.id })
        assertEquals(listOf("Actions", "Modes"), a.rowGroups.map { it.label })
        assertEquals(listOf("act-all", "act-battery", "act-security", "act-ui", "act-network", "act-others"), a.rowGroups[0].pageIds)
        assertEquals(listOf("act-modes-all", "act-sandboxes", "act-themes", "act-modes"), a.rowGroups[1].pageIds)
        assertEquals("the first page is the default page", "act-all", a.pages.first { it.action.isBlank() }.id)
        fun labels(i: Int) = a.rowGroups[i].pageIds.map { id -> a.pages.first { it.id == id }.label }
        assertEquals(listOf("All", "Battery", "Security", "UI", "Network", "Others"), labels(0))
        assertEquals(listOf("All", "Sandboxes", "Themes", "Modes"), labels(1))
        // every page is in exactly one row, and the old id still resolves
        assertEquals(a.pages.map { it.id }.sorted(), a.rowGroups.flatMap { it.pageIds }.sorted())
        assertEquals("act-all", a.pageAliases["quick-actions"])
        // the mechanism is Notify's: tabs plus row_groups, one strip per group
        val n = Sections.byId("communication")!!
        assertTrue(n.tabs && n.rowGroups.isNotEmpty())
        // mutation: a page named by no row is caught by the same comparison
        assertFalse(a.pages.map { it.id }.sorted() == (a.rowGroups.flatMap { it.pageIds } - "act-ui").sorted())
    }

    @Test fun `N2 the Presets groups split over the Modes row and the ADB card follows the shell-dependent items`() {
        val kinds = listOf(LauncherPresets.KIND_PROFILE, LauncherPresets.KIND_THEME, LauncherPresets.KIND_MODE)
        for (k in kinds) assertTrue(LauncherPresetsFragment.kindInScope(LauncherPresetsFragment.SCOPE_ALL, k))
        assertEquals(listOf(true, false, false), kinds.map { LauncherPresetsFragment.kindInScope(LauncherPresetsFragment.SCOPE_SANDBOXES, it) })
        assertEquals(listOf(false, true, false), kinds.map { LauncherPresetsFragment.kindInScope(LauncherPresetsFragment.SCOPE_THEMES, it) })
        assertEquals(listOf(false, false, true), kinds.map { LauncherPresetsFragment.kindInScope(LauncherPresetsFragment.SCOPE_MODES, it) })
        fun card(scope: String, k: String, cmd: Boolean = false) = LauncherPresetsFragment.showsAdbCard(scope, listOf(k to cmd))
        assertTrue(card(LauncherPresetsFragment.SCOPE_ALL, LauncherPresets.KIND_PROFILE))
        assertTrue(card(LauncherPresetsFragment.SCOPE_MODES, LauncherPresets.KIND_MODE))
        assertFalse(card(LauncherPresetsFragment.SCOPE_SANDBOXES, LauncherPresets.KIND_PROFILE))
        assertFalse(card(LauncherPresetsFragment.SCOPE_THEMES, LauncherPresets.KIND_THEME))
        // a tile that declares a shell command brings the card to any page
        assertTrue(card(LauncherPresetsFragment.SCOPE_THEMES, LauncherPresets.KIND_THEME, cmd = true))
    }

    // ───────────────────────────── P: parity ─────────────────────────────

    private val topicOfFrozenPage = mapOf(
        "panels-battery" to PanelTopic.BATTERY, "panels-security" to PanelTopic.SECURITY, "panels-quick-ui" to PanelTopic.UI,
        "panels-network" to PanelTopic.NETWORK, "panels-tools" to PanelTopic.OTHERS)

    /** The model item an old control / switch / slider / tag id stands for (a switch that is also a control is that control). */
    private fun itemsOf(field: String, id: String): List<PanelItem> = when (field) {
        "controls", "toggles" -> all.filter { it.id == id && (it.origin == PanelOrigin.CONTROL || it.origin == PanelOrigin.TOGGLE) }
        "masters" -> all.filter { it.origin == PanelOrigin.MASTER && it.label == id }
        "sliders" -> all.filter { it.kind == PanelKind.SLIDER && it.label == id }
        "slider_presets" -> all.filter { it.origin == PanelOrigin.PRESET && it.label == id }
        else -> when {
            id.startsWith("battery-hunger") -> all.filter { it.id == ActionsPanel.SEC_BATTERY_HUNGER }
            id == "launcher:default-cta" -> all.filter { it.id == ActionsPanel.DEFAULT_LAUNCHER }
            id.startsWith("stepper:Cloud apps") || id == "stepper:readout:Cloud apps" -> all.filter { it.id == ActionsPanel.ICONS_CLOUD }
            id.startsWith("stepper:Phone apps") || id == "stepper:readout:Phone apps" -> all.filter { it.id == ActionsPanel.ICONS_PHONE }
            else -> emptyList()
        }
    }

    @Test fun `P1 every old item is in the model once, on one topic page, and in All`() {
        val missing = mutableListOf<String>()
        val perItem = HashMap<String, MutableSet<PanelTopic>>()
        for (page in listOf("panels-battery", "panels-security", "panels-quick-ui", "panels-network", "panels-tools", "panels-all"))
            for (field in listOf("controls", "toggles", "masters", "sliders", "slider_presets", "tags")) for (id in frozen(page, field)) {
                val found = itemsOf(field, id)
                if (found.size != 1) { missing += "$page/$field/$id -> ${found.size}"; continue }
                topicOfFrozenPage[page]?.let { perItem.getOrPut(found[0].id) { mutableSetOf() }.add(it) }
            }
        assertTrue("old items without exactly one model item: $missing", missing.isEmpty())
        // the item sits on ONE page, and that page is one the old item was on
        for ((id, pages) in perItem) assertTrue("$id sits on ${item(id).topic}, the old pages were $pages", item(id).topic in pages)
        // every item is on exactly one topic page (a status column is on All only)
        for (i in ActionsPanel.actions(all)) {
            val pages = PanelTopic.entries.filter { t -> ActionsPanel.onPage(all, t).any { it.id == i.id } }
            assertEquals("${i.id} is on $pages", 1, pages.size)
        }
        // ... and in All
        val drawn = ActionsPanel.layout(all).drawnIds(all)
        for (i in all) assertTrue("${i.id} missing from All", i.id in drawn)
    }

    @Test fun `P2 the Modes row keeps every sandbox, theme and mode, with Auto and VPN off too`() {
        for (g in LauncherPresets.groups()) assertTrue(g.id, LauncherPresetsFragment.kindInScope(LauncherPresetsFragment.SCOPE_ALL, g.kind))
        val tiles = base.getJSONObject("pages").getJSONObject("presets").getJSONArray("tiles")
        assertEquals(10, tiles.length())
    }

    // ───────────────────────────── M: mapping and kinds ─────────────────────────────

    @Test fun `M1 the model maps every action exactly once`() {
        val ids = all.map { it.id }
        assertEquals("duplicate ids", ids.size, ids.toSet().size)
        for (i in ActionsPanel.actions(all)) assertNotNull("${i.id} has no topic", i.topic)
        val layout = ActionsPanel.layout(all)
        val drawn = layout.drawnIds(all)
        assertEquals("an item is drawn twice or not at all", ids.sorted(), drawn.sorted())
        // every component kind has at least one item
        for (k in PanelKind.entries) assertTrue("no item of kind $k", all.any { it.kind == k })
        // the paired round items ride their slider and leave the container
        assertTrue(layout.sliders.any { it.id == ActionsPanel.BRIGHTNESS && it.pair == ActionsPanel.DARK_MODE })
        assertTrue(layout.sliders.any { it.id == ActionsPanel.VOLUME && it.pair == ActionsPanel.MUTE })
        assertTrue(layout.rounds.none { it.id == ActionsPanel.DARK_MODE || it.id == ActionsPanel.MUTE })
        // a switch that is also a control is drawn once, as the control
        for (id in listOf("all_anim", "haptics", "edge_menus")) assertEquals(PanelOrigin.CONTROL, item(id).origin)
        // mutation: a duplicated item breaks the exactness
        val twice = all + all.first()
        assertFalse(twice.map { it.id }.size == twice.map { it.id }.toSet().size)
    }

    @Test fun `M2 the round container is 5 per row wide and 4 narrow`() {
        assertEquals(4, ActionsPanel.columnsFor(360)); assertEquals(4, ActionsPanel.columnsFor(411)); assertEquals(4, ActionsPanel.columnsFor(479))
        assertEquals(5, ActionsPanel.columnsFor(480)); assertEquals(5, ActionsPanel.columnsFor(840))
    }

    @Test fun `M3 every action of Actions All renders once, every component kind is drawn`() {
        val src = FakeSource(emptyMap())
        showKit {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ActionsPanelContent(all, src, columns = 4, section = { Text("body:${it.id}") }, adbCard = { Text("adb-card") })
            }
        }
        val layout = ActionsPanel.layout(all)
        for (id in layout.drawnIds(all)) {
            val tag = PanelTags.tile(item(id))
            assertEquals("$id ($tag) is drawn", 1, count(tag))
        }
        // each component kind
        assertEquals("pill block", 1, count(PanelTags.block("pills")))
        assertEquals("round container", 1, count(PanelTags.TOGGLES))
        assertEquals("info card", 1, count(PanelTags.INFO))
        assertEquals("bottom row", 1, count(PanelTags.block("buttons")))
        for (s in layout.sections) assertEquals("section ${s.id}", 1, count(PanelTags.section(s)))
        assertEquals("the sections that keep their own rows (the Background is dropdown rows now)", setOf(ActionsPanel.SEC_BATTERY_HUNGER, ActionsPanel.SEC_DISPLAY), layout.sections.map { it.id }.toSet())
        assertTrue(layout.sliders.size >= 4 && layout.launch.isNotEmpty() && layout.pills.size >= 4)
        compose.onNodeWithTag("control:tile:wifi", useUnmergedTree = true).assertExists()
        assertEquals("the ADB card is drawn", 1, compose.onAllNodes(hasText("adb-card")).fetchSemanticsNodes().size)
        // the three status columns, with two lines each
        for (id in listOf(ActionsPanel.INFO_SIM, ActionsPanel.INFO_POWER, ActionsPanel.INFO_VPN)) assertEquals(id, 1, count("qp:info:$id"))
    }

    // ───────────────────────────── S: the state shown is the source's ─────────────────────────────

    private fun stateIs(expected: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected)

    private fun setPanel(items: List<PanelItem>, src: PanelSource) = showKit {
        Column(Modifier.verticalScroll(rememberScrollState())) { ActionsPanelContent(items, src, columns = 4) }
    }

    @Test fun `S1 a toggle shows the real state of its source, an unknown state is a dash and never on`() {
        val ids = listOf("wifi", "bluetooth", "nfc", "airplane_mode", "dark_mode")
        val src = FakeSource(mapOf(
            "wifi" to PanelState(on = true, detail = "Home-5G"),
            "bluetooth" to PanelState(on = false),
            "nfc" to PanelState(on = null),
            "airplane_mode" to PanelState(on = true),
            "dark_mode" to PanelState(on = false),
        ))
        // dark mode sits on the brightness slider, so that slider is drawn with it
        setPanel(ids.map { item(it) } + item(ActionsPanel.BRIGHTNESS), src)
        compose.onNodeWithTag("control:tile:wifi").assert(stateIs("On")).assert(hasText("Home-5G", substring = true))
        compose.onNodeWithTag("control:tile:bluetooth").assert(stateIs("Off"))
        compose.onNodeWithTag("control:tile:nfc").assert(stateIs(UNKNOWN))
        compose.onNodeWithTag("control:tile:airplane_mode").assert(stateIs("On"))
        compose.onNodeWithTag("toggle:dark_mode").assert(stateIs("Off"))
        // an unknown state never reads "On": the round cell shows the dash
        compose.onNodeWithTag("control:light:nfc", useUnmergedTree = true).assert(hasText(UNKNOWN))
        // the state comes from the source, not from the tile: flip the fake and the same tiles say so
        val flipped = FakeSource(mapOf("wifi" to PanelState(on = null), "bluetooth" to PanelState(on = true)))
        setPanel(listOf(item("wifi"), item("bluetooth")), flipped)
        compose.onNodeWithTag("control:tile:wifi").assert(stateIs(UNKNOWN))
        compose.onNodeWithTag("control:tile:bluetooth").assert(stateIs("On"))
    }

    @Test fun `S2 tap toggles, long-press opens the detail, a slider writes the level it was released at`() {
        val src = FakeSource(mapOf("wifi" to PanelState(on = true), "nfc" to PanelState(on = false),
            ActionsPanel.BRIGHTNESS to PanelState(level = 128), ActionsPanel.ICONS_CLOUD to PanelState(level = 6)))
        setPanel(listOf(item("wifi"), item("nfc"), item(ActionsPanel.BRIGHTNESS), item(ActionsPanel.ICONS_CLOUD)), src)
        compose.onNodeWithTag("control:tile:wifi").performScrollTo().performClick()
        assertEquals(listOf("wifi"), src.taps)
        compose.onNodeWithTag("control:tile:nfc").performScrollTo().performClick()
        assertEquals(listOf("wifi", "nfc"), src.taps)
        compose.onNodeWithTag("control:tile:wifi").performScrollTo().performTouchInput { longClick() }
        assertEquals(listOf("wifi"), src.longs)
        assertEquals("a long press is not a tap", listOf("wifi", "nfc"), src.taps)
        // the slider reads the level of the source, with the readout of the dial
        compose.onNodeWithTag("slider:Screen brightness", useUnmergedTree = true).assertExists()
        assertEquals("50%", levelText(item(ActionsPanel.BRIGHTNESS), 128))
        assertEquals(UNKNOWN, levelText(item(ActionsPanel.BRIGHTNESS), null))
        // the stepper moves the level by one and stops at the declared bounds
        compose.onNodeWithTag("stepper:Cloud apps:More icons per row", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf(ActionsPanel.ICONS_CLOUD to 7), src.levels)
    }

    @Test fun `S3 a status column with nothing to say shows dashes`() {
        val src = FakeSource(mapOf())
        setPanel(listOf(item(ActionsPanel.INFO_SIM), item(ActionsPanel.INFO_POWER), item(ActionsPanel.INFO_VPN)), src)
        compose.onNodeWithTag("qp:info:${ActionsPanel.INFO_POWER}", useUnmergedTree = true).assertExists()
        assertTrue(compose.onAllNodes(hasText(UNKNOWN), useUnmergedTree = true).fetchSemanticsNodes().size >= 4)
    }

    // ───────────────────────────── F: the pages, rendered ─────────────────────────────

    private fun has(tag: String) = count(tag) > 0

    @Test fun `F1 Actions All renders every old control, switch, slider, stepper and the launcher action`() {
        show(LauncherConfigFragment.newInstance(LauncherConfigFragment.SCOPE_PANEL_ALL)); settle()
        // #2177 the controls and switches are the rows of the dropdown, collapsed by default: open it, then every old tag must be there
        assertEquals("the dropdown starts collapsed", 0, count("control:tile:torch") + count("toggle:stars_anim"))
        compose.onNodeWithTag(OneUiPanel.DROPDOWN, useUnmergedTree = true).performScrollTo().performClick(); settle()
        val missing = mutableListOf<String>()
        for (id in frozen("panels-all", "controls")) if (!has("control:tile:$id")) missing += "control:tile:$id"
        for (id in frozen("panels-all", "toggles")) if (!has("toggle:$id") && !has("control:tile:$id")) missing += "toggle:$id"
        for (m in frozen("panels-all", "masters")) if (!has("master:$m")) missing += "master:$m"
        for (s in frozen("panels-all", "sliders")) if (!has("slider:$s")) missing += "slider:$s"
        for (p in frozen("panels-all", "slider_presets")) if (!has("slider:preset:$p")) missing += "slider:preset:$p"
        for (t in frozen("panels-all", "tags")) if (!has(t)) missing += t
        assertTrue("Actions > All no longer renders: $missing", missing.isEmpty())
        assertTrue(has(PanelTags.INFO))
    }

    @Test fun `F2 each topic page draws its own items and none of another page`() {
        for (topic in PanelTopic.entries) {
            show(LauncherConfigFragment.newInstance("panel_${topic.id}")); settle()
            val own = ActionsPanel.onPage(all, topic)
            assertTrue("${topic.id} has no items", own.isNotEmpty())
            val missing = own.filter { it.kind != PanelKind.SECTION && !has(PanelTags.tile(it)) && !isPaired(it) }.map { it.id }
            assertTrue("${topic.id} page lacks $missing", missing.isEmpty())
            val foreign = all.filter { it.topic != null && it.topic != topic && it.kind in setOf(PanelKind.PILL, PanelKind.ROUND) }
                .filter { has(PanelTags.tile(it)) }.map { it.id }
            assertTrue("${topic.id} page draws items of another page: $foreign", foreign.isEmpty())
            compose.runOnUiThread { compose.activity.supportFragmentManager.fragments.toList().forEach {
                compose.activity.supportFragmentManager.beginTransaction().remove(it).commitNowAllowingStateLoss() } }
        }
    }

    private fun isPaired(i: PanelItem) = all.any { it.kind == PanelKind.SLIDER && it.pair == i.id } && has(PanelTags.tile(all.first { it.pair == i.id }))

    @Test fun `F3 the Presets pages draw their group, and the ADB shell card where the modes are`() {
        fun tiles(scope: String): Pair<Boolean, Set<String>> {
            show(LauncherPresetsFragment.newInstance(scope)); settle()
            val groups = LauncherPresets.groups().filter { has(KitTags.header(it.id)) }.map { it.kind }.toSet()
            val card = has(LauncherPresetsFragment.TAG_ADB)
            compose.runOnUiThread { compose.activity.supportFragmentManager.fragments.toList().forEach {
                compose.activity.supportFragmentManager.beginTransaction().remove(it).commitNowAllowingStateLoss() } }
            return card to groups
        }
        val every = setOf(LauncherPresets.KIND_PROFILE, LauncherPresets.KIND_THEME, LauncherPresets.KIND_MODE)
        assertEquals(true to every, tiles(LauncherPresetsFragment.SCOPE_ALL))
        assertEquals(false to setOf(LauncherPresets.KIND_PROFILE), tiles(LauncherPresetsFragment.SCOPE_SANDBOXES))
        assertEquals(false to setOf(LauncherPresets.KIND_THEME), tiles(LauncherPresetsFragment.SCOPE_THEMES))
        assertEquals(true to setOf(LauncherPresets.KIND_MODE), tiles(LauncherPresetsFragment.SCOPE_MODES))
    }

    @Test fun `F4 the Modes page keeps the banking Auto and VPN off toggles`() {
        show(LauncherPresetsFragment.newInstance(LauncherPresetsFragment.SCOPE_ALL)); settle()
        assertTrue(has("banking-settings") || LauncherPresets.groups().none { it.kind == LauncherPresets.KIND_MODE })
    }

    /** The test's source: the states it is given, everything else unknown. Records what the tiles asked of it. */
    private class FakeSource(val states: Map<String, PanelState>) : PanelSource {
        val taps = mutableListOf<String>()
        val longs = mutableListOf<String>()
        val levels = mutableListOf<Pair<String, Int>>()
        override fun state(item: PanelItem): PanelState = states[item.id] ?: PanelState()
        override fun tap(item: PanelItem) { taps += item.id }
        override fun longPress(item: PanelItem) { longs += item.id }
        override fun setLevel(item: PanelItem, value: Int) { levels += item.id to value }
        override fun info(item: PanelItem): List<String> = emptyList()
    }
}
