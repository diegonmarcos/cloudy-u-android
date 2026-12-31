package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.bottomnav.NavContext
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import com.diegonmarcos.superapp.fleetconfig.BuiltFrom
import com.diegonmarcos.superapp.fleetconfig.fetchReleaseCommit
import com.diegonmarcos.superapp.themebg.ThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/*
 * #2216 the Android side of the Configs platform twins (declared in FleetConfigsPlatform.kt; the browser side: src/wasmJsMain/.../FleetConfigsPlatformWasm.kt). Every body here is the
 * code the Configs pages ran before they moved to src/commonMain, moved verbatim: the APK reads the same device state and opens the same
 * settings screens. G7 (cloud-android-web-parity-guard.py) holds the two files to the same signatures.
 */

/** The full-screen Configs dialog: platform width off, edge to edge (the page clears the system bars itself). */
internal actual fun platformFullScreenDialog(): androidx.compose.ui.window.DialogProperties =
    androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

/** A write the Configs registries make from any thread: under the JVM monitor of [lock]. */
internal actual fun <T> platformLocked(lock: Any, block: () -> T): T = synchronized(lock, block)

/** FLEET_CONFIGS_B64 and the other baked blobs: java.util.Base64, as before. */
internal actual fun platformBase64Decode(b64: String): ByteArray = java.util.Base64.getDecoder().decode(b64)

/** "1.5" of human(): String.format with Locale.ROOT, as before. */
internal actual fun platformFixed1(v: Double): String = String.format(java.util.Locale.ROOT, "%.1f", v)

internal fun packageInfo(ctx: Context): PackageInfo? =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS) }.getOrNull()

internal fun requested(ctx: Context): List<String> = packageInfo(ctx)?.requestedPermissions?.toList().orEmpty()

/** "1.4.0 (12)": the declared version, or for a fork without android.* the installed package's. */
internal actual fun platformInstalledVersion(ctx: NavContext, decl: FleetConfigsDecl): String {
    val pi = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
    val name = decl.version.ifBlank { pi?.versionName.orEmpty() }.ifBlank { "?" }
    @Suppress("DEPRECATION") val code = if (decl.versionCode > 0) decl.versionCode.toLong()
        else if (pi == null) 0L else if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    return if (code > 0) "$name ($code)" else name
}


/** Opens a fleet app; when it is not installed, the fleet's release page (where Cloud Store itself installs from). */
internal actual fun platformLaunchApp(ctx: NavContext, pkg: String) {
    val launch = if (pkg.isBlank()) null else ctx.packageManager.getLaunchIntentForPackage(pkg)
    if (launch != null) open(ctx, launch) else open(ctx, "https://github.com/diegonmarcos/cloudy-u-android/releases/latest")
}


internal fun dirSize(f: File?): Long {
    if (f == null || !f.exists()) return 0L
    var total = 0L
    var seen = 0
    f.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }.forEach {
        if (it.isFile) total += it.length()
        if (++seen > 200_000) return total
    }
    return total
}


/** GeneralState's battery word for this app (General > Battery); blank when the getter fails. */
internal actual fun platformBatteryState(ctx: NavContext): String =
    runCatching {
            GeneralState.battery((ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName))
        }.getOrDefault("")

/** GeneralState's notifications words (General > Notifications); blank when the getter fails. */
internal actual fun platformNotificationsState(ctx: NavContext): String =
    runCatching {
            val ch = (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notificationChannels
            GeneralState.notifications(NotificationManagerCompat.from(ctx).areNotificationsEnabled(), ch.size, ch.count { it.importance != NotificationManager.IMPORTANCE_NONE })
        }.getOrDefault("")

/** The language tag the app runs in, or the system default's tag (GeneralState.language). */
internal actual fun platformLanguageTag(ctx: NavContext): String {
    val app = if (android.os.Build.VERSION.SDK_INT >= 33) ctx.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales?.toLanguageTags().orEmpty() else ""
    return if (app.isNotBlank()) app else ctx.resources.configuration.locales[0].toLanguageTag()
}
/** Update: Cloud Store's Phone page (installed apps and their updates); its release page when the Store is not installed. */
internal actual fun platformOpenStore(ctx: NavContext, decl: FleetConfigsDecl): Boolean {
    val i = Intent("${decl.storePkg}.OPEN").setPackage(decl.storePkg).putExtra("tab", "phone").putExtra("package", ctx.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (decl.storePkg.isNotBlank() && runCatching { ctx.startActivity(i) }.isSuccess) return true
    return runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/${decl.update.repo}/releases/tag/${decl.update.tag}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/** The GitHub REST read of the release notes (blocking: run on the IO dispatcher by [platformHttpGet]). */
private fun releasesGet(url: String): String {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8000; c.readTimeout = 10000; c.instanceFollowRedirects = true
    c.setRequestProperty("Accept", "application/vnd.github+json")
    c.setRequestProperty("User-Agent", "cloud-fleet-configs")
    try {
        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally { c.disconnect() }
}

// ── the sections of Configs > General that read and open the phone's own settings (moved verbatim from FleetConfigsPages.kt) ──

@Composable
internal actual fun platformPermsSection(c: ThemeColors, tick: Int) {
    val ctx = LocalContext.current
    // #1360 the ONE shared section (libs:perms): every grant this app declares in build.json::perms (its own and its
    // helper apps'), live state, Grant / Open per row and Grant all. Never a second list here.
    // #1372 the lib draws the install-time grants too (Granted at install), so no count line here.
    com.diegonmarcos.superapp.perms.AppPermsSection(tick, com.diegonmarcos.superapp.perms.PermsStyle(ink = c.ink, dim = c.inkDim, accent = c.accent))
    ActionButton("App info", c, "fleetcfg_open_perms") { com.diegonmarcos.superapp.perms.PermsPages.openAppInfo(ctx, ctx.packageName) }
}

@Composable
internal actual fun platformBatterySection(c: ThemeColors, tick: Int) {
    val ctx = LocalContext.current
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    val unrestricted = remember(tick) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
    StatusRow(if (unrestricted) "Unrestricted: not battery optimised" else "Battery optimised: Android may stop background work", unrestricted, c)
    if (Build.VERSION.SDK_INT >= 28) {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val restricted = remember(tick) { am.isBackgroundRestricted }
        StatusRow(if (restricted) "Background use restricted" else "Background use allowed", !restricted, c)
    }
    ActionButton(if (unrestricted) "Battery settings" else "Allow unrestricted battery", c, "fleetcfg_open_battery") {
        // #1360 the exemption request (package-scoped when the manifest allows it) and its fallbacks live in libs:perms.
        com.diegonmarcos.superapp.perms.Perms.catalogue(ctx).byId("battery_opt")?.let { com.diegonmarcos.superapp.perms.PermsSettings.open(ctx, it) }
    }
}

@Composable
internal actual fun platformStorageSection(c: ThemeColors, tick: Int, sizes: Pair<Long, Long>, onCleared: () -> Unit) {
    val ctx = LocalContext.current
    KeyValue("App data", if (sizes.first < 0) "…" else human(sizes.first), c)
    KeyValue("Cache", if (sizes.second < 0) "…" else human(sizes.second), c)
    val backup = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0
    StatusRow(if (backup) "Android backup allowed" else "Android backup off for this app", backup, c)
    Text("Settings and app state are part of the phone profile Cloud Account backs up to, and restores from, the private vault repository.",
        color = c.inkDim, fontSize = 10.sp)
    if (requested(ctx).contains("android.permission.MANAGE_EXTERNAL_STORAGE") && Build.VERSION.SDK_INT >= 30) {
        val all = remember(tick) { runCatching { Environment.isExternalStorageManager() }.getOrDefault(false) }   // a JVM screenshot host has no volume list
        StatusRow("All-files access", all, c)
        if (!all) ActionButton("Allow all-files access", c, "fleetcfg_open_allfiles") {
            com.diegonmarcos.superapp.perms.Perms.catalogue(ctx).byId("all_files")?.let { com.diegonmarcos.superapp.perms.PermsSettings.open(ctx, it) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ActionButton("Clear cache", c, "fleetcfg_clear_cache") {
            ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            ctx.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
            onCleared()
        }
        ActionButton("Storage settings", c, "fleetcfg_open_storage") { com.diegonmarcos.superapp.perms.PermsPages.openAppInfo(ctx, ctx.packageName) }
    }
}

@Composable
internal actual fun platformNotificationsSection(c: ThemeColors, tick: Int) {
    val ctx = LocalContext.current
    val on = remember(tick) { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    val channels = remember(tick) { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notificationChannels }
    StatusRow(if (on) "Notifications allowed" else "Notifications blocked", on, c)
    if (channels.isEmpty()) Text("No notification channel created yet.", color = c.inkDim, fontSize = 10.sp)
    channels.forEach { ch -> StatusRow(ch.name.toString(), ch.importance != NotificationManager.IMPORTANCE_NONE, c) }
    ActionButton("Notification settings", c, "fleetcfg_open_notifications") {
        com.diegonmarcos.superapp.perms.PermsPages.open(ctx, com.diegonmarcos.superapp.perms.PermsPages.notificationsIntent(ctx.packageName))
    }
}

@Composable
internal actual fun platformLanguageSection(c: ThemeColors, tick: Int) {
    val ctx = LocalContext.current
    val current = remember(tick) {
        val app = if (Build.VERSION.SDK_INT >= 33) ctx.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales?.toLanguageTags().orEmpty() else ""
        if (app.isNotBlank()) app else "System default (" + ctx.resources.configuration.locales[0].displayName + ")"
    }
    KeyValue("App language", current, c)
    ActionButton("Change language", c, "fleetcfg_open_language") {
        com.diegonmarcos.superapp.perms.PermsPages.open(ctx, com.diegonmarcos.superapp.perms.PermsPages.languageIntent(ctx.packageName))
    }
}

// ── About ───────────────────────────────────────────────────────────────────────────────────────────────────────

/** The launcher icon of this app, as the About header draws it. */
@Composable
internal actual fun platformAppIcon(): ImageBitmap? {
    val ctx = LocalContext.current
    return remember(ctx) { runCatching { ctx.packageManager.getApplicationIcon(ctx.packageName).toBitmap(192, 192).asImageBitmap() }.getOrNull() }
}

/** The app's label when its declaration names none (a fork). */
internal actual fun platformAppLabel(ctx: NavContext): String = ctx.applicationInfo.loadLabel(ctx.packageManager).toString()

/** The installed package (About > Build). */
internal actual fun platformPackageName(ctx: NavContext): String = ctx.packageName

/** When this package was last installed or updated ("yyyy-MM-dd HH:mm"), or null. */
internal actual fun platformInstalledAt(ctx: NavContext): String? =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        ?.let { pi -> java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date(pi.lastUpdateTime)) }

/** About > Support and debug: the system App info screen of this app (libs:perms builds the intent). */
@Composable
internal actual fun platformAppInfoAction(c: ThemeColors, tag: String) {
    val ctx = LocalContext.current
    ActionButton("App info", c, tag) { com.diegonmarcos.superapp.perms.PermsPages.openAppInfo(ctx, ctx.packageName) }
}

// ── General ─────────────────────────────────────────────────────────────────────────────────────────────────────

/** App data and cache sizes for General > Storage, re-read after Clear cache ([cleared]); -1 while reading. */
@Composable
internal actual fun platformStorageSizes(cleared: Int): Pair<Long, Long> {
    val ctx = LocalContext.current
    val sizes by produceState(Pair(-1L, -1L), cleared) {
        value = withContext(Dispatchers.IO) { Pair(dirSize(File(ctx.applicationInfo.dataDir)), dirSize(ctx.cacheDir) + dirSize(ctx.externalCacheDir)) }
    }
    return sizes
}

/** #2461 Each declared store's size on disk, read off the main thread; an id is absent while it is read. */
@Composable
internal actual fun platformStoreSizes(stores: List<CacheStoreDecl>): Map<String, String> {
    val ctx = LocalContext.current
    val sizes by produceState(emptyMap<String, String>(), stores) {
        value = withContext(Dispatchers.IO) {
            val data = File(ctx.applicationInfo.dataDir)
            stores.associate { st ->
                st.id to runCatching {
                    human(FleetCacheStores.read(FleetCacheStores.resolve(st.path, data, { ctx.externalCacheDir }, { ctx.getExternalFilesDir(null) })).bytes)
                }.getOrElse { "not available: ${it.javaClass.simpleName}" }
            }
        }
    }
    return sizes
}

/** (granted, applicable) of the grants this app declares (libs:perms), for General's Perms state. */
@Composable
internal actual fun platformPermsCounts(tick: Int): Pair<Int, Int> {
    val perms = com.diegonmarcos.superapp.perms.rememberAppPerms(tick)
    val granted = perms.items.count { it.state == com.diegonmarcos.superapp.perms.PermState.GRANTED }
    val total = perms.items.count { it.state != com.diegonmarcos.superapp.perms.PermState.NOT_APPLICABLE }
    return granted to total
}

/** Configs > Cache & Data (#2031): Android's storage figures, the app's folders, its WebView site storage (FleetCachePage). */
@Composable
internal actual fun platformCachePage(dark: Boolean) {
    FleetCachePage(dark)
}


// ── Update ──────────────────────────────────────────────────────────────────────────────────────────────────────

/** The ABIs this phone runs, best first: which release asset is "this app" (decl.update.asset). */
internal actual fun platformSupportedAbis(): List<String> = Build.SUPPORTED_ABIS.toList()

internal actual fun platformSidecarUrl(asset: String): String = BuiltFrom.sidecarUrl(asset)

/** The build commit of the published APK (its .source sidecar, BuiltFrom the one reader), off the main thread. */
internal actual suspend fun platformReleaseCommit(url: String): String? = withContext(Dispatchers.IO) { BuiltFrom.fetchReleaseCommit(url) }

/** One small request: the status, a sidecar's commit and when the file was published. */
internal actual suspend fun platformProbe(url: String): FleetReply = withContext(Dispatchers.IO) {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8000; c.readTimeout = 8000; c.instanceFollowRedirects = true
    c.setRequestProperty("User-Agent", "cloud-fleet-configs")
    try {
        val code = c.responseCode
        val commit = if (code in 200..299 && url.endsWith(".source")) BuiltFrom.commitFromSidecar(c.inputStream.bufferedReader().use { it.readText() }) else null
        FleetReply(code, commit.orEmpty(), c.getHeaderField("Last-Modified").orEmpty())
    } finally { c.disconnect() }
}

internal actual fun platformNowMillis(): Long = System.currentTimeMillis()

/** A GitHub REST read (the release notes), off the main thread. */
internal actual suspend fun platformHttpGet(url: String): String = withContext(Dispatchers.IO) { releasesGet(url) }


/** FleetConfigsMenu: the APK opens its Configs activity (true = handled, nothing to draw in place). */
internal actual fun platformOpenFleetConfigsPage(ctx: NavContext, page: FleetConfigsPage): Boolean {
    FleetConfigsEntries.open(ctx, page)
    return true
}

internal actual fun open(ctx: NavContext, url: String) {
    if (url.isNotBlank()) open(ctx, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
}

internal fun open(ctx: Context, intent: Intent) {
    runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal actual fun platformOs(): FleetOs = FleetOs.Android

// #2484 kept in the nav_ui store (already in the fleet manifest); UiModeManager keeps and applies the app's own night mode from Android 12
internal actual fun platformTheme(ctx: NavContext): FleetTheme? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val id = ctx.getSharedPreferences("nav_ui", android.content.Context.MODE_PRIVATE).getString("theme", null)
    return FleetTheme.entries.firstOrNull { it.id == id } ?: FleetTheme.System
}

internal actual fun platformSetTheme(ctx: NavContext, theme: FleetTheme) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    ctx.getSharedPreferences("nav_ui", android.content.Context.MODE_PRIVATE).edit().putString("theme", theme.id).apply()
    val mode = when (theme) {
        FleetTheme.System -> android.app.UiModeManager.MODE_NIGHT_AUTO
        FleetTheme.Light -> android.app.UiModeManager.MODE_NIGHT_NO
        FleetTheme.Dark -> android.app.UiModeManager.MODE_NIGHT_YES
    }
    (ctx.getSystemService(android.content.Context.UI_MODE_SERVICE) as? android.app.UiModeManager)?.setApplicationNightMode(mode)
}

internal actual fun platformUiPref(ctx: NavContext, key: String): String? =
    ctx.getSharedPreferences("nav_ui", android.content.Context.MODE_PRIVATE).getString(key, null)

internal actual fun platformSetUiPref(ctx: NavContext, key: String, value: String?) {
    ctx.getSharedPreferences("nav_ui", android.content.Context.MODE_PRIVATE).edit().putString(key, value).apply()
}

internal actual fun platformWebShellAvailable(): Boolean = FleetWebView.AVAILABLE

@Composable
internal actual fun platformWebShell(choice: FleetWebChoice) {
    FleetWebView.Page(choice)
}

@Composable
internal actual fun platformBack(onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
}

// #2484 the window that hosts the shared scaffold and is the app's launcher: FleetConfigsActivity redirects there
internal const val CONFIGS_HOST_STORE: String = "nav_ui"
internal const val CONFIGS_HOST_KEY: String = "configs_host"

private fun Context.isLauncher(activity: android.app.Activity): Boolean {
    val component = packageManager.getLaunchIntentForPackage(packageName)?.component ?: return false
    val target = runCatching { packageManager.getActivityInfo(component, 0).targetActivity }.getOrNull()
    return (target ?: component.className) == activity.javaClass.name
}

private fun takeRequest(intent: Intent?) {
    val asked = intent?.getStringExtra(FleetConfigsActivity.EXTRA_PAGE) ?: return
    intent.removeExtra(FleetConfigsActivity.EXTRA_PAGE)
    FleetSettingsRoute.pending = asked
}

@androidx.compose.runtime.Composable
internal actual fun platformConfigsRequests(ctx: NavContext) {
    val activity = ctx as? androidx.activity.ComponentActivity ?: return
    androidx.compose.runtime.DisposableEffect(activity) {
        val listener = androidx.core.util.Consumer<Intent> { takeRequest(it) }
        if (activity.isLauncher(activity)) {
            activity.getSharedPreferences(CONFIGS_HOST_STORE, Context.MODE_PRIVATE).edit().putString(CONFIGS_HOST_KEY, activity.javaClass.name).apply()
            takeRequest(activity.intent)
            activity.addOnNewIntentListener(listener)
        }
        onDispose { activity.removeOnNewIntentListener(listener) }
    }
}
