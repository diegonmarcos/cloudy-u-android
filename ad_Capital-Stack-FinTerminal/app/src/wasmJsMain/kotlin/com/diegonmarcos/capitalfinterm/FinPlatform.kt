package com.diegonmarcos.capitalfinterm

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.diegonmarcos.capitalfinterm.ui.fin.FinFontSet
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetIOException
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.KvStore
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlin.js.Promise
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.await
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.ActionResult
import com.diegonmarcos.fleet.platform.FleetClock

/* The browser actuals of commonMain's Platform.kt; Android's are in app/src/androidMain. */

/** The data files the APK packs as assets: on the web they are the page's documents. */
actual fun platformAssetText(ctx: FleetContext, name: String): String = FleetPlatform.current.docs.require(name)

/** The browser keeps no refreshed copy: a refresh shows on the page that asked for it. */
actual fun platformCbCached(ctx: FleetContext): String? = null

/** The same refresh as the APK's, over the browser's fetch: a source that refuses cross-site pages counts as not answering. */
actual suspend fun platformCbRefresh(ctx: FleetContext, decl: CbDecl): CbSnapshot {
    val today = utcToday()
    val snap = CbSnapshot.parse(CbRefresh(platformHttp(16_000_000), decl, today.toString(), today.year).run())
    if (snap.series.values.sumOf { it.size } == 0) throw FleetIOException("no source answered")
    return snap
}

actual fun platformCbFailNote(decl: CbDecl): String = decl.word("na_long")

/** The keys' store: the browser never puts them in localStorage (libs:platform SecureStore). */
actual fun platformSecretBox(ctx: FleetContext): SecretBox = object : SecretBox {
    private val store = FleetPlatform.current.secure("capital_finterm_source_keys")
    override fun get(id: String): String? = store.getString(id)
    override fun put(id: String, value: String) = store.putString(id, value)
    override fun remove(id: String) = store.remove(id)
}

actual fun platformHoldings(ctx: FleetContext): KvStore = FleetPlatform.current.kv("holdings")

/** The bytes of the APK's res/font files by name, filled by the web host before the first frame. */
object FinWebFonts {
    var files: Map<String, ByteArray> = emptyMap()
}

actual fun <K : Any, V : Any> platformCache(): MutableMap<K, V> = LinkedHashMap()

/** The same font files as the APK's res/font. */
actual fun platformFinFonts(): FinFontSet {
    fun face(name: String, weight: FontWeight) = Font("$name-${weight.weight}", FinWebFonts.files.getValue(name), weight)
    return FinFontSet(
        condensed = FontFamily(
            face("ibm_plex_sans_condensed_regular", FontWeight.Normal), face("ibm_plex_sans_condensed_medium", FontWeight.Medium),
            face("ibm_plex_sans_condensed_semibold", FontWeight.SemiBold), face("ibm_plex_sans_condensed_semibold", FontWeight.Bold),
        ),
        plain = FontFamily(face("roboto_regular", FontWeight.Normal), face("roboto_medium", FontWeight.Medium), face("roboto_medium", FontWeight.SemiBold)),
        mono = FontFamily(face("noto_sans_mono_regular", FontWeight.Normal), face("noto_sans_mono_medium", FontWeight.Medium), face("noto_sans_mono_medium", FontWeight.SemiBold)),
    )
}

/** The page has one thread: [threads] bounds how many requests are in flight at once. */
actual suspend fun platformParallel(threads: Int, waitMs: Long, tasks: List<suspend () -> Unit>) {
    val gate = Semaphore(threads)
    val all: suspend () -> Unit = { coroutineScope { tasks.forEach { task -> launch { gate.withPermit { task() } } } } }
    if (waitMs > 0L) withTimeoutOrNull(waitMs) { all() } else all()
}

actual fun platformSleep(ms: Long): Unit = throw UnsupportedOperationException("a browser page cannot block to pace requests")

actual fun platformLocked(lock: Any, block: () -> Unit) = block()

@JsFun("() => location.protocol === 'https:'")
private external fun jsSecurePage(): Boolean

/**
 * The app's GET and POST over the fleet's one web HTTP seam (libs:platform FleetHttpEngine, fetch), no cookie and no credential, as on Android.
 * The User-Agent is the browser's own: a page may not set it. An unreachable or cross-site-refusing source throws, so the panel says so.
 */
private class WebHttp(private val maxBytes: Int) : Http {
    override suspend fun get(url: String): String = call(FleetRequest(url, anonymous = true))

    override suspend fun post(url: String): String = call(FleetRequest(url, method = "POST", anonymous = true))

    override suspend fun send(url: String, headers: Map<String, String>, body: String?): String = call(
        FleetRequest(url, method = if (body == null) "GET" else "POST", body = body, anonymous = true,
            headers = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }),
    )

    private suspend fun call(request: FleetRequest): String {
        // a browser blocks plain http from an https page before any request leaves: say so instead of asking
        if (jsSecurePage() && request.url.startsWith("http://")) throw FleetIOException("an https page cannot reach a plain-http address")
        val reply = FleetPlatform.current.http.send(request)
        if (!reply.ok) throw FleetIOException(if (reply.code < 0) reply.body.ifEmpty { "unreachable" } else "HTTP ${reply.code}")
        if (reply.body.length > maxBytes) throw FleetIOException("answer too large")
        return reply.body
    }
}

actual fun platformHttp(maxBytes: Int): Http = WebHttp(maxBytes)

actual fun platformZoneId(): String = TimeZone.currentSystemDefault().id

/** The declared mesh addresses, asked as they are: from an https page the browser refuses plain http, and the page says the source is unreachable. */
actual fun platformMeshHttp(connectMs: Int, readMs: Int, hosts: Set<String>): Http = WebHttp(4_000_000)

actual fun platformOpenUrl(ctx: FleetContext, url: String) {
    FleetPlatform.current.actions.openUrl(url)
}

actual fun platformCopy(ctx: FleetContext, label: String, text: String): Boolean = FleetPlatform.current.actions.copy(label, text) is ActionResult.Done

actual fun platformShare(ctx: FleetContext, name: String, text: String) {
    FleetPlatform.current.actions.share(text, name)
}

actual fun platformAppContext(ctx: FleetContext): FleetContext = ctx

@JsFun("() => window.matchMedia('(prefers-reduced-motion: reduce)').matches")
private external fun jsReducedMotion(): Boolean

actual fun platformReduceMotion(ctx: FleetContext): Boolean = jsReducedMotion()

/** A hidden tab's timers are already throttled by the browser. */
@Composable
actual fun platformResumed(): Boolean = true

@Composable
actual fun platformBack(enabled: Boolean, onBack: () -> Unit) = Unit

@JsFun("(u) => fetch(u).then(r => r.arrayBuffer()).then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return btoa(s); })")
private external fun jsFontBytes(url: String): Promise<JsString>

private val FONT_FILES = listOf(
    "ibm_plex_sans_condensed_regular", "ibm_plex_sans_condensed_medium", "ibm_plex_sans_condensed_semibold",
    "roboto_regular", "roboto_medium", "noto_sans_mono_regular", "noto_sans_mono_medium",
)

/** Fetches the APK's res/font files (build.json::web.static_assets copies them into the page's fonts folder) and sets the browser's zone. */
@OptIn(ExperimentalEncodingApi::class, ExperimentalTime::class)
@Composable
actual fun platformFontsReady(): Boolean {
    var ready by remember { mutableStateOf(FinWebFonts.files.isNotEmpty()) }
    LaunchedEffect(Unit) {
        FleetClock.offsetMs = { at -> TimeZone.currentSystemDefault().offsetAt(Instant.fromEpochMilliseconds(at)).totalSeconds * 1000L }
        if (FinWebFonts.files.isEmpty()) {
            FinWebFonts.files = FONT_FILES.associateWith { Base64.decode(jsFontBytes("fonts/$it.ttf").await<JsString>().toString()) }
        }
        ready = true
    }
    return ready
}

actual fun platformVersionName(ctx: FleetContext): String = FleetPlatform.current.docs.require("version_name")

/** The same values as BuildConfig, from the documents the web build bakes (app/build.gradle ext.fleetWebDocs). */
@OptIn(ExperimentalEncodingApi::class)
actual fun platformBaked(): FinBaked = FleetPlatform.current.docs.let { docs ->
    fun b64(name: String) = Base64.encode(docs.require(name).encodeToByteArray())
    FinBaked(
        sectionsB64 = b64("ui.sections"),
        bottomNav = docs.require("ui.bottom_nav"),
        defaultSection = docs.require("ui.default_section"),
        stacksB64 = b64("ui.stacks"),
        redirectsB64 = b64("ui.redirects"),
        targetsB64 = b64("ui.targets"),
        navUiB64 = b64("ui.nav_ui"),
        fleetMeshB64 = b64("fleet.mesh"),
        gitShortSha = docs.require("git_short_sha"),
    )
}
