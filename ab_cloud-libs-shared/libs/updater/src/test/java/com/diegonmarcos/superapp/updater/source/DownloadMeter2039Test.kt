package com.diegonmarcos.superapp.updater.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/**
 * #2039 item 4: the updater's APK downloads are counted in the BackgroundNet bytes ledger, under the job of the run that moves
 * them. DownloadMeter is count-only (a download is never refused by it), names follow a run across dispatcher threads, and the
 * one streaming loop and every downloading worker are wired to it. The wiring check is proven by planted defects.
 */
class DownloadMeter2039Test {
    private val seen = mutableListOf<Pair<String, Long>>()

    @After fun reset() { DownloadMeter.sinkForTest = null }

    private fun drain(s: java.io.InputStream): Int { val buf = ByteArray(1000); var t = 0; while (true) { val n = s.read(buf); if (n < 0) break; t += n }; return t }

    @Test fun everyByteReadIsCountedOnceAndNothingIsRefused() {
        DownloadMeter.sinkForTest = { j, n -> synchronized(seen) { seen += j to n } }
        val data = ByteArray(250_000) { it.toByte() }
        val read = drain(DownloadMeter.wrap(ByteArrayInputStream(data)))
        assertEquals(data.size, read)
        assertEquals(data.size.toLong(), seen.sumOf { it.second })
        assertEquals(setOf(DownloadMeter.FALLBACK_JOB), seen.map { it.first }.toSet())
    }

    @Test fun aWorkerNamesItsJobAndTheNameFollowsTheRunAcrossThreads() = runBlocking {
        DownloadMeter.sinkForTest = { j, n -> synchronized(seen) { seen += j to n } }
        withContext(DownloadMeter.element("constellation")) {
            withContext(Dispatchers.IO) {
                assertEquals("constellation", DownloadMeter.currentJob())
                drain(DownloadMeter.wrap(ByteArrayInputStream(ByteArray(5000))))
            }
        }
        assertEquals("outside the run: the user's update", DownloadMeter.FALLBACK_JOB, DownloadMeter.currentJob())
        assertEquals(listOf("constellation"), seen.map { it.first }.distinct())
        assertEquals(5000L, seen.sumOf { it.second })
    }

    // ── wiring over the sources ──
    private val libs: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "updater/src/main").isDirectory && File(it, "core").isDirectory }
    private val u = "updater/src/main/java/com/diegonmarcos/superapp/updater"
    private val files = listOf("$u/source/Download.kt", "$u/UpdateWorker.kt", "$u/ApkInstallWorker.kt", "$u/install/StoreHandoff.kt",
        "appstore/src/main/java/com/diegonmarcos/superapp/appstore/ConstellationWorker.kt", "$u/source/DownloadMeter.kt")

    private fun wiring(t: Map<String, String>): List<String> {
        val bad = mutableListOf<String>()
        fun need(c: Boolean, w: String) { if (!c) bad += w }
        val dl = t.getValue(files[0])
        need("DownloadMeter.wrap(conn.inputStream).use { input ->" in dl, "the streaming loop reads the raw stream")
        need("finally {" !in dl, "Download.kt has a finally (test-download-resume.sh forbids one: the partial is what is resumed)")
        need("return Counted(input, onClose = { flush() })" in t.getValue(files[5]), "the meter is not flushed when the transfer's stream closes")
        need("DownloadMeter.job(applicationContext, if (inputData.getBoolean(KEY_FORCE, false)) BackgroundGate.JOB_UPDATE_NOW else BackgroundGate.JOB_SELF_UPDATE)" in t.getValue(files[1]), "UpdateWorker names no job")
        need("DownloadMeter.job(applicationContext, BackgroundGate.JOB_COMPANION_INSTALL)" in t.getValue(files[2]), "ApkInstallWorker names no job")
        need("DownloadMeter.job(applicationContext, com.diegonmarcos.superapp.updater.BackgroundGate.JOB_STORE_HANDOFF)" in t.getValue(files[3]), "StoreHandoffWorker names no job")
        need("DownloadMeter.job(applicationContext, BackgroundGate.JOB_CONSTELLATION)" in t.getValue(files[4]), "ConstellationWorker names no job")
        val m = t.getValue(files[5])
        need("const val FALLBACK_JOB = \"update-now\"" in m, "the fallback job")
        need("init { engine.report(0, 0) }" in m, "the engine has no baseline (its first read would be lost)")
        need("m.engine.report(m.total.addAndGet(n), 0)" in m, "the engine is not given the running total")
        need("mayRead" !in m && "BackgroundNetRefused" !in m, "the meter refuses transfers (it must count only)")
        return bad
    }

    @Test fun theDownloadsAndTheWorkersAreWiredAndThePlantedDefectsAreCaught() {
        val real = files.associateWith { File(libs, it).readText() }
        assertEquals(emptyList<String>(), wiring(real))
        val mutants = listOf(
            files[0] to ("DownloadMeter.wrap(conn.inputStream).use { input ->" to "(conn.inputStream).use { input ->"),
            files[5] to ("return Counted(input, onClose = { flush() })" to "return Counted(input)"),
            files[1] to ("BackgroundGate.JOB_UPDATE_NOW else BackgroundGate.JOB_SELF_UPDATE" to "BackgroundGate.JOB_SELF_UPDATE else BackgroundGate.JOB_SELF_UPDATE"),
            files[2] to ("BackgroundGate.JOB_COMPANION_INSTALL)) {" to "BackgroundGate.JOB_UPDATE_NOW)) {"),
            files[4] to ("DownloadMeter.job(applicationContext, BackgroundGate.JOB_CONSTELLATION)" to "DownloadMeter.job(applicationContext, BackgroundGate.JOB_SELF_UPDATE)"),
            files[5] to ("init { engine.report(0, 0) }" to "init { }"),
            files[5] to ("m.engine.report(m.total.addAndGet(n), 0)" to "m.engine.report(n, 0)"),
        )
        for ((f, ab) in mutants) {
            val (a, b) = ab
            assertTrue("mutant anchor missing in $f: $a", a in real.getValue(f))
            assertTrue("planted defect survived in $f: $a", wiring(real + (f to real.getValue(f).replaceFirst(a, b))).isNotEmpty())
        }
    }

    @Test fun closingTheCountedStreamFlushesOnce() {
        var flushes = 0
        val s = DownloadMeter.Counted(ByteArrayInputStream(ByteArray(3)), onClose = { flushes++ }) { }
        drain(s); s.close(); s.close()
        assertEquals(1, flushes)
    }

    @Test fun theCountedStreamCountsSingleBytesAndSkips() {
        var n = 0L
        val s = DownloadMeter.Counted(ByteArrayInputStream(ByteArray(10))) { n += it }
        s.read(); s.skip(4); drain(s)
        assertEquals(10L, n)
    }
}
