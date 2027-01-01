package com.diegonmarcos.cloudsuperintel

import kotlin.reflect.KProperty
import kotlinx.coroutines.CoroutineDispatcher

/* The platform seams of the shared app code: Android's halves are src/main (PlatformAndroid.kt). */

/** kotlin.synchronized on Android; the browser has one thread, so the block just runs there. */
internal expect inline fun <T> locked(lock: Any, block: () -> T): T

/** System.currentTimeMillis. */
internal expect fun nowMs(): Long

/** Where blocking work runs: Dispatchers.IO on Android. */
internal expect val ioDispatcher: CoroutineDispatcher

/** [v] with one decimal, as String.format(Locale.ROOT, "%.1f") writes it. */
internal expect fun oneDecimal(v: Double): String

/** What build.json::ui bakes into this build (NavDecl's three inputs). */
internal expect val bakedSectionsB64: String
internal expect val bakedBottomNav: String
internal expect val bakedDefaultSection: String

/** A field read and written across threads: every access takes the field's own lock, so a write is seen by the next read. */
internal class Guarded<T>(private var v: T) {
    operator fun getValue(owner: Any?, property: KProperty<*>): T = locked(this) { v }
    operator fun setValue(owner: Any?, property: KProperty<*>, value: T) = locked(this) { v = value }
}
