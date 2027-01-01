package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsuperintel.SiColors

/** Dark is the fleet default (#336): the Material scheme from SiColors (src/commonMain). */
@Composable
fun SiTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = SiColors.accent,
        onPrimary = SiColors.onAccent,
        primaryContainer = SiColors.userBubble,
        onPrimaryContainer = SiColors.text,
        background = SiColors.background,
        onBackground = SiColors.text,
        surface = SiColors.surface,
        onSurface = SiColors.text,
        surfaceVariant = SiColors.surfaceRaised,
        onSurfaceVariant = SiColors.textSecondary,
        outline = SiColors.outline,
        outlineVariant = SiColors.outline,
        error = SiColors.error,
    )
    // Dense, like the fleet's kit: the stock scale keeps its sizes and weights but drops the fixed line height and tracking,
    // and a control's touch floor is 36dp, not Material's 48dp.
    MaterialTheme(colorScheme = scheme, typography = Typography().dense()) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp, content = content)
    }
}

private fun TextStyle.noFixedLine(): TextStyle =
    copy(lineHeight = TextUnit.Unspecified, letterSpacing = TextUnit.Unspecified, lineHeightStyle = null)

private fun Typography.dense(): Typography = copy(
    displayLarge = displayLarge.noFixedLine(), displayMedium = displayMedium.noFixedLine(), displaySmall = displaySmall.noFixedLine(),
    headlineLarge = headlineLarge.noFixedLine(), headlineMedium = headlineMedium.noFixedLine(), headlineSmall = headlineSmall.noFixedLine(),
    titleLarge = titleLarge.noFixedLine(), titleMedium = titleMedium.noFixedLine(), titleSmall = titleSmall.noFixedLine(),
    bodyLarge = bodyLarge.noFixedLine(), bodyMedium = bodyMedium.noFixedLine(), bodySmall = bodySmall.noFixedLine(),
    labelLarge = labelLarge.noFixedLine(), labelMedium = labelMedium.noFixedLine(), labelSmall = labelSmall.noFixedLine(),
)
