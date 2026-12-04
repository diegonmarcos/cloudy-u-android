package com.diegonmarcos.superapp.boards

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import com.diegonmarcos.superapp.boards.network.NetTableReader
import com.diegonmarcos.superapp.network.NetUsageSpan
import com.diegonmarcos.superapp.network.NetValue
import com.diegonmarcos.superapp.network.PublicIp

/**
 * #2017 What answers the device table. ONE implementation runs on a phone ([PlatformDeviceStatus]); a test swaps
 * [DeviceStatusSource.provider] for a fake and both surfaces (the Boards cards and the status bar dropdowns) must draw it.
 */
internal interface DeviceStatusProvider {
    /** The label / value rows of [section]. [limit] caps a section that lists (0 = the section's whole list). */
    fun rows(ctx: Context, section: String, limit: Int): List<ResRow>
    /** The network table's facts, keyed by the row ids of build.json home_status_bar.network_table. */
    fun networkFacts(ctx: Context, pub: PublicIp.Info?, pubFailed: Boolean): Map<String, List<NetValue>>
    /** The network table's usage spans (today, 24 h). */
    fun networkUsage(ctx: Context): Pair<NetUsageSpan?, NetUsageSpan?>
    /** #2017 the numbers behind the home status strip's R / S / C chips: read here, so the strip keeps no reader of its own. */
    fun chips(ctx: Context): StripChips = PlatformDeviceStatus.readChips(ctx)
    /** #2017 the BAT chip's reading: the battery source of truth (libs:battery BatteryRepository.probe) on the broadcast it was given. */
    fun battery(ctx: Context, sticky: Intent?): com.diegonmarcos.superapp.battery.BatteryReading? =
        runCatching { com.diegonmarcos.superapp.battery.BatteryRepository.probe(ctx, sticky) }.getOrNull()
}

/** #2017 The home strip's chip readings: RAM and /data storage in use (percent), the raw 1-minute load average and the core count; null = not read. */
data class StripChips(val ramPct: Int?, val storagePct: Int?, val loadAvg1m: Double?, val cores: Int)

/** #2017 The chip texts and pet levels from [StripChips]: pure, so the strip and a test draw the same thing from the same reading. */
object StripChipText {
    fun ram(c: StripChips): String? = c.ramPct?.let { "R$it%" }
    fun storage(c: StripChips): String? = c.storagePct?.let { "S$it%" }
    /** The raw load figure suffixed "s" (the same value the system popup shows), never a core-normalised percentage. */
    fun cpu(c: StripChips): String? = c.loadAvg1m?.let { "C%.2fs".format(it) }
    /** The pet bucket wants an int level: the core-normalised load percent serves only for that. */
    fun cpuLevel(c: StripChips): Int? = c.loadAvg1m?.let { (it / c.cores.coerceAtLeast(1) * 100).toInt().coerceAtLeast(0) }
    /** BAT: the level of the battery SoT's reading, -1 when not read (the chip then shows no level). */
    fun batteryPct(r: com.diegonmarcos.superapp.battery.BatteryReading?): Int = r?.levelPct ?: -1
    /** Charging = the system says charging or full, as the strip always drew it. */
    fun batteryCharging(r: com.diegonmarcos.superapp.battery.BatteryReading?): Boolean =
        r != null && (r.status == android.os.BatteryManager.BATTERY_STATUS_CHARGING || r.status == android.os.BatteryManager.BATTERY_STATUS_FULL)
}

/**
 * #2017 THE one table behind Network, Device, Battery and Data: Notify > Boards owns it, and the home status bar's tap dropdowns
 * (boards/StatusGroups.kt app groups, boards/network/NetworkBoardTable.kt table) read it from here, so no surface keeps a field list
 * of its own. A section's rows are the Resources rows ([ResourcesProvider], the board's historic fields) first, then every row
 * the status bar dropdown group of the same name carries that has no row of that label yet (nothing the dropdown showed is
 * lost in the move, nothing is listed twice). The pure merge ([merge]) is unit-tested; the reads are the platform's and never a
 * placeholder. Which board draws which section is declared in build.json (boards stack_<page>), not here.
 */
object DeviceStatusSource {
    /** Dropdown group ids that name a section under another id. */
    val DROPDOWN_ALIAS: Map<String, String> = mapOf("battery_live" to "battery")

    /** Swapped by tests. */
    @Volatile internal var provider: DeviceStatusProvider = PlatformDeviceStatus

    fun sectionOf(id: String): String = DROPDOWN_ALIAS[id] ?: id

    /** [primary] rows, then each of [extra] whose label (case-insensitive) is not in it yet. */
    fun merge(primary: List<ResRow>, extra: List<ResRow>): List<ResRow> {
        val seen = primary.map { it.label.lowercase() }.toMutableSet()
        return primary + extra.filter { seen.add(it.label.lowercase()) }
    }

    /** The rows of [id] (a section, or a dropdown group id): ONE answer for the board card and the dropdown group. */
    fun read(ctx: Context, id: String, limit: Int = 0): List<ResRow> = provider.rows(ctx, sectionOf(id), limit)

    internal fun networkFacts(ctx: Context, pub: PublicIp.Info?, pubFailed: Boolean): Map<String, List<NetValue>> =
        provider.networkFacts(ctx, pub, pubFailed)

    internal fun networkUsage(ctx: Context): Pair<NetUsageSpan?, NetUsageSpan?> = provider.networkUsage(ctx)

    /** The home status strip's chip readings (a binder call, StatFs, /proc: call it off the main thread). */
    fun chips(ctx: Context): StripChips = provider.chips(ctx)

    /** The BAT chip's reading from the battery broadcast [sticky] (null = the sticky one). */
    fun battery(ctx: Context, sticky: Intent?): com.diegonmarcos.superapp.battery.BatteryReading? = provider.battery(ctx, sticky)
}

/** The phone's own answers. */
internal object PlatformDeviceStatus : DeviceStatusProvider {
    /** The system dropdown's own lines of [section] (empty for a section only the board has). */
    internal fun dropdownRows(ctx: Context, section: String): List<ResRow> = runCatching {
        val g = com.diegonmarcos.superapp.system.SystemGroups
        when (section) {
            "memory" -> g.memory(ctx); "storage" -> g.storage(ctx); "cpu" -> g.cpu(ctx); "graphics" -> g.graphics(ctx)
            "device" -> g.device(ctx); "soc" -> g.soc(ctx); "gpu" -> g.gpu(ctx); "display" -> g.display(ctx)
            "capacity" -> g.capacity(ctx); "battery" -> g.battery(ctx)
            else -> emptyList()
        }.map { ResRow(it.label, it.value) }
    }.getOrDefault(emptyList())

    override fun rows(ctx: Context, section: String, limit: Int): List<ResRow> =
        DeviceStatusSource.merge(ResourcesProvider.read(ctx, section, limit), dropdownRows(ctx, section)).filter { it.value.isNotBlank() }

    override fun networkFacts(ctx: Context, pub: PublicIp.Info?, pubFailed: Boolean): Map<String, List<NetValue>> =
        NetTableReader.read(ctx, pub, pubFailed)

    override fun networkUsage(ctx: Context): Pair<NetUsageSpan?, NetUsageSpan?> = NetTableReader.usage(ctx)

    /** Moved from launcher/LauncherStatusStrip.refreshMetrics (#2017 point 3), same reads and arithmetic. */
    internal fun readChips(ctx: Context): StripChips {
        val ramPct = runCatching {
            (ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.let {
                val info = ActivityManager.MemoryInfo()
                it.getMemoryInfo(info)
                ((1.0 - info.availMem.toDouble() / info.totalMem.toDouble()) * 100).toInt()
            }
        }.getOrNull()
        val storagePct = runCatching {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.blockCountLong * stat.blockSizeLong
            val avail = stat.availableBlocksLong * stat.blockSizeLong
            ((1.0 - avail.toDouble() / total.toDouble()) * 100).toInt()
        }.getOrNull()
        val load = runCatching { com.diegonmarcos.superapp.battery.SysfsProc.cpuLoad() }.getOrNull()
        return StripChips(ramPct, storagePct, load?.loadAvg1m, load?.cores ?: Runtime.getRuntime().availableProcessors())
    }
}
