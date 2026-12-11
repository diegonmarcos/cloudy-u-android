package com.diegonmarcos.cloudme

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLog

/**
 * #2085 the wait of the Data page testers until no source reads "Reading…" any more, with a failure that says WHY: DataPage2058Test timed out
 * here once in a few runs (Text Browser arm64 run 48719009276, Bin Installers x86_64 run 48724020893) with nothing but "Condition still not
 * satisfied". On a timeout it reports the sources that finished (CloudMeData DATA_SOURCE lines), the Compose snapshot state and the stack of
 * every dispatcher worker and of the main thread.
 */
object DataPageWait {
    fun untilRead(compose: AndroidComposeTestRule<*, *>, what: String, timeoutMs: Long = 20_000) {
        val loading = RuntimeEnvironment.getApplication().getString(R.string.data_loading)
        try {
            compose.waitUntil(timeoutMs) { compose.onAllNodesWithText(loading).fetchSemanticsNodes().isEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("$what: a source still reads \"$loading\" after $timeoutMs ms\n" + diagnose(), e)
        }
    }

    fun diagnose(): String = buildString {
        append("DATA_SOURCE lines: ").append(ShadowLog.getLogsForTag("CloudMeData").joinToString(" | ") { it.msg.take(160) }).append('\n')
        append("snapshot pending changes: ").append(runCatching { Snapshot.current.hasPendingChanges() }.getOrNull()).append('\n')
        Thread.getAllStackTraces().filter { (t, _) -> t.name.startsWith("DefaultDispatcher") || t.name == "main" || t.name.startsWith("SDK ") || t.state == Thread.State.BLOCKED }
            .forEach { (t, st) -> append("THREAD ").append(t.name).append(' ').append(t.state).append('\n'); st.take(30).forEach { append("    at ").append(it).append('\n') } }
    }
}
