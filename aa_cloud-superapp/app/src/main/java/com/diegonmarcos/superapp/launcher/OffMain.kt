package com.diegonmarcos.superapp.launcher

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Runs [block] on an IO thread and resumes the caller on the MAIN thread, never on the IO thread.
 *
 * Why not `withContext(Dispatchers.IO)` inside a composition effect (AppGlyph's icon load, RowAvatar's decode): when the IO
 * block returns, the effect's continuation is resumed from the IO worker through the composition's interceptor. Under the
 * Compose test environment that interceptor first sends the pending snapshot apply notifications ON THAT WORKER, which
 * wakes the recomposer and runs a whole frame (recompose, then measureAndLayoutForTest) on the worker while the main thread
 * is itself measuring: "performMeasureAndLayout called during measure layout" (Ship SuperApp job 149748752610, x86_64 only,
 * NotifyPage1672Test 1, whose four page switches each start icon loads for the notification apps). Resuming through a post
 * to the main looper puts the resume, and the frame it triggers, after the current main-thread pass, never inside it.
 */
internal suspend fun <T> loadOffMain(block: () -> T): T = suspendCancellableCoroutine { c ->
    val main = Handler(Looper.getMainLooper())
    Dispatchers.IO.asExecutor().execute {
        val r = runCatching(block)
        main.post { if (c.isActive) c.resumeWith(r) }
    }
}
