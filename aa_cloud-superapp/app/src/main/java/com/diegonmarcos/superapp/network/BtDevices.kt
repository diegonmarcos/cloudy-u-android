package com.diegonmarcos.superapp.network

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context

/**
 * #2209 The Setup > Cloud > Fleet device pages (Buds, Watch, Ring, Others): the paired Bluetooth devices of the phone, sorted
 * into those four kinds, each with its connection, its battery where the device reports one, and when it was last seen.
 * Classification, the empty-state words and the "last seen" text are pure so they are tested without a radio; [read] gathers
 * the facts from the same reading the status strip uses ([BtLinks]) plus the bonded list. No device name is typed here.
 */
object BtDevices {

    enum class Kind(val id: String, val title: String, val empty: String) {
        BUDS("buds", "Buds", "No buds paired"),
        WATCH("watch", "Watch", "No watch paired"),
        RING("ring", "Ring", "No ring paired"),
        OTHERS("others", "Others", "No other paired device"),
    }

    /** What the system says about one bonded device. [major] / [device] are BluetoothClass.getMajorDeviceClass() / getDeviceClass() (0 = unknown). */
    data class Facts(
        val address: String, val name: String, val major: Int = 0, val device: Int = 0,
        val connected: Boolean = false, val battery: BtLinks.Battery = BtLinks.Battery(),
        val profiles: List<String> = emptyList(), val lastSeenMs: Long = 0L,
    )

    // BluetoothClass constants (stable AOSP values, kept as literals so the rules run on the JVM).
    private const val MAJOR_AUDIO_VIDEO = 0x0400
    private const val MAJOR_WEARABLE = 0x0700
    private val AUDIO_EARS = setOf(0x0404 /*wearable headset*/, 0x0408 /*hands-free*/, 0x0418 /*headphones*/, 0x041C /*portable audio*/)
    private const val WEARABLE_WRIST_WATCH = 0x0704

    private val RING_NAME = Regex("(^|[^a-z])ring([^a-z]|$)|oura|smart ring", RegexOption.IGNORE_CASE)
    private val BUDS_NAME = Regex("buds|airpods|earbuds|earphone|headphone|\\bwf-|\\bwh-|linkbuds|pixel buds|soundcore|jabra elite", RegexOption.IGNORE_CASE)
    private val WATCH_NAME = Regex("watch|gear s|galaxy fit|mi band|smart band|forerunner|fenix|venu|vivoactive", RegexOption.IGNORE_CASE)

    /** The kind of one device: the class the device declares wins for audio and wrist watches; names settle the rest (there is no ring class). */
    fun classify(f: Facts): Kind = when {
        RING_NAME.containsMatchIn(f.name) -> Kind.RING
        f.major == MAJOR_WEARABLE && f.device == WEARABLE_WRIST_WATCH -> Kind.WATCH
        f.major == MAJOR_AUDIO_VIDEO && f.device in AUDIO_EARS -> Kind.BUDS
        BUDS_NAME.containsMatchIn(f.name) -> Kind.BUDS
        WATCH_NAME.containsMatchIn(f.name) -> Kind.WATCH
        else -> Kind.OTHERS
    }

    /** The devices of [kind], connected first, then by name. */
    fun of(kind: Kind, all: List<Facts>): List<Facts> =
        all.filter { classify(it) == kind }.sortedWith(compareByDescending<Facts> { it.connected }.thenBy { it.name.lowercase() })

    /** The empty-state line of [kind] (declared above), or null when there is a device to show. */
    fun emptyText(kind: Kind, rows: List<Facts>): String? = if (rows.isEmpty()) kind.empty else null

    /** "Connected · 80% · A2DP", "Not connected · last seen Dec 18, 16:24", "Not connected · last seen unknown". */
    fun line(f: Facts, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val bat = BtLinks.batteryText(f.battery).takeIf { it != "—" }
        val parts = mutableListOf(if (f.connected) "Connected" else "Not connected")
        bat?.let { parts += it }
        if (f.connected && f.profiles.isNotEmpty()) parts += f.profiles.joinToString(", ")
        if (!f.connected) parts += "last seen " + (if (f.lastSeenMs > 0) java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.US).also { it.timeZone = zone }.format(java.util.Date(f.lastSeenMs)) else "unknown")
        return parts.joinToString(" · ")
    }

    sealed class State {
        /** BLUETOOTH_CONNECT is not granted: the paired list cannot be read. */
        data object NeedsPermission : State()
        data object AdapterOff : State()
        data class Ready(val devices: List<Facts>) : State()
    }

    private const val PREFS = "bt_devices_last_seen"

    /** The paired devices now, with connection and battery from [BtLinks.read]; stamps every connected one as seen now. Blocking binder reads: off the main thread. */
    @SuppressLint("MissingPermission")
    fun read(ctx: Context, now: Long = System.currentTimeMillis()): State {
        val app = ctx.applicationContext
        if (!BtLinks.permitted(app)) return State.NeedsPermission
        val adapter = (app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter == null || !runCatching { adapter.isEnabled }.getOrDefault(false)) return State.AdapterOff
        val links = BtLinks.read(app).links.associateBy { it.address }
        val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ed = sp.edit()
        val facts = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet()).map { d ->
            val link = links[d.address]
            if (link != null) ed.putLong(d.address, now)
            val cls = runCatching { d.bluetoothClass }.getOrNull()
            Facts(d.address, runCatching { (if (android.os.Build.VERSION.SDK_INT >= 30) d.alias else null) ?: d.name }.getOrNull() ?: d.address,
                cls?.majorDeviceClass ?: 0, cls?.deviceClass ?: 0, link != null, link?.battery ?: BtLinks.Battery(),
                link?.profiles.orEmpty(), if (link != null) now else sp.getLong(d.address, 0L))
        }
        ed.apply()
        return State.Ready(facts)
    }
}
