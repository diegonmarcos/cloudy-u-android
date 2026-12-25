package com.diegonmarcos.cloudsuperintel.specialists

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.diegonmarcos.cloudsuperintel.Specialists
import com.diegonmarcos.superapp.appstore.FleetInstall
import com.diegonmarcos.superapp.updater.Fleet
import java.io.File

/**
 * #2336 Cloud SI OWNS the local ML libs (they were Cloud Store's): install, update, remove, adopt and their settings. Every
 * install goes through libs:appstore's one per-app path (FleetInstall: download from the release then GHCR, sha256 check,
 * one PackageInstaller session, silent where the phone's install channel allows it). The storage budget is the specialists
 * quota: the installed ML lib APKs and the model files count against it together. Blocking: run off the main thread.
 */
object MlLibs {
    private const val AUTO = "ml_auto_update"
    private const val WIFI = "ml_wifi_only"

    // The specialists' own settings file (the storage quota lives there too).
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(DeviceSpecialists.PREFS, Context.MODE_PRIVATE)
    fun autoUpdate(ctx: Context): Boolean = prefs(ctx).getBoolean(AUTO, true)
    fun wifiOnly(ctx: Context): Boolean = prefs(ctx).getBoolean(WIFI, true)
    fun setAutoUpdate(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(AUTO, on).apply()
    fun setWifiOnly(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(WIFI, on).apply()

    // ---- which rows each verb takes (pure) ----

    fun libs(rows: List<Specialists.Row>): List<Specialists.Row> = rows.filter { it.source == "store" && it.installable && it.pkg != null }
    fun missing(rows: List<Specialists.Row>) = libs(rows).filter { it.state == Specialists.State.NOT_INSTALLED }
    fun updatable(rows: List<Specialists.Row>, updates: Set<String>) = libs(rows).filter { it.id in updates }
    /** Install all + Update all never touch a reference, build-time or gateway row. */
    fun downloadable(rows: List<Specialists.Row>, updates: Set<String>) = missing(rows) + updatable(rows, updates)

    /** "" when [add] fits the quota, else the refusal. */
    fun overQuota(id: String, used: Long, add: Long, quota: Long): String =
        if (used + add <= quota) "" else "$id needs ${Specialists.size(add)} and the ML storage quota is ${Specialists.size(quota)} (${Specialists.size(used)} used): raise the quota or remove one"

    // ---- this phone ----

    private fun apkBytes(ctx: Context, pkg: String): Long =
        runCatching { File(ctx.packageManager.getApplicationInfo(pkg, 0).sourceDir).length() }.getOrDefault(0L)

    /** The installed ML lib APKs' bytes. */
    fun usedBytes(ctx: Context): Long = StoreLibInstall.fleet().filter { it.id.startsWith("lib-ml-") }.sumOf { apkBytes(ctx, it.pkg) }

    /** Install or update the fleet lib [id]. "" = done (or the person cancelled), else the reason. */
    fun install(ctx: Context, id: String, progress: (String) -> Unit = {}): String {
        val a = StoreLibInstall.app(id) ?: return "$id is not in this build's fleet catalogue"
        val specialists = DeviceSpecialists(ctx)
        if (apkBytes(ctx, a.pkg) == 0L) {
            val add = Specialists.catalog(ctx)?.rows?.firstOrNull { it.id == id }?.sizeBytes ?: 0L
            val why = overQuota(id, usedBytes(ctx) + specialists.usedBytes(), add, specialists.quotaBytes())
            if (why.isNotEmpty()) return why
        }
        progress("$id: downloading")
        return FleetInstall.run(ctx.applicationContext, a).orEmpty()
    }

    /** Each of [ids] through [step]; the lines that failed, joined ("" = all done). */
    private fun each(ids: List<String>, progress: (String) -> Unit, step: (String) -> String): String =
        ids.mapIndexedNotNull { i, id ->
            progress("${i + 1}/${ids.size} $id")
            runCatching { step(id) }.getOrElse { it.message ?: it.javaClass.simpleName }.takeIf { it.isNotEmpty() }?.let { "$id: $it" }
        }.joinToString("\n")

    /** Install all / Update all. */
    fun installEach(ctx: Context, rows: List<Specialists.Row>, progress: (String) -> Unit): String =
        each(rows.map { it.id }, progress) { install(ctx, it, progress) }

    /** Download all: fetched and verified into the cache, nothing installed. */
    fun downloadEach(ctx: Context, rows: List<Specialists.Row>, progress: (String) -> Unit): String =
        each(rows.map { it.id }, progress) { id ->
            val a = StoreLibInstall.app(id) ?: return@each "not in this build's fleet catalogue"
            FleetInstall.stage(ctx.applicationContext, a); ""
        }

    private fun installerOf(ctx: Context, pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ctx.packageManager.getInstallSourceInfo(pkg).installingPackageName
        else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(pkg)
    }.getOrNull()

    /** Adopt all: reinstall in place, through Cloud SI's own session, each installed ML lib another app installed. */
    fun adopt(ctx: Context, rows: List<Specialists.Row>, progress: (String) -> Unit): String =
        each(libs(rows).filter { it.state == Specialists.State.INSTALLED && installerOf(ctx, it.pkg!!) != ctx.packageName }.map { it.id }, progress) { id ->
            val a = StoreLibInstall.app(id) ?: return@each "not in this build's fleet catalogue"
            Fleet.reinstallViaSession(ctx.applicationContext, a.pkg, FleetInstall.stage(ctx.applicationContext, a)).orEmpty()
        }

    /** Remove: Android's own confirmation. */
    fun remove(ctx: Context, pkg: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
