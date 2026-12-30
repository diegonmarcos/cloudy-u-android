@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudnav.routes

// The browser's side of the Navigation page's feeds: Geolocation for the fixes, DeviceOrientation for heading and attitude.
// A browser has no barometer, so the altitude gauge keeps reading the fix. A value the device does not report arrives as NaN.

/** Starts watching; the returned function stops it. */
@JsFun(
    """(onFix, onFail) => {
      if (!navigator.geolocation) { onFail('This browser has no location service'); return () => {}; }
      const n = v => (v === null || v === undefined) ? NaN : v;
      const id = navigator.geolocation.watchPosition(
        p => onFix(p.coords.latitude, p.coords.longitude, n(p.coords.speed), n(p.coords.heading), n(p.coords.altitude)),
        e => onFail('Location unavailable: ' + e.message), { enableHighAccuracy: true });
      return () => navigator.geolocation.clearWatch(id);
    }""",
)
private external fun jsWatchPosition(
    onFix: (Double, Double, Double, Double, Double) -> Unit,
    onFail: (String) -> Unit,
): () -> Unit

/** Safari asks for permission first and only from a tap; a refusal leaves the gauges at rest. */
@JsFun(
    """(onTurn) => {
      const n = v => (v === null || v === undefined) ? NaN : v;
      const name = 'ondeviceorientationabsolute' in window ? 'deviceorientationabsolute' : 'deviceorientation';
      const turn = e => onTurn(n(e.alpha), n(e.beta), n(e.gamma), e.absolute === true, n(e.webkitCompassHeading),
        (screen.orientation && screen.orientation.angle) || 0);
      const listen = () => window.addEventListener(name, turn);
      const ask = window.DeviceOrientationEvent && window.DeviceOrientationEvent.requestPermission;
      if (ask) ask.call(window.DeviceOrientationEvent).then(r => { if (r === 'granted') listen(); }).catch(() => {});
      else listen();
      return () => window.removeEventListener(name, turn);
    }""",
)
private external fun jsWatchOrientation(onTurn: (Double, Double, Double, Boolean, Double, Int) -> Unit): () -> Unit

private fun Double.reported(): Double? = takeUnless { it.isNaN() }

/** Feeds [model] while started; the browser twin of the APK's location fixes and CockpitSensors. */
class BrowserNavSensors(
    private val model: NavigationModel,
    private val notice: (String) -> Unit,
    /** Each fix, for the map under the page: (lat, lon, bearing). */
    private val onPosition: (Double, Double, Double?) -> Unit = { _, _, _ -> },
) {
    private var stops: List<() -> Unit> = emptyList()

    fun start() {
        if (stops.isNotEmpty()) return
        stops = listOf(
            jsWatchPosition({ lat, lon, speed, bearing, altitude ->
                onPosition(lat, lon, bearing.reported())
                model.onFix(NavFix(lat, lon, speed.reported(), bearing.reported(), altitude.reported()))
            }, notice),
            jsWatchOrientation { alpha, beta, gamma, absolute, compass, angle ->
                headingOf(alpha.reported(), absolute, compass.reported(), angle)?.let { model.feed.onHeading(it) }
                if (!beta.isNaN() && !gamma.isNaN()) {
                    val (pitch, roll) = attitudeOf(beta, gamma, angle)
                    model.feed.onAttitude(pitch, roll)
                }
            },
        )
    }

    fun stop() {
        stops.forEach { it() }
        stops = emptyList()
    }
}
