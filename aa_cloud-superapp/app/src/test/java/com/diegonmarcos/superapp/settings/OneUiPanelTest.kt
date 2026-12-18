package com.diegonmarcos.superapp.settings

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/**
 * #2177 Actions > All as the Samsung One UI quick panel.
 *
 *   N  the Actions row is first and Actions > All is the page that opens
 *   O  the One UI section order, drawn: header, Wi-Fi / Bluetooth pills, round toggles (4 per row, 2 rows, drag handle), sliders, media
 *      card, SIM row, wide tiles, bottom shortcuts, then everything the page drew before
 *   P  parity of every toggle and field against the page before #2177 (the frozen list of test/data/actions-qs-before-2084.json plus
 *      the model): nothing was dropped, every control and switch is a row of the dropdown
 *   D  the dropdown is collapsed by default, lists every setting when expanded, and one tap on a row reaches the source
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OneUiPanelTest : KitPageHarness() {

    private val base = JSONObject(File("../test/data/actions-qs-before-2084.json").readText())
    private val all: List<PanelItem> by lazy { ActionsPanel.items() }
    private val plan by lazy { OneUiPanel.plan(all) }

    private fun frozen(field: String): List<String> {
        val a = base.getJSONObject("pages").getJSONObject("panels-all").optJSONArray(field) ?: return emptyList()
        return (0 until a.length()).map { a.getString(it) }
    }

    private fun settle() = repeat(3) {
        compose.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)) }
        compose.waitForIdle()
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun top(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

    private fun draw(src: PanelSource = Fake(emptyMap())) = showKit {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OneUiPanelContent(all, src, section = {}, adbCard = { androidx.compose.material3.Text("adb-card") })
        }
    }

    // ───────────────────────────── N: nav ─────────────────────────────

    @Test fun `N1 the Actions row comes before the Modes row and Actions All is the default page`() {
        val a = Sections.byId("actions")!!
        assertEquals(listOf("Actions", "Modes"), a.rowGroups.map { it.label })
        assertEquals("act-all", a.rowGroups[0].pageIds.first())
        // the page a section opens on is its first page without an action: Actions > All
        assertEquals("act-all", a.pages.first { it.action.isBlank() }.id)
        assertEquals(a.rowGroups.flatMap { it.pageIds }, a.pages.map { it.id })
    }

    // ───────────────────────────── O: order ─────────────────────────────

    @Test fun `O1 the sections are drawn top to bottom in the One UI order`() {
        draw(); settle()
        val tops = OneUiPanel.ORDER.map { it to top(OneUiPanel.tag(it)) }
        assertEquals("order drawn: $tops", tops.sortedBy { it.second }.map { it.first }, OneUiPanel.ORDER)
        assertTrue("strictly increasing: $tops", tops.zipWithNext().all { (a, b) -> a.second < b.second })
        // Wi-Fi then Bluetooth, side by side in the pill block
        assertEquals(listOf("wifi", "bluetooth"), plan.pills.map { it.id })
        assertEquals(top("control:tile:wifi"), top("control:tile:bluetooth"), 0.5f)
        // brightness above volume, each with its round button
        assertTrue(top("slider:Screen brightness") < top("slider:Media volume"))
        compose.onNodeWithTag("toggle:dark_mode", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("qp:round:mute", useUnmergedTree = true).assertExists()
        // the SIM row: Calls | Messages | Mobile data
        assertEquals(listOf("Calls", "Messages", "Mobile data"), plan.sim.map { it.label })
        // the wide tiles: Smart View, Modes, Nearby devices, Device control
        assertEquals(listOf("Smart View", "Modes", "Nearby devices", "Device control"), plan.wide.map { it.label })
        for (w in plan.wide) assertEquals(1, count(PanelTags.tile(w)))
        // the header: time, date and the three buttons
        for (t in listOf("qs:header:time", "qs:header:edit", "qs:header:power", "qs:header:settings")) assertEquals(t, 1, count(t))
        // the media card and its three buttons
        for (t in listOf("qs:media:prev", "qs:media:play", "qs:media:next")) assertEquals(t, 1, count(t))
        // the ADB shell card is drawn, below the One UI part
        assertEquals(1, compose.onAllNodes(androidx.compose.ui.test.hasText("adb-card")).fetchSemanticsNodes().size)
    }

    @Test fun `O2 the round block shows 8 toggles in 4 columns and 2 rows, the handle expands it to the whole set and back`() {
        draw(); settle()
        assertEquals(listOf("mobile_data", ActionsPanel.QUICK_CAST, "dnd", "airplane_mode", "torch", "power_saving", ActionsPanel.QUICK_LOCK, "location"),
            OneUiPanel.TOGGLES_FIRST)
        for (id in OneUiPanel.TOGGLES_FIRST) assertEquals("$id visible", 1, count("qs:cell:$id"))
        for (id in OneUiPanel.TOGGLES_MORE) assertEquals("$id hidden while collapsed", 0, count("qs:cell:$id"))
        val row1 = OneUiPanel.TOGGLES_FIRST.take(4).map { top("qs:cell:$it") }
        val row2 = OneUiPanel.TOGGLES_FIRST.drop(4).map { top("qs:cell:$it") }
        assertTrue("4 per row", row1.all { it == row1[0] } && row2.all { it == row2[0] } && row2[0] > row1[0])
        compose.onNodeWithTag(OneUiPanel.HANDLE, useUnmergedTree = true).performScrollTo().performClick(); settle()
        for (id in OneUiPanel.TOGGLES_FIRST + OneUiPanel.TOGGLES_MORE) assertEquals("$id after expanding", 1, count("qs:cell:$id"))
        compose.onNodeWithTag(OneUiPanel.HANDLE, useUnmergedTree = true).performScrollTo().performClick(); settle()
        for (id in OneUiPanel.TOGGLES_MORE) assertEquals("$id after collapsing", 0, count("qs:cell:$id"))
    }

    @Test fun `O3 a round toggle reflects the source state and an unknown state is a dash, never on`() {
        val src = Fake(mapOf("torch" to PanelState(on = true), "dnd" to PanelState(on = false), ActionsPanel.QUICK_CAST to PanelState(on = null)))
        draw(src); settle()
        compose.onNodeWithTag("qs:cell:torch", useUnmergedTree = true).assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "On"))
        compose.onNodeWithTag("qs:cell:dnd", useUnmergedTree = true).assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Off"))
        compose.onNodeWithTag("qs:cell:${ActionsPanel.QUICK_CAST}", useUnmergedTree = true).assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, UNKNOWN))
        compose.onNodeWithTag("qs:cell:torch", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf("torch"), src.taps)
    }

    // ───────────────────────────── P: parity ─────────────────────────────

    @Test fun `P1 every item of the model is drawn by the One UI page, none dropped, the topic pages are unchanged`() {
        val ids = all.map { it.id }
        val drawn = OneUiPanel.drawnIds(all).toSet()
        val missing = ids.filter { it !in drawn }
        assertTrue("the One UI page does not draw: $missing", missing.isEmpty())
        // the old page's items: controls, switches, master, sliders, presets, steppers, the launcher action, the sections
        for (id in frozen("controls") + frozen("toggles")) assertTrue("$id is a row of the dropdown, a pill or a paired button",
            (plan.settings + plan.pills + plan.morePills).any { it.id == id } || id == ActionsPanel.DARK_MODE)
        for (m in frozen("masters")) assertTrue(m, plan.morePills.any { it.origin == PanelOrigin.MASTER && it.label == m })
        for (s in frozen("sliders")) assertTrue(s, (plan.sliders + plan.moreSliders).any { it.label == s })
        for (pr in frozen("slider_presets")) assertTrue(pr, plan.shortcuts.any { it.origin == PanelOrigin.PRESET && it.label == pr })
        assertEquals(setOf(ActionsPanel.ICONS_CLOUD, ActionsPanel.ICONS_PHONE), plan.steppers.map { it.id }.toSet())
        assertTrue(plan.launch.any { it.id == ActionsPanel.DEFAULT_LAUNCHER })
        assertEquals(setOf(ActionsPanel.SEC_BATTERY_HUNGER, ActionsPanel.SEC_DISPLAY), plan.sections.map { it.id }.toSet())
        assertEquals(setOf(ActionsPanel.INFO_SIM, ActionsPanel.INFO_POWER, ActionsPanel.INFO_VPN), plan.status.map { it.id }.toSet())
        // the four cards of the old page are still pill items: Wi-Fi and Bluetooth on top, Mobile data and the WireGuard mesh below
        assertEquals(setOf("mobile_data", "mesh"), plan.morePills.filter { it.origin == PanelOrigin.CONTROL }.map { it.id }.toSet())
        // named in the ticket: every one is a dropdown row
        for (label in listOf("Torch", "Power saving", "Super power saving", "Airplane mode", "Per-app firewall", "Hotspot", "Always-on VPN", "Private DNS",
            "NFC", "Location", "Wireless debugging", "Keep Wireless debugging on", "App API", "Fleet auto-update", "Floating menu", "Admin mode",
            "All animations", "Vibration on tap", "Auto brightness", "Do Not Disturb", "Rotation lock", "Screen timeout", "Font size", "Keep screen on",
            "Developer options")) assertTrue("$label is not a dropdown row", plan.settings.any { it.label == label })
        // every topic page still draws exactly its own items
        for (i in ActionsPanel.actions(all)) assertEquals(1, PanelTopic.entries.count { t -> ActionsPanel.onPage(all, t).any { it.id == i.id } })
    }

    // ───────────────────────────── B: the removed Background section ─────────────────────────────

    /** Every setting the removed Background section showed, read from the declaration (not from the items under test). */
    private fun removedBackgroundSettings(): List<String> {
        val b = LauncherSettingsPrefs.Config.background
        val starsLabel = LauncherSettingsPrefs.Config.toggles.first { it.id == b.starsToggle }.label
        return listOf(b.enableLabel, b.autoRotateLabel, starsLabel, b.cycleEnableLabel, b.cycleMinutes.label) +
            b.shapes.map { "Background shape: ${it.label}" } + b.shapes.map { "In the auto-cycle: ${it.label}" }
    }

    @Test fun `B1 Actions All has no Background section or table`() {
        assertTrue(plan.sections.none { it.label.equals("Background", ignoreCase = true) })
        assertEquals(setOf(ActionsPanel.SEC_BATTERY_HUNGER, ActionsPanel.SEC_DISPLAY), plan.sections.map { it.id }.toSet())
        assertTrue(all.none { it.kind == PanelKind.SECTION && it.id == "background" })
        draw(); settle()
        assertEquals(0, count("qp:section:background"))
        assertEquals(1, count(PanelTags.section(all.first { it.id == ActionsPanel.SEC_BATTERY_HUNGER })))   // Battery Hunger stays
        assertEquals(1, count(PanelTags.section(all.first { it.id == ActionsPanel.SEC_DISPLAY })))          // Display stays
    }

    @Test fun `B2 every setting the Background section showed is a row of the Background settings dropdown`() {
        val labels = plan.settings.map { it.label }
        val missing = removedBackgroundSettings().filter { it !in labels }
        assertTrue("the dropdown lacks the Background settings: $missing", missing.isEmpty())
        assertTrue(LauncherSettingsPrefs.Config.background.shapes.size >= 2)
        // drawn, not only modelled: open the dropdown and find one row per setting
        draw(); settle()
        compose.onNodeWithTag(OneUiPanel.DROPDOWN, useUnmergedTree = true).performScrollTo().performClick(); settle()
        for (l in removedBackgroundSettings()) {
            val row = plan.settings.first { it.label == l }
            assertEquals("$l is drawn once in the open dropdown", 1, count(PanelTags.tile(row)))
        }
    }

    @Test fun `B3 a Background row reads and writes through the source like any dropdown row`() {
        val src = Fake(emptyMap())
        draw(src); settle()
        compose.onNodeWithTag(OneUiPanel.DROPDOWN, useUnmergedTree = true).performScrollTo().performClick(); settle()
        compose.onNodeWithTag(PanelTags.tile(all.first { it.id == ActionsPanel.BG_ENABLED }), useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf(ActionsPanel.BG_ENABLED), src.taps)
    }

    // ───────────────────────────── D: the dropdown ─────────────────────────────

    @Test fun `D1 the dropdown is collapsed by default, one tap lists every setting, another collapses it`() {
        draw(); settle()
        assertEquals(1, count(OneUiPanel.DROPDOWN))
        for (i in plan.settings) assertEquals("${i.id} drawn while collapsed", 0, count(PanelTags.tile(i)))
        compose.onNodeWithTag(OneUiPanel.DROPDOWN, useUnmergedTree = true).performScrollTo().performClick(); settle()
        val missing = plan.settings.filter { count(PanelTags.tile(it)) != 1 }.map { it.id }
        assertTrue("the expanded dropdown lacks: $missing", missing.isEmpty())
        assertTrue("every control and switch of the old page is a row", (frozen("controls") + frozen("toggles")).filter { it != ActionsPanel.DARK_MODE }
            .all { count("control:tile:$it") + count("toggle:$it") == 1 })
        compose.onNodeWithTag(OneUiPanel.DROPDOWN, useUnmergedTree = true).performScrollTo().performClick(); settle()
        for (i in plan.settings) assertEquals("${i.id} drawn after collapsing", 0, count(PanelTags.tile(i)))
    }

    @Test fun `D2 a dropdown row shows its state and its source on one line, and one tap reaches the source`() {
        val src = Fake(mapOf("nfc" to PanelState(on = true, detail = "Settings.Secure nfc_on=1"), "hotspot" to PanelState(on = null)))
        draw(src); settle()
        compose.onNodeWithTag(OneUiPanel.DROPDOWN, useUnmergedTree = true).performScrollTo().performClick(); settle()
        compose.onNodeWithTag("control:light:nfc", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText("On"))
        compose.onAllNodes(androidx.compose.ui.test.hasText("Settings.Secure nfc_on=1"), useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(1, it.size) }
        compose.onNodeWithTag("control:light:hotspot", useUnmergedTree = true).assert(androidx.compose.ui.test.hasText(UNKNOWN))
        compose.onNodeWithTag("control:tile:nfc", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf("nfc"), src.taps)
    }

    private class Fake(val states: Map<String, PanelState>) : PanelSource {
        val taps = mutableListOf<String>()
        override fun state(item: PanelItem): PanelState = states[item.id] ?: PanelState()
        override fun tap(item: PanelItem) { taps += item.id }
        override fun longPress(item: PanelItem) {}
        override fun setLevel(item: PanelItem, value: Int) {}
        override fun info(item: PanelItem): List<String> = emptyList()
    }
}
