package com.bitwarden.ui.platform.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.bitwarden.ui.platform.theme.color.darkBitwardenColorScheme
import com.bitwarden.ui.platform.theme.color.lightBitwardenColorScheme
import com.bitwarden.ui.platform.theme.color.toMaterialColorScheme
import com.bitwarden.ui.platform.theme.shape.bitwardenShapes
import com.bitwarden.ui.platform.theme.type.bitwardenTypography
import com.bitwarden.ui.platform.theme.type.toMaterialTypography

/** Web twin of the Android BitwardenTheme: the browser has no dynamic (wallpaper) colours, so it follows the system light/dark only. */
@Composable
fun BitwardenTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkBitwardenColorScheme else lightBitwardenColorScheme
    CompositionLocalProvider(
        LocalBitwardenColorScheme provides colors,
        LocalBitwardenDynamicLightColorScheme provides lightBitwardenColorScheme,
        LocalBitwardenDynamicDarkColorScheme provides darkBitwardenColorScheme,
        LocalBitwardenShapes provides bitwardenShapes,
        LocalBitwardenTypography provides bitwardenTypography,
    ) {
        MaterialTheme(
            colorScheme = colors.toMaterialColorScheme(
                defaultColorScheme = if (dark) darkColorScheme() else lightColorScheme(),
            ),
            typography = bitwardenTypography.toMaterialTypography(),
            content = content,
        )
    }
}
