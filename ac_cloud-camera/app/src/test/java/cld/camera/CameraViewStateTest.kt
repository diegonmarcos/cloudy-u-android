package cld.camera

import cld.camera.shared.CameraViewState
import cld.camera.shared.FlashShown
import cld.camera.shared.GridShown
import cld.camera.shared.PANEL_CONTROLS
import cld.camera.shared.PANEL_SECTIONS
import cld.camera.shared.PHOTO_QUALITY_RANGE
import cld.camera.shared.photoQualityOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 the settings panel is gone: everything it held is in [CameraViewState], at the default its widget had. */
class CameraViewStateTest {
    private val times = listOf("Off", "3s", "5s", "10s", "15s")
    private val state = CameraViewState(times)

    private fun value(name: String): Any? {
        val field = CameraViewState::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(state)
    }

    /** Field parity with SettingsDialog and settings.xml / more_settings.xml: former holder, property, default. */
    @Test fun holdsEveryFieldOfTheFormerPanelAtItsDefault() {
        val former = listOf(
            Triple("locToggle", "geoTagging", false),
            Triple("aRToggle", "aspect16by9", false),
            Triple("torchToggle", "torch", false),
            Triple("flashToggle", "flash", FlashShown.OFF),
            Triple("gridToggle", "grid", GridShown.OFF),
            Triple("selfIlluminationToggle", "selfIllumination", false),
            Triple("wasSelfIlluminationOn", "selfIlluminationWasOn", false),
            Triple("selfIlluminationSetting", "selfIlluminationShown", true),
            Triple("vQAdapter", "videoQualities", emptyList<String>()),
            Triple("videoQualitySpinner", "videoQuality", null),
            Triple("videoQualitySpinner.isEnabled", "videoQualityEnabled", true),
            Triple("videoQualitySetting", "videoQualityShown", true),
            Triple("includeAudioToggle", "includeAudio", true),
            Triple("includeAudioToggle.isEnabled", "includeAudioEnabled", true),
            Triple("includeAudioSetting", "includeAudioShown", true),
            Triple("enableEISToggle", "enableEis", true),
            Triple("enableEISToggle.isEnabled", "enableEisEnabled", true),
            Triple("enableEISSetting", "enableEisShown", false),
            Triple("waitForFocusLockSwitch", "waitForFocusLock", true),
            Triple("waitForFocusLockSwitch.isEnabled", "waitForFocusLockEnabled", true),
            Triple("wait_for_focus_lock_setting", "waitForFocusLockShown", true),
            Triple("voice_shutter_switch", "voiceShutter", false),
            Triple("voice_shutter_desc", "voiceShutterDescription", ""),
            Triple("focusTimeoutSpinner", "focusTimeout", "5s"),
            Triple("timerSpinner", "timer", "Off"),
            Triple("timerSetting", "timerShown", true),
            Triple("identifyButton", "identifyShown", false),
            Triple("more_settings_content", "moreShown", true),
            Triple("gyroscope_setting_switch", "gyroscopeSuggestions", false),
            Triple("camera_sounds_switch", "cameraSounds", false),
            Triple("zsl_setting_toggle", "zsl", false),
            Triple("zsl_setting", "zslShown", false),
            Triple("save_image_as_preview_toggle", "saveImageAsPreview", false),
            Triple("photo_quality", "photoQuality", ""),
            Triple("image_route_subtitle", "imageRoute", ""),
            Triple("sound_route_subtitle", "soundRoute", ""),
            Triple("highest_res_setting_toggle", "highestResolution", false),
            Triple("remove_exif_toggle", "removeExif", false),
            Triple("remove_exif_toggle.isEnabled", "removeExifEnabled", true),
            Triple("save_video_as_preview_toggle", "saveVideoAsPreview", false),
            Triple("storage_location_field", "storageLocation", ""),
            Triple("storage_location_settings", "storageShown", true),
        )
        former.forEach { (holder, property, default) -> assertEquals(holder, default, value(property)) }
        assertEquals(times, value("timeOptions"))
        val declared = CameraViewState::class.java.declaredFields.map { it.name }
            .filter { it != "Companion" && it != "DEFAULT_FOCUS_TIMEOUT" && !it.startsWith("\$") }.toSet()
        assertEquals("a property without a former holder", former.map { it.second }.toSet() + "timeOptions", declared)
    }

    /** Every value the panel showed is named on the shared control list, so none can be added or lost silently. */
    @Test fun everyValueIsOnTheControlList() {
        val values = CameraViewState::class.java.declaredFields.map { it.name }.filter { name ->
            !name.endsWith("Shown") && !name.endsWith("Enabled") && !name.startsWith("\$") &&
                name !in setOf(
                    "Companion", "DEFAULT_FOCUS_TIMEOUT", "timeOptions", "videoQualities", "selfIlluminationWasOn",
                    "voiceShutterDescription",
                )
        }.toSet()
        assertEquals(values, PANEL_CONTROLS.map { it.field }.filter { it.isNotEmpty() }.toSet())
    }

    /** Every label of the former panel is still a declared string. */
    @Test fun everyLabelIsStillDeclared() {
        val strings = File("src/main/res/values/strings.xml").readText()
        val labels = (PANEL_CONTROLS + PANEL_SECTIONS).flatMap { it.strings.split(' ') }.filter { it.isNotEmpty() }
        assertEquals(emptyList<String>(), labels.filterNot { "<string name=\"$it\"" in strings })
    }

    @Test fun onlyAQualityFromOneToAHundredIsAQuality() {
        assertEquals(1..100, PHOTO_QUALITY_RANGE)
        listOf("0", "101", "-1", "", "x", "7.5").forEach { assertNull(it, photoQualityOf(it)) }
        assertEquals(1, photoQualityOf("1"))
        assertEquals(77, photoQualityOf("77"))
        assertEquals(100, photoQualityOf("100"))
    }

    @Test fun theDelayOptionsRoundTrip() {
        times.forEach { assertEquals(it, state.timeOption(checkNotNull(state.secondsOf(it)))) }
        assertEquals(0, state.secondsOf("Off"))
        assertEquals(10, state.secondsOf("10s"))
        assertNull(state.secondsOf("soon"))
    }

    @Test fun onlyTheModesControlsApply() {
        state.showRelevant(videoMode = true, canStabilize = true, frontLens = false)
        assertEquals(
            listOf(true, true, true, false, false),
            listOf(state.includeAudioShown, state.videoQualityShown, state.enableEisShown, state.selfIlluminationShown, state.timerShown),
        )
        state.showRelevant(videoMode = true, canStabilize = false, frontLens = true)
        assertEquals(listOf(false, true), listOf(state.enableEisShown, state.selfIlluminationShown))
        state.showRelevant(videoMode = false, canStabilize = false, frontLens = false)
        assertEquals(
            listOf(false, false, false, true),
            listOf(state.includeAudioShown, state.videoQualityShown, state.enableEisShown, state.timerShown),
        )
    }

    /** With no panel to close, the camera takes back over from nothing: only an open tool (a dialog) handles it. */
    @Test fun nothingOfTheCameraInterceptsBack() {
        val sources = listOf("ui/activities/MainActivity.kt", "ui/ViewSettings.kt", "ui/CameraOptions.kt")
            .joinToString("") { File("src/main/java/cld/camera/$it").readText() }
        listOf("OnBackPressedCallback", "onBackPressedDispatcher.addCallback", "setCancelable(false)", "KEYCODE_BACK")
            .forEach { assertTrue(it, it !in sources) }
    }
}
