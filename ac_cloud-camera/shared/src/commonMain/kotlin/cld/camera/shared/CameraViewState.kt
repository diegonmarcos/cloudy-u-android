package cld.camera.shared

/**
 * #2490 the camera's view state. The settings panel that held it in its widgets had no way in since #2433; every value it
 * held is here, starting from the default its widget had. [timeOptions] is the list both delay pickers offer.
 */
class CameraViewState(val timeOptions: List<String>) {
    var geoTagging = false
    var aspect16by9 = false
    var torch = false
    var flash = FlashShown.OFF
    var grid = GridShown.OFF
    var selfIllumination = false
    var selfIlluminationWasOn = false
    var selfIlluminationShown = true
    var videoQualities: List<String> = emptyList()
    var videoQuality: String? = null
    var videoQualityEnabled = true
    var videoQualityShown = true
    var includeAudio = true
    var includeAudioEnabled = true
    var includeAudioShown = true
    var enableEis = true
    var enableEisEnabled = true
    var enableEisShown = false
    var waitForFocusLock = true
    var waitForFocusLockEnabled = true
    var waitForFocusLockShown = true
    var voiceShutter = false
    var voiceShutterDescription = ""
    var focusTimeout = timeOptions[DEFAULT_FOCUS_TIMEOUT]
    var timer = timeOptions[0]
    var timerShown = true
    var identifyShown = false

    /** The former More settings half; [moreShown] is false while a recording runs. */
    var moreShown = true
    var gyroscopeSuggestions = false
    var cameraSounds = false
    var zsl = false
    var zslShown = false
    var saveImageAsPreview = false
    var photoQuality = ""
    var imageRoute = ""
    var soundRoute = ""
    var highestResolution = false
    var removeExif = false
    var removeExifEnabled = true
    var saveVideoAsPreview = false
    var storageLocation = ""
    var storageShown = true

    /** Which of the mode-dependent controls apply now. */
    fun showRelevant(videoMode: Boolean, canStabilize: Boolean, frontLens: Boolean) {
        includeAudioShown = videoMode
        videoQualityShown = videoMode
        enableEisShown = videoMode && canStabilize
        selfIlluminationShown = frontLens
        timerShown = !videoMode
    }

    /** The delay picker's option for [seconds]. */
    fun timeOption(seconds: Int): String = if (seconds == 0) timeOptions[0] else "${seconds}s"

    /** The seconds of a delay picker's [option] (the first one is "off"), or null if it is not a delay. */
    fun secondsOf(option: String): Int? = if (option == timeOptions[0]) 0 else option.dropLast(1).toIntOrNull()

    private companion object {
        const val DEFAULT_FOCUS_TIMEOUT = 2
    }
}

enum class FlashShown { OFF, ON, AUTO }

enum class GridShown { OFF, THREE_BY_THREE, FOUR_BY_FOUR, GOLDEN_RATIO }

/** The JPEG qualities a photo can be saved at. */
val PHOTO_QUALITY_RANGE = 1..100

/** The quality typed in [text], or null when it is not one: the input filter cannot stop digits being deleted into "0". */
fun photoQualityOf(text: String): Int? = text.toIntOrNull()?.takeIf { it in PHOTO_QUALITY_RANGE }

/**
 * One control of the former panel: the [CameraViewState] property that holds its value ([field], empty for one that only
 * opens something), the tool strip [actions] with its effect, the view [ids] it had and the [strings] that labelled it.
 */
class PanelControl(val field: String, val actions: String, val ids: String, val strings: String = "")

val PANEL_CONTROLS = listOf(
    PanelControl("geoTagging", "geotag", "location_toggle", "geo_tagging"),
    PanelControl("aspect16by9", "aspect", "aspect_ratio_toggle", "aspect_ratio aspect_ratio_16_9 aspect_ratio_4_3"),
    PanelControl("torch", "torch", "torch_toggle_option", "torch"),
    PanelControl("flash", "flash_off flash_on flash_auto", "flash_toggle_option", "flash_off"),
    PanelControl("grid", "grid", "grid_toggle_option", "grid_off"),
    PanelControl("selfIllumination", "self_illum", "self_illumination_setting self_illumination_switch", "self_illumination"),
    PanelControl("videoQuality", "video_quality", "video_quality_setting video_quality_spinner", "video_quality"),
    PanelControl("includeAudio", "audio", "include_audio_setting include_audio_switch", "include_audio"),
    PanelControl("enableEis", "eis", "enable_eis_setting enable_eis_switch", "enable_eis"),
    PanelControl("waitForFocusLock", "wait_focus", "wait_for_focus_lock_setting wait_for_focus_lock_switch", "wait_for_focus_lock"),
    PanelControl("voiceShutter", "voice_shutter", "voice_shutter_setting voice_shutter_desc voice_shutter_switch", "voice_shutter voice_shutter_desc"),
    PanelControl("focusTimeout", "focus_timeout", "focus_timeout_spinner", "focus_timeout"),
    PanelControl("timer", "timer", "timer_setting timer_spinner", "timer"),
    PanelControl("", "identify", "identify_live", "identify_title"),
    PanelControl(
        "gyroscopeSuggestions", "level",
        "gyroscope_setting gyroscope_setting_icon gyroscope_setting_title gyroscope_setting_description gyroscope_setting_switch",
        "gyroscope_suggestions gyroscope_setting_desc",
    ),
    PanelControl(
        "cameraSounds", "sounds",
        "camera_sounds_setting camera_sounds_icon camera_sounds_title camera_sounds_description camera_sounds_switch",
        "camera_sounds camera_sounds_desc",
    ),
    PanelControl("zsl", "zsl", "zsl_setting zsl_icon zsl_setting_title zsl_setting_subtitle zsl_setting_toggle", "zsl_setting_title zsl_setting_desc"),
    PanelControl(
        "saveImageAsPreview", "save_image_preview",
        "save_image_as_preview_setting save_image_as_preview_icon save_image_as_preview_title save_image_as_preview_subtitle save_image_as_preview_toggle",
        "save_image_as_previewed save_as_image_preview_desc",
    ),
    PanelControl(
        "photoQuality", "photo_quality",
        "photo_quality_setting photo_quality_icon photo_quality_title photo_quality_subtitle photo_quality",
        "image_quality image_quality_desc percent_symbol",
    ),
    PanelControl("imageRoute", "image_route", "image_route_setting image_route_subtitle", "image_route_title"),
    PanelControl("soundRoute", "sound_route", "sound_route_setting sound_route_subtitle", "sound_route_title"),
    PanelControl(
        "highestResolution", "highest_res",
        "highest_res_setting highest_res_icon highest_res_setting_title highest_res_setting_subtitle highest_res_setting_toggle",
        "highest_res_setting highest_res_setting_desc",
    ),
    PanelControl(
        "removeExif", "strip_exif", "remove_exif_setting remove_exif_icon remove_exif_title remove_exif_subtitle remove_exif_toggle",
        "remove_exif_title remove_exif_subtitle",
    ),
    PanelControl(
        "saveVideoAsPreview", "save_video_preview",
        "save_video_as_preview_setting save_video_as_preview_icon save_video_as_preview_title save_video_as_preview_subtitle save_video_as_preview_toggle",
        "save_video_as_previewed save_as_video_preview_desc",
    ),
    PanelControl(
        "storageLocation", "storage", "storage_location_setting storage_location_icon storage_location_title storage_location_field",
        "storage_location",
    ),
    PanelControl("", "storage_reset", "refresh_storage_location", "revert_back_to_dcim"),
    PanelControl("", "configs_general configs_about", ""),
)

/** The headings and the scrolling list the panel arranged the controls under. */
val PANEL_SECTIONS = PanelControl(
    "", "", "settings_scrollview more_settings_title general_settings photo_settings video_settings storage_location_settings",
    "more_settings general photo video_setting_title storage",
)
