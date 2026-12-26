package com.bitwarden.ui.platform.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.bitwarden.ui.platform.model.WindowSize

/** Web twin: the same 600dp width breakpoint, read from the page's size (no material3.adaptive on the web). */
@Composable
fun rememberWindowSize(): WindowSize {
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (width >= 600.dp) WindowSize.Medium else WindowSize.Compact
}
