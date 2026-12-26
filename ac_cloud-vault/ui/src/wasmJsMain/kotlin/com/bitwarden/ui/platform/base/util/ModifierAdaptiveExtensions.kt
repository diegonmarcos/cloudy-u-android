package com.bitwarden.ui.platform.base.util

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bitwarden.ui.platform.model.WindowSize
import com.bitwarden.ui.platform.util.rememberWindowSize

/** Web twin of the Android window-size-class margin. */
@Composable
fun Modifier.standardHorizontalMargin(
    compact: Dp = 16.dp,
    medium: Dp = 48.dp,
): Modifier = padding(horizontal = if (rememberWindowSize() == WindowSize.Compact) compact else medium)

internal fun isRobolectric(): Boolean = false
