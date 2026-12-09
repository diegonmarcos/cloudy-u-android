package com.diegonmarcos.superapp.boards.weather

import android.annotation.SuppressLint
import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.superapp.launcher.NotifCard
import java.util.Locale

/**
 * #2053 point 3: the third table of Notify > Boards > Weather, the Yr weather map (yr.no, NRK and MET Norway) in a small
 * embedded web view, centred and pinned on the board's own position.
 *
 * Yr names a coordinate location by "lat,lon" (its location API answers category CO01 "Geographical point" for it), and its
 * map route /en/map/weather/<location> opens the weather map zoomed on that location with its pin; the plain site is
 * [SITE]. Nothing is fetched by the board itself: the page is loaded by the web view only while the board is on screen.
 */
object WeatherMap {
    const val SITE = "https://www.yr.no/en/map/weather"
    const val HOST = "www.yr.no"
    /** #2061 (owner order) twice the #2053 height (260 dp), full width. */
    const val HEIGHT_DP = 520
    /** #2053 the height before #2061, kept for the record (the tests check the map is twice it). */
    const val HEIGHT_DP_2053 = 260

    /** The pinned map for a position: three decimals (about 100 m), the precision Yr's own coordinate locations use. */
    fun url(lat: Double, lon: Double): String = String.format(Locale.US, "%s/%.3f,%.3f", SITE, lat, lon)

    /** The position the board already uses: the forecast point of the stored answer, else the last fix; null = none yet. */
    fun point(m: WeatherBoard.Model): Pair<Double, Double>? {
        m.cached?.let { c -> if (valid(c.lat, c.lon)) return c.lat to c.lon }
        m.fix?.let { f -> if (valid(f.lat, f.lon)) return f.lat to f.lon }
        return null
    }

    fun urlFor(m: WeatherBoard.Model): String? = point(m)?.let { (la, lo) -> url(la, lo) }

    private fun valid(lat: Double, lon: Double) = !lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0 &&
        !(lat == 0.0 && lon == 0.0)

    /**
     * The embedded map: the fleet's one web view ([CloudWeb], profile BROWSER: a third-party page with scripts and storage,
     * no file access; registered in 1_cicd/src/data/webview-guard.json). A touch on the map keeps the board from scrolling
     * so the map pans and zooms under the finger.
     */
    @SuppressLint("ClickableViewAccessibility")
    @Composable
    fun View(url: String) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(HEIGHT_DP.dp).clip(NotifCard.shape).testTag(WeatherBoardTags.MAP_VIEW),
            factory = { ctx ->
                CloudWeb.create(ctx, WebProfile.BROWSER).apply {
                    setOnTouchListener { v, e ->
                        if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE)
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                    tag = url
                    loadUrl(url)
                }
            },
            // a new position (a newer fix) reloads the map on it; the same position never reloads the page
            update = { wv -> if (wv.tag != url) { wv.tag = url; wv.loadUrl(url) } },
        )
    }
}
