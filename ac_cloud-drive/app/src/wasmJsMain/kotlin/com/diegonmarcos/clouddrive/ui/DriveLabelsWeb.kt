package com.diegonmarcos.clouddrive.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The page's half of [DriveLabels]: the same res/values entries, handed in by the root once they are loaded. */
internal lateinit var webString: (String) -> String
internal lateinit var webColor: (String) -> Color

@Composable
actual fun platformDriveLabels(): DriveLabels = DriveLabels(
    on = webString("status_light_on"),
    off = webString("status_light_off"),
    unknown = webString("status_light_unknown"),
    unverifiable = webString("status_light_unverifiable"),
    description = webString("status_light_description"),
    cancel = webString("chrome_cancel"),
    retry = webString("chrome_retry"),
)

@Composable
actual fun platformStatusColor(state: StatusLight.State): Color = webColor(
    when (state) {
        StatusLight.State.ON -> "status_light_on"
        StatusLight.State.OFF -> "status_light_off"
        StatusLight.State.UNKNOWN, StatusLight.State.UNVERIFIABLE -> "status_light_unknown"
    },
)
