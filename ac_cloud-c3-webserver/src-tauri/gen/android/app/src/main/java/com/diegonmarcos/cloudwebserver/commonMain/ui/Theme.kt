package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.compositeOver
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette

/**
 * The app's look: the fleet's dark palette (libs:theme-background) handed to the fleet kit (libs:ui-kit CloudKitTheme), which maps it to the
 * Material 3 roles AND sets the default content colour. #1712: the theme used to be a bare MaterialTheme, so any text a page left uncoloured
 * (and every colour the page named itself) was not from the fleet tokens; now every colour on a page is a kit / theme token. Guard:
 * test/test-c3-webserver-theme-tokens.sh. The bars draw their own (libs:ui-nav-bars).
 */
@Composable
fun WebserverTheme(content: @Composable () -> Unit) {
    val palette = remember { webserverPalette() }
    CloudKitTheme(palette, content)
}

/** The kit palette of this app, built from the fleet's dark theme tokens only (no colour literal). */
fun webserverPalette(): KitPalette {
    val c = ThemeBackground.colors(true)
    return KitPalette(
        surface = c.top, surfaceSelected = c.ink.copy(alpha = 0.10f).compositeOver(c.top), textPrimary = c.ink, textSecondary = c.inkDim,
        accent = c.accent, hairline = c.islandBorder, tileInk = c.top, ok = KitPalette.DEFAULT_OK, warn = KitPalette.DEFAULT_WARN, bad = KitPalette.DEFAULT_BAD,
    )
}

/** The status colours of the web shell's dots and badges (up / down / attention) and the card surface: the kit's state tokens and the theme's. */
object Tone {
    private val c = ThemeBackground.colors(true)
    val Up = KitPalette.DEFAULT_OK
    val Down = c.inkDim
    val Warn = KitPalette.DEFAULT_WARN
    val Bad = KitPalette.DEFAULT_BAD
    val Card = c.tabStrip
    val Line = c.islandBorder
}

/** What a page shows for one API read: loading, the value, or the reason it failed (never a crash). */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Err(val reason: String) : Load<Nothing>
}
