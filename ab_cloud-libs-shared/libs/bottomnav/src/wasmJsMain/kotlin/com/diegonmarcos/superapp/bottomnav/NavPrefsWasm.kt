package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.Composable
import kotlinx.browser.localStorage

/* #2216 the browser side of the nav preference twins (NavUiPrefs.kt, commonMain): one thread, localStorage, no system settings. */

public actual abstract class NavContext

private object PageNavContext : NavContext()

@Composable
public actual fun navContext(): NavContext = PageNavContext

internal actual fun platformAppContext(ctx: NavContext): NavContext = ctx

internal actual fun platformNavUiStore(ctx: NavContext): NavStore = pageStore(NAV_UI_STORE)

internal actual fun platformNavModeStore(ctx: NavContext): NavStore = pageStore(NAV_MODES_STORE)

/** localStorage keys "<name>/<key>". */
private fun pageStore(name: String): NavStore = object : NavStore {
    private val prefix = "$name/"
    override fun all(): Map<String, *> = (0 until localStorage.length).mapNotNull { localStorage.key(it) }
        .filter { it.startsWith(prefix) }.associate { it.removePrefix(prefix) to localStorage.getItem(it) }
    override fun getString(key: String): String? = localStorage.getItem(prefix + key)
    override fun getBoolean(key: String): Boolean? = getString(key)?.toBooleanStrictOrNull()
    override fun putString(key: String, value: String?) { if (value == null) localStorage.removeItem(prefix + key) else localStorage.setItem(prefix + key, value) }
    override fun putBoolean(key: String, value: Boolean?) { putString(key, value?.toString()) }
}

/** A page has one thread and localStorage answers at once: [block] runs now. */
internal actual fun platformBackground(name: String, block: () -> Unit) {
    block()
}

/** No global system settings in a browser: nothing pins the mode. */
internal actual fun platformGlobalSetting(ctx: NavContext, key: String): String? = null

/** One thread: no monitor. */
internal actual fun <T> platformNavLocked(lock: Any, block: () -> T): T = block()
