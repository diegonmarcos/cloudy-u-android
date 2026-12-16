package com.diegonmarcos.superapp.devtools

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.system.Os
import android.system.OsConstants
import java.io.File

/**
 * #2141 `process/self`: a fleet member reports ITS OWN memory and CPU over the fleet IPC door, so Cloud Store's Drive page needs no ADB: Android
 * hides other apps' processes from an app, but every constellation app can read its own (PSS from the framework, RSS from /proc/self/status, CPU
 * from /proc/self/stat over a short sample). Pure parsers ([rssKb], [cpuTicks], [cpuPercent]) are JVM-tested; [json] is the Android half.
 * The call starts the member's process (a provider call does), so a reader asks on demand, never in a loop.
 */
object ProcessSelf {
    const val SAMPLE_MS = 400L

    /** VmRSS of /proc/<pid>/status in KB, or null. */
    fun rssKb(status: String): Long? =
        Regex("""(?m)^VmRSS:\s+(\d+)\s*kB""").find(status)?.groupValues?.get(1)?.toLongOrNull()

    /** utime + stime (clock ticks) of a /proc/<pid>/stat line; the command name may hold spaces and parentheses, so fields count from the LAST ')'. */
    fun cpuTicks(stat: String): Long? {
        val rest = stat.substringAfterLast(')', "").trim().split(Regex("\\s+"))
        // after the name: state is field 3, so utime (14) and stime (15) are rest[11] and rest[12]
        val u = rest.getOrNull(11)?.toLongOrNull() ?: return null
        val s = rest.getOrNull(12)?.toLongOrNull() ?: return null
        return u + s
    }

    /** CPU % of one core over the interval: ticks used / (ticks per second * seconds) * 100. Null when no time passed. */
    fun cpuPercent(ticks0: Long, ticks1: Long, wallMs: Long, ticksPerSec: Long): Double? =
        if (wallMs <= 0 || ticksPerSec <= 0 || ticks1 < ticks0) null else 100.0 * (ticks1 - ticks0) / (ticksPerSec * wallMs / 1000.0)

    fun json(ctx: Context): String {
        val pid = Process.myPid()
        val dbg = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        val pss = dbg.totalPss.toLong()
        val rss = runCatching { rssKb(File("/proc/self/status").readText()) }.getOrNull()
        val tps = runCatching { Os.sysconf(OsConstants._SC_CLK_TCK) }.getOrDefault(100L)
        val t0 = runCatching { cpuTicks(File("/proc/self/stat").readText()) }.getOrNull()
        val w0 = System.nanoTime()
        Thread.sleep(SAMPLE_MS)
        val t1 = runCatching { cpuTicks(File("/proc/self/stat").readText()) }.getOrNull()
        val wall = (System.nanoTime() - w0) / 1_000_000
        val cpu = if (t0 != null && t1 != null) cpuPercent(t0, t1, wall, tps) else null
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val fg = runCatching { am.runningAppProcesses.orEmpty().firstOrNull { it.pid == pid }?.importance }.getOrNull()
        return buildString {
            append("{\"pkg\":\"").append(ctx.packageName).append("\",\"pid\":").append(pid)
            append(",\"pss_kb\":").append(pss).append(",\"rss_kb\":").append(rss ?: "null")
            append(",\"cpu_pct\":").append(cpu?.let { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: "null")
            append(",\"sample_ms\":").append(wall).append(",\"importance\":").append(fg ?: "null")
            append(",\"at\":").append(System.currentTimeMillis()).append("}")
        }
    }
}
