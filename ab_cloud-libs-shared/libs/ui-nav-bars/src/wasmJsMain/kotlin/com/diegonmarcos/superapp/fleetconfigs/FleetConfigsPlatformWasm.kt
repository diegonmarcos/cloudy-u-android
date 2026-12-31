@file:OptIn(ExperimentalEncodingApi::class)

package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.bottomnav.NavContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.fleet.platform.FleetFmt
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.get
import com.diegonmarcos.superapp.fleetconfig.BuiltFrom
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.JsString
import kotlin.js.Promise

/*
 * #2216 the browser side of the Configs platform twins (declared in FleetConfigsPlatform.kt; the Android side: src/androidMain/.../FleetConfigsPlatformAndroid.kt).
 * What a browser really has is read from the browser (the language, the notification permission, the site's storage use, the release over fetch);
 * what exists only on the phone (Android's permission grants, battery optimisation, the app's data folders and backup flag, its Cache & Data
 * figures, the system App info screen) draws the ONE shared KitUnavailable with the reason declared in [FleetConfigsWebUnavailable].
 */

/** The Configs sections a browser cannot have, and why: the declaration the wasm twins draw (KitUnavailable). */
internal object FleetConfigsWebUnavailable {
    const val PERMS = "Android permission grants belong to the installed app on the phone; a browser page holds none."
    const val BATTERY = "Battery optimisation is an Android setting of the installed app; a browser page has no battery policy."
    const val STORAGE = "App data, cache and Android backup are the installed app's folders on the phone; the browser keeps only this site's storage."
    const val CACHE = "Cache & Data measures the installed app's folders and WebView storage on the phone (Android's storage figures)."
}

/** The full-screen Configs dialog: platform width off (a browser window has no system bars to fit). */
internal actual fun platformFullScreenDialog(): androidx.compose.ui.window.DialogProperties =
    androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)

/** One thread in a browser page: the write needs no monitor. */
internal actual fun <T> platformLocked(lock: Any, block: () -> T): T = block()

/** The baked blobs: kotlin.io.encoding.Base64 (the standard alphabet java.util.Base64.getDecoder reads). */
internal actual fun platformBase64Decode(b64: String): ByteArray = Base64.decode(b64)

/** "%.1f" in the root locale: libs:platform's FleetFmt.fixed (half up, as String.format). */
internal actual fun platformFixed1(v: Double): String = FleetFmt.fixed(v, 1)

/** The declared version: a browser page has no installed package to ask (a fork's page shows "?"). */
internal actual fun platformInstalledVersion(ctx: NavContext, decl: FleetConfigsDecl): String {
    val name = decl.version.ifBlank { "?" }
    val code = decl.versionCode.toLong()
    return if (code > 0) "$name ($code)" else name
}

/** A fleet app is not installed in a browser: the fleet's release page, where the APK's own fallback goes too. */
internal actual fun platformLaunchApp(ctx: NavContext, pkg: String) {
    open(ctx, "https://github.com/diegonmarcos/cloudy-u-android/releases/latest")
}

/** No battery policy in a browser: no state word (the section draws its KitUnavailable). */
internal actual fun platformBatteryState(ctx: NavContext): String = ""

@JsFun("() => (typeof Notification === 'undefined') ? 'unsupported' : Notification.permission")
private external fun jsNotificationPermission(): String

@JsFun("() => (typeof Notification === 'undefined') ? Promise.resolve('unsupported') : Notification.requestPermission()")
private external fun jsRequestNotifications(): Promise<JsString>

@JsFun("() => navigator.language || ''")
private external fun jsLanguage(): String

@JsFun("() => (navigator.storage && navigator.storage.estimate) ? navigator.storage.estimate().then(e => String(e.usage || 0)) : Promise.resolve('-1')")
private external fun jsStorageUsage(): Promise<JsString>

/** The browser's notification permission for this page, in GeneralState's words (no channels on the web). */
internal actual fun platformNotificationsState(ctx: NavContext): String = GeneralState.notifications(jsNotificationPermission() == "granted", 0, 0)

/** The page's language: the browser's. */
internal actual fun platformLanguageTag(ctx: NavContext): String = jsLanguage()

/** Update: Cloud Store is the phone's app store; the page opens the release page the Store installs from (the APK's own fallback). */
internal actual fun platformOpenStore(ctx: NavContext, decl: FleetConfigsDecl): Boolean {
    open(ctx, "https://github.com/${decl.update.repo}/releases/tag/${decl.update.tag}")
    return true
}

/** A host's theme need not be the kit's, so the pane brings CloudKitTheme over the Configs page's own colours. */
@Composable
private fun Gone(label: String?, why: String, c: ThemeColors) =
    CloudKitTheme(KitPalette(c.top, c.island, c.ink, c.inkDim, c.ink, c.islandBorder, c.bottom)) { KitUnavailable(label, why) }

// ── the sections of Configs > General ──────────────────────────────────────────────────────────────────────────

@Composable
internal actual fun platformPermsSection(c: ThemeColors, tick: Int) {
    Gone(null, FleetConfigsWebUnavailable.PERMS, c)
}

@Composable
internal actual fun platformBatterySection(c: ThemeColors, tick: Int) {
    Gone(null, FleetConfigsWebUnavailable.BATTERY, c)
}

@Composable
internal actual fun platformStorageSection(c: ThemeColors, tick: Int, sizes: Pair<Long, Long>, onCleared: () -> Unit) {
    KeyValue("Site storage", if (sizes.first < 0) "…" else human(sizes.first), c)
    Gone(null, FleetConfigsWebUnavailable.STORAGE, c)
}

@Composable
internal actual fun platformNotificationsSection(c: ThemeColors, tick: Int) {
    val scope = rememberCoroutineScope()
    var asked by remember { mutableIntStateOf(0) }
    val perm = remember(tick, asked) { jsNotificationPermission() }
    StatusRow(
        when (perm) { "granted" -> "Notifications allowed"; "unsupported" -> "This browser has no notifications"; else -> "Notifications blocked" },
        perm == "granted", c,
    )
    if (perm == "default") ActionButton("Allow notifications", c, "fleetcfg_open_notifications") {
        scope.launch { runCatching { jsRequestNotifications().await<JsString>() }; asked++ }
    }
}

@Composable
internal actual fun platformLanguageSection(c: ThemeColors, tick: Int) {
    KeyValue("App language", "Browser default (" + jsLanguage().ifBlank { "unknown" } + ")", c)
    Body("The page follows the browser's language settings.", c)
}

// ── About ───────────────────────────────────────────────────────────────────────────────────────────────────────

/** The launcher icon is the installed app's: a page draws its header without it. */
@Composable
internal actual fun platformAppIcon(): ImageBitmap? = null

/** The page's own title (the generated host's index.html names the app). */
internal actual fun platformAppLabel(ctx: NavContext): String = document.title

/** A page is no installed package: the declared application id. */
internal actual fun platformPackageName(ctx: NavContext): String = FleetConfigs.current.applicationId

/** A page is not installed: no install time. */
internal actual fun platformInstalledAt(ctx: NavContext): String? = null

/** No system App info screen in a browser: nothing to open. */
@Composable
internal actual fun platformAppInfoAction(c: ThemeColors, tag: String) {}

// ── General ─────────────────────────────────────────────────────────────────────────────────────────────────────

/** This site's storage use (navigator.storage.estimate), and no separate cache figure (-1: not measured). */
@Composable
internal actual fun platformStorageSizes(cleared: Int): Pair<Long, Long> {
    val sizes by produceState(Pair(-1L, -1L), cleared) {
        value = Pair(runCatching { jsStorageUsage().await<JsString>().toString().toLong() }.getOrDefault(-1L), -1L)
    }
    return sizes
}

/** No Android grants on a page: none declared here (the Perms tab draws its KitUnavailable). */
@Composable
internal actual fun platformPermsCounts(tick: Int): Pair<Int, Int> = 0 to 0

/** Configs > Cache & Data: Android's storage figures of the installed app. */
@Composable
internal actual fun platformCachePage(dark: Boolean) {
    Gone("Cache & Data", FleetConfigsWebUnavailable.CACHE, ThemeBackground.colors(dark))
}

// ── Update ──────────────────────────────────────────────────────────────────────────────────────────────────────

/** The phone build the fleet publishes first (arm64-v8a): the release asset whose commit the page compares. */
internal actual fun platformSupportedAbis(): List<String> = listOf("arm64-v8a")

internal actual fun platformSidecarUrl(asset: String): String = BuiltFrom.sidecarUrl(asset)

/** A release download sends no CORS header, so a page cannot read its `.source` sidecar: no request, which would only fail in the console. */
internal actual suspend fun platformReleaseCommit(url: String): String? = null

@Composable
internal actual fun platformStoreSizes(stores: List<CacheStoreDecl>): Map<String, String> =
    stores.associate { it.id to "not available: a browser does not report per-store sizes" }

/** A GitHub REST read over fetch. */
internal actual suspend fun platformHttpGet(url: String): String {
    // GitHub answers with a wildcard CORS origin, which a browser refuses on a request carrying the session
    val r = FleetPlatform.current.http.send(FleetRequest(url, accept = "application/vnd.github+json", anonymous = url.startsWith("https://api.github.com/")))
    if (!r.ok) error("HTTP ${r.code}")
    return r.body
}

/** Used for the live page; release downloads send no CORS header, so a page reads the release over the REST API instead. */
internal actual suspend fun platformProbe(url: String): FleetReply = FleetReply(FleetPlatform.current.http.get(url).code)

@JsFun("() => Date.now()")
private external fun jsNow(): Double

internal actual fun platformNowMillis(): Long = jsNow().toLong()

/** FleetConfigsMenu: a page has no Configs activity; false = the menu draws the same Configs screen in place. */
internal actual fun platformOpenFleetConfigsPage(ctx: NavContext, page: FleetConfigsPage): Boolean = false

internal actual fun open(ctx: NavContext, url: String) {
    if (url.isNotBlank()) window.open(url, "_blank")
}

internal actual fun platformOs(): FleetOs = FleetOs.Browser

internal actual fun platformTheme(ctx: NavContext): FleetTheme? = null

internal actual fun platformSetTheme(ctx: NavContext, theme: FleetTheme) {}

internal actual fun platformUiPref(ctx: NavContext, key: String): String? = localStorage.getItem("nav_ui/$key")

internal actual fun platformSetUiPref(ctx: NavContext, key: String, value: String?) {
    if (value == null) localStorage.removeItem("nav_ui/$key") else localStorage.setItem("nav_ui/$key", value)
}

internal actual fun platformWebShellAvailable(): Boolean = false

@Composable
internal actual fun platformWebShell(choice: FleetWebChoice) {}

@Composable
internal actual fun platformBack(onBack: () -> Unit) {}

@androidx.compose.runtime.Composable
internal actual fun platformConfigsRequests(ctx: NavContext) {}
