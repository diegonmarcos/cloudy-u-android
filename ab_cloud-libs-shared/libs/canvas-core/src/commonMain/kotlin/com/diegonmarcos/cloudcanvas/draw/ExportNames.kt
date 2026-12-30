package com.diegonmarcos.cloudcanvas.draw

/** File names of the exports, so a second export never overwrites the first. */
object ExportNames {
    fun png(epochSeconds: Long): String = "cloud-canvas-" + stamp(epochSeconds) + ".png"
    fun wav(epochSeconds: Long): String = "cloud-canvas-mix-" + stamp(epochSeconds) + ".wav"

    /** yyyyMMdd-HHmmss in UTC without java.time formatting state. */
    fun stamp(epochSeconds: Long): String {
        val days = epochSeconds.floorDiv(86400L)
        val sod = epochSeconds.mod(86400L).toInt()
        // civil from days (Howard Hinnant)
        val z = days + 719468
        val era = z.floorDiv(146097L)
        val doe = (z - era * 146097).toInt()
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
        fun pad(v: Long, n: Int) = v.toString().padStart(n, '0')
        fun two(v: Int) = pad(v.toLong(), 2)
        return pad(y, 4) + two(m) + two(d) + "-" + two(sod / 3600) + two((sod / 60) % 60) + two(sod % 60)
    }
}
