package com.diegonmarcos.superapp.accountpage

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.diegonmarcos.superapp.devtools.FleetIpc
import com.diegonmarcos.superapp.devtools.FleetIpcWire

/** The Android halves of [AccountIpc]: the fleet IPC call to Cloud Me, the cache in SharedPreferences, the intents. */
object AccountPageData {
    private const val PREFS = "account_page_cache"

    class FleetTransport(private val ctx: Context) : AccountIpc.Transport {
        override fun installed(): Boolean = FleetIpc.hasDoor(ctx, AccountIpc.CLOUD_ME_PKG)
        override fun ask(op: String, query: Map<String, String>, body: String?): FleetIpcWire.Reply =
            FleetIpc.call(ctx, AccountIpc.CLOUD_ME_PKG, op, query, httpFallback = false, body = body)
    }

    /** Last good answer per route; plain profile data (provider names, ids, counts), never a secret value. */
    class PrefsCache(ctx: Context) : AccountIpc.Cache {
        private val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        override fun get(key: String): Pair<String, Long>? = p.getString("$key.body", null)?.let { it to p.getLong("$key.at", 0L) }
        override fun put(key: String, body: String, atMs: Long) { p.edit().putString("$key.body", body).putLong("$key.at", atMs).apply() }
    }

    fun client(ctx: Context) = AccountIpc.Client(FleetTransport(ctx), PrefsCache(ctx))

    fun cloudMeInstalled(ctx: Context): Boolean = runCatching { ctx.packageManager.getApplicationInfo(AccountIpc.CLOUD_ME_PKG, 0).enabled }.getOrDefault(false)

    /** The link to a Cloud Me page (the old Account app's ConnectLink wire): MAIN/LAUNCHER of Cloud Me's activity with the shortcut target. */
    fun linkIntent(target: String): Intent {
        val pkg = AccountIpc.CLOUD_ME_PKG
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(pkg, pkg + AccountPageModel.CLOUD_ME_ACTIVITY))
            .putExtra(AccountPageModel.CLOUD_ME_EXTRA, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    /** Opens a link; false when Cloud Me is not installed or refuses. */
    fun openLink(ctx: Context, target: String): Boolean = runCatching { ctx.startActivity(linkIntent(target)); true }.getOrDefault(false)

    /** A run that needs Cloud Me's own screen: the intent it named, always aimed at Cloud Me. */
    fun uiIntent(ui: AccountIpc.NeedsUi): Intent {
        if (ui.action.isBlank() && ui.component.isBlank() && ui.data.isBlank()) return linkIntent(ui.shortcut.ifBlank { AccountPageModel.CONNECT_TARGET })
        val pkg = AccountIpc.CLOUD_ME_PKG
        val i = if (ui.action.isNotBlank()) Intent(ui.action) else Intent(Intent.ACTION_MAIN)
        i.setPackage(pkg)
        if (ui.component.isNotBlank()) i.setComponent(ComponentName(pkg, if (ui.component.startsWith(".")) pkg + ui.component else ui.component))
        if (ui.data.isNotBlank()) i.setData(android.net.Uri.parse(ui.data))
        ui.extras.forEach { (k, v) -> i.putExtra(k, v) }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    fun launch(ctx: Context, ui: AccountIpc.NeedsUi): Boolean = runCatching { ctx.startActivity(uiIntent(ui)); true }.getOrDefault(false)

    /** Cloud Me is absent: Cloud Store (when installed) opens on its fleet tab to install it; else the fleet install of Cloud Me starts. Returns the line to show. */
    fun installCloudMe(ctx: Context): String =
        if (com.diegonmarcos.superapp.apps.CloudStoreHandoff.installed(ctx)) {
            if (com.diegonmarcos.superapp.apps.CloudStoreHandoff.open(ctx, "cloud")) "Cloud Store is open: install Cloud Me there" else "Cloud Store did not open: is it still installed?"
        } else com.diegonmarcos.superapp.launcher.AppInstall.start(ctx, AccountIpc.CLOUD_ME_PKG, "Cloud Me").message
}
