package com.diegonmarcos.cloudsuperintel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One live read of the feed (see [FeedBackend.liveStep]): (seconds to wait at the server, closed) -> the rest in ms, or null to stop. */
internal typealias FeedStep = (waitS: Int, closed: () -> Boolean) -> Long?

/** Repeats [step] until closed, the platform's way: a thread and long-polls on Android, [pollingFeedLive] in a browser. */
internal expect fun feedLive(sleep: ((Long) -> Unit)?, step: FeedStep): AutoCloseable

/** How often a browser asks the feed for news. */
internal const val FEED_POLL_MS = 5_000L

/** The live reads without a thread or a held request: a read that waits for nothing, then a timer in [scope] ([everyMs], longer after a failure). */
internal fun pollingFeedLive(scope: CoroutineScope, everyMs: Long = FEED_POLL_MS, step: FeedStep): AutoCloseable {
    val job = scope.launch {
        while (isActive) {
            val rest = step(0) { !isActive } ?: break
            delay(maxOf(rest, everyMs))
        }
    }
    return object : AutoCloseable { override fun close() { job.cancel() } }
}
