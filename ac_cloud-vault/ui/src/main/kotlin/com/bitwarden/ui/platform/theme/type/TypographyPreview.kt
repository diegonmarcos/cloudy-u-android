package com.bitwarden.ui.platform.theme.type

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitwarden.ui.R
import com.bitwarden.ui.platform.theme.BitwardenTheme

@Preview(showBackground = true)
@Composable
private fun BitwardenTypography_preview() {
    BitwardenTheme {
        Column(
            modifier = Modifier
                .padding(8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = "Display large", style = bitwardenTypography.displayLarge)
            Text(text = "Display medium", style = bitwardenTypography.displayMedium)
            Text(text = "Display small", style = bitwardenTypography.displaySmall)
            Text(text = "Headline large", style = bitwardenTypography.headlineLarge)
            Text(text = "Headline medium", style = bitwardenTypography.headlineMedium)
            Text(text = "Headline small", style = bitwardenTypography.headlineSmall)
            Text(text = "Title extra large", style = bitwardenTypography.titleExtraLarge)
            Text(text = "Title large", style = bitwardenTypography.titleLarge)
            Text(text = "Title medium", style = bitwardenTypography.titleMedium)
            Text(text = "Title small", style = bitwardenTypography.titleSmall)
            Text(text = "Body large", style = bitwardenTypography.bodyLarge)
            Text(text = "Body large emphasis", style = bitwardenTypography.bodyLargeEmphasis)
            Text(text = "Body medium", style = bitwardenTypography.bodyMedium)
            Text(text = "Body medium emphasis", style = bitwardenTypography.bodyMediumEmphasis)
            Text(text = "Body small", style = bitwardenTypography.bodySmall)
            Text(text = "Label large", style = bitwardenTypography.labelLarge)
            Text(text = "Label large emphasis", style = bitwardenTypography.labelLargeEmphasis)
            Text(text = "Label large regular", style = bitwardenTypography.labelLargeRegular)
            Text(text = "Label medium", style = bitwardenTypography.labelMedium)
            Text(text = "Label small", style = bitwardenTypography.labelSmall)
            Text(text = "Sensitive info small", style = bitwardenTypography.sensitiveInfoSmall)
            Text(text = "Sensitive info medium", style = bitwardenTypography.sensitiveInfoMedium)
            Text(text = "Eyebrow medium", style = bitwardenTypography.eyebrowMedium)
        }
    }
}
