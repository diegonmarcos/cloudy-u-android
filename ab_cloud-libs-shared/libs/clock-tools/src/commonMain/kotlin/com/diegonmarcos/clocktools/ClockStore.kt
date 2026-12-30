package com.diegonmarcos.clocktools

/**
 * #2490 the World clock's settings (its cities and default city) as the clock's one stored document, over any string store:
 * the file and key are the ones the phone's ClockEngine writes. The browser keeps it in libs:platform's kv; a write changes
 * only the two world-clock fields and leaves the rest of the document as it was read.
 */
class ClockStore(private val read: () -> String?, private val write: (String) -> Unit) {
    fun load(): ClockData = ClockCodec.decode(read())

    fun setZones(zones: List<String>): ClockData = update { it.copy(zones = zones) }

    fun setHome(zone: String?): ClockData = update { it.copy(home = zone?.takeIf { z -> WorldTable.zoneOrNull(z) != null }) }

    private fun update(f: (ClockData) -> ClockData): ClockData = f(load()).also { write(ClockCodec.encode(it)) }

    companion object {
        const val PREFS = "cloud_clock"
        const val KEY = "data"

        /** The default city: the stored one, else the device's zone. */
        fun home(d: ClockData, deviceZone: String): String = d.home?.takeIf { WorldTable.zoneOrNull(it) != null } ?: deviceZone
    }
}
