package com.diegonmarcos.clouddrive.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified

/**
 * One style, scaled, with NO fixed line or tracking: Material's roles carry a fixed lineHeight (bodyLarge 24.sp) and
 * letterSpacing that a dense Text inherits, so a small row grows ~2.5x. The font's own line height leaves leading
 * proportional to the glyph (what a View TextView did).
 */
private fun TextStyle.dense(scale: Float = DriveMetrics.textScale) = copy(
    fontSize = if (fontSize.isSpecified) fontSize * scale else fontSize,
    lineHeight = TextUnit.Unspecified,
    letterSpacing = TextUnit.Unspecified,
    lineHeightStyle = null,
)

/** The whole Material scale at DriveMetrics.textScale — the app's ONE type declaration. */
internal fun denseTypography(): Typography = Typography().denseScale()

private fun Typography.denseScale(): Typography = copy(
    displayLarge = displayLarge.dense(), displayMedium = displayMedium.dense(), displaySmall = displaySmall.dense(),
    headlineLarge = headlineLarge.dense(), headlineMedium = headlineMedium.dense(), headlineSmall = headlineSmall.dense(),
    titleLarge = titleLarge.dense(), titleMedium = titleMedium.dense(), titleSmall = titleSmall.dense(),
    bodyLarge = bodyLarge.dense(), bodyMedium = bodyMedium.dense(), bodySmall = bodySmall.dense(),
    labelLarge = labelLarge.dense(), labelMedium = labelMedium.dense(), labelSmall = labelSmall.dense(),
)

/** The palette of res/values/colors.xml as each host reads it: the APK from its resources, the web page from the same file. */
class DriveColors(
    val background: Color,
    val surface: Color,
    val raised: Color,
    val accent: Color,
    val accentOnCard: Color,
    val onAccent: Color,
    val text: Color,
    val textSecondary: Color,
    val outline: Color,
    val off: Color,
)

/** The one Material scheme, type scale and content colour of the app, for both hosts. */
@Composable
fun DriveThemeFrame(colors: DriveColors, content: @Composable () -> Unit) {
    val background = colors.background
    val surface = colors.surface
    val raised = colors.raised
    val accent = colors.accent
    val accentOnCard = colors.accentOnCard
    val onAccent = colors.onAccent
    val text = colors.text
    val textSecondary = colors.textSecondary
    val outline = colors.outline
    val off = colors.off
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = raised,
        onPrimaryContainer = accentOnCard,
        secondary = accentOnCard,
        onSecondary = onAccent,
        secondaryContainer = raised,
        onSecondaryContainer = text,
        tertiary = accentOnCard,
        background = background,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = raised,
        onSurfaceVariant = textSecondary,
        surfaceContainer = surface,
        surfaceContainerHigh = raised,
        surfaceContainerHighest = raised,
        surfaceContainerLow = surface,
        surfaceContainerLowest = background,
        inverseSurface = accent,
        inverseOnSurface = onAccent,
        outline = outline,
        outlineVariant = outline,
        error = off,
        onError = onAccent,
        errorContainer = raised,
        onErrorContainer = off,
    )
    MaterialTheme(colorScheme = scheme, typography = denseTypography()) {
        CompositionLocalProvider(
            LocalContentColor provides text,
            LocalMinimumInteractiveComponentSize provides DriveMetrics.tap,
            content = content,
        )
    }
}
