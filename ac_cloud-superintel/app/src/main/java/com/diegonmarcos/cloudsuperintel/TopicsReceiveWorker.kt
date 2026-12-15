package com.diegonmarcos.cloudsuperintel

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import com.diegonmarcos.superapp.core.BackgroundNet
import java.util.concurrent.TimeUnit

/**
 * #2103 P2 BACKGROUND RECEIVE (the FALLBACK since the push wake over the fleet's own ntfy, TopicsWakeService, runs it at once on a wake; no
 * Firebase) of the C3 Bot feed with the app
 * closed: every [PERIOD_MIN] minutes (WorkManager's floor) one long-poll read of [WAIT_S] seconds from the durable cursor; every item new to
 * this device and not mine is notified (grouped, one per chat, the tap opens that chat). While the Topics screen is open its own live
 * long-poll runs, so this run does nothing. BackgroundNet job [JOB] (build.json::background_network.jobs: KB per run, any network,
 * at most [BackgroundNet.maxAttempts] attempts), counted in Configs > Cache & Data > Data use.
 */
class TopicsReceiveWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = BackgroundNet.session(applicationContext, JOB, userInitiated = false) { s ->
        if (!s.admit.allowed || TopicsForeground.on) return@session Result.success()
        val app = applicationContext
        val decl = TopicsDecl.baked
        // #2103 a push wake (TopicsWakeService) asks for no wait: the wake says something new is there
        val waitS = inputData.getInt(K_WAIT_S, WAIT_S).coerceIn(0, WAIT_S)
        val ok = runCatching { val feed = FeedBackend.create(app, decl); receive(feed, TopicsNotifier(app, linkOf(feed)), waitS) }.isSuccess
        retryOrStop(ok, runAttemptCount, BackgroundNet.maxAttempts(JOB, 3))
    }

    companion object {
        const val NAME = "cloud-superintel-topics-receive"
        /** BackgroundNet job id, declared in build.json::background_network.jobs. */
        const val JOB = "topics-receive"
        const val PERIOD_MIN = 15L
        const val WAIT_S = 20
        /** #2103 input key: the long-poll wait of this run (a push wake passes 0). */
        const val K_WAIT_S = "wait_s"

        /** Pure over its parts: one pull, one notification per new item (the newest of a chat replaces the older one); returns how many. */
        fun receive(feed: FeedBackend, notify: (title: String, sender: String, text: String, channelId: String) -> Unit, waitS: Int): Int =
            receiveWith(feed, { t, s, x, c, _ -> notify(t, s, x, c) }, waitS)

        /** As [receive], the notification also told the id of the post (the reply action of the notification answers THAT post). */
        fun receiveWith(feed: FeedBackend, notify: (title: String, sender: String, text: String, channelId: String, postId: String) -> Unit, waitS: Int): Int {
            val fresh = feed.pull(waitS)
            for (p in fresh) notify(feed.titleOf(p.channelId), feed.usernames(setOf(p.userId))[p.userId] ?: p.userId, p.message.ifEmpty { p.files.firstOrNull()?.name.orEmpty() }, p.channelId, p.id)
            return fresh.size
        }

        fun receive(feed: FeedBackend, notifier: TopicsNotifier, waitS: Int): Int = receiveWith(feed, notifier::post, waitS)

        /** The `page:` link of a feed chat ([TopicsLinks]): the direct chat, its topic, or the conversation's own id. */
        fun linkOf(feed: FeedBackend): (String) -> String = { c -> TopicsLinks.of(c, FeedBackend.DM_ID, feed::topicKey, feed.groupKey()) }

        /** Pure: success on success; retry while [attempt] (0-based) + 1 is under [max]; then failure until the next period. */
        fun retryOrStop(ok: Boolean, attempt: Int, max: Int): androidx.work.ListenableWorker.Result = when {
            ok -> androidx.work.ListenableWorker.Result.success()
            attempt + 1 < max -> androidx.work.ListenableWorker.Result.retry()
            else -> androidx.work.ListenableWorker.Result.failure()
        }

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<TopicsReceiveWorker>(PERIOD_MIN, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.valueOf(BackgroundNet.workNetworkType(JOB))).build())
                .build()
            WorkManager.getInstance(ctx.applicationContext).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
