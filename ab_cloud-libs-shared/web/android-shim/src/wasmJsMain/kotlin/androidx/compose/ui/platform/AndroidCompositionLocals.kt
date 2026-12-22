package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.browser.window

/** #2216 S3 the Android composition locals for the browser: LocalContext is the page's shim Context, LocalConfiguration the window's size and the dark default. */
val LocalContext = staticCompositionLocalOf<Context> { Context.app }

class Configuration(
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val smallestScreenWidthDp: Int = minOf(screenWidthDp, screenHeightDp),
    val densityDpi: Int,
    val fontScale: Float = 1f,
    val uiMode: Int = UI_MODE_NIGHT_YES or UI_MODE_TYPE_NORMAL,
) {
    val orientation: Int get() = if (screenWidthDp > screenHeightDp) ORIENTATION_LANDSCAPE else ORIENTATION_PORTRAIT

    companion object {
        const val ORIENTATION_PORTRAIT = 1
        const val ORIENTATION_LANDSCAPE = 2
        const val UI_MODE_NIGHT_MASK = 0x30
        const val UI_MODE_NIGHT_NO = 0x10
        const val UI_MODE_NIGHT_YES = 0x20
        const val UI_MODE_TYPE_NORMAL = 0x01

        fun ofWindow(): Configuration =
            Configuration(window.innerWidth, window.innerHeight, densityDpi = (window.devicePixelRatio * 160).toInt())
    }
}

val LocalConfiguration = staticCompositionLocalOf { Configuration.ofWindow() }
