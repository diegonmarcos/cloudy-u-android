package com.diegonmarcos.cloudbrowser

import com.diegonmarcos.cloudbrowser.offline.BrowserSiteMirrorNet
import com.diegonmarcos.cloudlib.web.Fetched
import com.diegonmarcos.cloudlib.web.Fetcher
import com.diegonmarcos.cloudlib.web.SiteMirrorBackgroundNet
import com.diegonmarcos.cloudlib.web.SiteMirrorStore
import com.diegonmarcos.superapp.browser.download.DlResumeJob
import com.diegonmarcos.superapp.core.BackgroundNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * #2039 Cloud Browser's background network sites go through libs:core BackgroundNet: the unattended download resume
 * (libs:browser DlResumeJob, dl-resume), the pinned site's recorder (web-core PinRecorder, pin-record, never on metered) and the
 * whole-site download (site-mirror, user_only). web-core reaches BackgroundNet through the seam Cloud Browser installs.
 */
@RunWith(RobolectricTestRunner::class)
class BrowserBackgroundNet2039Test {
    @Test fun theThreeJobsAreDeclaredWithTheirRules() {
        val expect = mapOf(DlResumeJob.JOB_DL_RESUME to BackgroundNet.Metered.ALLOWED, SiteMirrorStore.JOB_PIN_RECORD to BackgroundNet.Metered.NEVER,
            SiteMirrorStore.JOB_SITE_MIRROR to BackgroundNet.Metered.USER_ONLY)
        for ((id, rule) in expect) {
            val job = BackgroundNet.job(id)
            assertNotNull("$id missing from BG_NET_JOBS", job)
            assertEquals(id, rule, job!!.metered)
        }
        assertFalse("the resume job is not held to Wi-Fi by its declaration (the policy decides)", BackgroundNet.unmeteredOnly(DlResumeJob.JOB_DL_RESUME))
        assertTrue("the recorder never runs on metered", BackgroundNet.unmeteredOnly(SiteMirrorStore.JOB_PIN_RECORD, userInitiated = true))
    }

    @Test fun countedFetchesReachTheSeamUnderTheirJob() {
        val ctx = RuntimeEnvironment.getApplication()
        val seen = mutableListOf<Pair<String, Long>>()
        val before = SiteMirrorStore.backgroundNet
        SiteMirrorStore.backgroundNet = object : SiteMirrorBackgroundNet {
            override fun admit(ctx: android.content.Context, jobId: String, userInitiated: Boolean) = true
            override fun count(ctx: android.content.Context, jobId: String, bytes: Long) { seen += jobId to bytes }
        }
        try {
            val f = Fetcher { _, _ -> Fetched(200, "text/html", emptyMap(), ByteArray(1234)) }
            SiteMirrorStore.counted(ctx, SiteMirrorStore.JOB_SITE_MIRROR, f).fetch("https://a.example/", null)
            SiteMirrorStore.counted(ctx, SiteMirrorStore.JOB_SITE_MIRROR, Fetcher { _, _ -> null }).fetch("https://a.example/x", null)
            assertEquals(listOf(SiteMirrorStore.JOB_SITE_MIRROR to 1234L), seen)
        } finally { SiteMirrorStore.backgroundNet = before }
    }

    @Test fun theInstalledSeamAsksBackgroundNet() {
        val ctx = RuntimeEnvironment.getApplication()
        BackgroundNet.networkForTest = { BackgroundNet.Net.METERED }
        try {
            assertFalse("metered: the recorder is refused", BrowserSiteMirrorNet.admit(ctx, SiteMirrorStore.JOB_PIN_RECORD, false))
            assertTrue("metered: a tap on Download site runs", BrowserSiteMirrorNet.admit(ctx, SiteMirrorStore.JOB_SITE_MIRROR, true))
        } finally { BackgroundNet.networkForTest = null }
        BackgroundNet.networkForTest = { BackgroundNet.Net.UNMETERED }
        try { assertTrue(BrowserSiteMirrorNet.admit(ctx, SiteMirrorStore.JOB_PIN_RECORD, false)) } finally { BackgroundNet.networkForTest = null }
    }

    // ── wiring over the sources, proven by planted defects ──
    private val repo: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "ab_cloud-libs-shared").isDirectory }
    private val files = listOf(
        "ab_cloud-libs-shared/libs/web-core/src/main/java/com/diegonmarcos/cloudlib/web/SiteMirrorAndroid.kt",
        "ab_cloud-libs-shared/libs/browser/src/main/java/com/diegonmarcos/superapp/browser/download/DlResumeJob.kt",
        "ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/offline/SiteOffline.kt",
    )

    private fun wiring(t: Map<String, String>): List<String> {
        val bad = mutableListOf<String>()
        fun need(c: Boolean, w: String) { if (!c) bad += w }
        val m = t.getValue(files[0]); val r = t.getValue(files[1]); val s = t.getValue(files[2])
        need("if (bg?.admit(app, SiteMirrorStore.JOB_PIN_RECORD, false) == false) {" in m, "the recorder fetches without asking")
        need("bg?.count(app, SiteMirrorStore.JOB_PIN_RECORD, it.body.size.toLong())" in m, "the recorder's bytes are not counted")
        need("SiteMirrorEngine.crawl(cache, start, limits, SiteMirrorStore.counted(ctx, SiteMirrorStore.JOB_SITE_MIRROR)" in m, "the site download is not counted")
        need("SiteMirrorEngine.refresh(cache, host, SiteMirrorStore.counted(ctx, SiteMirrorStore.JOB_SITE_MIRROR)" in m, "Refresh is not counted")
        need("JobInfo.NETWORK_TYPE_UNMETERED else BackgroundNet.jobInfoNetwork(JOB_DL_RESUME))" in r && "NETWORK_TYPE_ANY" !in r, "the resume job's network is not BackgroundNet's")
        need("SiteMirrorStore.backgroundNet = BrowserSiteMirrorNet" in s, "the seam is not installed")
        need("BackgroundNet.admit(ctx, jobId, userInitiated).allowed" in s, "the seam does not ask BackgroundNet")
        return bad
    }

    @Test fun theWiringHoldsAndThePlantedDefectsAreCaught() {
        val real = files.associateWith { File(repo, it).readText() }
        assertEquals(emptyList<String>(), wiring(real))
        val mutants = listOf(
            files[0] to ("if (bg?.admit(app, SiteMirrorStore.JOB_PIN_RECORD, false) == false) {" to "if (false) {"),
            files[0] to ("bg?.count(app, SiteMirrorStore.JOB_PIN_RECORD, it.body.size.toLong())" to "Unit"),
            files[0] to ("SiteMirrorStore.counted(ctx, SiteMirrorStore.JOB_SITE_MIRROR), { cancelled }, ::progress)\n" to "SiteMirrorStore.http, { cancelled }, ::progress)\n"),
            files[0] to ("refresh(cache, host, SiteMirrorStore.counted(ctx, SiteMirrorStore.JOB_SITE_MIRROR)" to "refresh(cache, host, SiteMirrorStore.http"),
            files[1] to ("BackgroundNet.jobInfoNetwork(JOB_DL_RESUME))" to "JobInfo.NETWORK_TYPE_ANY)"),
            files[2] to ("SiteMirrorStore.backgroundNet = BrowserSiteMirrorNet" to "Unit"),
            files[2] to ("BackgroundNet.admit(ctx, jobId, userInitiated).allowed" to "true"),
        )
        for ((f, ab) in mutants) {
            val (a, b) = ab
            assertTrue("mutant anchor missing in $f: $a", a in real.getValue(f))
            assertTrue("planted defect survived in $f: $a", wiring(real + (f to real.getValue(f).replaceFirst(a, b))).isNotEmpty())
        }
    }
}
