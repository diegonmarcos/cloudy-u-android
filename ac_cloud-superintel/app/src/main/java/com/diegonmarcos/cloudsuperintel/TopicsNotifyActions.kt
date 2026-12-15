package com.diegonmarcos.cloudsuperintel

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput

/**
 * #2103 P2 the two actions of a chat notification: REPLY (inline text, sent to that chat as an answer to the notified post) and MARK AS READ
 * (the chat's read mark moves, here and on the server). [perform] is pure over the backend (tests drive it with the feed on a fake relay); the
 * receiver only builds the real feed, runs it off the main thread and updates the notification. Nothing is sent without text, and a failed
 * send leaves the notification in place with its actions so the answer can be typed again.
 */
class TopicsNotifyActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val channelId = intent.getStringExtra(EXTRA_CHANNEL).orEmpty()
        val action = intent.action.orEmpty()
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString().orEmpty()
        val replyTo = intent.getStringExtra(EXTRA_POST).orEmpty()
        val app = context.applicationContext
        val p = goAsync()
        Thread({
            try {
                val feed = FeedBackend.create(app, TopicsDecl.baked)
                val done = perform(feed, action, channelId, text, replyTo)
                val nm = app.getSystemService(NotificationManager::class.java)
                // sent or marked: the notification goes (a sent reply is the answer); a failure keeps it so the user can try again
                if (done) nm?.cancel(channelId.hashCode())
            } finally { p.finish() }
        }, "si-notify-action").start()
    }

    companion object {
        const val ACTION_REPLY = "com.diegonmarcos.cloudsuperintel.TOPICS_REPLY"
        const val ACTION_MARK_READ = "com.diegonmarcos.cloudsuperintel.TOPICS_MARK_READ"
        const val EXTRA_CHANNEL = "channel"
        const val EXTRA_POST = "post"
        const val KEY_TEXT = "reply_text"

        /** Pure: runs [action] on [backend]; true when it took effect (a reply with no text, an unknown action or an empty chat is false). */
        fun perform(backend: ChatBackend, action: String, channelId: String, text: String, replyTo: String): Boolean {
            if (channelId.isEmpty()) return false
            return when (action) {
                ACTION_REPLY -> if (text.isBlank()) false else runCatching { backend.send(channelId, text.trim(), replyTo) }.isSuccess
                ACTION_MARK_READ -> runCatching { backend.markRead(channelId) }.isSuccess
                else -> false
            }
        }

        private fun intent(ctx: Context, action: String, channelId: String, postId: String) =
            Intent(ctx, TopicsNotifyActions::class.java).setAction(action).putExtra(EXTRA_CHANNEL, channelId).putExtra(EXTRA_POST, postId)

        fun replyAction(ctx: Context, channelId: String, postId: String): NotificationCompat.Action {
            val label = ctx.getString(R.string.topics_reply)
            val ri = RemoteInput.Builder(KEY_TEXT).setLabel(label).build()
            // mutable: the system fills the typed text into the intent
            val pi = PendingIntent.getBroadcast(ctx, channelId.hashCode() xor 1, intent(ctx, ACTION_REPLY, channelId, postId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            return NotificationCompat.Action.Builder(0, label, pi).addRemoteInput(ri).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).build()
        }

        fun markReadAction(ctx: Context, channelId: String): NotificationCompat.Action {
            val label = ctx.getString(R.string.topics_mark_read)
            val pi = PendingIntent.getBroadcast(ctx, channelId.hashCode() xor 2, intent(ctx, ACTION_MARK_READ, channelId, ""), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat.Action.Builder(0, label, pi).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).build()
        }
    }
}
