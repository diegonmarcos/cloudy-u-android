package com.diegonmarcos.clouddrive.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The words the shared chrome prints, from res/values/strings.xml (the APK: ui/DriveLabelsAndroid.kt; the page: wasmJsMain). */
@Composable
expect fun platformDriveLabels(): DriveLabels

/** res/values/colors.xml's colour of one status light. */
@Composable
expect fun platformStatusColor(state: StatusLight.State): Color

/**
 * #2355 the words the shared chrome prints, from res/values/strings.xml. Each host defines the twins the chrome calls:
 * `platformDriveLabels()` and `platformStatusColor(state)` (the APK in ui/DriveLabelsAndroid.kt, the web page in wasmJsMain).
 */
class DriveLabels(
    val on: String,
    val off: String,
    val unknown: String,
    val unverifiable: String,
    /** status_light_description, unformatted: the row's name, then the state's word. */
    val description: String,
    val cancel: String,
    val retry: String,
) {
    fun word(state: StatusLight.State): String = when (state) {
        StatusLight.State.ON -> on
        StatusLight.State.OFF -> off
        StatusLight.State.UNKNOWN -> unknown
        StatusLight.State.UNVERIFIABLE -> unverifiable
    }

    /** What a screen reader says: the row's own name and the word, never the glyph ("black circle"). */
    fun describe(rowLabel: String, state: StatusLight.State): String = description.replace("%1\$s", rowLabel).replace("%2\$s", word(state))
}
