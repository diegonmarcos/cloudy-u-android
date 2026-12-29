package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings

/* #2216 the Android side of the nav preference twins (NavUiPrefs.kt, commonMain): the disk read off the main thread, the global pin, the monitor. */

/** [block] on a daemon thread named [name] (the SharedPreferences file is read off the main thread: StrictMode caught a 1.4-2.9 s read). */
internal actual fun platformBackground(name: String, block: () -> Unit) {
    Thread(block, name).apply { isDaemon = true }.start()
}

/** A global system setting (only adb or the system can write one): Settings.Global. */
internal actual fun platformGlobalSetting(ctx: NavContext, key: String): String? = Settings.Global.getString(ctx.contentResolver, key)

/** The process's one store is created under the JVM monitor of [lock]. */
internal actual fun <T> platformNavLocked(lock: Any, block: () -> T): T = synchronized(lock, block)

public actual typealias NavContext = Context

@Composable
public actual fun navContext(): NavContext = LocalContext.current

internal actual fun platformAppContext(ctx: NavContext): NavContext = ctx.applicationContext

internal actual fun platformNavUiStore(ctx: NavContext): NavStore = prefsStore(ctx.getSharedPreferences(NAV_UI_STORE, Context.MODE_PRIVATE))

internal actual fun platformNavModeStore(ctx: NavContext): NavStore = prefsStore(ctx.getSharedPreferences(NAV_MODES_STORE, Context.MODE_PRIVATE))

private fun prefsStore(p: SharedPreferences): NavStore = object : NavStore {
    override fun all(): Map<String, *> = p.all
    override fun getString(key: String): String? = p.getString(key, null)
    override fun getBoolean(key: String): Boolean? = if (p.contains(key)) p.getBoolean(key, true) else null
    override fun putString(key: String, value: String?) { p.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply() }
    override fun putBoolean(key: String, value: Boolean?) { p.edit().apply { if (value == null) remove(key) else putBoolean(key, value) }.apply() }
}
