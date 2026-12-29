package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle

/*
 * The wasm page's side of the platform seam declared in libs/bottomnav/src/commonMain/.../
 * NavPlatform.kt (#876). SuperApp's literals are NavTokens' defaults, so the page draws the very
 * numbers the Android resources declare; a browser has no animator scale or battery saver to ask,
 * nothing to buzz, and no TextView font padding.
 */

private val SUPERAPP = NavTokens()

@Composable
internal actual fun platformNavTokens(): NavTokens = SUPERAPP

@Composable
internal actual fun platformBarMotion(key: Any?): Boolean = true

private object NoHaptics : NavHaptics {
    override fun sectionChange() {}
}

@Composable
internal actual fun platformNavHaptics(): NavHaptics = NoHaptics

internal actual fun TextStyle.withPlatformFontPadding(): TextStyle = this

/** #1160 a browser page has no soft keyboard to make way for. */
@Composable
internal actual fun platformImeVisible(): Boolean = false

/** #2099 no View shell on the web: the page's one window hide state (written by PublishChromeHide, as the window's on Android). */
@Composable
internal actual fun platformChromeHidden(): Boolean = PAGE_CHROME_HIDE.hidden

/** #2207 the top bar's labels: the English words of the Android string resources. */
@Composable
internal actual fun platformTopBarLabels(): AppTopBarLabels = AppTopBarLabels(
    menu = "Menu", closeMenu = "Close menu", drawer = "Navigation drawer", ai = "AI", aiPanel = "AI assistant",
    settings = "Settings", account = "Profile", configs = "Configs",
)

/** One 24dp material glyph from its path data (the same paths as androidx.compose.material.icons.filled, which is not a wasm dependency). */
private fun glyph(name: String, d: String): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(pathData = addPathNodes(d), fill = SolidColor(Color.Black)).build()

private val WASM_TOP_BAR_ICONS = TopBarIcons(
    menu = glyph("Menu", "M3,18h18v-2H3V18zM3,13h18v-2H3V13zM3,6v2h18V6H3z"),
    ai = glyph("AutoAwesome", "M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM11.5,9.5L9,4L6.5,9.5L1,12l5.5,2.5L9,20l2.5,-5.5L17,12L11.5,9.5zM19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z"),
    account = glyph("AccountCircle", "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,6c1.93,0 3.5,1.57 3.5,3.5S13.93,13 12,13s-3.5,-1.57 -3.5,-3.5S10.07,6 12,6zM12,20c-2.03,0 -4.43,-0.82 -6.14,-2.88C7.55,15.8 9.68,15 12,15s4.45,0.8 6.14,2.12C16.43,19.18 14.03,20 12,20z"),
    more = glyph("MoreVert", "M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"),
    settings = glyph("Settings", "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94c0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6s3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z"),
)

/** #2207 the top bar's glyphs. */
@Composable
internal actual fun platformTopBarIcons(): TopBarIcons = WASM_TOP_BAR_ICONS

/** #2207 a browser page has no system Back to hand the drawer: the scrim and the menu button close it. */
@Composable
internal actual fun platformBackHandler(onBack: () -> Unit) {}

/** #2216 a page is one composition: no View to carry the collapse connection to another one (LocalNavChromeCollapse already reaches every page). */
@Composable
internal actual fun platformPublishChromeSink(own: BottomNavCollapse) {}

private val PAGE_CHROME_HIDE = ChromeHideState()

/** #2099 the page's one hide state (a page is one window with one composition). */
@Composable
internal actual fun platformWindowChromeHideState(): ChromeHideState = PAGE_CHROME_HIDE
