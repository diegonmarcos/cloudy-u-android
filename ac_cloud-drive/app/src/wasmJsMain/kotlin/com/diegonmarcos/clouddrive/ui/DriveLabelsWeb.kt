package com.diegonmarcos.clouddrive.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetString

/** The page's half of [DriveLabels]: the same res/values entries, which the page's build copied in. */
@Composable
actual fun platformDriveLabels(): DriveLabels = DriveLabels(
    on = fleetString("status_light_on"),
    off = fleetString("status_light_off"),
    unknown = fleetString("status_light_unknown"),
    unverifiable = fleetString("status_light_unverifiable"),
    description = fleetString("status_light_description"),
    cancel = fleetString("chrome_cancel"),
    retry = fleetString("chrome_retry"),
)

@Composable
actual fun platformStatusColor(state: StatusLight.State): Color = fleetColor(
    when (state) {
        StatusLight.State.ON -> "status_light_on"
        StatusLight.State.OFF -> "status_light_off"
        StatusLight.State.UNKNOWN, StatusLight.State.UNVERIFIABLE -> "status_light_unknown"
    },
)
