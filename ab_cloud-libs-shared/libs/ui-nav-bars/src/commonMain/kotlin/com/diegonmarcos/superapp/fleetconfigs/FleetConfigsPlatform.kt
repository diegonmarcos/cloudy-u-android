package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.superapp.bottomnav.NavContext
import com.diegonmarcos.superapp.themebg.ThemeColors

/*
 * #2463 the platform seam of the Configs pages. Android: src/androidMain/.../FleetConfigsPlatformAndroid.kt; browser:
 * src/wasmJsMain/.../FleetConfigsPlatformWasm.kt.
 */

/** Opens a web address (nothing for a blank one). */
internal expect fun open(ctx: NavContext, url: String)

internal expect fun platformFullScreenDialog(): DialogProperties

internal expect fun <T> platformLocked(lock: Any, block: () -> T): T

internal expect fun platformBase64Decode(b64: String): ByteArray

internal expect fun platformFixed1(v: Double): String

internal expect fun platformInstalledVersion(ctx: NavContext, decl: FleetConfigsDecl): String

internal expect fun platformLaunchApp(ctx: NavContext, pkg: String)

internal expect fun platformBatteryState(ctx: NavContext): String

internal expect fun platformNotificationsState(ctx: NavContext): String

internal expect fun platformLanguageTag(ctx: NavContext): String

internal expect fun platformOpenStore(ctx: NavContext, decl: FleetConfigsDecl): Boolean

@Composable
internal expect fun platformPermsSection(c: ThemeColors, tick: Int)

@Composable
internal expect fun platformBatterySection(c: ThemeColors, tick: Int)

@Composable
internal expect fun platformStorageSection(c: ThemeColors, tick: Int, sizes: Pair<Long, Long>, onCleared: () -> Unit)

@Composable
internal expect fun platformNotificationsSection(c: ThemeColors, tick: Int)

@Composable
internal expect fun platformLanguageSection(c: ThemeColors, tick: Int)

@Composable
internal expect fun platformAppIcon(): ImageBitmap?

internal expect fun platformAppLabel(ctx: NavContext): String

internal expect fun platformPackageName(ctx: NavContext): String

internal expect fun platformInstalledAt(ctx: NavContext): String?

@Composable
internal expect fun platformAppInfoAction(c: ThemeColors, tag: String)

@Composable
internal expect fun platformStorageSizes(cleared: Int): Pair<Long, Long>

@Composable
internal expect fun platformStoreSizes(stores: List<CacheStoreDecl>): Map<String, String>

@Composable
internal expect fun platformPermsCounts(tick: Int): Pair<Int, Int>

@Composable
internal expect fun platformCachePage(dark: Boolean)

internal expect fun platformSupportedAbis(): List<String>

internal expect suspend fun platformReleaseCommit(url: String): String?

/** #2497 the sidecar of a release asset (name or URL), as BuiltFrom names it. */
internal expect fun platformSidecarUrl(asset: String): String

internal expect suspend fun platformHttpGet(url: String): String

/** The status of [url] and, for a `.source` sidecar, its commit; throws when no answer came (timeout, no network). */
internal expect suspend fun platformProbe(url: String): FleetReply

internal expect fun platformNowMillis(): Long

internal expect fun platformOpenFleetConfigsPage(ctx: NavContext, page: FleetConfigsPage): Boolean

/** #2484 the operating system the app runs on (the architecture comes from [platformSupportedAbis]). */
internal expect fun platformOs(): FleetOs

/** #2484 this app's theme choice; null where an app cannot set its own theme. */
internal expect fun platformTheme(ctx: NavContext): FleetTheme?

internal expect fun platformSetTheme(ctx: NavContext, theme: FleetTheme)

/** #2484 one of this app's own choices ([FleetPrefKeys]); null inherits. */
internal expect fun platformUiPref(ctx: NavContext, key: String): String?

internal expect fun platformSetUiPref(ctx: NavContext, key: String, value: String?)

/** #2484 whether this build can run a published web build inside itself. */
internal expect fun platformWebShellAvailable(): Boolean

@Composable
internal expect fun platformWebShell(choice: FleetWebChoice)

@Composable
internal expect fun platformBack(onBack: () -> Unit)

/** Keeps this window as the place outside requests for a Configs page go, and hands them to [FleetSettingsRoute.pending]. */
@Composable
internal expect fun platformConfigsRequests(ctx: NavContext)
