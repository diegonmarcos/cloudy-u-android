package com.diegonmarcos.cloudcalc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import com.diegonmarcos.clocktools.ClockCatalogue
import com.diegonmarcos.clocktools.ClockConfig
import com.diegonmarcos.clocktools.ClockData
import com.diegonmarcos.clocktools.ClockPlace
import com.diegonmarcos.clocktools.ClockStore
import com.diegonmarcos.clocktools.WorldTable
import com.diegonmarcos.clocktools.ui.EarthSource
import com.diegonmarcos.clocktools.ui.WorldClockPage
import com.diegonmarcos.clocktools.ui.WorldHost
import com.diegonmarcos.clocktools.ui.WorldText
import com.diegonmarcos.clocktools.ui.parseZoneTable
import com.diegonmarcos.cloudcalc.tools.WorldClockData
import com.diegonmarcos.cloudcalc.tools.nfd
import com.diegonmarcos.cloudcalc.ui.MapBand
import com.diegonmarcos.cloudcalc.ui.MapPin
import com.diegonmarcos.cloudcalc.ui.WorldMapCanvas
import com.diegonmarcos.cloudcalc.ui.probed
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetCalendar
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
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

/**
 * The World clock in the browser: the clock's stored document in libs:platform's kv (the APK's file and key), the browser's
 * zone and time, the served worldmap datasets and the zones the clock declares.
 */
private class WebWorldHost(private val platform: AppPlatform) : WorldHost {
    // first: loads the IANA zone database the rules read
    private val device = FleetCalendar.systemZone()
    private val kv = platform.kv(ClockStore.PREFS)
    private val store = ClockStore({ kv.getString(ClockStore.KEY) }, { kv.putString(ClockStore.KEY, it) })
    private var stored by mutableStateOf(store.load())
    private val declared = Declarations.modes.first { it.kind == "worldclock" }
    private var world: WorldClockData.Catalogue? by mutableStateOf(null)

    override val text = WorldText.of { webStrings.getValue(it) }
    override val defaultZones: List<String> = ClockConfig.parse(Declarations.modes.filter { it.clock.isNotBlank() }.associate { it.kind to it.clock }).zones
    override val earth: EarthSource = WebEarth

    @Composable
    override fun data(): ClockData = stored

    @Composable
    override fun now(): Long {
        var now by remember { mutableLongStateOf(FleetClock.nowMs()) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1_000)
                now = FleetClock.nowMs()
            }
        }
        return now
    }

    override fun deviceZone(): String = device
    override fun setZones(zones: List<String>) { stored = store.setZones(zones) }
    override fun setHome(zone: String) { stored = store.setHome(zone) }

    private suspend fun dataset(key: String): String? {
        val url = Json.parseToJsonElement(declared.spec).jsonObject[key]?.jsonPrimitive?.content ?: return null
        return runCatching { platform.http.send(FleetRequest(url, anonymous = true)) }.getOrNull()?.takeIf { it.ok }?.body
    }

    override suspend fun catalogue(): ClockCatalogue? {
        val cat = dataset("web_cities_url")?.let { WorldClockData.parse(it) } ?: return null
        world = cat
        return ClockCatalogue(
            cat.cities.map { ClockPlace(it.name, cat.countries[it.country] ?: it.country, it.zone, it.lat, it.lon, it.capital) },
            cat.zones,
        ) { nfd(it) }
    }

    override val map: @Composable (List<String>, Long, (String) -> Unit) -> Unit = { zones, now, onToggle ->
        var land by remember { mutableStateOf(emptyList<DoubleArray>()) }
        LaunchedEffect(Unit) {
            while (land.isEmpty()) {
                land = dataset("web_land_url")?.let { runCatching { WorldClockData.parseLand(it) }.getOrNull() }.orEmpty()
                if (land.isEmpty()) delay(3_000)
            }
        }
        val cat = world
        val pins = remember(zones, cat) { cat?.let { c -> zones.mapNotNull { WorldClockData.pinFor(c, it) } }.orEmpty().map { MapPin(it.name, it.lat, it.lon) } }
        WorldMapCanvas(
            land, WorldClockData.nightPolygon(WorldClockData.sun(now)), WorldClockData.bands().map { MapBand(it.offset, it.west, it.east, it.label) }, pins,
            data = listOf(zones, cat),
            onTap = { lat, lon -> cat?.let { c -> WorldClockData.nearest(c, lat, lon, 6.0) }?.let { onToggle(it.zone) } },
        )
    }
}

/** Calc's World clock in the browser: the same page the APK draws. */
@Composable
fun WebWorldClock() {
    val host = remember { WebWorldHost(FleetPlatform.current) }
    Box(Modifier.fillMaxSize().probed("calc_world_clock")) { WorldClockPage(host) }
}
