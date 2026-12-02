package com.diegonmarcos.superapp.apps

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.storage.StorageManager
import com.diegonmarcos.superapp.datamanager.DataUsageProvider

/**
 * #2018 The per-app TOTAL size behind the Large smart folder: StorageStatsManager.queryStatsForPackage, which Android answers
 * only with the Usage Access grant. Total = appBytes + dataBytes; the platform's dataBytes already contains the cache
 * (StorageStats.getDataBytes "includes" getCacheDir), so adding cacheBytes again would count it twice.
 */
object AppSizes {
    fun total(appBytes: Long, dataBytes: Long): Long = appBytes + dataBytes

    /** Package -> total bytes for each of [apps] the platform answered; null without the Usage Access grant (nothing is guessed). */
    fun totals(ctx: Context, apps: List<PhoneApp>): Map<String, Long>? {
        if (!DataUsageProvider.hasUsageAccess(ctx)) return null
        val ssm = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager ?: return null
        val out = HashMap<String, Long>()
        for (a in apps) {
            val s = runCatching { ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, a.packageName, a.user) }.getOrNull() ?: continue
            out[a.packageName] = total(s.appBytes, s.dataBytes)
        }
        return out
    }

    /** [apps] the platform sized, largest total first, capped at [limit] (0 = all); each label gains its size on a second line. */
    fun largest(apps: List<PhoneApp>, sizes: Map<String, Long>, limit: Int, format: (Long) -> String): List<PhoneApp> =
        apps.mapNotNull { a -> sizes[a.packageName]?.let { a to it } }
            .sortedByDescending { it.second }
            .let { if (limit > 0) it.take(limit) else it }
            .map { (a, bytes) -> a.copy(label = a.label + "\n" + format(bytes)) }
}

/**
 * #2018 The metric behind the Background smart folder of the last group: the time an app ran a FOREGROUND SERVICE (UsageStats.totalTimeForegroundServiceUsed,
 * Android 10+, Usage Access), summed over the folder's declared window. It is the one background-activity figure the platform
 * gives an ordinary app per package; background battery drain needs batterystats (ADB), so it is not used here.
 */
object AppBackgroundTime {
    /** True when the platform has the metric at all. */
    fun supported(): Boolean = Build.VERSION.SDK_INT >= 29

    /** Packages by foreground-service time over the last [windowH] hours, longest first; null without Usage Access or below Android 10. */
    fun ranked(ctx: Context, windowH: Int, now: Long = System.currentTimeMillis()): List<String>? {
        if (!supported() || !DataUsageProvider.hasUsageAccess(ctx)) return null
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val totals = HashMap<String, Long>()
        runCatching { usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - windowH * 3_600_000L, now) }.getOrNull()?.forEach { s ->
            val t = if (Build.VERSION.SDK_INT >= 29) s.totalTimeForegroundServiceUsed else 0L
            if (t > 0L) totals[s.packageName] = (totals[s.packageName] ?: 0L) + t
        }
        return rank(totals)
    }

    /** Pure: longest first, zero and negative totals dropped. */
    fun rank(totals: Map<String, Long>): List<String> = totals.entries.filter { it.value > 0L }.sortedByDescending { it.value }.map { it.key }
}
