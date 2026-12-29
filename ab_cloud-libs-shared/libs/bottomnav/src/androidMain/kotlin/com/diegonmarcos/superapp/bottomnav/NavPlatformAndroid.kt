package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings as SettingsIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density

/*
 * Android's side of the platform seam declared in commonMain/NavPlatform.kt (#876): the
 * resources, the dynamic palette, the animator scale and battery saver, the Vibrator, and the
 * font padding a TextView keeps. Everything the island and the strip draw reaches Android only
 * through here, so the pixels are what they were before the drawing code moved to commonMain.
 */

/** The tokens as Android's resources declare them, with the island's pill and ink taken from
 *  [FleetChrome.scheme] (the dynamic dark palette on Android 12+, the static one below it). */
@Composable
internal fun rememberNavTokens(): NavTokens {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    return remember(ctx, density, configuration) { buildNavTokens(ctx, density) }
}

internal fun buildNavTokens(ctx: Context, density: Density): NavTokens {
    val res = ctx.resources
    fun dp(id: Int) = with(density) { res.getDimension(id).toDp() }
    fun sp(id: Int) = with(density) { res.getDimension(id).toSp() }
    fun colour(id: Int) = Color(ctx.getColor(id))
    val scheme = FleetChrome.scheme(ctx)
    return NavTokens(
        pillInset = dp(R.dimen.bottom_nav_pill_inset),
        endInset = dp(R.dimen.bottom_nav_end_inset),
        itemVerticalPad = dp(R.dimen.bottom_nav_item_vertical_pad),
        iconLabelGap = dp(R.dimen.bottom_nav_icon_label_gap),
        iconSize = dp(R.dimen.bottom_nav_icon_size),
        labelTextSize = sp(R.dimen.bottom_nav_label_text_size),
        islandBottomMargin = dp(R.dimen.bottom_nav_island_bottom_margin),
        widthFraction = res.getFraction(R.fraction.bottom_nav_width_fraction, 1, 1),
        collapseMs = res.getInteger(R.integer.bottom_nav_collapse_ms),
        minTouchTarget = dp(R.dimen.bottom_nav_min_touch_target),
        minCellWidth = dp(R.dimen.bottom_nav_min_cell_width),
        fitSideMargin = dp(R.dimen.bottom_nav_fit_side_margin),
        minSideMargin = dp(R.dimen.bottom_nav_min_side_margin),
        minEndInset = dp(R.dimen.bottom_nav_min_end_inset),
        fitMinCell = dp(R.dimen.bottom_nav_fit_min_cell),
        fitIconSize = dp(R.dimen.bottom_nav_fit_icon_size),
        fitLabelTextSize = sp(R.dimen.bottom_nav_fit_label_text_size),
        fitIconLabelGap = dp(R.dimen.bottom_nav_fit_icon_label_gap),
        fitLabelInset = dp(R.dimen.bottom_nav_fit_label_inset),
        fitLabelMinTextSize = sp(R.dimen.bottom_nav_fit_label_min_text_size),
        focusRingWidth = dp(R.dimen.bottom_nav_focus_ring_width),
        islandFill = colour(R.color.bottom_nav_island_fill),
        topRowFill = colour(R.color.nav_top_row_fill),
        cleanBarHeight = dp(R.dimen.bottom_nav_clean_bar_height),
        cleanCellHeight = dp(R.dimen.bottom_nav_clean_cell_height),
        cleanIconSize = dp(R.dimen.bottom_nav_clean_icon_size),
        cleanBottomMargin = dp(R.dimen.bottom_nav_clean_bottom_margin),
        cleanDrawerWidth = dp(R.dimen.nav_clean_drawer_width),
        cleanDrawerRowHeight = dp(R.dimen.nav_clean_drawer_row_height),
        pillFill = scheme.inverseSurface,
        pillInk = scheme.inverseOnSurface,
        idleInk = scheme.onSurfaceVariant,
        tabsStripPadding = dp(R.dimen.page_tabs_strip_padding),
        tabsTopInset = dp(R.dimen.page_tabs_top_inset),
        tabsBottomInset = dp(R.dimen.page_tabs_bottom_inset),
        tabsPillPadH = dp(R.dimen.page_tabs_pill_pad_h),
        tabsPillPadV = dp(R.dimen.page_tabs_pill_pad_v),
        tabsPillMargin = dp(R.dimen.page_tabs_pill_margin),
        tabsPillRadius = dp(R.dimen.page_tabs_pill_radius),
        tabsPillStroke = dp(R.dimen.page_tabs_pill_stroke),
        tabsTextSize = sp(R.dimen.page_tabs_text_size),
        tabsTextMinSize = sp(R.dimen.page_tabs_text_min_size),
        tabsDividerPad = dp(R.dimen.page_tabs_divider_pad),
        tabsLetterSpacingMilli = res.getInteger(R.integer.page_tabs_letter_spacing_milli),
        tabsMinChars = res.getInteger(R.integer.page_tabs_min_chars),
        tabsSelectedFill = colour(R.color.page_tabs_selected_fill),
        tabsSelectedStroke = colour(R.color.page_tabs_selected_stroke),
        tabsSelectedText = colour(R.color.page_tabs_selected_text),
        tabsIdleFill = colour(R.color.page_tabs_idle_fill),
        tabsIdleStroke = colour(R.color.page_tabs_idle_stroke),
        tabsIdleText = colour(R.color.page_tabs_idle_text),
        tabsLightSelectedFill = colour(R.color.page_tabs_light_selected_fill),
        tabsLightSelectedStroke = colour(R.color.page_tabs_light_selected_stroke),
        tabsLightSelectedText = colour(R.color.page_tabs_light_selected_text),
        tabsLightIdleFill = colour(R.color.page_tabs_light_idle_fill),
        tabsLightIdleStroke = colour(R.color.page_tabs_light_idle_stroke),
        tabsLightIdleText = colour(R.color.page_tabs_light_idle_text),
        tabsLightFocusRing = colour(R.color.page_tabs_light_focus_ring),
    )
}

@Composable
internal actual fun platformNavTokens(): NavTokens = rememberNavTokens()

/** #532: re-reads Power Saving and the animator scale at every collapse transition ([key]), so a
 *  battery saver switched on while the shell is open holds the very next collapse still. */
@Composable
internal actual fun platformBarMotion(key: Any?): Boolean {
    val context = LocalContext.current
    return remember(key) {
        barMotionEnabled(
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
            runCatching {
                (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
            }.getOrDefault(false),
        )
    }
}

/** SuperApp's section-change rhythm ([FleetHaptics.geminiPattern]) on the view the island sits in. */
@Composable
internal actual fun platformNavHaptics(): NavHaptics {
    val view = LocalView.current
    return remember(view) {
        object : NavHaptics {
            override fun sectionChange() = FleetHaptics.geminiPattern(view)
        }
    }
}

/** A TextView keeps the font's ascent/descent padding; the strip matches it. */
@Suppress("DEPRECATION")
internal actual fun TextStyle.withPlatformFontPadding(): TextStyle =
    copy(platformStyle = PlatformTextStyle(includeFontPadding = true))

/**
 * #1160 the soft keyboard is showing: the bottom nav hides while it is (see [navHiddenByIme]). Read from the IME inset's height,
 * not from WindowInsets.isImeVisible: that flag starts true until the first insets dispatch, so a window that never receives
 * insets (a test host, a fresh composition) would hide the bar for nothing.
 */
@Composable
internal actual fun platformImeVisible(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0

/** #2099 the window's shared hide state (the root View's [ChromeHideState]), the one a View shell's island writes. */
@Composable
internal actual fun platformChromeHidden(): Boolean = androidx.compose.ui.platform.LocalView.current.chromeHideState().hidden

/** The window's [ChromeHideState], created on first ask and kept on the root View under [CHROME_HIDE_TAG]. */
public fun android.view.View.chromeHideState(): ChromeHideState {
    val root = rootView
    return (root.getTag(CHROME_HIDE_TAG) as? ChromeHideState) ?: ChromeHideState().also { root.setTag(CHROME_HIDE_TAG, it) }
}

/** The root View's tag key of the window's [ChromeHideState] (an application-specific id, package byte >= 2). */
public const val CHROME_HIDE_TAG: Int = 0x7e001158

/** #2207 the top bar's labels from the string resources (localised). */
@Composable
internal actual fun platformTopBarLabels(): AppTopBarLabels = AppTopBarLabels(
    menu = stringResource(R.string.app_top_bar_menu),
    closeMenu = stringResource(R.string.app_top_bar_menu_close),
    drawer = stringResource(R.string.app_top_bar_drawer),
    ai = stringResource(R.string.app_top_bar_ai),
    aiPanel = stringResource(R.string.app_top_bar_ai_panel),
    settings = stringResource(R.string.app_top_bar_settings),
    account = stringResource(R.string.app_top_bar_account),
    configs = stringResource(R.string.app_top_bar_configs),
)

private val ANDROID_TOP_BAR_ICONS by lazy { TopBarIcons(Icons.Filled.Menu, Icons.Filled.AutoAwesome, Icons.Filled.AccountCircle, Icons.Filled.MoreVert, Icons.Filled.SettingsIcon) }

/** #2207 the top bar's glyphs: the material icon set. */
@Composable
internal actual fun platformTopBarIcons(): TopBarIcons = ANDROID_TOP_BAR_ICONS

/** #2207 Back closes the open drawer. */
@Composable
internal actual fun platformBackHandler(onBack: () -> Unit) = BackHandler(onBack = onBack)

/**
 * #2216 the window's root View carries the chrome's collapse connection under CHROME_SINK_TAG (NavChromeScroll): a Fragment's ComposeView is
 * its own composition, and ui-kit's KitPage (which cannot depend on this lib) reads the connection from there.
 */
@Composable
internal actual fun platformPublishChromeSink(own: BottomNavCollapse) {
    val root = androidx.compose.ui.platform.LocalView.current.rootView
    androidx.compose.runtime.DisposableEffect(root, own) {
        root.setTag(CHROME_SINK_TAG, own)
        onDispose { if (root.getTag(CHROME_SINK_TAG) === own) root.setTag(CHROME_SINK_TAG, null) }
    }
}

/** #2099 the hide state published on the window (its root View), shared by every composition of the window. */
@Composable
internal actual fun platformWindowChromeHideState(): ChromeHideState = androidx.compose.ui.platform.LocalView.current.chromeHideState()
