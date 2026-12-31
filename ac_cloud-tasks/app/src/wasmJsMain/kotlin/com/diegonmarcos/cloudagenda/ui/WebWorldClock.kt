@file:OptIn(ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudagenda.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.diegonmarcos.cloudagenda.time.nowMillis
import com.diegonmarcos.cloudagenda.time.systemZoneId
import com.diegonmarcos.clocktools.ClockCatalogue
import com.diegonmarcos.clocktools.ClockConfig
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockStore
import com.diegonmarcos.clocktools.WorldTable
import com.diegonmarcos.clocktools.ui.parseZoneTable
import com.diegonmarcos.clocktools.ui.EarthSource
import com.diegonmarcos.clocktools.ui.WorldClockPage
import com.diegonmarcos.clocktools.ui.WorldHost
import com.diegonmarcos.clocktools.ui.WorldText
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetPlatform
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/** A file served beside the page, as base64; null when it is not there. */
@JsFun(
    """(url, done) => { fetch(url).then(r => { if (!r.ok) throw new Error(r.status); return r.arrayBuffer(); }).then(b => {
        const u = new Uint8Array(b); let s = '';
        for (let i = 0; i < u.length; i += 32768) s += String.fromCharCode.apply(null, u.subarray(i, i + 32768));
        done(btoa(s));
    }).catch(() => done(null)); }""",
)
private external fun jsFetch(url: String, done: (String?) -> Unit)

/** The canonical decomposition, so a city search drops accents as on the phone. */
@JsFun("(s) => s.normalize('NFD')")
private external fun jsNfd(s: String): String

@OptIn(ExperimentalEncodingApi::class)
private suspend fun served(path: String): ByteArray? = suspendCoroutine { c -> jsFetch(path) { c.resume(it?.let(Base64::decode)) } }

/** The bundled Earth (libs:clock-tools assets/clocktools, beside the page), decoded by Skia; the globe is drawn on the CPU. */
private object WebEarth : EarthSource {
    private var zoneTable: Map<String, WorldTable.LatLon> = emptyMap()

    override suspend fun zones(): Map<String, WorldTable.LatLon> {
        if (zoneTable.isEmpty()) zoneTable = served("clocktools/zone-coords.tsv")?.let { parseZoneTable(it.decodeToString().lineSequence()) }.orEmpty()
        return zoneTable
    }

    private suspend fun texture(name: String): ImageBitmap? = served("clocktools/$name")?.let { Image.makeFromEncoded(it).toComposeImageBitmap() }

    override suspend fun day(): ImageBitmap? = texture("earth-day.jpg")
    override suspend fun night(): ImageBitmap? = texture("earth-night.jpg")

    override fun pixels(texture: ImageBitmap, w: Int, h: Int): IntArray {
        val tw = texture.width
        val th = texture.height
        val all = IntArray(tw * th).also { texture.readPixels(it) }
        return IntArray(w * h) { all[(it / w) * th / h * tw + (it % w) * tw / w] }
    }

    override fun image(argb: IntArray, w: Int, h: Int): ImageBitmap {
        val bytes = ByteArray(w * h * 4)
        for (i in 0 until w * h) {
            val c = argb[i]
            bytes[4 * i] = c.toByte()
            bytes[4 * i + 1] = (c shr 8).toByte()
            bytes[4 * i + 2] = (c shr 16).toByte()
            bytes[4 * i + 3] = (c ushr 24).toByte()
        }
        val bitmap = Bitmap()
        bitmap.allocPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL))
        bitmap.installPixels(bytes)
        return bitmap.asComposeImageBitmap()
    }
}

/** The World clock in the browser: the clock's document in the page's kv (the APK's file and key), the browser's zone and time. */
private class WebWorldHost(platform: AppPlatform) : WorldHost {
    // first: loads the IANA zone database the rules read
    private val device = systemZoneId()
    private val kv = platform.kv(ClockStore.PREFS)
    private val store = ClockStore({ kv.getString(ClockStore.KEY) }, { kv.putString(ClockStore.KEY, it) })
    private var stored by mutableStateOf(store.load())
    private val words = Json.parseToJsonElement(platform.docs.require("clock_strings")).jsonObject

    override val text = WorldText.of { words.getValue(it).jsonPrimitive.content }
    override val defaultZones: List<String> = ClockConfig.DEFAULT.zones
    override val earth: EarthSource = WebEarth

    @Composable
    override fun data(): ClockData = stored

    @Composable
    override fun now(): Long {
        var now by remember { mutableLongStateOf(nowMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1_000)
                now = nowMillis()
            }
        }
        return now
    }

    override fun deviceZone(): String = device
    override fun setZones(zones: List<String>) { stored = store.setZones(zones) }
    override fun setHome(zone: String) { stored = store.setHome(zone) }

    /** The APK's default catalogue (ClockPlaces.Zones): every region zone, no city list. */
    override suspend fun catalogue(): ClockCatalogue? =
        earth.zones().keys.filter { it.contains('/') && !it.startsWith("Etc/") }.sorted().takeIf { it.isNotEmpty() }?.let { ClockCatalogue(emptyList(), it, ::jsNfd) }
}

@Composable
internal fun WebWorldClock(modifier: Modifier) {
    val host = remember { WebWorldHost(FleetPlatform.current) }
    WorldClockPage(host, modifier)
}
