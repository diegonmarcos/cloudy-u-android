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
import cld.camera.databinding.MoreSettingsBinding
import cld.camera.ui.showIgnoringShortEdgeMode
import cld.camera.util.storageLocationToUiString
import com.diegonmarcos.superapp.image.mlkit.RecognitionConfig
import com.diegonmarcos.superapp.image.mlkit.RecognitionPrefs
import com.diegonmarcos.superapp.sound.SoundConfig
import com.diegonmarcos.superapp.sound.SoundPrefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * #2319 what was the separate More settings screen, now the second half of the ONE top menu (SettingsDialog includes
 * layout/more_settings). Listeners are wired once here; [refresh] reads the current values each time the menu opens.
 * A change that the camera only picks up at bind time rebinds it, which leaving the old screen used to do.
 */
class MoreSettings(private val activity: MainActivity, private val binding: MoreSettingsBinding) {
    private val camConfig: CamConfig get() = activity.camConfig

    /** The lock-screen camera never showed the storage section. */
    private val showStorageSettings = activity !is SecureActivity

    init {
        // #1352 Configs ▸ General / ▸ About, the fleet's shared pages (libs:ui-nav-bars)
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries.addButtons(binding.root, 1)

        val sIAPToggle = binding.saveImageAsPreviewToggle
        sIAPToggle.setOnClickListener {
            camConfig.saveImageAsPreviewed = sIAPToggle.isChecked
        }

        val sVAPToggle = binding.saveVideoAsPreviewToggle
        sVAPToggle.setOnClickListener {
            camConfig.saveVideoAsPreviewed = sVAPToggle.isChecked
            rebind()
        }

        binding.storageLocationField.setOnClickListener {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            activity.storageTreePicker.launch(Intent.createChooser(i, activity.getString(R.string.choose_storage_location)))
        }

        binding.refreshStorageLocation.setOnClickListener {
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

        binding.photoQuality.setOnClickListener { editPhotoQuality() }
        binding.photoQualitySetting.setOnClickListener { editPhotoQuality() }

        val exifToggle = binding.removeExifToggle
        binding.removeExifSetting.setOnClickListener {
            if (camConfig.isInCaptureMode) {
                activity.showMessage(
                    activity.getString(R.string.image_taken_in_this_mode_does_not_contain_extra_data)
                )
            } else {
                exifToggle.performClick()
            }
        }
        exifToggle.setOnClickListener {
            camConfig.removeExifAfterCapture = exifToggle.isChecked
        }

        val gSwitch = binding.gyroscopeSettingSwitch
        gSwitch.setOnClickListener { setGyroscopeSuggestions(gSwitch.isChecked) }
        binding.gyroscopeSetting.setOnClickListener { gSwitch.performClick() }

        val csSwitch = binding.cameraSoundsSwitch
        csSwitch.setOnClickListener {
            camConfig.enableCameraSounds = csSwitch.isChecked
        }
        binding.cameraSoundsSetting.setOnClickListener { csSwitch.performClick() }

        binding.saveImageAsPreviewSetting.setOnClickListener { sIAPToggle.performClick() }
        binding.saveVideoAsPreviewSetting.setOnClickListener { sVAPToggle.performClick() }
        binding.storageLocationSetting.setOnClickListener { binding.storageLocationField.performClick() }

        val zslToggle = binding.zslSettingToggle
        zslToggle.setOnClickListener {
            camConfig.enableZsl = !camConfig.enableZsl
            rebind()
        }
        binding.zslSetting.setOnClickListener { zslToggle.performClick() }

        val highResToggle = binding.highestResSettingToggle
        highResToggle.setOnClickListener {
            camConfig.selectHighestResolution = !camConfig.selectHighestResolution
            rebind()
        }
        binding.highestResSetting.setOnClickListener { highResToggle.performClick() }

        // #772 the route the gallery's Scan contents identifies a photo on (per app, RecognitionPrefs).
        binding.imageRouteSetting.setOnClickListener { pickImageRoute() }
        // #799 one switch per recognition type: Sound has its own (per app, SoundPrefs), applied on the next listen.
        binding.soundRouteSetting.setOnClickListener { pickSoundRoute() }
    }

    /** Reads every value from where it is stored; recording hides the section, as the old screen could not be opened then. */
    fun refresh() {
        if (activity.videoCapturer.isRecording) {
            binding.root.visibility = View.GONE
            return
        }
        binding.root.visibility = View.VISIBLE
        binding.saveImageAsPreviewToggle.isChecked = camConfig.saveImageAsPreviewed
        binding.saveVideoAsPreviewToggle.isChecked = camConfig.saveVideoAsPreviewed
        showStorageLocation()
        binding.photoQuality.setText(camConfig.photoQuality.toString())

        // Lock toggle in checked state in capture mode
        val capture = camConfig.isInCaptureMode
        binding.removeExifToggle.isChecked = capture || camConfig.removeExifAfterCapture
        binding.removeExifToggle.isEnabled = !capture

        binding.gyroscopeSettingSwitch.isChecked = camConfig.gSuggestions
        binding.cameraSoundsSwitch.isChecked = camConfig.enableCameraSounds
        if (camConfig.camera != null && camConfig.isZslSupported) {
            binding.zslSetting.visibility = View.VISIBLE
            binding.zslSettingToggle.isChecked = camConfig.enableZsl
        }
        binding.highestResSettingToggle.isChecked = camConfig.selectHighestResolution
        binding.storageLocationSettings.visibility = if (showStorageSettings) View.VISIBLE else View.GONE
        showImageRoute()
        showSoundRoute()
    }

    fun setGyroscopeSuggestions(on: Boolean) {
        camConfig.gSuggestions = on
        binding.gyroscopeSettingSwitch.isChecked = on
        // The sensor listener reads the setting when it (re)registers, which returning from the old screen did.
        activity.pauseOrientationSensor()
        activity.resumeOrientationSensor()
        if (!on) activity.gCircleFrame.visibility = View.GONE
    }

    private fun rebind() {
        if (camConfig.cameraProvider != null) camConfig.startCamera(true)
    }

    private fun showStorageLocation() {
        binding.storageLocationField.setText(storageLocationToUiString(activity, camConfig.storageLocation))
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
        val quality = text.toIntOrNull()
        if (quality == null || quality !in NumInputFilter.min..NumInputFilter.max) {
            activity.showMessage(activity.getString(R.string.invalid_photo_quality_value))
        } else if (quality != camConfig.photoQuality) {
            camConfig.photoQuality = quality
            rebind()
        }
        binding.photoQuality.setText(camConfig.photoQuality.toString())
    }

    private fun showImageRoute() {
        binding.imageRouteSubtitle.text = activity.getString(
            R.string.image_route_summary,
            RecognitionConfig.routes()[RecognitionPrefs.route(activity)], RecognitionPrefs.model(activity)
        )
    }

    private fun showSoundRoute() {
        binding.soundRouteSubtitle.text = activity.getString(
            R.string.image_route_summary,
            SoundConfig.routes()[SoundPrefs.route(activity)], RecognitionPrefs.model(activity)
        )
    }

    /** #799 Model (Jev), the default, or On-device ML; the model is the Image route's (one decision model per app). */
    private fun pickSoundRoute() {
        val routes = SoundConfig.routes().entries.toList()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sound_route_pick)
            .setSingleChoiceItems(routes.map { it.value }.toTypedArray(), routes.indexOfFirst { it.key == SoundPrefs.route(activity) }) { d, i ->
                d.dismiss()
                SoundPrefs.set(activity, routes[i].key)
                showSoundRoute()
            }
            .showIgnoringShortEdgeMode()
    }

    /** The route first; Model (Jev) then asks for its model (#799 the default; on-device needs no network). */
    private fun pickImageRoute() {
        val routes = RecognitionConfig.routes().entries.toList()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.image_route_pick)
            .setSingleChoiceItems(routes.map { it.value }.toTypedArray(), routes.indexOfFirst { it.key == RecognitionPrefs.route(activity) }) { d, i ->
                d.dismiss()
                if (routes[i].key == RecognitionConfig.OPENROUTER) pickImageModel()
                else { RecognitionPrefs.set(activity, routes[i].key, RecognitionPrefs.model(activity)); showImageRoute() }
            }
            .showIgnoringShortEdgeMode()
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
