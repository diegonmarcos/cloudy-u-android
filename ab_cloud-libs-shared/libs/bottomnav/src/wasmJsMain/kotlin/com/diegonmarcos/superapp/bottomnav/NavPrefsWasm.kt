package com.diegonmarcos.superapp.bottomnav

import android.content.Context

/* #2216 the browser side of the nav preference twins (NavUiPrefs.kt, commonMain): one thread, no system settings. */

/** A page has one thread and localStorage answers at once: [block] runs now. */
internal fun platformBackground(name: String, block: () -> Unit) {
    block()
}

/** No global system settings in a browser: nothing pins the mode. */
internal fun platformGlobalSetting(ctx: Context, key: String): String? = null

/** One thread: no monitor. */
internal fun <T> platformNavLocked(lock: Any, block: () -> T): T = block()
