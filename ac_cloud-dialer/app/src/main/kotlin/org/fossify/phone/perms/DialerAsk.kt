package org.fossify.phone.perms

import android.app.AppOpsManager
import android.app.role.RoleManager
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import org.fossify.phone.sim.SimGrant

/** #2102 the android side of [DialerAskPlan]: what is held, what was shown, and when the request screen opens. */
object DialerAsk {
    private const val FILE = "dialer_ask"
    private const val KEY_ASKED = "asked"
    private const val KEY_VERSION = "version"
    /** Raising it shows every step again once (a redesign of the flow). */
    const val STORE_VERSION = 1

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun asked(ctx: Context): Set<String> =
        if (prefs(ctx).getInt(KEY_VERSION, 0) < STORE_VERSION) emptySet() else prefs(ctx).getStringSet(KEY_ASKED, emptySet()).orEmpty()

    fun markAsked(ctx: Context, ids: Collection<String>) {
        prefs(ctx).edit().putInt(KEY_VERSION, STORE_VERSION).putStringSet(KEY_ASKED, asked(ctx) + ids).apply()
    }

    private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Held on this phone. The vault step needs a provider call: [vault] says what to answer without one (false = not held). */
    fun held(ctx: Context, s: AskStep, vault: () -> Boolean = { false }): Boolean = when (s.kind) {
        AskKind.RUNTIME -> DialerAskPlan.applicable(s, Build.VERSION.SDK_INT).all { granted(ctx, it) }
        AskKind.ROLE -> Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || runCatching {
            val r = ctx.getSystemService(RoleManager::class.java)
            r == null || !r.isRoleAvailable(s.role) || r.isRoleHeld(s.role)
        }.getOrDefault(true)
        AskKind.VAULT -> vault()
        AskKind.SPECIAL -> when (s.catalogueId) {
            "overlay" -> Settings.canDrawOverlays(ctx)
            "install_unknown" -> ctx.packageManager.canRequestPackageInstalls()
            "usage_access" -> runCatching {
                @Suppress("DEPRECATION") val m = ctx.getSystemService(AppOpsManager::class.java)
                m.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
            }.getOrDefault(false)
            "full_screen_intent" -> Build.VERSION.SDK_INT < 34 || runCatching { ctx.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent() }.getOrDefault(true)
            else -> true
        }
    }

    /** Cheap, main-thread-safe: a step never shown whose state is not held (the vault step counts while it was never shown). */
    fun shouldShow(ctx: Context): Boolean {
        val asked = asked(ctx)
        return DialerAskPlan.STEPS.any { it.id !in asked && (it.kind == AskKind.VAULT || !held(ctx, it)) }
    }

    /** Opens the request screen on first start and after an update that added a step; called from the main activity's onCreate. */
    fun maybeShow(activity: Activity) {
        if (activity.intent?.action != Intent.ACTION_MAIN || !shouldShow(activity)) return
        runCatching { activity.startActivity(Intent(activity, DialerAskActivity::class.java)) }
    }

    /** Blocking: the vault grant state through Cloud Account's provider (call off the main thread). */
    fun vaultHeld(ctx: Context): Boolean = SimGrant.held(ctx) == true
}
