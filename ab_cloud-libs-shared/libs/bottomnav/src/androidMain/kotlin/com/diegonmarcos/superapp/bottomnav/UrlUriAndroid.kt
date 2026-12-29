package com.diegonmarcos.superapp.bottomnav

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.ComponentActivity

/* #2216 the Android side of the Url-Uri platform twins declared by UrlUri.kt (commonMain): the Activity, the task and the process. */

private fun activity(ctx: Context): Activity? {
    var c: Context? = ctx
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

internal actual fun platformUrlUriBack(ctx: NavContext) {
    val a = activity(ctx) ?: return
    if (a is ComponentActivity) a.onBackPressedDispatcher.onBackPressed() else a.finish()
}

internal actual fun platformUrlUriToBackground(ctx: NavContext) { activity(ctx)?.moveTaskToBack(true) }

internal actual fun platformUrlUriForceClose(ctx: NavContext) {
    activity(ctx)?.finishAndRemoveTask()
    android.os.Process.killProcess(android.os.Process.myPid())
}

internal actual fun platformUrlUriRestart(ctx: NavContext) {
    val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) ?: return
    val pi = PendingIntent.getActivity(ctx, RESTART_REQUEST, launch, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    (ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.set(AlarmManager.RTC, System.currentTimeMillis() + RESTART_DELAY_MS, pi)
    platformUrlUriForceClose(ctx)
}

private const val RESTART_REQUEST = 1842
private const val RESTART_DELAY_MS = 400L

private fun hostBuildConfig(ctx: Context): Class<*>? {
    val names = LinkedHashSet<String>()
    names += ctx.packageName.removeSuffix(".debug")
    var pkg = (ctx as? Activity ?: generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity })?.javaClass?.name?.substringBeforeLast('.', "") ?: ""
    while (pkg.isNotEmpty()) { names += pkg; pkg = pkg.substringBeforeLast('.', "") }
    return names.firstNotNullOfOrNull { runCatching { Class.forName("$it.BuildConfig") }.getOrNull() }
}

internal actual fun platformHostBuildConfigField(ctx: NavContext, name: String): String =
    runCatching { hostBuildConfig(ctx)?.getField(name)?.get(null) as? String }.getOrNull().orEmpty()
