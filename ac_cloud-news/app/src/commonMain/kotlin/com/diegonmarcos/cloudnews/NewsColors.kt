package com.diegonmarcos.cloudnews

import androidx.compose.ui.graphics.Color
import com.diegonmarcos.superapp.themebg.ThemeBackground

/** The page's theme tokens (news.html :root), so a shared tab and the page read as one app. */
class NewsColors(val dark: Boolean) {
    /** Dark is the fleet look (libs:theme-background): [bg] is its solid ground for overlays, [page] lets the shell's gradient show. */
    val bg = if (dark) ThemeBackground.colors(true).top else Color(0xFFFFFFFF)
    val page = if (dark) Color.Transparent else bg
    val surface = Color(if (dark) 0xFF1A1C1F else 0xFFFAFAFA)
    val surfaceStrong = Color(if (dark) 0xFF24272B else 0xFFF3F4F6)
    val border = Color(if (dark) 0xFF2E3236 else 0xFFEFEFEF)
    val text = Color(if (dark) 0xFFF2F3F4 else 0xFF111111)
    val textSecondary = Color(if (dark) 0xFFB8BCC0 else 0xFF55585C)
    val textMuted = Color(if (dark) 0xFF8B9096 else 0xFF6E7175)
    val iconFaint = Color(if (dark) 0xFF4A4E53 else 0xFFCBCBCB)
    val fill = Color(if (dark) 0xFFF2F3F4 else 0xFF1C1C1C)
    val fillText = Color(if (dark) 0xFF101214 else 0xFFFFFFFF)
    val errorBg = Color(if (dark) 0xFF3A1414 else 0xFFFEF2F2)
    val errorText = Color(if (dark) 0xFFFF9B8A else 0xFFAA3333)

    /** (background, text) per [toneBucket]. */
    val tones: List<Pair<Color, Color>> =
        if (dark) listOf(0xFF472313 to 0xFFFF9B5C, 0xFF3A2419 to 0xFFF4B27E, 0xFF26282B to 0xFFC7CACD, 0xFF123330 to 0xFF6FE0D2, 0xFF10283F to 0xFF7FC0FF).map { Color(it.first) to Color(it.second) }
        else listOf(0xFFFBE4DA to 0xFF9E4A19, 0xFFFDEEE3 to 0xFFA8501C, 0xFFF1F1F1 to 0xFF666666, 0xFFE1F2F1 to 0xFF0C6E67, 0xFFDCEBFA to 0xFF0B5E9C).map { Color(it.first) to Color(it.second) }
}
