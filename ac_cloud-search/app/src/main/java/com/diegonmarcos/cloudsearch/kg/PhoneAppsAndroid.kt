package com.diegonmarcos.cloudsearch.kg

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build

@Suppress("DEPRECATION")
fun PhoneApps.load(pm: PackageManager): List<PhoneApp> {
    val all = if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0)) else pm.getInstalledPackages(0)
    return all.map { app(pm, it) }
}

@Suppress("DEPRECATION")
fun PhoneApps.detail(pm: PackageManager, pkg: String): PhoneDetail? = runCatching {
    val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
    val info = if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong())) else pm.getPackageInfo(pkg, flags)
    val asked = info.requestedPermissions.orEmpty()
    val state = info.requestedPermissionsFlags
    PhoneDetail(
        app(pm, info),
        asked.mapIndexed { i, n -> PhoneDetail.Permission(n, state != null && i < state.size && state[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) },
        info.activities.orEmpty().map { it.name },
        info.services.orEmpty().map { it.name },
        info.receivers.orEmpty().map { it.name },
        info.providers.orEmpty().map { it.name },
    )
}.getOrNull()

@Suppress("DEPRECATION")
private fun app(pm: PackageManager, info: PackageInfo): PhoneApp {
    val ai = info.applicationInfo
    val label = ai?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() }?.takeIf { it.isNotBlank() } ?: info.packageName
    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    val system = ai != null && (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
    val installer = runCatching {
        if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(info.packageName).installingPackageName else pm.getInstallerPackageName(info.packageName)
    }.getOrNull().orEmpty()
    return PhoneApp(info.packageName, label, info.versionName.orEmpty(), code, system, installer)
}
