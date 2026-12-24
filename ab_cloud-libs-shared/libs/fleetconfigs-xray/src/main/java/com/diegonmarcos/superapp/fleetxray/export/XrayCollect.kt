package com.diegonmarcos.superapp.fleetxray.export

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import java.io.File

/**
 * #2271 What each export part holds, read with no adb: the app's own sandbox (data, cache, external files), its own logcat lines
 * and exit history, and what the Android API says about the device.
 */
public object XrayCollect {
    /** The folder under cacheDir the share sheet reads from; never part of an export. */
    public const val SHARE_DIR: String = "xray-export"
    private val NOT_APP_DATA = setOf("cache", "code_cache", "lib")

    public fun entries(ctx: Context, part: XrayPart, profile: () -> List<XrayEntry>): Sequence<XrayEntry> =
        part.parts().asSequence().flatMap { p ->
            when (p) {
                XrayPart.PROFILE -> profile().asSequence()
                XrayPart.APP_DATA -> XrayBundle.tree(File(ctx.applicationInfo.dataDir), "app-data", NOT_APP_DATA) +
                    ctx.getExternalFilesDirs(null).orEmpty().asSequence().flatMapIndexed { i, d -> XrayBundle.tree(d, "app-data-external-$i") }
                XrayPart.CACHE -> XrayBundle.tree(ctx.cacheDir, "app-cache", setOf(SHARE_DIR)) + XrayBundle.tree(ctx.codeCacheDir, "app-code-cache") +
                    ctx.externalCacheDirs.orEmpty().asSequence().flatMapIndexed { i, d -> XrayBundle.tree(d, "app-cache-external-$i") }
                XrayPart.LOGS -> sequenceOf(XrayBundle.text("logs/logcat.txt", logcat()), XrayBundle.text("logs/exit-reasons.txt", exits(ctx)))
                XrayPart.DEVICE -> sequenceOf(XrayBundle.text("device/device-info.md", device(ctx)))
                XrayPart.ALL -> emptySequence()
            }
        }

    /** This app's own lines (the uid filter keeps them own-only even when READ_LOGS was granted). */
    private fun logcat(): String = runCatching {
        val p = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--uid=" + android.os.Process.myUid()).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().use { it.readText() }.also { p.waitFor() }
    }.getOrElse { "logcat could not be read: ${it.javaClass.simpleName}: ${it.message}\n" }

    private fun exits(ctx: Context): String {
        if (Build.VERSION.SDK_INT < 30) return "exit history needs Android 11\n"
        return runCatching {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.getHistoricalProcessExitReasons(ctx.packageName, 0, 50).joinToString("") {
                "${java.util.Date(it.timestamp)}  ${it.processName}  reason=${it.reason} status=${it.status}  ${it.description ?: ""}\n"
            }.ifEmpty { "no exit recorded\n" }
        }.getOrElse { "exit history could not be read: ${it.javaClass.simpleName}\n" }
    }

    public fun device(ctx: Context): String {
        val mem = ActivityManager.MemoryInfo().also { (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        val fs = StatFs(ctx.filesDir.path)
        val dm = ctx.resources.displayMetrics
        val battery = runCatching { (ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrNull()
        val features = ctx.packageManager.systemAvailableFeatures.mapNotNull { it.name }.sorted()
        return buildString {
            append("# Device info\n\n")
            fun row(k: String, v: Any?) { append("- ").append(k).append(": ").append(v).append('\n') }
            row("manufacturer", Build.MANUFACTURER); row("brand", Build.BRAND); row("model", Build.MODEL); row("device", Build.DEVICE); row("product", Build.PRODUCT)
            row("hardware", Build.HARDWARE); row("board", Build.BOARD)
            if (Build.VERSION.SDK_INT >= 31) row("soc", Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL)
            row("abis", Build.SUPPORTED_ABIS.joinToString(", ")); row("cores", Runtime.getRuntime().availableProcessors())
            row("android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"); row("security patch", Build.VERSION.SECURITY_PATCH)
            row("build", Build.DISPLAY); row("fingerprint", Build.FINGERPRINT)
            row("ram total bytes", mem.totalMem); row("ram available bytes", mem.availMem); row("low memory", mem.lowMemory)
            row("storage total bytes", fs.totalBytes); row("storage free bytes", fs.availableBytes)
            row("display", "${dm.widthPixels}x${dm.heightPixels} @ ${dm.densityDpi} dpi")
            row("locale", ctx.resources.configuration.locales[0].toLanguageTag()); row("time zone", java.util.TimeZone.getDefault().id)
            row("battery %", battery ?: "?")
            row("features", features.size)
            features.forEach { append("  - ").append(it).append('\n') }
        }
    }
}
