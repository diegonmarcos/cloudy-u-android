package com.diegonmarcos.cloudsuperintel

import androidx.compose.ui.graphics.Color

/** The fleet palette of the shared screens (dark by default, #336). Compose resources carry no colours, so they are spelled here; res/values/colors.xml
 *  keeps the same values for the window theme, and test-superintel-wasm-parity.sh holds the two equal. */
internal object SiColors {
    val background = Color(0xFF0F0B1A)   // si_background
    val surface = Color(0xFF17122A)   // si_surface
    val surfaceRaised = Color(0xFF221B3B)   // si_surface_raised
    val text = Color(0xFFECE8F7)   // si_text
    val textSecondary = Color(0xFFA79FC2)   // si_text_secondary
    val outline = Color(0xFF3A3157)   // si_outline
    val accent = Color(0xFFB794F4)   // si_accent
    val onAccent = Color(0xFF14082B)   // si_on_accent
    val userBubble = Color(0xFF2D2350)   // si_user_bubble
    val error = Color(0xFFFF8A80)   // si_error
    val ok = Color(0xFF7EE2A8)   // si_ok
}
