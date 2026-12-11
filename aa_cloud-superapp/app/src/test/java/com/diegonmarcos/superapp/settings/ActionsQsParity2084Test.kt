package com.diegonmarcos.superapp.settings

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.onAllNodesWithTag
import com.diegonmarcos.superapp.configs.ControlFragment
import com.diegonmarcos.superapp.configs.DeviceControls
import com.diegonmarcos.superapp.configs.QuickControls
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.uikit.KitTags
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/**
 * #2084 FIELD PARITY per Actions sub-page, rendered: every control id each sub-page drew BEFORE the Samsung One UI
 * re-layout (frozen in test/data/actions-qs-before-2084.json from origin/main c567ba89e2) still renders AFTER it.
 *
 *   P1 Security / UI / Network / Others: every ControlFragment tile of the tab (control:tile:<id>, its disc and its light)
 *   P2 Battery / UI / Network / Others / All: every switch tile, master, slider, slider preset and page tag (LauncherConfigFragment)
 *   P3 Preset: every group header, preset tile and ADB status tag (LauncherPresetsFragment)
 *   P4 the Usage Per App table (resources:battery:usage) is no longer drawn on Actions > Battery nor on All (moved to Notify > Battery,
 *      proven on the declaration and the dispatcher by test/test-actions-qs-2084.sh)
 *   P5 the intro is gone: no Control / Security title or caption paragraph opens a tab
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ActionsQsParity2084Test : KitPageHarness() {

    private val base = JSONObject(File("../test/data/actions-qs-before-2084.json").readText())

    private fun list(page: String, field: String): List<String> {
        val a = base.getJSONObject("pages").getJSONObject(page).optJSONArray(field) ?: return emptyList()
        return (0 until a.length()).map { a.getString(it) }
    }

    private fun settle() = repeat(3) {
        compose.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300)) }
        compose.waitForIdle()
    }

    private fun has(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun assertAll(page: String, tags: List<String>) {
        assertTrue("$page has nothing frozen to compare", tags.isNotEmpty())
        val missing = tags.filterNot { has(it) }
        assertTrue("$page no longer renders ${missing.size} control(s) it rendered before #2084: $missing", missing.isEmpty())
    }

    private fun controls(page: String, tab: String) {
        show(ControlFragment.newInstance(embedded = false, tab = tab))
        settle()
        val ids = list(page, "controls")
        assertAll(page, ids.flatMap { listOf(ControlFragment.tileTag(it), "control:badge:$it", "control:light:$it") })
        assertTrue("$page opens with the intro title again", !has("control:title"))
    }

    @Test fun `P1 Security keeps every tile`() = controls("panels-security", DeviceControls.TAB_SECURITY)
    @Test fun `P1 UI keeps every tile`() = controls("panels-quick-ui", QuickControls.TAB_UI)
    @Test fun `P1 Network keeps every tile`() = controls("panels-network", QuickControls.TAB_NETWORK)
    @Test fun `P1 Others keeps every tile`() = controls("panels-tools", DeviceControls.TAB_TOOLS)

    private fun launcher(page: String, scope: String) {
        show(LauncherConfigFragment.newInstance(scope))
        settle()
        val tags = list(page, "toggles").flatMap { listOf("toggle:$it", "toggle:badge:$it") } +
            list(page, "masters").map { "master:$it" } +
            list(page, "sliders").map { "slider:$it" } +
            list(page, "slider_presets").map { "slider:preset:$it" } +
            list(page, "tags")
        assertAll(page, tags)
    }

    @Test fun `P2 Battery keeps every switch and the Battery Hunger panel`() = launcher("panels-battery", LauncherConfigFragment.SCOPE_BATTERY)
    @Test fun `P2 UI keeps every switch and the Scale slider`() = launcher("panels-quick-ui", LauncherConfigFragment.SCOPE_QUICK_UI)
    @Test fun `P2 Network keeps every switch`() = launcher("panels-network", LauncherConfigFragment.SCOPE_NETWORK)
    @Test fun `P2 Others keeps every switch and the default launcher action`() = launcher("panels-tools", LauncherConfigFragment.SCOPE_TOOLS)
    @Test fun `P2 All keeps every switch, slider and stepper`() = launcher("panels-all", LauncherConfigFragment.SCOPE_ALL)

    @Test fun `P3 Preset keeps every group, tile and the ADB status`() {
        show(LauncherPresetsFragment.newInstance())
        settle()
        assertAll("presets", list("presets", "headers").map { KitTags.header(it) } +
            list("presets", "tiles").map { KitTags.tile(it) } + list("presets", "tags"))
    }

    @Test fun `P4 the Usage Per App table left Actions Battery and All`() {
        for (scope in listOf(LauncherConfigFragment.SCOPE_BATTERY, LauncherConfigFragment.SCOPE_ALL)) {
            show(LauncherConfigFragment.newInstance(scope))
            settle()
            assertTrue("$scope still draws the Usage Per App table", !has("resources:battery:usage"))
        }
    }
}
