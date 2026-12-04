package com.diegonmarcos.mediacenter.cloud.sync

import android.content.Context
import androidx.work.NetworkType
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.core.Session

/**
 * #2039 (audit #2029 B4, STEP 3) Cloud Gallery's background network jobs, declared in build.json::background_network.jobs[] and
 * baked into libs:core BackgroundNet (BuildConfig.BG_NET_JOBS). Every WorkManager network constraint of the app comes from
 * [network], and each run is a counted BackgroundNet [Session] (Configs > Cache & Data > Data use).
 *
 * All five jobs are `user_only`: on a metered network only when the user chose it, which in Gallery means one of
 *  - the account's / page's own switch is off ("Wi-Fi only" / "Cache on Wi-Fi only" / "Use cellular data"), or
 *  - the user tapped the action itself (Back up now, a model download, a copy or move).
 * Otherwise the job waits for unmetered Wi-Fi, and a running session stops when the network turns metered (the download resumes
 * on Wi-Fi). The per-account switches stay what they were (defaults: Wi-Fi only); the declaration is now the rule they feed.
 * Tests: GalleryBackgroundNet2039Test, test-gallery-bgnet-2039.sh (with planted defects).
 */
object GalleryBackgroundNet {
    const val JOB_OFFLINE_PINS = "offline-pins"
    const val JOB_CLOUD_SYNC = "cloud-sync"
    const val JOB_CLOUD_UPLOAD = "cloud-upload"
    const val JOB_MODEL_DOWNLOAD = "model-download"
    const val JOB_MEDIA_COPY = "media-copy"

    /** Every job id of the app, in declaration order (the test holds it equal to build.json). */
    val JOBS: List<String> = listOf(JOB_OFFLINE_PINS, JOB_CLOUD_SYNC, JOB_CLOUD_UPLOAD, JOB_MODEL_DOWNLOAD, JOB_MEDIA_COPY)

    /** The WorkManager constraint of [jobId]: [userChoseMetered] = the user's switch allows mobile data, or the user started it. */
    fun network(jobId: String, userChoseMetered: Boolean): NetworkType =
        NetworkType.valueOf(BackgroundNet.workNetworkType(jobId, userChoseMetered))

    /** Runs [block] as one counted run of [jobId] (a ledger row on close, with the failure if it threw). */
    suspend fun <T> counted(ctx: Context, jobId: String, userChoseMetered: Boolean, block: suspend (Session) -> T): T {
        val s = BackgroundNet.open(ctx, jobId, userChoseMetered)
        var err: Throwable? = null
        try {
            return block(s)
        } catch (t: Throwable) {
            err = t
            throw t
        } finally {
            runCatching { s.close(err) }
        }
    }
}
