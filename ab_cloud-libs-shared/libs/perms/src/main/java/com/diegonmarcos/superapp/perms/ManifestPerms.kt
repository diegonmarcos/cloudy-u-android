package com.diegonmarcos.superapp.perms

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import org.json.JSONObject

/**
 * #2104 MANIFEST PARITY: every `<uses-permission>` of the app's MERGED manifest (what PackageManager reports as
 * requestedPermissions, libs included) has a row on the Perms page. The catalogue rows (runtime, special, app-op, adb) stay
 * as they are; this draws everything the catalogue does not cover: install-time "normal" permissions (granted at install),
 * dangerous ones the catalogue does not know (a real Grant), signature / privileged / internal ones (held only by the
 * defining app's key) and names this Android version does not define. Each row carries the real state, the protection level,
 * the action where there is one, and why the app needs it (assets/manifest-perm-reasons.json, checked by the fleet guard).
 */
object ManifestPerms {
    const val ASSET = "manifest-perm-reasons.json"
    private const val P = "android.permission."

    /** Names a catalogue id already draws although the catalogue entry has no `permission` of its own. */
    val COVERED_PREFIX = listOf("android.permission.health.")
    val COVERED = setOf(
        P + "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", P + "USE_EXACT_ALARM", P + "SCHEDULE_EXACT_ALARM",
    )

    /** The protection level in words (base level plus the flags that change what the user sees). */
    fun level(protection: Int): String {
        @Suppress("DEPRECATION") val base = protection and PermissionInfo.PROTECTION_MASK_BASE
        val flags = protection
        return when (base) {
            PermissionInfo.PROTECTION_NORMAL -> "normal"
            PermissionInfo.PROTECTION_DANGEROUS -> "dangerous (runtime)"
            3 -> "signature|privileged" // PROTECTION_SIGNATURE_OR_SYSTEM (deprecated)
            PermissionInfo.PROTECTION_SIGNATURE -> if (flags and PermissionInfo.PROTECTION_FLAG_PRIVILEGED != 0) "signature|privileged" else "signature"
            else -> "internal"
        }
    }

    /** Pure row builder (ManifestPermsTest): [protection] is PermissionInfo.protectionLevel, or -1 when undefined here. */
    fun item(name: String, title: String, reason: String, protection: Int, granted: Boolean, asked: Boolean = false): PermItem {
        if (protection < 0) return PermItem(name, title, reason, "check", PermItemKind.INSTALL, PermState.NOT_APPLICABLE,
            detail = "not defined on this Android version, or by an app that is not installed", permission = name)
        val lvl = level(protection)
        @Suppress("DEPRECATION") val base = protection and PermissionInfo.PROTECTION_MASK_BASE
        return when {
            base == PermissionInfo.PROTECTION_DANGEROUS && !granted ->
                PermItem(name, title, reason, "check", PermItemKind.RUNTIME,
                    PermState.DENIED,
                    detail = "$lvl: " + if (asked) "denied: Grant asks again, or App info when Android no longer shows the dialog" else "not asked yet",
                    action = PermAction.GRANT, permission = name)
            base == PermissionInfo.PROTECTION_DANGEROUS ->
                PermItem(name, title, reason, "check", PermItemKind.RUNTIME, PermState.GRANTED, detail = lvl, permission = name)
            base == PermissionInfo.PROTECTION_NORMAL ->
                PermItem(name, title, reason, "check", PermItemKind.INSTALL, if (granted) PermState.GRANTED else PermState.DENIED,
                    detail = "$lvl: " + if (granted) "granted at install" else "not granted on this device", permission = name)
            else ->
                PermItem(name, title, reason, "check", PermItemKind.INSTALL, if (granted) PermState.GRANTED else PermState.DENIED,
                    detail = "$lvl: " + if (granted) "held, the signing key matches" else "held only when the app is signed with the key of the app that defines it",
                    permission = name)
        }
    }

    fun reasons(ctx: Context): Map<String, String> = runCatching {
        val o = JSONObject(ctx.assets.open(ASSET).bufferedReader().use { it.readText() })
        o.keys().asSequence().filter { !it.startsWith("_") }.associateWith { o.optString(it) }
    }.getOrDefault(emptyMap())

    private fun titleOf(name: String): String =
        name.substringAfterLast('.').lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    /** One row per uncatalogued manifest permission, sorted by title; real state from PackageManager. */
    fun items(ctx: Context): List<PermItem> {
        val pm = ctx.packageManager
        val info = runCatching {
            @Suppress("DEPRECATION") pm.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        }.getOrNull() ?: return emptyList()
        val names = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags
        val why = reasons(ctx)
        val asked = PermAskLog.asked(ctx)
        val catalogued = Perms.catalogue(ctx).entries.map { it.permission }.toSet()
        return names.mapIndexedNotNull { i, name ->
            if (name in catalogued || name in COVERED || COVERED_PREFIX.any { name.startsWith(it) } || name.startsWith(P + "BIND_")) return@mapIndexedNotNull null
            val pi = runCatching { pm.getPermissionInfo(name, 0) }.getOrNull()
            val granted = flags != null && i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            val label = pi?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() && it != name }?.replaceFirstChar { it.uppercase() } ?: titleOf(name)
            val reason = why[name] ?: why.entries.firstOrNull { it.key.startsWith("*") && name.endsWith(it.key.substring(1)) }?.value ?: pi?.loadDescription(pm)?.toString()?.takeIf { it.isNotBlank() } ?: "Declared in the app's manifest"
            @Suppress("DEPRECATION") val prot = pi?.protectionLevel ?: -1
            val live = if (pi != null && (prot and PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS)
                ctx.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED else granted
            item(name, label, reason, prot, live, name in asked)
        }.sortedBy { it.title }
    }

    /** The uncatalogued dangerous permissions still missing: first run and the Grant-all walk ask these too. */
    fun missingRuntime(ctx: Context): List<PermItem> = items(ctx).filter { it.kind == PermItemKind.RUNTIME && it.action == PermAction.GRANT && it.missing }
}
