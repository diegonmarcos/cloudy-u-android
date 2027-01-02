package com.diegonmarcos.superapp.wallet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Whose business card this is: build.json::ui.profile_default, as the phone's settings or the page hold it. */
data class WalletProfile(
    val name: String,
    val initials: String,
    val company: String,
    val location: String,
    val website: String,
    val titles: String,
    val picturePath: String = "",
    val bannerPath: String = "",
) {
    val websiteUrl: String get() = "https://${website.removePrefix("https://").removePrefix("http://")}"
}

/** The res/values `wallet_*` colours the business card and the QR gallery paint with; no colour is spelled in the screens. */
data class WalletColors(
    val bg: Color,
    val card: Color,
    val text: Color,
    val accent: Color,
    val error: Color,
    val tile: Color,
    val scrim: Color,
    val avatar: Color,
    val frameStart: Color,
)

/** How a QR code is inked: [stops] run diagonally across the dark modules, [high] is error correction H, [margin] the quiet zone in modules. */
data class QrInk(val stops: List<Color> = listOf(Color.Black), val high: Boolean = false, val margin: Int = 4) {
    /** The colour at [t] (0..1) along the diagonal. */
    fun at(t: Float): Color {
        if (stops.size == 1) return stops[0]
        val x = t.coerceIn(0f, 1f) * (stops.size - 1)
        val i = x.toInt().coerceAtMost(stops.size - 2)
        return androidx.compose.ui.graphics.lerp(stops[i], stops[i + 1], x - i)
    }

    companion object {
        /** The business card's rainbow. */
        val Rainbow = QrInk((0..6).map { Color.hsv(it * 60f % 360f, 0.85f, 0.85f) })
    }
}

/** A dataset read finished: [text] null = not served. */
class Served(val text: String?)

/**
 * Why the app's own fetch of the personal data did not answer, in fixed words (never a value), so the card names the failing step;
 * null = it answered, or it has not run. A Compose state: the card redraws when the fetch ends.
 */
object WalletSync {
    var why: String? by androidx.compose.runtime.mutableStateOf(null)
}
