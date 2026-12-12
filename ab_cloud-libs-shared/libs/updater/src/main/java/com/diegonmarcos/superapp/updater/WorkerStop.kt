package com.diegonmarcos.superapp.updater

import androidx.work.CoroutineWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Cooperative stop for the Store workers. The downloads and installs under [body] are BLOCKING
 * code: cancelling the worker's coroutine does not reach them, so a stop (the dataSync timeout
 * WorkManager >= 2.10 turns into a stop, a constraint lost, a cancel) used to run on until the
 * pass finished. Here a stop raises [UpdateProgress.requestCancel], the flag every download and
 * chain phase already polls; the chain is persisted, so the next run resumes where this one stopped.
 */
suspend fun <T> CoroutineWorker.stopCooperatively(body: suspend CoroutineScope.() -> T): T = coroutineScope {
    val watch = launch {
        // #1551 a worker stop is Android's, never the user's: the queue resumes it instead of reading "cancelled by the user".
        try { awaitCancellation() } finally { if (isStopped) UpdateProgress.requestSystemStop() }
    }
    try { body() } finally { watch.cancel() }
}

/**
 * #2101 Keep the process alive for this run ONLY when [userInitiated]: the SuperApp is asked to host it (BatchForeground.begin, FleetHost);
 * never a foreground service and never a notification of the Store's own (the old setForeground drew a card). True when a hold was taken:
 * the caller ends it with BatchForeground.end on every exit. Without the SuperApp the run is plain WorkManager work (its job keeps it).
 */
fun CoroutineWorker.holdHost(userInitiated: Boolean): Boolean {
    val ctx = applicationContext
    if (!userInitiated || !BatchForeground.allowed(ctx)) return false
    BatchForeground.begin(ctx)
    return true
}
