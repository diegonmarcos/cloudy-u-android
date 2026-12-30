package com.diegonmarcos.capitalfinterm

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.diegonmarcos.capitalfinterm.ui.EncryptedSecretBox
import com.diegonmarcos.capitalfinterm.ui.fin.FinFontSet
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.KvStore
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/* The Android actuals of commonMain's Platform.kt; the browser's are in app/src/wasmJsMain. */

private const val CB_CACHE = "cb-refresh.json"

actual fun platformAssetText(ctx: FleetContext, name: String): String = ctx.applicationContext.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }

actual fun platformCbCached(ctx: FleetContext): String? = File(ctx.applicationContext.filesDir, CB_CACHE).let { if (it.isFile) runCatching { it.readText() }.getOrNull() else null }

actual fun platformCbRefresh(ctx: FleetContext, decl: CbDecl): CbSnapshot {
    val now = Date()
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(now)
    val year = Calendar.getInstance().get(Calendar.YEAR)
    val json = CbRefresh(UrlHttp(maxBytes = 16_000_000), decl, today, year).run()
    val snap = CbSnapshot.parse(json)
    if (snap.series.values.sumOf { it.size } == 0) throw java.io.IOException("no source answered")
    File(ctx.applicationContext.filesDir, CB_CACHE).writeText(json)
    return snap
}

actual fun platformCbFailNote(decl: CbDecl): String = decl.word("na_long")

actual fun platformSecretBox(ctx: FleetContext): SecretBox = EncryptedSecretBox(ctx)

/** The holdings list: the app's one plain preference file, the name and keys it has always had. */
actual fun platformHoldings(ctx: FleetContext): KvStore = SharedPreferencesStore(ctx.getSharedPreferences("holdings", Context.MODE_PRIVATE))

actual fun <K : Any, V : Any> platformCache(): MutableMap<K, V> = ConcurrentHashMap()

actual fun platformFinFonts(): FinFontSet = FinFontSet(
    condensed = FontFamily(
        Font(R.font.ibm_plex_sans_condensed_regular, FontWeight.Normal), Font(R.font.ibm_plex_sans_condensed_medium, FontWeight.Medium),
        Font(R.font.ibm_plex_sans_condensed_semibold, FontWeight.SemiBold), Font(R.font.ibm_plex_sans_condensed_semibold, FontWeight.Bold),
    ),
    plain = FontFamily(Font(R.font.roboto_regular, FontWeight.Normal), Font(R.font.roboto_medium, FontWeight.Medium), Font(R.font.roboto_medium, FontWeight.SemiBold)),
    mono = FontFamily(Font(R.font.noto_sans_mono_regular, FontWeight.Normal), Font(R.font.noto_sans_mono_medium, FontWeight.Medium), Font(R.font.noto_sans_mono_medium, FontWeight.SemiBold)),
)

actual fun platformParallel(threads: Int, waitMs: Long, tasks: List<() -> Unit>) {
    val pool = Executors.newFixedThreadPool(minOf(threads, maxOf(1, tasks.size)))
    val running = tasks.map { task -> pool.submit { task() } }
    pool.shutdown()
    if (waitMs > 0L) pool.awaitTermination(waitMs, TimeUnit.MILLISECONDS) else running.forEach { it.get() }
}

actual fun platformSleep(ms: Long) = Thread.sleep(ms)

actual fun platformLocked(lock: Any, block: () -> Unit) = synchronized(lock, block)

actual fun platformHttp(maxBytes: Int): Http = UrlHttp(maxBytes = maxBytes)

actual fun platformZoneId(): String = java.time.ZoneId.systemDefault().id

actual fun platformMeshHttp(connectMs: Int, readMs: Int, hosts: Set<String>): Http = UrlHttp(connectMs = connectMs, readMs = readMs, cleartextHosts = hosts)

actual fun platformBaked(): FinBaked = FinBaked(
    sectionsB64 = BuildConfig.UI_SECTIONS_B64,
    bottomNav = BuildConfig.UI_BOTTOM_NAV,
    defaultSection = BuildConfig.UI_DEFAULT_SECTION,
    stacksB64 = BuildConfig.UI_STACKS_B64,
    redirectsB64 = BuildConfig.UI_REDIRECTS_B64,
    targetsB64 = BuildConfig.UI_TARGETS_B64,
    navUiB64 = BuildConfig.UI_NAV_UI_B64,
    fleetMeshB64 = BuildConfig.FLEET_MESH_B64,
    gitShortSha = BuildConfig.GIT_SHORT_SHA,
)
