package com.diegonmarcos.clouddrive.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.clouddrive.R

/** The APK's half of [DriveLabels]: the string and colour resources. */
@Composable
actual fun platformDriveLabels(): DriveLabels = DriveLabels(
    on = stringResource(R.string.status_light_on),
    off = stringResource(R.string.status_light_off),
    unknown = stringResource(R.string.status_light_unknown),
    unverifiable = stringResource(R.string.status_light_unverifiable),
    description = stringResource(R.string.status_light_description),
    cancel = stringResource(R.string.chrome_cancel),
    retry = stringResource(R.string.chrome_retry),
)

/** UNKNOWN and UNVERIFIABLE share a colour and differ only in the word. */
@Composable
actual fun platformStatusColor(state: StatusLight.State): Color = colorResource(
    when (state) {
        StatusLight.State.ON -> R.color.status_light_on
        StatusLight.State.OFF -> R.color.status_light_off
        StatusLight.State.UNKNOWN, StatusLight.State.UNVERIFIABLE -> R.color.status_light_unknown
    },
)
