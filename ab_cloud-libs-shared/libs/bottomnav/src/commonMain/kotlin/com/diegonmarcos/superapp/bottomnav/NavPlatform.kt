package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle

/*
 * THE PLATFORM SEAM (#876, expect/actual since #2463). Android: src/androidMain (resources, dynamic palette, animator scale + battery
 * saver, the Vibrator haptics, includeFontPadding, preferences, the Activity and the task). Wasm: src/wasmJsMain (SuperApp's literals,
 * no haptics, localStorage, the browser's history and window).
 *
 * A host that wants different values provides [LocalNavTokens] / [LocalReduceMotion] / [LocalFleetHaptics] and never reaches this.
 */

/** The device context a shared nav call takes. Android: android.content.Context itself; browser: the page. */
public expect abstract class NavContext

@Composable
public expect fun navContext(): NavContext

@Composable
internal expect fun platformNavTokens(): NavTokens

@Composable
internal expect fun platformBarMotion(key: Any?): Boolean

@Composable
internal expect fun platformNavHaptics(): NavHaptics

internal expect fun TextStyle.withPlatformFontPadding(): TextStyle

/** #1160: the keyboard is up. */
@Composable
internal expect fun platformImeVisible(): Boolean

/** #2099: the window's shared chrome hide state. */
@Composable
internal expect fun platformChromeHidden(): Boolean

@Composable
internal expect fun platformWindowChromeHideState(): ChromeHideState

@Composable
internal expect fun platformPublishChromeSink(own: BottomNavCollapse)

@Composable
internal expect fun platformTopBarLabels(): AppTopBarLabels

@Composable
internal expect fun platformTopBarIcons(): TopBarIcons

@Composable
internal expect fun platformBackHandler(onBack: () -> Unit)

/** The installed app's own launcher icon (nothing in a browser). */
@Composable
public expect fun ProfileAppIcon(modifier: Modifier = Modifier)

@Composable
internal expect fun platformAppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit)

@Composable
internal expect fun platformAppProfilePage(onClose: () -> Unit, onOpenAccount: () -> Unit)

/** Opens Cloud Account; false when it cannot be opened. */
internal expect fun platformOpenAccount(ctx: NavContext): Boolean

@Composable
internal expect fun platformAccountMissing(): String

internal expect fun platformNavToast(ctx: NavContext, text: String)

/** One named preference file. A null value removes the key. */
internal interface NavStore {
    fun all(): Map<String, *>
    fun getString(key: String): String?
    fun getBoolean(key: String): Boolean?
    fun putString(key: String, value: String?)
    fun putBoolean(key: String, value: Boolean?)
}

internal expect fun platformAppContext(ctx: NavContext): NavContext

/** The two preference files, each opened by its constant (the fleet config guard reads the name at the call). */
internal const val NAV_UI_STORE: String = "nav_ui"

internal const val NAV_MODES_STORE: String = "nav_modes"

internal expect fun platformNavUiStore(ctx: NavContext): NavStore

internal expect fun platformNavModeStore(ctx: NavContext): NavStore

internal expect fun platformBackground(name: String, block: () -> Unit)

internal expect fun platformGlobalSetting(ctx: NavContext, key: String): String?

internal expect fun <T> platformNavLocked(lock: Any, block: () -> T): T

internal expect fun platformUrlUriBack(ctx: NavContext)

internal expect fun platformUrlUriToBackground(ctx: NavContext)

internal expect fun platformUrlUriForceClose(ctx: NavContext)

internal expect fun platformUrlUriRestart(ctx: NavContext)

internal expect fun platformHostBuildConfigField(ctx: NavContext, name: String): String
