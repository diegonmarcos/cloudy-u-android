package cld.camera.ui

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.pm.PackageManager
import android.graphics.Color
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.video.Quality
import androidx.camera.video.Recorder
import androidx.core.app.ActivityCompat
import cld.camera.CamConfig
import cld.camera.R
import cld.camera.identify.IdentifyActivity
import cld.camera.shared.CameraViewState
import cld.camera.shared.FlashShown
import cld.camera.shared.GridShown
import cld.camera.ui.activities.MainActivity
import cld.camera.ui.activities.MoreSettings

/**
 * #2490 what changes the camera's view state ([state]) and what each change does to the camera. It is the behaviour of the
 * former settings panel without its widgets: the tool strip calls it, CamConfig and VideoCapturer read it.
 */
class ViewSettings(private val activity: MainActivity) {
    private val camConfig: CamConfig get() = activity.camConfig
    val state = CameraViewState(activity.resources.getStringArray(R.array.time_options).toList())
    val more = MoreSettings(activity, state)

    init {
        state.waitForFocusLock = camConfig.waitForFocusLock
        state.waitForFocusLockShown = !activity.requiresVideoModeOnly
        state.voiceShutter = activity.voiceShutter.enabled
        // the description names the trigger word declared in build.json
        state.voiceShutterDescription = activity.getString(R.string.voice_shutter_desc, activity.voiceShutter.triggerWord)
        restoreTimerDuration()
    }

    /** Reads every value that follows the camera; the tool strip calls it before it shows or changes one. */
    fun sync() {
        updateFlashMode()
        state.aspect16by9 = camConfig.isVideoMode || camConfig.aspectRatio == AspectRatio.RATIO_16_9
        state.torch = camConfig.isTorchOn
        updateGrid()
        more.refresh()
        state.voiceShutter = activity.voiceShutter.enabled
    }

    fun toggleGeoTagging() {
        if (activity.videoCapturer.isRecording) {
            activity.showMessage(activity.getString(R.string.toggle_geo_tagging_unsupported_while_recording))
            return
        }
        val on = !state.geoTagging
        // set first: the permission flow the change starts reads it back
        state.geoTagging = on
        camConfig.requireLocation = on
    }

    fun toggleTorch() {
        state.torch = !camConfig.isTorchOn
        if (camConfig.isFlashAvailable) {
            camConfig.toggleTorchState()
        } else {
            state.torch = false
            activity.showMessage(activity.getString(R.string.flash_unavailable_in_current_mode))
        }
    }

    fun toggleSelfIllumination() {
        camConfig.selfIlluminate = !state.selfIllumination
    }

    fun toggleWaitForFocusLock() {
        state.waitForFocusLock = !state.waitForFocusLock
        camConfig.waitForFocusLock = state.waitForFocusLock
        if (camConfig.cameraProvider != null) {
            camConfig.startCamera(true)
        }
    }

    /** #461a voice shutter: opt-in and off by default; turning it on runs its honest precondition checks. */
    fun toggleVoiceShutter() {
        val on = !activity.voiceShutter.enabled
        state.voiceShutter = on
        activity.voiceShutter.setEnabled(on)
        // fires only if every precondition (permission, model, engine) holds; otherwise it says which one does not
        if (on) activity.voiceShutter.run()
    }

    fun toggleIncludeAudio() {
        state.includeAudio = !state.includeAudio
        onIncludeAudioChanged()
        activity.micOffIcon.visibility = if (state.includeAudio) View.GONE else View.VISIBLE
        camConfig.includeAudio = state.includeAudio
    }

    /** A recording in progress is muted or unmuted at once, or the change is taken back with the reason. */
    fun onIncludeAudioChanged() {
        if (!activity.videoCapturer.isRecording) return
        if (ActivityCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.showMessage(activity.getString(R.string.audio_permission_failed_in_recording))
            state.includeAudio = false
        } else if (!activity.videoCapturer.includeAudio) {
            activity.showMessage("Enabling audio while recording is not currently supported when it was disabled at the start")
            state.includeAudio = false
        } else if (state.includeAudio) {
            activity.videoCapturer.unmuteRecording()
        } else {
            activity.videoCapturer.muteRecording()
        }
    }

    fun toggleEis() {
        camConfig.enableEIS = !state.enableEis
    }

    fun openIdentify() {
        if (!activity.videoCapturer.isRecording) {
            IdentifyActivity.start(activity)
        } else {
            activity.showMessage(activity.getString(R.string.more_settings_unavailable_during_recording))
        }
    }

    fun showOnlyRelevantSettings() {
        state.showRelevant(
            camConfig.isVideoMode,
            camConfig.isVideoMode && camConfig.canApplyVideoStabilization(),
            camConfig.lensFacing == CameraSelector.LENS_FACING_FRONT,
        )
    }

    fun updateFocusTimeout(option: String) {
        val seconds = state.secondsOf(option)
        if (seconds == null) {
            activity.showMessage(activity.getString(R.string.unexpected_error_while_setting_focus_timeout))
        } else {
            camConfig.focusTimeout = seconds.toLong()
        }
        if (option in state.timeOptions) state.focusTimeout = option
    }

    fun setTimer(option: String) {
        state.timer = state.timeOptions[state.timeOptions.indexOf(option).coerceAtLeast(0)]
        updateTimerDuration(state.secondsOf(option) ?: 0)
    }

    private fun updateTimerDuration(duration: Int) {
        activity.timerDuration = duration
        activity.updateSelfTimerBadge()
        // commonPref rather than modePref: the self-timer is not per-mode, and modePref is not assigned until the camera starts
        camConfig.commonPref.edit()
            .putInt(CamConfig.SettingValues.Key.SELF_TIMER_DURATION, duration)
            .apply()
    }

    private fun restoreTimerDuration() {
        val duration = camConfig.commonPref.getInt(
            CamConfig.SettingValues.Key.SELF_TIMER_DURATION,
            CamConfig.SettingValues.Default.SELF_TIMER_DURATION,
        )
        updateTimerDuration(duration)
        state.timer = state.timeOption(duration).takeIf { it in state.timeOptions } ?: state.timeOptions[0]
    }

    fun reloadQualities() {
        val titles = availableQualityTitles()
        state.videoQualities = titles
        state.videoQuality = titles.firstOrNull()
        if (camConfig.videoQuality != Quality.HIGHEST) {
            state.videoQuality = titles.getOrNull(titles.indexOf(titleFor(camConfig.videoQuality)))
        }
    }

    fun videoQualityTitles(): List<String> = availableQualityTitles()

    fun pickVideoQuality(title: String) {
        val titles = availableQualityTitles()
        state.videoQuality = titles.getOrNull(titles.indexOf(title))
        val quality = titleToQuality(title)
        if (quality == camConfig.videoQuality) return
        camConfig.videoQuality = quality
        camConfig.startCamera(true)
    }

    fun titleToQuality(title: String): Quality = when (title) {
        "2160p (UHD)" -> Quality.UHD
        "1080p (FHD)" -> Quality.FHD
        "720p (HD)" -> Quality.HD
        "480p (SD)" -> Quality.SD
        else -> {
            Log.e(TAG, "Unknown quality: $title")
            Quality.SD
        }
    }

    private fun titleFor(quality: Quality): String = when (quality) {
        Quality.UHD -> "2160p (UHD)"
        Quality.FHD -> "1080p (FHD)"
        Quality.HD -> "720p (HD)"
        Quality.SD -> "480p (SD)"
        else -> {
            Log.i(TAG, "Unknown constant: $quality")
            "Unknown"
        }
    }

    private fun availableQualityTitles(): List<String> {
        val cameraInfo = camConfig.camera?.cameraInfo ?: return emptyList()
        return Recorder.getVideoCapabilities(cameraInfo).getSupportedQualities(DynamicRange.SDR).map(::titleFor)
    }

    fun updateGrid() {
        activity.previewGrid.postInvalidate()
        state.grid = when (camConfig.gridType) {
            CamConfig.GridType.NONE -> GridShown.OFF
            CamConfig.GridType.THREE_BY_THREE -> GridShown.THREE_BY_THREE
            CamConfig.GridType.FOUR_BY_FOUR -> GridShown.FOUR_BY_FOUR
            CamConfig.GridType.GOLDEN_RATIO -> GridShown.GOLDEN_RATIO
        }
    }

    fun updateFlashMode() {
        state.flash = when {
            !camConfig.isFlashAvailable -> FlashShown.OFF
            camConfig.flashMode == ImageCapture.FLASH_MODE_ON -> FlashShown.ON
            camConfig.flashMode == ImageCapture.FLASH_MODE_AUTO -> FlashShown.AUTO
            else -> FlashShown.OFF
        }
    }

    /** Lights the screen white around a front camera preview, and back. */
    fun selfIllumination() {
        val light = activity.getColor(R.color.self_illumination_light)
        if (camConfig.selfIlluminate) {
            fadeBackground(Color.BLACK, light)
            setBrightness(1f)
        } else if (state.selfIlluminationWasOn) {
            fadeBackground(light, Color.BLACK)
            setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        }
        state.selfIlluminationWasOn = camConfig.selfIlluminate
    }

    private fun fadeBackground(from: Int, to: Int) {
        val animation = ValueAnimator.ofObject(ArgbEvaluator(), from, to)
        animation.duration = SELF_ILLUMINATION_FADE_MS
        animation.addUpdateListener { animator ->
            val color = animator.animatedValue as Int
            activity.previewView.setBackgroundColor(color)
            activity.rootView.setBackgroundColor(color)
            activity.bottomOverlay.setBackgroundColor(color)
        }
        animation.start()
    }

    private fun setBrightness(brightness: Float) {
        val layout = activity.window.attributes
        layout.screenBrightness = brightness
        activity.window.attributes = layout
    }

    private companion object {
        const val TAG = "ViewSettings"
        const val SELF_ILLUMINATION_FADE_MS = 300L
    }
}
