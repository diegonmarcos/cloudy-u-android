package com.diegonmarcos.fleet.platform

import kotlinx.coroutines.CoroutineDispatcher

/**
 * #2216 S3 `Dispatchers.IO` cannot be shimmed for the browser (Kotlin resolves it as a member, without an import), so screen code names [io]: Android's
 * Dispatchers.IO, the browser's Dispatchers.Default (one thread; every call that would block is a suspend seam there). Twin: platformIoDispatcher()
 * in src/androidMain and src/wasmJsMain (browser).
 */
object FleetDispatchers {
    val io: CoroutineDispatcher get() = platformIoDispatcher()
}

internal expect fun platformIoDispatcher(): CoroutineDispatcher
