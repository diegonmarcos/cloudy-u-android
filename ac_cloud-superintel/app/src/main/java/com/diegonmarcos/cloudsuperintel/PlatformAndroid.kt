package com.diegonmarcos.cloudsuperintel

import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal actual inline fun <T> locked(lock: Any, block: () -> T): T = synchronized(lock, block)
internal actual fun nowMs(): Long = System.currentTimeMillis()
internal actual val ioDispatcher: CoroutineDispatcher get() = Dispatchers.IO
internal actual fun oneDecimal(v: Double): String = String.format(Locale.ROOT, "%.1f", v)
internal actual val bakedSectionsB64: String get() = BuildConfig.UI_SECTIONS_B64
internal actual val bakedBottomNav: String get() = BuildConfig.UI_BOTTOM_NAV
internal actual val bakedDefaultSection: String get() = BuildConfig.UI_DEFAULT_SECTION
