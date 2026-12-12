package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.Modifier

/**
 * The ONE scroll connection of an app's chrome (#1157): scrolling the page down hides the first row and compacts the second
 * row and the bottom nav, scrolling up restores all three. The shared scaffolds ([NavChromeScroll]) provide it; the bars read it.
 */
public val LocalNavChromeCollapse: ProvidableCompositionLocal<BottomNavCollapse?> =
    staticCompositionLocalOf { null }

/**
 * The ONE hide state of a window's chrome (#2099), for the hosts whose bars are not all in one composition (a View shell: its bottom
 * island, its toolbar and the page strips of its Compose fragments). The shared bar that owns the scroll gesture writes [hidden]
 * ([BottomNavIslandView]); everything the lib draws that belongs to the chrome (the page pills, [ChromeBarVisibility]) reads it
 * through [chromeHidden] with no per-app code. A Compose host reads [LocalNavChromeCollapse] instead; [chromeHidden] knows both.
 */
public class ChromeHideState {
    /** True while the chrome is away: a downward scroll under the Hide policy (the fleet default). */
    public var hidden: Boolean by mutableStateOf(false)
}

/** Whether the chrome is hidden right now: the enclosing scaffold's connection, else the window's [ChromeHideState]. */
@Composable
public fun chromeHidden(): Boolean = LocalNavChromeCollapse.current?.hidden ?: platformChromeHidden()

/**
 * Wraps a piece of top chrome that is NOT a bar of its own (the child-page pills, a floating button): it leaves with the chrome and
 * gives its room back to the page, and returns with it. A no-op wrapper (always visible) when the chrome is not hidden.
 */
@Composable
internal fun HideWithChrome(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = !chromeHidden(),
        modifier = modifier,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) { content() }
}

/** The padding of a reserved area [fraction] of the way from [fromPx] to [toPx] (0 = as it was, 1 = released or restored); pure, unit-tested. */
public fun animatedPadding(fromPx: Int, toPx: Int, fraction: Float): Int =
    fromPx + ((toPx - fromPx) * fraction.coerceIn(0f, 1f)).toInt()
