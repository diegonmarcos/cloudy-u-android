package com.diegonmarcos.clocktools.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.diegonmarcos.clocktools.WorldTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* #2034 / #2490 the Android half of the map and the globe: ui/WorldEarthView.kt (commonMain) draws them. */

/** The bundled data, read once per process off the main thread. */
object EarthAssets {
    private const val DIR = "clocktools/"
    @Volatile private var day: Bitmap? = null
    @Volatile private var night: Bitmap? = null
    @Volatile private var zones: Map<String, WorldTable.LatLon>? = null

    private fun bitmap(ctx: Context, name: String): Bitmap? = runCatching {
        ctx.assets.open(DIR + name).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) }
    }.getOrNull()

    fun day(ctx: Context): Bitmap? = day ?: bitmap(ctx, "earth-day.jpg")?.also { day = it }
    fun night(ctx: Context): Bitmap? = night ?: bitmap(ctx, "earth-night.jpg")?.also { night = it }

    /** zone -> its own city's coordinates (tz database zone.tab). */
    fun zones(ctx: Context): Map<String, WorldTable.LatLon> = zones ?: runCatching {
        ctx.assets.open(DIR + "zone-coords.tsv").bufferedReader().useLines { lines ->
            parseZoneTable(lines)
        }
    }.getOrDefault(emptyMap()).also { if (it.isNotEmpty()) zones = it }

    /** A texture as ARGB pixels at [w] x [h], for the globe's CPU path. */
    fun pixels(b: Bitmap, w: Int, h: Int): IntArray {
        val s = Bitmap.createScaledBitmap(b, w, h, true)
        return IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) }
    }
}

/**
 * The globe draws with the GPU (an AGSL RuntimeShader) on Android 13 and later; below, or when the shader cannot be made,
 * with EarthSun.renderGlobe on the CPU. Replaceable (like ClockEngine.now) so a test can pick the path.
 */
object EarthGlobeGpu {
    @Volatile var enabled: () -> Boolean = { Build.VERSION.SDK_INT >= 33 }
}

/** The phone's Earth: the APK's assets, Android bitmaps, and the AGSL globe where the phone has it. */
internal class AndroidEarth(private val ctx: Context) : EarthSource {
    override suspend fun zones(): Map<String, WorldTable.LatLon> = withContext(Dispatchers.IO) { EarthAssets.zones(ctx) }
    override suspend fun day(): ImageBitmap? = withContext(Dispatchers.IO) { EarthAssets.day(ctx)?.asImageBitmap() }
    override suspend fun night(): ImageBitmap? = withContext(Dispatchers.IO) { EarthAssets.night(ctx)?.asImageBitmap() }
    override fun pixels(texture: ImageBitmap, w: Int, h: Int): IntArray = EarthAssets.pixels(texture.asAndroidBitmap(), w, h)
    override fun image(argb: IntArray, w: Int, h: Int): ImageBitmap = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()

    override fun globe(day: ImageBitmap, night: ImageBitmap): GlobeBrush? {
        if (!EarthGlobeGpu.enabled() || Build.VERSION.SDK_INT < 33) return null
        return runCatching { GlobeShader(day.asAndroidBitmap(), night.asAndroidBitmap()) }.getOrNull()
    }
}

/** The AGSL globe: day and night textures sampled through the orthographic projection, blended by the sun. */
private const val GLOBE_AGSL = """
uniform shader day;
uniform shader night;
uniform float2 center;
uniform float radius;
uniform float2 daySize;
uniform float2 nightSize;
uniform float yaw;
uniform float pitch;
uniform float3 sun;

half4 main(float2 p) {
    float2 q = (p - center) / radius;
    q.y = -q.y;
    float d2 = dot(q, q);
    if (d2 > 1.0) return half4(0.0);
    float z = sqrt(1.0 - d2);
    float cp = cos(pitch);
    float sp = sin(pitch);
    float wy = q.y * cp + z * sp;
    float wz = -q.y * sp + z * cp;
    float lat = asin(clamp(wy, -1.0, 1.0));
    float lon = atan(q.x, wz) + yaw;
    float3 n = float3(cos(lat) * sin(lon), sin(lat), cos(lat) * cos(lon));
    float u = fract(lon / 6.2831853 + 0.5);
    float v = 0.5 - lat / 3.1415927;
    half4 dc = day.eval(float2(u * daySize.x, v * daySize.y));
    half4 nc = night.eval(float2(u * nightSize.x, v * nightSize.y));
    float s = dot(n, sun);
    // the twilight band of EarthSun (-12..0 degrees of sun elevation), as sines
    float k = smoothstep(-0.2079, 0.0, s);
    half3 lit = dc.rgb * half(0.35 + 0.65 * clamp(s * 3.0, 0.0, 1.0));
    half3 col = mix(nc.rgb, lit, half(k));
    // the limb: a thin blue haze toward the edge
    float rim = pow(1.0 - z, 3.0);
    col = mix(col, half3(0.38, 0.62, 1.0), half(rim * (0.25 + 0.45 * k)));
    return half4(col, 1.0);
}
"""

/** The GPU path (Android 13+): the AGSL shader with both textures bound; [brush] sets the view and the sun of this frame. */
@RequiresApi(33)
private class GlobeShader(day: Bitmap, night: Bitmap) : GlobeBrush {
    private val shader = RuntimeShader(GLOBE_AGSL).apply {
        setInputShader("day", BitmapShader(day, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP))
        setInputShader("night", BitmapShader(night, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP))
        setFloatUniform("daySize", day.width.toFloat(), day.height.toFloat())
        setFloatUniform("nightSize", night.width.toFloat(), night.height.toFloat())
    }

    override fun brush(c: Offset, r: Float, yawDeg: Float, pitchDeg: Float, sun: DoubleArray): ShaderBrush {
        shader.setFloatUniform("center", c.x, c.y)
        shader.setFloatUniform("radius", r)
        shader.setFloatUniform("yaw", Math.toRadians(yawDeg.toDouble()).toFloat())
        shader.setFloatUniform("pitch", Math.toRadians(pitchDeg.toDouble()).toFloat())
        shader.setFloatUniform("sun", sun[0].toFloat(), sun[1].toFloat(), sun[2].toFloat())
        return ShaderBrush(shader)
    }
}
