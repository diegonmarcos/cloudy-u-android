package android.os

import com.diegonmarcos.fleet.platform.FleetClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** #2216 S3 android.os for the browser: Bundle (a map), Handler / Looper (the page's one thread), Build (the browser), SystemClock. */
class Bundle() {
    private val map = LinkedHashMap<String, Any?>()
    constructor(other: Bundle) : this() { map.putAll(other.map) }
    fun putString(k: String, v: String?) { map[k] = v }
    fun putInt(k: String, v: Int) { map[k] = v }
    fun putLong(k: String, v: Long) { map[k] = v }
    fun putBoolean(k: String, v: Boolean) { map[k] = v }
    fun putDouble(k: String, v: Double) { map[k] = v }
    fun putFloat(k: String, v: Float) { map[k] = v }
    fun putStringArrayList(k: String, v: ArrayList<String>?) { map[k] = v }
    fun putBundle(k: String, v: Bundle?) { map[k] = v }
    fun putAny(k: String, v: Any?) { map[k] = v }
    fun getString(k: String): String? = map[k] as? String
    fun getString(k: String, def: String): String = map[k] as? String ?: def
    fun getInt(k: String, def: Int = 0): Int = map[k] as? Int ?: def
    fun getLong(k: String, def: Long = 0): Long = map[k] as? Long ?: def
    fun getBoolean(k: String, def: Boolean = false): Boolean = map[k] as? Boolean ?: def
    fun getDouble(k: String, def: Double = 0.0): Double = map[k] as? Double ?: def
    fun getFloat(k: String, def: Float = 0f): Float = map[k] as? Float ?: def
    @Suppress("UNCHECKED_CAST")
    fun getStringArrayList(k: String): ArrayList<String>? = map[k] as? ArrayList<String>
    fun getBundle(k: String): Bundle? = map[k] as? Bundle
    fun getAny(k: String): Any? = map[k]
    fun containsKey(k: String): Boolean = k in map
    fun remove(k: String) { map.remove(k) }
    fun keySet(): Set<String> = map.keys
    fun size(): Int = map.size
    fun isEmpty(): Boolean = map.isEmpty()
}

class Looper private constructor() {
    companion object {
        private val main = Looper()
        fun getMainLooper(): Looper = main
        fun myLooper(): Looper = main
    }
}

/** Runs posted work on the page's one thread, after [delayMillis]. */
open class Handler(looper: Looper = Looper.getMainLooper()) {
    private val scope = CoroutineScope(Dispatchers.Main)
    private val jobs = LinkedHashMap<Runnable, MutableList<Job>>()
    fun post(r: Runnable): Boolean = postDelayed(r, 0)
    fun postDelayed(r: Runnable, delayMillis: Long): Boolean {
        val j = scope.launch { delay(delayMillis); r.run(); jobs[r]?.removeAll { !it.isActive } }
        jobs.getOrPut(r) { mutableListOf() } += j
        return true
    }
    fun removeCallbacks(r: Runnable) { jobs.remove(r)?.forEach { it.cancel() } }
    fun removeCallbacksAndMessages(token: Any?) { jobs.values.flatten().forEach { it.cancel() }; jobs.clear() }
}

fun interface Runnable { fun run() }

object Build {
    const val MANUFACTURER = "Browser"
    const val MODEL = "Web"
    const val BRAND = "web"
    const val DEVICE = "browser"
    const val PRODUCT = "wasm"
    val SUPPORTED_ABIS: Array<String> = arrayOf("wasm32")
    object VERSION {
        /** A browser is no Android release: 0 makes every `SDK_INT >= N` branch take its pre-N (no device API) path. */
        const val SDK_INT = 0
        const val RELEASE = "web"
    }
    object VERSION_CODES {
        const val O = 26; const val P = 28; const val Q = 29; const val R = 30; const val S = 31; const val TIRAMISU = 33; const val UPSIDE_DOWN_CAKE = 34; const val VANILLA_ICE_CREAM = 35
    }
}

object SystemClock {
    fun uptimeMillis(): Long = FleetClock.uptimeMs()
    fun elapsedRealtime(): Long = FleetClock.uptimeMs()
    fun currentThreadTimeMillis(): Long = FleetClock.uptimeMs()
    fun sleep(ms: Long) { throw UnsupportedOperationException("a browser page cannot block; use delay()") }
}
