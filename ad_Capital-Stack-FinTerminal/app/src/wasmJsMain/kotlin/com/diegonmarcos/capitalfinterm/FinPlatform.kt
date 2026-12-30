package com.diegonmarcos.capitalfinterm

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.diegonmarcos.capitalfinterm.ui.fin.FinFontSet
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetIOException
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.KvStore
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.datetime.TimeZone

/* The browser actuals of commonMain's Platform.kt; Android's are in app/src/androidMain. */

/** The data files the APK packs as assets: on the web they are the page's documents. */
actual fun platformAssetText(ctx: FleetContext, name: String): String = FleetPlatform.current.docs.require(name)

/** The in-app refresh is not on web yet (CbRefresh runs on JVM threads): nothing is cached, the baked snapshot shows. */
actual fun platformCbCached(ctx: FleetContext): String? = null

actual fun platformCbRefresh(ctx: FleetContext, decl: CbDecl): CbSnapshot = throw UnsupportedOperationException("the refresh is not on web yet")

actual fun platformCbFailNote(decl: CbDecl): String = "Refresh is not on web yet: the numbers are the ones built into this page."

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

actual fun platformParallel(threads: Int, waitMs: Long, tasks: List<() -> Unit>) = tasks.forEach { it() }

actual fun platformSleep(ms: Long): Unit = throw UnsupportedOperationException("a browser page cannot block to pace requests")

actual fun platformLocked(lock: Any, block: () -> Unit) = block()

/** No blocking GET on web yet: every call answers as an unreachable source does. */
actual fun platformHttp(maxBytes: Int): Http = object : Http {
    override fun get(url: String): String = throw FleetIOException("live sources are not on web yet")
    override fun post(url: String): String = throw FleetIOException("live sources are not on web yet")
}

actual fun platformZoneId(): String = TimeZone.currentSystemDefault().id

/** No blocking GET on web yet: a mesh source reads as unreachable, which is what the page then says. */
actual fun platformMeshHttp(connectMs: Int, readMs: Int, hosts: Set<String>): Http = platformHttp(0)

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
