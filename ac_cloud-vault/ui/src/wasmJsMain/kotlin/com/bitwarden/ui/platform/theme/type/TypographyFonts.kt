package com.bitwarden.ui.platform.theme.type

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily

// Web twin: the page packs no res/font, so DM Sans and Roboto Mono are the browser host's default and monospace families.
internal val dmSansSemiBold: FontFamily = FontFamily.Default
internal val dmSansMedium: FontFamily = FontFamily.Default
internal val dmSansRegular: FontFamily = FontFamily.Default
internal val robotoRegularMono: FontFamily = FontFamily.Monospace
internal val dmSansBold: FontFamily = FontFamily.Default

// Font padding is an Android text-layout setting; the browser has none.
internal val noFontPadding: PlatformTextStyle? = null
