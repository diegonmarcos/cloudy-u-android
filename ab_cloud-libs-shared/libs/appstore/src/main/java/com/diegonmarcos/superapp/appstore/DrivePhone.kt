package com.diegonmarcos.superapp.appstore

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import com.diegonmarcos.superapp.appstore.DriveModel.Cell
import com.diegonmarcos.superapp.appstore.DriveModel.Kind
import com.diegonmarcos.superapp.appstore.DriveModel.Run

/**
 * #2141 The phone half of Drive: every installed app with its storage, standby state, last use and (for the fleet) memory and CPU, and the phone's
 * own tiles. Blocking; call off the main thread. NO ADB, no shell: only what Android lets an app read, plus what the fleet apps say about themselves.
 *
 *  - storage of every app: StorageStatsManager, which needs Usage access (PACKAGE_USAGE_STATS; libs:perms [com.diegonmarcos.superapp.perms.PermsUsageAccess]
 *    owns the check and the Settings page). Without it every other app's storage and last used say "needs usage access".
 *  - state: UsageStatsManager.isAppInactive (the system's own standby verdict: Idle = inactive, Running = active) with Usage access; this app is running.
 *    A fleet app that answered a [measure] is running by that fact.
 *  - memory and CPU: Android hides other apps' processes from an app, so each constellation app reports ITSELF over the fleet IPC door
 *    (`process/self`, devtools ProcessSelf: PSS, RSS, CPU over a short sample). [measure] asks them on demand (a provider call starts the member's
 *    process, so it is never done on a timer). An app that is not in the fleet cannot report: its cells say so, they are not a 0.
 */
internal object DrivePhone {
    /** The model of the device this APK runs on, shown as the page's label. */
    fun deviceName(): String = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL).filter { !it.isNullOrBlank() }.joinToString(" ")

    class Snapshot(val rows: List<DriveModel.Row>, val tiles: List<DriveModel.Tile>, val usageAccess: Boolean, val fleetPkgs: Set<String>, val at: Long)

    fun hasUsageAccess(ctx: Context): Boolean = com.diegonmarcos.superapp.perms.PermsUsageAccess.granted(ctx)

    /** The Settings page where this app's Usage access is switched on (owned by libs:perms). */
    fun usageAccessIntent(ctx: Context): Intent = com.diegonmarcos.superapp.perms.PermsUsageAccess.intent(ctx)

    private const val NEEDS_USAGE = "usage access"
    private const val NOT_MEASURED = "not measured: tap Measure fleet apps (the app reports itself)"
    private const val NOT_FLEET = "not readable: Android hides other apps' processes and this app is not in the fleet to report itself"

    fun collect(ctx: Context, fleetPkgs: Set<String>, now: Long = System.currentTimeMillis()): Snapshot {
        val pm = ctx.packageManager
        val usage = hasUsageAccess(ctx)
        val ss = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        @Suppress("DEPRECATION")
        val apps = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }.getOrDefault(emptyList())

        val last: Map<String, Long> = if (!usage) emptyMap() else runCatching {
            usm.queryUsageStats(UsageStatsManager.INTERVAL_YEARLY, now - 365L * 86_400_000L, now).orEmpty()
                .filter { it.lastTimeUsed > 0 }.groupBy({ it.packageName }, { it.lastTimeUsed }).mapValues { it.value.max() }
        }.getOrDefault(emptyMap())

        // this app's own process, readable in-process
        val own = runCatching {
            val procs = am.runningAppProcesses.orEmpty().filter { it.pkgList?.contains(ctx.packageName) == true }
            if (procs.isEmpty()) null else am.getProcessMemoryInfo(procs.map { it.pid }.toIntArray()).sumOf { it.totalPss.toLong() } * 1024L
        }.getOrNull()

        val rows = apps.map { ai ->
            val pkg = ai.packageName
            val isSelf = pkg == ctx.packageName
            val isFleet = pkg in fleetPkgs
            val sizes = if (usage || isSelf) runCatching {
                val s = ss.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
                Triple(s.appBytes, (s.dataBytes - s.cacheBytes).coerceAtLeast(0), s.cacheBytes)
            }.getOrNull() else null
            fun size(pick: (Triple<Long, Long, Long>) -> Long): Cell<Long> = sizes?.let { Cell.of(pick(it)) } ?: (if (usage || isSelf) Cell.na() else Cell.needs(NEEDS_USAGE))
            val inactive: Boolean? = if (usage && !isSelf) runCatching { usm.isAppInactive(pkg) }.getOrNull() else null
            val running: Cell<Run> = when {
                isSelf -> Cell.of(Run.RUNNING)
                inactive != null -> Cell.of(if (inactive) Run.IDLE else Run.RUNNING)
                else -> Cell.needs(NEEDS_USAGE)
            }
            val memory: Cell<Long>; val basis: String
            if (isSelf && own != null) { memory = Cell.of(own); basis = "PSS" }
            else { memory = Cell.unread(if (isFleet) NOT_MEASURED else NOT_FLEET); basis = "" }
            val cpu: Cell<Double> = Cell.unread(if (isFleet) NOT_MEASURED else NOT_FLEET)
            val total: Cell<Long> = sizes?.let { Cell.of(it.first + it.second + it.third) } ?: (if (usage || isSelf) Cell.na() else Cell.needs(NEEDS_USAGE))
            DriveModel.Row(
                id = "phone:$pkg", name = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg), kind = Kind.PHONE, where = pkg,
                fleet = isFleet, run = running,
                stateText = when (running.v) { Run.RUNNING -> if (isSelf) "this app" else "active (not in standby)"; Run.IDLE -> "inactive (standby)"; null -> "" },
                total = total, apk = size { it.first }, data = size { it.second }, cache = size { it.third },
                memory = memory, memBasis = basis, cpu = cpu,
                lastUsed = if (!usage) Cell.needs(NEEDS_USAGE) else last[pkg]?.let { Cell.of(it) } ?: Cell.na(),
                note = if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) "system app" else "")
        }

        val data = StatFs(Environment.getDataDirectory().path)
        val storage = DriveModel.tile("phone-storage", "Storage", Kind.PHONE, data.totalBytes - data.availableBytes, data.totalBytes, "internal data partition")
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val memory = DriveModel.tile("phone-memory", "Memory", Kind.PHONE, mi.totalMem - mi.availMem, mi.totalMem, "RAM (available = what the system can give)")
        return Snapshot(rows, listOf(storage, memory, DriveModel.phoneCpuTile(emptyList(), fleetPkgs.size, Runtime.getRuntime().availableProcessors())), usage, fleetPkgs, now)
    }

    /** What [measure] found: the reports, and per package the reason a member did not answer. */
    class Measured(val reports: Map<String, DriveModel.Report>, val silent: Map<String, String>)

    /**
     * Ask every installed fleet app for `process/self` over the fleet IPC door, in parallel, [timeoutMs] each. ON DEMAND ONLY: a provider call starts
     * the member's process. An app without the door, one that refuses, or one that does not answer in time is listed with that reason, never as 0.
     */
    fun measure(ctx: Context, pkgs: Collection<String>, timeoutMs: Long = 8_000L): Measured {
        val app = ctx.applicationContext
        val got = java.util.concurrent.ConcurrentHashMap<String, DriveModel.Report>()
        val silent = java.util.concurrent.ConcurrentHashMap<String, String>()
        pkgs.distinct().map { pkg ->
            Thread {
                runCatching {
                    if (!com.diegonmarcos.superapp.devtools.FleetIpc.hasDoor(app, pkg)) { silent[pkg] = "not installed or no fleet IPC door"; return@runCatching }
                    val r = com.diegonmarcos.superapp.devtools.FleetIpc.call(app, pkg, "process/self", timeoutMs = timeoutMs, httpFallback = false)
                    val rep = if (r.ok) DriveModel.parseReport(r.body) else null
                    if (rep != null) got[pkg] = rep else silent[pkg] = if (r.ok) "answered, but not with a report (an older build)" else "${r.status} ${r.note}".trim()
                }.onFailure { silent[pkg] = it.javaClass.simpleName }
            }.also { it.isDaemon = true; it.start() }
        }.forEach { it.join(timeoutMs + 3_000) }
        return Measured(got.toMap(), silent.toMap())
    }
}
