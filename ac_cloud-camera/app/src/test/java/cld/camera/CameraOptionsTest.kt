package cld.camera

import android.app.Application
import android.view.ContextThemeWrapper
import android.widget.LinearLayout
import cld.camera.shared.PANEL_CONTROLS
import cld.camera.shared.PANEL_SECTIONS
import cld.camera.ui.CameraOptions
import cld.camera.ui.CameraOptionsCatalog
import cld.camera.ui.ZoomPresetRow
import cld.camera.ui.ZoomPresets
import cld.camera.ui.buildCameraOptionsRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** #2319 the option row is the declared categories, the zoom presets follow the camera, and the one menu holds both. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CameraOptionsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val context = ContextThemeWrapper(app, R.style.Theme_App)
    private val catalog = CameraOptionsCatalog.load(app.resources)
    private val reference = File("../camera-settings-reference.md").readLines()

    @Test fun everyReferenceCategoryAndOptionIsDeclared() {
        val titles = reference.mapNotNull { Regex("""^## \d+\. (.*)""").find(it)?.groupValues?.get(1)?.trim() }
        assertEquals(15, titles.size)
        assertEquals(titles, catalog.categories.map { it.title })
        val bullets = reference.mapNotNull { Regex("""^\* \*\*(.+?)\*\*""").find(it)?.groupValues?.get(1) }
            .map { it.replace("`", "").trimEnd(':').trim() }
        val declared = catalog.categories.flatMap { c -> c.options.map { it.name } }.toSet()
        assertEquals(emptyList<String>(), bullets.filterNot { it in declared })
    }

    @Test fun everyOptionHasExactlyOneOfControlBuiltinOrReason() {
        catalog.categories.flatMap { it.options }.forEach {
            assertEquals(it.name, 1, listOfNotNull(it.action, it.builtin, it.reason).size)
        }
        assertEquals(CameraOptions.ACTIONS, catalog.categories.flatMap { c -> c.options.mapNotNull { it.action } }.toSet())
    }

    /** #2433 the former mode chips and the former panel-only options are all in the strip's declared tools. */
    @Test fun theStripHoldsEveryModeAndFormerPanelOption() {
        assertEquals(listOf("modes" to "photo"), catalog.categories.mapNotNull { c -> c.pages?.let { c.id to it } })
        val actions = catalog.categories.flatMap { c -> c.options.mapNotNull { it.action } }.toSet()
        listOf(
            "voice_shutter", "identify", "save_image_preview", "save_video_preview", "image_route", "sound_route",
            "storage", "storage_reset", "configs_general", "configs_about",
        ).forEach { assertTrue(it, it in actions) }
    }

    @Test fun rowIsGeneratedFromTheDeclaredCategories() {
        val row = LinearLayout(context)
        val picked = mutableListOf<String>()
        buildCameraOptionsRow(row, catalog) { picked.add(it.id) }
        assertEquals(catalog.categories.size, row.childCount)
        for (i in 0 until row.childCount) {
            val category = catalog.categories[i]
            assertEquals(category.id, row.getChildAt(i).tag)
            assertEquals(category.title, row.getChildAt(i).contentDescription)
            assertTrue(category.id, category.icon != 0)
            row.getChildAt(i).performClick()
        }
        assertEquals(catalog.categories.map { it.id }, picked)
    }

    @Test fun zoomPresetsMapAndClamp() {
        assertEquals(listOf("0.5x", "1x", "2x", "4x", "6x"), catalog.zoomPresets.map(ZoomPresets::label))
        assertTrue(!ZoomPresets.supported(0.5f, 1f, 8f))
        assertTrue(!ZoomPresets.supported(6f, 0.5f, 4f))
        assertTrue(ZoomPresets.supported(1f, 1f, 8f))
        assertEquals(4f, ZoomPresets.clamp(6f, 1f, 4f))
        assertEquals(1f, ZoomPresets.clamp(0.5f, 1f, 4f))
        assertEquals(2f, ZoomPresets.active(1.98f, catalog.zoomPresets))
        assertNull(ZoomPresets.active(3f, catalog.zoomPresets))
    }

    @Test fun zoomRowDisablesUnsupportedAndHighlightsTheActivePreset() {
        val picked = mutableListOf<Float>()
        val row = ZoomPresetRow(LinearLayout(context), catalog.zoomPresets) { picked.add(it) }
        row.update(2f, 1f, 5.98f)
        assertEquals(listOf(false, true, true, true, true), row.buttons.map { it.isEnabled })
        assertEquals(listOf(false, false, true, false, false), row.buttons.map { it.isSelected })
        row.buttons.last().performClick()
        assertEquals(listOf(5.98f), picked)
    }

    /** #2487 the viewfinder's top-right Settings (sliders) icon is gone: the only thing left in that corner is Capture's cancel. */
    @Test fun viewfinderHasNoTopRightSettingsControl() {
        val android = "http://schemas.android.com/apk/res/android"
        val layout = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/res/layout/activity_main.xml"))
        val nodes = layout.getElementsByTagName("*").let { all -> (0 until all.length).map { all.item(it) as org.w3c.dom.Element } }
        val topRight = nodes.filter {
            it.getAttributeNS(android, "layout_alignParentTop") == "true" && it.getAttributeNS(android, "layout_alignParentEnd") == "true"
        }
        val ids = topRight.map { corner ->
            val inside = corner.getElementsByTagName("*").let { all -> (0 until all.length).map { all.item(it) as org.w3c.dom.Element } }
            (listOf(corner) + inside).map { it.getAttributeNS(android, "id") }.filter { it.isNotEmpty() }
        }
        assertEquals(listOf(listOf("@+id/cancel_button")), ids)
    }

    /** #2487 field parity: what the removed icon opened (the face and object filters page and its controls) is still reached. */
    @Test fun theRemovedIconsPageIsStillReachedFromTheColorTool() {
        val color = catalog.categories.single { it.id == "color" }
        assertEquals("filters", color.options.single { it.name == "Creative Filters / Digital Effects" }.action)
        assertTrue("filters" in CameraOptions.ACTIONS)
        val source = File("src/main/java/cld/camera/ui/CameraOptions.kt").readText()
        assertTrue("\"filters\" to modeControl(CameraMode.VR)" in source)
        val layout = File("src/main/res/layout/activity_main.xml").readText()
        listOf("vr_view", "vr_panel", "vr_status", "vr_filters", "vr_record").forEach { assertTrue(it, "@+id/$it\"" in layout) }
    }

    /** Every control of the two former menus is on the shared control list, each with a declared action of the strip. */
    @Test fun oneMenuHoldsEveryControlOfBothFormerMenus() {
        val listed = PANEL_CONTROLS.associateBy { it.ids }
        val ids = (PANEL_CONTROLS + PANEL_SECTIONS).flatMap { it.ids.split(' ') }.toSet()
        listOf(
            "location_toggle", "aspect_ratio_toggle", "torch_toggle_option", "flash_toggle_option",
            "grid_toggle_option", "self_illumination_switch", "video_quality_spinner", "include_audio_switch",
            "enable_eis_switch", "wait_for_focus_lock_switch", "voice_shutter_switch", "focus_timeout_spinner",
            "timer_spinner", "identify_live", "more_settings_title", "gyroscope_setting_switch",
            "camera_sounds_switch", "zsl_setting_toggle", "save_image_as_preview_toggle", "photo_quality",
            "image_route_setting", "sound_route_setting", "highest_res_setting_toggle", "remove_exif_toggle",
            "save_video_as_preview_toggle", "storage_location_field", "refresh_storage_location",
        ).forEach { assertTrue(it, it in ids) }
        val declared = catalog.categories.flatMap { c -> c.options.mapNotNull { it.action } }.toSet()
        listed.values.forEach { control ->
            control.actions.split(' ').forEach {
                assertTrue(it, it in declared)
                assertTrue(it, it in CameraOptions.ACTIONS)
            }
        }
    }
}
