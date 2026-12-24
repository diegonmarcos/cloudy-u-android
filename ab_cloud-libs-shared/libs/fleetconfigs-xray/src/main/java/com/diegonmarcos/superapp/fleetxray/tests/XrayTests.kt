package com.diegonmarcos.superapp.fleetxray.tests

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** #2271 Thrown by a test that cannot run here (a missing grant, nothing to check). */
public class XraySkip(reason: String) : Exception(reason)

/**
 * One self-test of an app. [run] returns null when it passed, or why it failed; it throws [XraySkip] when it cannot run. A thrown
 * error is a failure. Tests are read-only (their own scratch files aside) and bounded by [maxMs].
 */
public class XrayTest(
    public val id: String,
    public val title: String,
    public val maxMs: Long = 10_000L,
    public val run: suspend (Context) -> String?,
)

public enum class XrayState { PASS, FAIL, SKIP, TIMEOUT }

public data class XrayResult(val id: String, val title: String, val state: XrayState, val detail: String, val wallMs: Long)

public data class XraySummary(val results: List<XrayResult>) {
    val passed: Int get() = results.count { it.state == XrayState.PASS }
    val failed: Int get() = results.count { it.state == XrayState.FAIL || it.state == XrayState.TIMEOUT }
    val skipped: Int get() = results.count { it.state == XrayState.SKIP }
    val wallMs: Long get() = results.sumOf { it.wallMs }
    public fun line(): String = "${results.size} tests: $passed passed, $failed failed, $skipped skipped in $wallMs ms"
    public fun markdown(): String = "# Self-tests\n\n" + line() + "\n\n" + results.joinToString("") {
        "- ${it.state} ${it.title} (${it.id}) ${it.wallMs} ms" + (if (it.detail.isEmpty()) "" else ": " + it.detail) + "\n"
    }
}

/** The test engine every app shares: register the app's tests at startup, Configs > X-Ray App > Run Tests runs them. */
public object XrayTests {
    private val lock = Any()
    private val declared = LinkedHashMap<String, XrayTest>()

    /** The last run, so the export carries it. */
    @Volatile public var last: XraySummary? = null
        private set

    /** Register (or replace by id). */
    public fun register(vararg t: XrayTest) { synchronized(lock) { t.forEach { declared[it.id] = it } } }
    public fun declared(): List<XrayTest> = synchronized(lock) { declared.values.toList() }
    internal fun clearForTest() { synchronized(lock) { declared.clear() }; last = null }

    /** Runs [tests] one after the other off the main thread; never throws. */
    public suspend fun run(ctx: Context, tests: List<XrayTest>, onResult: (XrayResult) -> Unit = {}): XraySummary {
        val out = ArrayList<XrayResult>()
        for (t in tests) {
            val r = one(ctx, t)
            out += r
            onResult(r)
        }
        return XraySummary(out).also { last = it }
    }

    private suspend fun one(ctx: Context, t: XrayTest): XrayResult {
        val t0 = System.nanoTime()
        var state = XrayState.PASS
        var detail = ""
        // the test runs on its own thread so that a blocking call which ignores cancellation still times out
        val job = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).async {
            try {
                t.run(ctx)?.let { XrayState.FAIL to it } ?: (XrayState.PASS to "")
            } catch (s: XraySkip) {
                XrayState.SKIP to s.message.orEmpty()
            } catch (e: Throwable) {
                XrayState.FAIL to (e.javaClass.simpleName + ": " + (e.message ?: "").take(160))
            }
        }
        val done = withContext(Dispatchers.Default) { withTimeoutOrNull(t.maxMs) { job.await() } }
        if (done == null) { job.cancel(); state = XrayState.TIMEOUT; detail = "stopped after ${t.maxMs} ms" }
        else { state = done.first; detail = done.second }
        return XrayResult(t.id, t.title, state, detail, (System.nanoTime() - t0) / 1_000_000)
    }
}
