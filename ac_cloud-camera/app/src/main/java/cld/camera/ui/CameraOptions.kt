package cld.camera.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import cld.camera.CamConfig
import cld.camera.CameraMode
import cld.camera.R
import cld.camera.ui.activities.CaptureActivity
import cld.camera.ui.activities.MainActivity
import cld.camera.ui.activities.SecureActivity
import cld.camera.util.storageLocationToUiString
import com.diegonmarcos.superapp.bottomnav.PageTabsView
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.image.mlkit.RecognitionConfig
import com.diegonmarcos.superapp.image.mlkit.RecognitionPrefs
import com.diegonmarcos.superapp.sound.SoundConfig
import com.diegonmarcos.superapp.sound.SoundPrefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

/**
 * #2319 what the option icons open. Every option of a category is listed; one with a real control shows the camera's
 * current value and acts on it, one without says why it is unavailable and cannot be tapped.
 */
class CameraOptions(private val activity: MainActivity, private val catalog: CameraOptionsCatalog) {
    private val camConfig: CamConfig get() = activity.camConfig
    private val dialog: SettingsDialog get() = activity.settingsDialog
    private val times = activity.resources.getStringArray(R.array.time_options)

    private class Status(val enabled: Boolean, val text: String)

    private class Control(val status: () -> Status, val run: () -> Unit)

    private fun on(text: String) = Status(true, text)
    private fun off(why: String) = Status(false, activity.getString(R.string.option_unavailable, why))
    private fun onOff(value: Boolean) = on(if (value) "On" else "Off")

    private val recording get() = activity.videoCapturer.isRecording

    private val controls: Map<String, Control> = mapOf(
        "exposure_comp" to Control({
            val state = camConfig.camera?.cameraInfo?.exposureState
            if (state == null || !state.isExposureCompensationSupported) off("not supported by this camera")
            else on(ev(state.exposureCompensationIndex))
        }, ::pickExposure),
        "hdr" to modeControl(CameraMode.HDR),
        "mode_night" to modeControl(CameraMode.NIGHT),
        "mode_portrait" to modeControl(CameraMode.PORTRAIT),
        "mode_auto" to modeControl(CameraMode.AUTO),
        "mode_scene" to Control({
            val modes = sceneModes()
            when {
                recording -> off("recording")
                modes.isEmpty() -> off("this camera offers no scene modes")
                else -> on(camConfig.currentMode.name.lowercase(Locale.ROOT))
            }
        }, {
            val modes = sceneModes()
            pick("Scene Modes", modes.map { activity.getString(it.uiName) }, modes.indexOf(camConfig.currentMode)) {
                activity.finalizeMode(modes[it])
            }
        }),
        "flash_off" to flashControl(ImageCapture.FLASH_MODE_OFF),
        "flash_on" to flashControl(ImageCapture.FLASH_MODE_ON),
        "flash_auto" to flashControl(ImageCapture.FLASH_MODE_AUTO),
        "torch" to Control({
            if (camConfig.isFlashAvailable) onOff(camConfig.isTorchOn) else off("this lens has no flash")
        }, {
            dialog.torchToggle.isChecked = camConfig.isTorchOn
            dialog.torchToggle.performClick()
        }),
        "self_illum" to Control({
            if (camConfig.lensFacing != CameraSelector.LENS_FACING_FRONT) off("front camera only")
            else onOff(camConfig.selfIlluminate)
        }, { dialog.selfIlluminationToggle.performClick() }),
        "focus_timeout" to Control({
            on(if (camConfig.focusTimeout == 0L) "Locked until the next tap" else "Released after ${camConfig.focusTimeout}s")
        }, {
            val current = if (camConfig.focusTimeout == 0L) times[0] else "${camConfig.focusTimeout}s"
            pick(activity.getString(R.string.focus_timeout), times.toList(), times.indexOf(current)) {
                dialog.updateFocusTimeout(times[it])
            }
        }),
        "wait_focus" to Control({
            when {
                recording -> off("recording")
                activity.requiresVideoModeOnly -> off("video only screen")
                else -> onOff(camConfig.waitForFocusLock)
            }
        }, { dialog.waitForFocusLockSwitch.performClick() }),
        "timer" to Control({
            if (camConfig.isVideoMode) off("photo modes only")
            else on(if (activity.timerDuration == 0) times[0] else "${activity.timerDuration}s")
        }, {
            val current = if (activity.timerDuration == 0) times[0] else "${activity.timerDuration}s"
            pick(activity.getString(R.string.timer), times.toList(), times.indexOf(current)) { dialog.setTimer(times[it]) }
        }),
        "zsl" to Control({
            when {
                recording -> off("recording")
                camConfig.camera == null || !camConfig.isZslSupported -> off("not supported by this camera")
                camConfig.waitForFocusLock -> off("off while Wait for Focus Lock is on")
                else -> onOff(camConfig.enableZsl)
            }
        }, {
            camConfig.enableZsl = !camConfig.enableZsl
            camConfig.startCamera(true)
        }),
        "highest_res" to Control({
            if (recording) off("recording") else onOff(camConfig.selectHighestResolution)
        }, {
            camConfig.selectHighestResolution = !camConfig.selectHighestResolution
            camConfig.startCamera(true)
        }),
        "photo_quality" to Control({
            if (recording) off("recording") else on("${camConfig.photoQuality}%")
        }, { dialog.moreSettings.editPhotoQuality() }),
        "aspect" to Control({
            val wide = camConfig.isVideoMode || camConfig.aspectRatio == AspectRatio.RATIO_16_9
            when {
                camConfig.isVideoMode -> off("video is always 16:9")
                else -> on(if (wide) "16:9" else "4:3")
            }
        }, { camConfig.toggleAspectRatio() }),
        "zoom" to Control({
            val zoom = camConfig.zoomState
            if (zoom == null) off("camera not ready")
            else on(String.format(Locale.ROOT, "%.1fx (%.1fx to %.1fx)", zoom.zoomRatio, zoom.minZoomRatio, zoom.maxZoomRatio))
        }, {
            val zoom = camConfig.zoomState
            if (zoom != null) {
                val presets = catalog.zoomPresets.filter { ZoomPresets.supported(it, zoom.minZoomRatio, zoom.maxZoomRatio) }
                val current = ZoomPresets.active(zoom.zoomRatio, presets)
                pick(activity.getString(R.string.zoom), presets.map(ZoomPresets::label), presets.indexOf(current)) {
                    camConfig.camera?.cameraControl?.setZoomRatio(
                        ZoomPresets.clamp(presets[it], zoom.minZoomRatio, zoom.maxZoomRatio)
                    )
                }
            }
        }),
        "video_quality" to Control({
            when {
                !camConfig.isVideoMode -> off("switch to Video")
                recording -> off("recording")
                else -> on(dialog.videoQualitySpinner.selectedItem?.toString().orEmpty())
            }
        }, {
            val titles = dialog.videoQualityTitles()
            val current = titles.indexOf(dialog.videoQualitySpinner.selectedItem?.toString())
            pick(activity.getString(R.string.video_quality), titles, current) { dialog.pickVideoQuality(titles[it]) }
        }),
        "audio" to Control({
            if (!camConfig.isVideoMode) off("switch to Video") else onOff(camConfig.includeAudio)
        }, { dialog.includeAudioToggle.performClick() }),
        "eis" to Control({
            when {
                !camConfig.isVideoMode -> off("switch to Video")
                recording -> off("recording")
                !camConfig.canApplyVideoStabilization() -> off("not supported by this camera")
                else -> onOff(camConfig.enableEIS)
            }
        }, { dialog.enableEISToggle.performClick() }),
        "grid" to Control({ on(gridName(camConfig.gridType)) }, {
            val grids = CamConfig.GridType.values()
            pick("Grid", grids.map(::gridName), camConfig.gridType.ordinal) {
                camConfig.gridType = grids[it]
                dialog.updateGridToggleUI()
            }
        }),
        "level" to Control({ onOff(camConfig.gSuggestions) }, {
            dialog.moreSettings.setGyroscopeSuggestions(!camConfig.gSuggestions)
        }),
        "geotag" to Control({
            if (recording) off("recording") else onOff(camConfig.requireLocation)
        }, { dialog.locToggle.performClick() }),
        "storage" to Control({
            when {
                activity is SecureActivity -> off("not on the lock-screen camera")
                recording -> off("recording")
                else -> on(storageLocationToUiString(activity, camConfig.storageLocation))
            }
        }, { tap(R.id.storage_location_field) }),
        "storage_reset" to Control({
            when {
                activity is SecureActivity -> off("not on the lock-screen camera")
                recording -> off("recording")
                else -> on("Back to the default folder")
            }
        }, { tap(R.id.refresh_storage_location) }),
        "gallery" to Control({
            when {
                activity is CaptureActivity -> off("not while capturing for another app")
                recording -> off("recording")
                else -> on("Opens the in-app viewer")
            }
        }, { activity.openGallery() }),
        "sounds" to Control({ on(if (camConfig.enableCameraSounds) "Camera sounds on" else "Camera sounds off (silent)") }, {
            camConfig.enableCameraSounds = !camConfig.enableCameraSounds
        }),
        "strip_exif" to Control({
            if (camConfig.isInCaptureMode) off("always removed when capturing for another app")
            else onOff(camConfig.removeExifAfterCapture)
        }, { camConfig.removeExifAfterCapture = !camConfig.removeExifAfterCapture }),
        "flip" to Control({
            if (recording) off("recording")
            else on(if (camConfig.lensFacing == CameraSelector.LENS_FACING_FRONT) "Front" else "Rear")
        }, { activity.flipCameraCircle.performClick() }),
        // #2433 what only the settings panel held: the panel's own views stay the one owner of each value.
        "voice_shutter" to Control({ onOff(activity.voiceShutter.enabled) }, { tap(R.id.voice_shutter_switch) }),
        "identify" to idleControl("Opens the live viewfinder") { tap(R.id.identify_live) },
        "save_image_preview" to idleControl({ if (camConfig.saveImageAsPreviewed) "On" else "Off" }) {
            tap(R.id.save_image_as_preview_toggle)
        },
        "save_video_preview" to idleControl({ if (camConfig.saveVideoAsPreviewed) "On" else "Off" }) {
            tap(R.id.save_video_as_preview_toggle)
        },
        "image_route" to idleControl({
            "${RecognitionConfig.routes()[RecognitionPrefs.route(activity)]}, ${RecognitionPrefs.model(activity)}"
        }) { tap(R.id.image_route_setting) },
        "sound_route" to idleControl({
            "${SoundConfig.routes()[SoundPrefs.route(activity)]}, ${RecognitionPrefs.model(activity)}"
        }) { tap(R.id.sound_route_setting) },
        // #2487 the VR page (face and object filters), opened here since the viewfinder's top-right icon was removed.
        "filters" to modeControl(CameraMode.VR),
        "configs_general" to idleControl("Opens Configs") { FleetConfigsEntries.open(activity, FleetConfigsPage.General) },
        "configs_about" to idleControl("Opens About") { FleetConfigsEntries.open(activity, FleetConfigsPage.About) },
    )

    init {
        check(controls.keys == ACTIONS)
    }

    fun open(category: CameraOptionCategory) {
        // #2433 the panel is never shown: bring its views up to date before one is read or tapped.
        dialog.sync()
        val statuses = category.options.map(::status)
        val adapter = object : ArrayAdapter<CameraOption>(
            activity, android.R.layout.simple_list_item_2, android.R.id.text1, category.options
        ) {
            override fun areAllItemsEnabled() = false

            override fun isEnabled(position: Int) = statuses[position].enabled

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent)
                view.findViewById<TextView>(android.R.id.text1).text = category.options[position].name
                view.findViewById<TextView>(android.R.id.text2).text = statuses[position].text
                view.alpha = if (statuses[position].enabled) 1f else 0.45f
                return view
            }
        }
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(category.title)
            .setAdapter(adapter) { _, i -> category.options[i].action?.let { controls[it]?.run?.invoke() } }
            .setNegativeButton(R.string.cancel, null)
        // #2433 the former mode chips: the same strip ModeNav fills (current page highlighted, unusable ones dimmed with their reason).
        var shown: AlertDialog? = null
        if (category.pages != null) builder.setView(modePicker(activity, activity.modeStrip) { shown?.dismiss() })
        shown = builder.showIgnoringShortEdgeMode()
    }

    private fun status(option: CameraOption): Status {
        option.builtin?.let { return Status(false, it) }
        val control = option.action?.let { controls[it] } ?: return off(option.reason.orEmpty())
        if (camConfig.isQRMode && option.action !in QR_ACTIONS) return off("not in QR scan")
        return control.status()
    }

    private fun pick(title: String, items: List<String>, checked: Int, onPick: (Int) -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), checked) { d, i ->
                d.dismiss()
                onPick(i)
            }
            .showIgnoringShortEdgeMode()
    }

    private fun tap(id: Int) {
        dialog.findViewById<View>(id).performClick()
    }

    /** A control that, like the former More settings section, is closed while a recording runs. */
    private fun idleControl(text: () -> String, run: () -> Unit): Control =
        Control({ if (recording) off("recording") else on(text()) }, run)

    private fun idleControl(text: String, run: () -> Unit): Control = idleControl({ text }, run)

    private fun modeControl(mode: CameraMode) = Control({
        when {
            recording -> off("recording")
            mode !in activity.modeNav.modes -> off("not offered by this device's camera")
            else -> on(if (camConfig.currentMode == mode) "On" else "Switch to this mode")
        }
    }, { activity.finalizeMode(mode) })

    private fun sceneModes() = listOf(
        CameraMode.CAMERA, CameraMode.PORTRAIT, CameraMode.NIGHT, CameraMode.HDR, CameraMode.FACE_RETOUCH
    ).filter { it in activity.modeNav.modes }

    private fun flashControl(mode: Int) = Control({
        if (camConfig.imageCapture == null || !camConfig.isFlashAvailable) off("no flash in this mode or lens")
        else on(if (camConfig.flashMode == mode) "Selected" else "Select")
    }, { camConfig.flashMode = mode })

    private fun ev(index: Int): String {
        val step = camConfig.camera?.cameraInfo?.exposureState?.exposureCompensationStep?.toFloat() ?: 0f
        return String.format(Locale.ROOT, "%+.1f EV", index * step)
    }

    private fun pickExposure() {
        val state = camConfig.camera?.cameraInfo?.exposureState ?: return
        val indices = (state.exposureCompensationRange.lower..state.exposureCompensationRange.upper).toList()
        pick(activity.getString(R.string.exposure_compensation), indices.map(::ev),
            indices.indexOf(state.exposureCompensationIndex)) {
            camConfig.camera?.cameraControl?.setExposureCompensationIndex(indices[it])
            activity.exposureBar.progress = indices[it]
        }
    }

    private fun gridName(grid: CamConfig.GridType) = activity.getString(
        when (grid) {
            CamConfig.GridType.NONE -> R.string.grid_off
            CamConfig.GridType.THREE_BY_THREE -> R.string.grid_3x3
            CamConfig.GridType.FOUR_BY_FOUR -> R.string.grid_4x4
            CamConfig.GridType.GOLDEN_RATIO -> R.string.grid_golden_ratio
        }
    )

    companion object {
        /** Every action camera_options.xml may name; a test holds the two equal. */
        val ACTIONS = setOf(
            "exposure_comp", "hdr", "mode_night", "mode_portrait", "mode_auto", "mode_scene", "flash_off", "flash_on",
            "flash_auto", "torch", "self_illum", "focus_timeout", "wait_focus", "timer", "zsl", "highest_res",
            "photo_quality", "aspect", "zoom", "video_quality", "audio", "eis", "grid", "level", "geotag", "storage",
            "gallery", "sounds", "strip_exif", "flip", "storage_reset",
            "voice_shutter", "identify", "save_image_preview", "save_video_preview", "image_route", "sound_route",
            "configs_general", "configs_about", "filters",
        )

        /** What still means something while the screen is a code scanner. */
        private val QR_ACTIONS = setOf("torch", "zoom", "sounds", "strip_exif", "geotag", "gallery", "level", "filters")
    }
}

/** A copy of ModeNav's [strip] for one showing of the Modes tool; a usable page closes it ([close]) and is picked as on the strip. */
fun modePicker(context: Context, strip: PageTabsView, close: () -> Unit) = PageTabsView(context).apply {
    underTopChrome = false
    pages = strip.pages
    selectedId = strip.selectedId
    onSelect = { close(); strip.onSelect(it) }
    onReselect = { close() }
}
