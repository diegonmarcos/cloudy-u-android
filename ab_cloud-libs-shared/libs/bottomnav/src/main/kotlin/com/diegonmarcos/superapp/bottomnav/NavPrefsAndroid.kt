package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import android.provider.Settings

/* #2216 the Android side of the nav preference twins (NavUiPrefs.kt, commonMain): the disk read off the main thread, the global pin, the monitor. */

/** [block] on a daemon thread named [name] (the SharedPreferences file is read off the main thread: StrictMode caught a 1.4-2.9 s read). */
internal fun platformBackground(name: String, block: () -> Unit) {
    Thread(block, name).apply { isDaemon = true }.start()
}

/** A global system setting (only adb or the system can write one): Settings.Global. */
internal fun platformGlobalSetting(ctx: Context, key: String): String? = Settings.Global.getString(ctx.contentResolver, key)

/** The process's one store is created under the JVM monitor of [lock]. */
internal fun <T> platformNavLocked(lock: Any, block: () -> T): T = synchronized(lock, block)
