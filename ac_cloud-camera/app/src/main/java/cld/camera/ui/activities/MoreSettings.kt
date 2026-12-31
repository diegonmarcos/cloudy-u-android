package cld.camera.ui.activities

import android.content.Intent
import android.text.InputType
import android.view.View
import android.widget.EditText
import androidx.activity.result.ActivityResult
import cld.camera.CamConfig
import cld.camera.CapturedItems
import cld.camera.NumInputFilter
import cld.camera.R
import cld.camera.analyzer.ImageContentScanner
import cld.camera.shared.CameraViewState
import cld.camera.shared.photoQualityOf
import cld.camera.ui.choiceDialog
import cld.camera.ui.showIgnoringShortEdgeMode
import cld.camera.util.storageLocationToUiString
import com.diegonmarcos.superapp.image.mlkit.RecognitionConfig
import com.diegonmarcos.superapp.image.mlkit.RecognitionPrefs
import com.diegonmarcos.superapp.sound.SoundConfig
import com.diegonmarcos.superapp.sound.SoundPrefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The former More settings half of the settings panel (#2319): the values it showed, kept in [state], and the dialogs it
 * opened, which the tool strip opens now. A change that the camera only picks up at bind time rebinds it.
 */
class MoreSettings(private val activity: MainActivity, private val state: CameraViewState) {
    private val camConfig: CamConfig get() = activity.camConfig

    /** The lock-screen camera never showed the storage section. */
    private val showStorageSettings = activity !is SecureActivity

    fun toggleSaveImageAsPreview() {
        state.saveImageAsPreview = !camConfig.saveImageAsPreviewed
        camConfig.saveImageAsPreviewed = state.saveImageAsPreview
    }

    fun toggleSaveVideoAsPreview() {
        state.saveVideoAsPreview = !camConfig.saveVideoAsPreviewed
        camConfig.saveVideoAsPreviewed = state.saveVideoAsPreview
        rebind()
    }

    fun pickStorageLocation() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        activity.storageTreePicker.launch(Intent.createChooser(i, activity.getString(R.string.choose_storage_location)))
    }

    fun revertStorageLocation() {
        val dialog = MaterialAlertDialogBuilder(activity)
        dialog.setTitle(R.string.are_you_sure)
        dialog.setMessage(R.string.revert_to_default_directory)
        dialog.setPositiveButton(R.string.yes) { _, _ ->
            val defaultLocation = CamConfig.SettingValues.Default.STORAGE_LOCATION
            if (camConfig.storageLocation != defaultLocation) {
                activity.showMessage(activity.getString(R.string.reverted_to_default_directory))
                camConfig.storageLocation = defaultLocation
                showStorageLocation()
            } else {
                activity.showMessage(activity.getString(R.string.already_using_default_directory))
            }
        }
        dialog.setNegativeButton(R.string.no, null)
        dialog.showIgnoringShortEdgeMode()
    }

    /** Reads every value from where it is stored; recording hides the section, as the old screen could not be opened then. */
    fun refresh() {
        state.moreShown = !activity.videoCapturer.isRecording
        if (!state.moreShown) return
        state.saveImageAsPreview = camConfig.saveImageAsPreviewed
        state.saveVideoAsPreview = camConfig.saveVideoAsPreviewed
        showStorageLocation()
        state.photoQuality = camConfig.photoQuality.toString()

        // Locked in the checked state in capture mode
        val capture = camConfig.isInCaptureMode
        state.removeExif = capture || camConfig.removeExifAfterCapture
        state.removeExifEnabled = !capture

        state.gyroscopeSuggestions = camConfig.gSuggestions
        state.cameraSounds = camConfig.enableCameraSounds
        if (camConfig.camera != null && camConfig.isZslSupported) {
            state.zslShown = true
            state.zsl = camConfig.enableZsl
        }
        state.highestResolution = camConfig.selectHighestResolution
        state.storageShown = showStorageSettings
        showImageRoute()
        showSoundRoute()
    }

    fun setGyroscopeSuggestions(on: Boolean) {
        camConfig.gSuggestions = on
        state.gyroscopeSuggestions = on
        // The sensor listener reads the setting when it (re)registers, which returning from the old screen did.
        activity.pauseOrientationSensor()
        activity.resumeOrientationSensor()
        if (!on) activity.gCircleFrame.visibility = View.GONE
    }

    private fun rebind() {
        if (camConfig.cameraProvider != null) camConfig.startCamera(true)
    }

    private fun showStorageLocation() {
        state.storageLocation = storageLocationToUiString(activity, camConfig.storageLocation)
    }

    fun onTreePicked(result: ActivityResult) {
        val uri = result.data?.data?.let {
            if (it.toString().contains(CapturedItems.SAF_TREE_SEPARATOR)) {
                null
            } else {
                it
            }
        }
        if (uri != null) {
            activity.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

            val uriString = uri.toString()
            camConfig.storageLocation = uriString
            showStorageLocation()
            activity.showMessage(
                activity.getString(R.string.storage_location_updated, storageLocationToUiString(activity, uriString))
            )
        } else {
            activity.showMessage(activity.getString(R.string.no_directory_selected))
        }
    }

    /** The menu's window takes no keyboard focus, so the number is typed in its own dialog; every way out commits. */
    fun editPhotoQuality() {
        val field = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(camConfig.photoQuality.toString())
            filters = arrayOf(NumInputFilter(activity) { activity.showMessage(it) })
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.image_quality)
            .setView(field)
            .setPositiveButton(R.string.ok, null)
            .setOnDismissListener { commitPhotoQuality(field.text.toString()) }
            .showIgnoringShortEdgeMode()
        field.requestFocus()
    }

    fun commitPhotoQuality(text: String) {
        // NumInputFilter keeps out-of-range values from being typed, but it cannot stop them being
        // deleted into place: the empty replacement it returns to reject an edit is the very edit a
        // deletion asks for, so deleting the leading digit of "10" leaves "0" behind. Committing
        // that made ImageCapture reject the quality and crash the next bind.
        val quality = photoQualityOf(text)
        if (quality == null) {
            activity.showMessage(activity.getString(R.string.invalid_photo_quality_value))
        } else if (quality != camConfig.photoQuality) {
            camConfig.photoQuality = quality
            rebind()
        }
        state.photoQuality = camConfig.photoQuality.toString()
    }

    private fun showImageRoute() {
        state.imageRoute = activity.getString(
            R.string.image_route_summary,
            RecognitionConfig.routes()[RecognitionPrefs.route(activity)], RecognitionPrefs.model(activity)
        )
    }

    private fun showSoundRoute() {
        state.soundRoute = activity.getString(
            R.string.image_route_summary,
            SoundConfig.routes()[SoundPrefs.route(activity)], RecognitionPrefs.model(activity)
        )
    }

    /** #799 Model (Jev), the default, or On-device ML; the model is the Image route's (one decision model per app). */
    fun pickSoundRoute() {
        val routes = SoundConfig.routes().entries.toList()
        val current = routes.indexOfFirst { it.key == SoundPrefs.route(activity) }
        choiceDialog(activity, activity.getString(R.string.sound_route_pick), routes.map { it.value }, current) { i ->
            SoundPrefs.set(activity, routes[i].key)
            showSoundRoute()
        }
    }

    /** The route first; Model (Jev) then asks for its model (#799 the default; on-device needs no network). */
    fun pickImageRoute() {
        val routes = RecognitionConfig.routes().entries.toList()
        val current = routes.indexOfFirst { it.key == RecognitionPrefs.route(activity) }
        choiceDialog(activity, activity.getString(R.string.image_route_pick), routes.map { it.value }, current) { i ->
            if (routes[i].key == RecognitionConfig.OPENROUTER) pickImageModel()
            else { RecognitionPrefs.set(activity, routes[i].key, RecognitionPrefs.model(activity)); showImageRoute() }
        }
    }

    /** The model picker: the engine's live decision-model catalogue to tap, or any slug typed. */
    private fun pickImageModel() {
        val field = EditText(activity).apply { setText(RecognitionPrefs.model(activity)); setSingleLine() }
        Thread {
            val slugs = runCatching { ImageContentScanner(activity.applicationContext).models() }.getOrDefault(emptyList())
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.image_route_model)
                    .setView(field)
                    .setSingleChoiceItems(slugs.toTypedArray(), slugs.indexOf(field.text.toString())) { _, i -> field.setText(slugs[i]) }
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        RecognitionPrefs.set(activity, RecognitionConfig.OPENROUTER, field.text.toString())
                        showImageRoute()
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .showIgnoringShortEdgeMode()
            }
        }.start()
    }
}
