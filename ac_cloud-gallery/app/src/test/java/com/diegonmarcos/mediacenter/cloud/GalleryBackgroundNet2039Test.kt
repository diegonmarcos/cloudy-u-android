package com.diegonmarcos.mediacenter.cloud

import androidx.work.NetworkType
import com.diegonmarcos.mediacenter.cloud.sync.CloudOfflineDownloadWorker
import com.diegonmarcos.mediacenter.cloud.sync.GalleryBackgroundNet
import com.diegonmarcos.superapp.core.BackgroundNet
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2039 (audit #2029 B4, STEP 3) Cloud Gallery's background jobs are declared BackgroundNet jobs:
 *  - the five jobs are user_only: unmetered Wi-Fi unless the user's switch allows mobile data or the user started it;
 *  - every network constraint and every counted run of the five workers comes from its own job (static wiring check);
 *  - the wiring check itself is proven by planted defects (each must turn it red).
 */
class GalleryBackgroundNet2039Test {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "build.json").isFile && File(it, "app").isDirectory }
    private val k = "app/src/main/kotlin/com/diegonmarcos/mediacenter"
    private val files = listOf(
        "$k/cloud/sync/CloudOfflineDownloadWorker.kt", "$k/cloud/sync/CloudSyncWorker.kt", "$k/cloud/sync/CloudUploadWorker.kt",
        "$k/core/workers/ModelDownloadWorker.kt", "$k/core/workers/MediaCopyWorker.kt", "build.json",
    )
    private fun tree(): Map<String, String> = files.associateWith { File(root, it).readText() }

    /** The wiring rules over a source tree; the empty list = all hold. */
    private fun wiring(t: Map<String, String>): List<String> {
        val bad = mutableListOf<String>()
        fun need(c: Boolean, what: String) { if (!c) bad += what }
        val off = t.getValue("$k/cloud/sync/CloudOfflineDownloadWorker.kt")
        val sync = t.getValue("$k/cloud/sync/CloudSyncWorker.kt")
        val up = t.getValue("$k/cloud/sync/CloudUploadWorker.kt")
        val model = t.getValue("$k/core/workers/ModelDownloadWorker.kt")
        val copy = t.getValue("$k/core/workers/MediaCopyWorker.kt")
        for ((name, s) in listOf("offline" to off, "sync" to sync, "upload" to up, "model" to model, "copy" to copy)) {
            need(!Regex("""setRequiredNetworkType\(\s*NetworkType\.""").containsMatchIn(s), "$name: a literal constraint")
            need(!Regex("""else NetworkType\.CONNECTED""").containsMatchIn(s), "$name: a literal CONNECTED")
        }
        need("GalleryBackgroundNet.counted(applicationContext, GalleryBackgroundNet.JOB_OFFLINE_PINS, userChoseMetered = !wifiOnly)" in off, "offline: run not counted / wrong rule")
        need("if (!s.admit.allowed) Result.retry() else work(s)" in off, "offline: starts on a refused network")
        need("if (!s.mayRead(0)) {" in off && "return Result.retry()" in off, "offline: no pause when the network turns metered")
        need("s.input(responseBody.byteStream())" in off, "offline: bytes not counted")
        need(".setInputData(workDataOf(KEY_WIFI_ONLY to wifiOnly))" in off && "inputData.getBoolean(KEY_WIFI_ONLY, true)" in off, "offline: the run does not know Wi-Fi only")
        need("GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_SYNC, userChoseMetered = !wifiOnly)" in sync, "sync: constraint")
        need("GalleryBackgroundNet.counted(applicationContext, GalleryBackgroundNet.JOB_CLOUD_SYNC" in sync, "sync: run not counted")
        need("GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_UPLOAD, userChoseMetered = !wifiOnly)" in up, "upload: periodic constraint")
        need("GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_UPLOAD, userChoseMetered = true))   // the user's tap" in up, "upload: Back up now constraint")
        need("GalleryBackgroundNet.counted(applicationContext, GalleryBackgroundNet.JOB_CLOUD_UPLOAD" in up, "upload: run not counted")
        need("GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_MODEL_DOWNLOAD, userChoseMetered = true)" in model, "model: constraint")
        need("bg?.input(connection.inputStream)" in model, "model: bytes not counted")
        need("byteStream()?.let { bg?.input(it) ?: it }" in copy, "copy: cloud reads not counted")
        need("GalleryBackgroundNet.JOB_MEDIA_COPY" in copy, "copy: no job")
        val jobs = runCatching { JSONObject(t.getValue("build.json")).getJSONObject("background_network").getJSONArray("jobs") }.getOrNull()
        val ids = jobs?.let { j -> (0 until j.length()).map { j.getJSONObject(it).getString("id") } }.orEmpty()
        need(ids == GalleryBackgroundNet.JOBS, "build.json declares $ids")
        need(jobs != null && (0 until jobs.length()).all { jobs.getJSONObject(it).optString("metered") == "user_only" }, "a job is not user_only")
        return bad
    }

    @Test fun theWiringHolds() = assertEquals(emptyList<String>(), wiring(tree()))

    @Test fun eachPlantedDefectIsCaught() {
        val off = "$k/cloud/sync/CloudOfflineDownloadWorker.kt"
        val mutants = listOf(
            Triple(off, "if (!s.mayRead(0)) {", "if (false) {"),
            Triple(off, "s.input(responseBody.byteStream()).use { it.readBytes() }", "responseBody.bytes()"),
            Triple(off, "userChoseMetered = !wifiOnly)", "userChoseMetered = true)"),
            Triple(off, ".setInputData(workDataOf(KEY_WIFI_ONLY to wifiOnly))", ""),
            Triple("$k/cloud/sync/CloudSyncWorker.kt", "GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_SYNC, userChoseMetered = !wifiOnly)", "if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED"),
            Triple("$k/cloud/sync/CloudUploadWorker.kt", "GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_UPLOAD, userChoseMetered = true))   // the user's tap", "NetworkType.CONNECTED)"),
            Triple("$k/core/workers/ModelDownloadWorker.kt", "(bg?.input(connection.inputStream) ?: connection.inputStream)", "connection.inputStream"),
            Triple("$k/core/workers/MediaCopyWorker.kt", "byteStream()?.let { bg?.input(it) ?: it }", "byteStream()"),
            Triple("build.json", "{\"id\": \"cloud-upload\", \"metered\": \"user_only\"", "{\"id\": \"cloud-upload\", \"metered\": \"allowed\""),
            Triple("build.json", "{\"id\": \"media-copy\"", "{\"id\": \"media-copies\""),
        )
        val real = tree()
        for ((file, from, to) in mutants) {
            val src = real.getValue(file)
            assertTrue("mutant pattern missing in $file: $from", from in src)
            val m = real + (file to src.replaceFirst(from, to))
            assertTrue("planted defect survived: $file '$from' -> '$to'", wiring(m).isNotEmpty())
        }
    }

    @Test fun everyJobIsDeclaredUserOnly() {
        for (id in GalleryBackgroundNet.JOBS) {
            val job = BackgroundNet.job(id)
            assertNotNull("$id missing from BG_NET_JOBS", job)
            assertEquals(id, BackgroundNet.Metered.USER_ONLY, job!!.metered)
            assertEquals("$id waits for Wi-Fi unless the user chose", NetworkType.UNMETERED, GalleryBackgroundNet.network(id, userChoseMetered = false))
            assertEquals("$id runs on any network once the user chose", NetworkType.CONNECTED, GalleryBackgroundNet.network(id, userChoseMetered = true))
        }
        assertEquals("the pinned download fills the declared store", "offline-pins", BackgroundNet.job(GalleryBackgroundNet.JOB_OFFLINE_PINS)!!.store)
    }

    @Test fun theOfflineDownloadRuleIsUnchanged() {
        assertEquals(NetworkType.UNMETERED, CloudOfflineDownloadWorker.networkFor(wifiOnly = true))
        assertEquals(NetworkType.CONNECTED, CloudOfflineDownloadWorker.networkFor(wifiOnly = false))
    }

    @Test fun aRunThatTurnsMeteredStopsUnlessTheUserChoseMobileData() {
        val job = BackgroundNet.job(GalleryBackgroundNet.JOB_OFFLINE_PINS)
        val id = GalleryBackgroundNet.JOB_OFFLINE_PINS
        assertTrue(BackgroundNet.decide(job, id, BackgroundNet.Net.UNMETERED, false, 0, 0).allowed)
        assertFalse("Wi-Fi only: metered stops the run", BackgroundNet.decide(job, id, BackgroundNet.Net.METERED, false, 0, 0).allowed)
        assertTrue("the user turned Wi-Fi only off", BackgroundNet.decide(job, id, BackgroundNet.Net.METERED, true, 0, 0).allowed)
        assertFalse(BackgroundNet.decide(job, id, BackgroundNet.Net.NONE, true, 0, 0).allowed)
    }
}
