package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import com.diegonmarcos.cloudcalc.measure.Sensors
import com.diegonmarcos.cloudcalc.ui.DeviceSensor
import com.diegonmarcos.cloudcalc.ui.SensorHost

/** Whether this browser has the API a declared sensor is read from; a sensor it lacks is listed as absent. */
@JsFun("""(kind) => {
  if (kind === 'motion') return typeof window.DeviceMotionEvent !== 'undefined';
  if (kind === 'orientation') return typeof window.DeviceOrientationEvent !== 'undefined';
  if (kind === 'absolute') return 'ondeviceorientationabsolute' in window;
  if (kind === 'magnetometer') return 'Magnetometer' in window;
  if (kind === 'light') return 'AmbientLightSensor' in window;
  if (kind === 'gnss') return !!navigator.geolocation;
  return false; }""")
private external fun jsHas(kind: String): Boolean

/** iOS asks before it delivers motion and orientation, and only from a tap. */
@JsFun("() => !!(window.DeviceMotionEvent && typeof window.DeviceMotionEvent.requestPermission === 'function')")
private external fun jsMotionAsks(): Boolean

@JsFun("(done) => { window.DeviceMotionEvent.requestPermission().then((s) => done(s === 'granted')).catch(() => done(false)); }")
private external fun jsAskMotion(done: (Boolean) -> Unit)

/** Readings of one source as a list of numbers (NaN where the browser says nothing); the handle stops it. */
@JsFun("""(kind, on) => {
  const n = (v) => (typeof v === 'number' ? v : NaN);
  if (kind === 'accelerometer' || kind === 'linear' || kind === 'gyroscope' || kind === 'gravity') {
    const f = (e) => {
      const g = e.accelerationIncludingGravity, a = e.acceleration, r = e.rotationRate, k = Math.PI / 180;
      if (kind === 'accelerometer') { if (g && g.x !== null) on([n(g.x), n(g.y), n(g.z)]); }
      else if (kind === 'linear') { if (a && a.x !== null) on([n(a.x), n(a.y), n(a.z)]); }
      else if (kind === 'gravity') { if (g && a && g.x !== null && a.x !== null) on([g.x - a.x, g.y - a.y, g.z - a.z]); }
      else if (r && r.alpha !== null) on([n(r.beta) * k, n(r.gamma) * k, n(r.alpha) * k]);
    };
    window.addEventListener('devicemotion', f); return () => window.removeEventListener('devicemotion', f);
  }
  if (kind === 'absolute' || kind === 'orientation') {
    const name = kind === 'absolute' ? 'deviceorientationabsolute' : 'deviceorientation';
    const f = (e) => {
      if (e.alpha === null) return;
      const k = Math.PI / 360, x = (e.beta || 0) * k, y = (e.gamma || 0) * k, z = e.alpha * k;
      const cX = Math.cos(x), cY = Math.cos(y), cZ = Math.cos(z), sX = Math.sin(x), sY = Math.sin(y), sZ = Math.sin(z);
      on([sX * cY * cZ - cX * sY * sZ, cX * sY * cZ + sX * cY * sZ, cX * cY * sZ + sX * sY * cZ, cX * cY * cZ - sX * sY * sZ]);
    };
    window.addEventListener(name, f); return () => window.removeEventListener(name, f);
  }
  if (kind === 'magnetometer' || kind === 'light') {
    try {
      const s = kind === 'light' ? new window.AmbientLightSensor() : new window.Magnetometer();
      s.onreading = () => on(kind === 'light' ? [n(s.illuminance)] : [n(s.x), n(s.y), n(s.z)]); s.onerror = () => {}; s.start();
      return () => s.stop();
    } catch (e) { return () => {}; }
  }
  if (kind === 'gnss') {
    const id = navigator.geolocation.watchPosition((p) => { const c = p.coords;
      on([c.latitude, c.longitude, n(c.altitude), n(c.accuracy), n(c.speed), n(c.heading), NaN, NaN]); }, () => {});
    return () => navigator.geolocation.clearWatch(id);
  }
  return () => {}; }""")
private external fun jsListen(kind: String, on: (JsAny) -> Unit): JsAny

@JsFun("(stop) => stop()")
private external fun jsStop(stop: JsAny)

@JsFun("(a) => a.length")
private external fun jsLength(values: JsAny): Int

@JsFun("(a, i) => a[i]")
private external fun jsValue(values: JsAny, i: Int): Double

@JsFun("() => new Date().toLocaleTimeString()")
private external fun jsTime(): String

/**
 * The browser's [SensorHost]: the motion, orientation, generic-sensor and location APIs. A sensor no web API reads (pressure, heart
 * rate, radios, battery temperature and the rest) is absent. Location, and motion where the browser asks, start only after a tap.
 */
internal class WebSensors : SensorHost {
    override val catalog: Sensors.Catalog by lazy { Sensors.parse(webDocs.getValue("sensors")) }
    private val granted = mutableStateListOf<String>()

    private fun kind(d: Sensors.Decl): String = when (d.source) {
        "gnss" -> "gnss"
        "sensor" -> when (d.id) {
            "accelerometer" -> "accelerometer"
            "linear_acceleration" -> "linear"
            "gravity" -> "gravity"
            "gyroscope" -> "gyroscope"
            "rotation_vector" -> "absolute"
            "game_rotation_vector" -> "orientation"
            "magnetometer" -> "magnetometer"
            "ambient_light" -> "light"
            else -> ""
        }
        else -> ""
    }

    private fun motion(kind: String) = kind in listOf("accelerometer", "linear", "gravity", "gyroscope", "absolute", "orientation")

    override fun present(d: Sensors.Decl): Boolean = kind(d).let { k -> jsHas(if (k in listOf("accelerometer", "linear", "gravity", "gyroscope")) "motion" else k) }

    private fun grant(d: Sensors.Decl): String = when {
        d.source == "gnss" -> "gnss"
        motion(kind(d)) && jsMotionAsks() -> "motion"
        else -> ""
    }

    @Composable
    override fun rememberGrants(): (Sensors.Decl) -> Boolean {
        // read here, so a grant made by a tap recomposes the page
        val now = granted.toList()
        return { d -> grant(d).let { it.isEmpty() || it in now } }
    }

    override fun allow(d: Sensors.Decl) {
        when (grant(d)) {
            "motion" -> jsAskMotion { ok -> if (ok) granted.add("motion") }
            // the browser itself asks when the position is first watched
            "gnss" -> granted.add("gnss")
        }
    }

    override val allowText: String get() = webStrings.getValue("sensor_allow")

    override fun listen(d: Sensors.Decl, onValues: (DoubleArray) -> Unit): () -> Unit {
        val handle = jsListen(kind(d)) { a -> onValues(DoubleArray(jsLength(a)) { jsValue(a, it) }) }
        return { jsStop(handle) }
    }

    override fun all(): List<DeviceSensor> = catalog.sensors.filter { present(it) }.map { DeviceSensor(it.id, it.label, it.androidType, "Read through the browser's own API") }

    override fun timeText(): String = jsTime()
}
