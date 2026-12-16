package com.diegonmarcos.superapp.appstore

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import com.diegonmarcos.superapp.appstore.DriveModel.Cell
import com.diegonmarcos.superapp.appstore.DriveModel.Kind
import com.diegonmarcos.superapp.appstore.DriveModel.Run
import com.diegonmarcos.superapp.shellclient.ShellClient
import com.diegonmarcos.superapp.shellclient.ShellResult

/**
 * #2141 The phone half of Drive: every installed app with its storage (StorageStatsManager), running state, memory and CPU, and the phone's
 * own three tiles. Blocking; call off the main thread.
 *
 * WHAT NEEDS WHAT (and the page says so, in the cell, never a 0):
 *  - storage of other apps: Usage access (PACKAGE_USAGE_STATS, granted in Settings; [usageAccessIntent] opens its page). Without it only this
 *    app's own sizes are read and every other storage cell says "needs usage access".
 *  - last used: Usage access too (UsageStatsManager).
 *  - running state, memory (PSS) and CPU of OTHER apps: Android shows an app only its own processes, so these come through the SuperApp's
 *    privileged shell door (libs:shell-client: `ps -A -o NAME`, `dumpsys meminfo`, `top -b -n 1 -d 1`; this app's entry in the fleet's shell
 *    allowlist). Door not armed / not allowed = "needs ADB owner channel" in those cells; this app's own row is read in-process either way.
 */
internal object DrivePhone {
    /** What the shell door answered, said honestly: [armed] only after a real command ran through it. */
    class ShellState(val armed: Boolean, val line: String) { companion object { const val GRANT = "ADB owner channel" } }

    class Snapshot(val rows: List<DriveModel.Row>, val tiles: List<DriveModel.Tile>, val usageAccess: Boolean, val shell: ShellState, val at: Long)

    fun hasUsageAccess(ctx: Context): Boolean = runCatching {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val m = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        m == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** The Settings page where this app's Usage access is switched on. */
    fun usageAccessIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private const val NEEDS_USAGE = "usage access"
    private const val NEEDS_SHELL = ShellState.GRANT

    private fun sh(ctx: Context, cmd: String): ShellResult =
        runCatching { ShellClient.over(ctx).exec(cmd, timeoutMs = 25_000L) }.getOrElse { ShellResult.Failed(it.message ?: it.javaClass.simpleName) }

    fun shellStateOf(r: ShellResult): ShellState = when (r) {
        is ShellResult.Ok -> if (r.success) ShellState(true, "ADB owner channel: up via ${r.source}") else ShellState(false, "ADB owner channel answered exit ${r.exitCode}: ${r.stderr.trim().take(120)}")
        ShellResult.NeedsArm -> ShellState(false, "ADB owner channel is not armed (arm it in SuperApp)")
        is ShellResult.Denied -> ShellState(false, "ADB owner channel refused: ${r.reason}")
        is ShellResult.Failed -> ShellState(false, "ADB owner channel failed: ${r.reason}")
    }

    /** [fleetPkgs] are the constellation's package names: those rows are the "fleet apps" the table can be narrowed to. */
    fun collect(ctx: Context, fleetPkgs: Set<String>, now: Long = System.currentTimeMillis()): Snapshot {
        val pm = ctx.packageManager
        val usage = hasUsageAccess(ctx)
        val ss = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        @Suppress("DEPRECATION")
        val apps = runCatching { pm.getInstalledApplications(PackageManager.GET_META_DATA) }.getOrDefault(emptyList())

        // last used (Usage access): the newest foreground time of each package over the last year
        val last: Map<String, Long> = if (!usage) emptyMap() else runCatching {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            usm.queryUsageStats(UsageStatsManager.INTERVAL_YEARLY, now - 365L * 86_400_000L, now).orEmpty()
                .filter { it.lastTimeUsed > 0 }.groupBy({ it.packageName }, { it.lastTimeUsed }).mapValues { it.value.max() }
        }.getOrDefault(emptyMap())

        // the shell door: one probe decides the state; the three reads follow only when it answered
        val psR = sh(ctx, "ps -A -o NAME")
        val door = shellStateOf(psR)
        val ps = (psR as? ShellResult.Ok)?.takeIf { it.success }?.stdout?.let(DriveModel::parsePs)?.takeIf { it.isNotEmpty() }
        val pss = if (ps == null) null else ((sh(ctx, "dumpsys meminfo") as? ShellResult.Ok)?.takeIf { it.success }?.stdout?.let(DriveModel::parseMeminfo)?.takeIf { it.isNotEmpty() })
        val top = if (ps == null) null else ((sh(ctx, "top -b -n 1 -d 1") as? ShellResult.Ok)?.takeIf { it.success }?.stdout?.let(DriveModel::parseTop))

        // own process (readable in-process): PSS of this app's processes
        val own = runCatching {
            val procs = am.runningAppProcesses.orEmpty().filter { it.pkgList?.contains(ctx.packageName) == true }
            if (procs.isEmpty()) null else am.getProcessMemoryInfo(procs.map { it.pid }.toIntArray()).sumOf { it.totalPss.toLong() } * 1024L
        }.getOrNull()

        val rows = apps.map { ai ->
            val pkg = ai.packageName
            val isSelf = pkg == ctx.packageName
            val sizes = if (usage || isSelf) runCatching {
                val s = ss.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
                Triple(s.appBytes, (s.dataBytes - s.cacheBytes).coerceAtLeast(0), s.cacheBytes)
            }.getOrNull() else null
            fun size(pick: (Triple<Long, Long, Long>) -> Long): Cell<Long> = sizes?.let { Cell.of(pick(it)) } ?: (if (usage || isSelf) Cell.na() else Cell.needs(NEEDS_USAGE))
            val running: Cell<Run> = when {
                isSelf -> Cell.of(Run.RUNNING)
                ps != null -> Cell.of(if (pkg in ps) Run.RUNNING else Run.IDLE)
                else -> Cell.needs(NEEDS_SHELL)
            }
                        val memory: Cell<Long>; val basis: String
            when {
                isSelf && own != null -> { memory = Cell.of(own); basis = "PSS" }
                pss != null && pss[pkg] != null -> { memory = Cell.of(pss[pkg]!! * 1024L); basis = "PSS" }
                top != null && top.rssByPkg[pkg] != null -> { memory = Cell.of(top.rssByPkg[pkg]!!); basis = "RSS" }
                ps != null -> { memory = Cell.na(); basis = "" }   // the door answered and this app has no process (or none it listed): nothing is held
                else -> { memory = Cell.needs(NEEDS_SHELL); basis = "" }
            }
            val cpu: Cell<Double> = when {
                top != null && top.cpuByPkg[pkg] != null -> Cell.of(top.cpuByPkg[pkg]!!)
                ps != null || isSelf && top != null -> Cell.na()
                else -> Cell.needs(NEEDS_SHELL)
            }
            val total: Cell<Long> = sizes?.let { Cell.of(it.first + it.second + it.third) } ?: (if (usage || isSelf) Cell.na() else Cell.needs(NEEDS_USAGE))
            DriveModel.Row(
                id = "phone:$pkg", name = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg), kind = Kind.PHONE, where = pkg,
                fleet = pkg in fleetPkgs, run = running, stateText = when (running.v) { Run.RUNNING -> "running"; Run.IDLE -> "idle"; null -> "" },
                total = total, apk = size { it.first }, data = size { it.second }, cache = size { it.third },
                memory = memory, memBasis = basis, cpu = cpu,
                lastUsed = if (!usage) Cell.needs(NEEDS_USAGE) else last[pkg]?.let { Cell.of(it) } ?: Cell.na(),
                note = if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) "system app" else "")
        }

        // the phone's three tiles
        val data = StatFs(Environment.getDataDirectory().path)
        val storage = DriveModel.tile("phone-storage", "Storage", Kind.PHONE, data.totalBytes - data.availableBytes, data.totalBytes, "internal data partition")
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val memory = DriveModel.tile("phone-memory", "Memory", Kind.PHONE, mi.totalMem - mi.availMem, mi.totalMem, "RAM (available = what the system can give)")
        val cpuPct = top?.cpuBusyPct
        val cpu = DriveModel.Tile("phone-cpu", "CPU", Kind.PHONE, null, null, cpuPct, if (cpuPct == null) NEEDS_SHELL else null,
            if (cpuPct == null) "other apps' processes are not readable without it" else "all cores, one top snapshot")
        return Snapshot(rows, listOf(storage, memory, cpu), usage, door, now)
    }
}
