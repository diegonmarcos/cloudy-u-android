package com.diegonmarcos.cloudsuperintel

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import java.io.File

/** #2092 The offline copy of the Topics data: one JSON file in the app's private storage. #2103 P3 the outbox uses the same writer under [name]. */
class TopicsFileCache(ctx: Context, name: String = "si-topics-cache.json") : TopicsCache {
    private val f = File(ctx.filesDir, name)
    override fun read(): String? = runCatching { if (f.exists()) f.readText() else null }.getOrNull()
    override fun write(json: String) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
    }
}

/**
 * #2092 NOTIFICATIONS of a new message that is not on screen. Posts only while the app is not in the foreground and the notification
 * permission is granted (libs:perms row `notifications`, granted on Configs > Perms; nothing is asked here). One notification per chat,
 * replaced by its newest message. #2103 P2 a tap opens THAT chat ([link], the fleet's `page:` row link Topics already opens), and the
 * chats' notifications are grouped under one summary.
 */
class TopicsNotifier(private val ctx: Context, private val linkOf: (String) -> String = { "" }) {
    fun post(title: String, sender: String, text: String, channelId: String, postId: String = "") {
        if (TopicsForeground.on) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.topics_title), NotificationManager.IMPORTANCE_DEFAULT))
        val link = runCatching { linkOf(channelId) }.getOrDefault("")
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (link.isNotEmpty()) putExtra(com.diegonmarcos.superapp.devtools.PageLink.EXTRA, link)
        }
        val pi = open?.let { PendingIntent.getActivity(ctx, channelId.hashCode(), it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val n = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(ctx.applicationInfo.icon).setContentTitle(title.ifEmpty { sender })
            .setContentText(if (title.isEmpty()) text else "$sender: $text").setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).setContentIntent(pi).setGroup(GROUP)
        // #2103 P2 two actions on the notification: Reply (inline text, sent to THAT chat as a reply to the post) and Mark as read
        n.addAction(TopicsNotifyActions.replyAction(ctx, channelId, postId)).addAction(TopicsNotifyActions.markReadAction(ctx, channelId))
        nm.notify(channelId.hashCode(), n.build())
        val summary = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(ctx.applicationInfo.icon).setContentTitle(ctx.getString(R.string.topics_title))
            .setGroup(GROUP).setGroupSummary(true).setAutoCancel(true).build()
        nm.notify(SUMMARY_ID, summary)
    }

    companion object {
        const val CHANNEL = "si_topics"
        const val GROUP = "si_topics_chats"
        const val SUMMARY_ID = 0x51_70_1C
    }
}

/**
 * #2103 P2 the `page:` link a notification of [channelId] opens (SiOpen's row link contract, the same the SuperApp's Inboxes board sends):
 * the C3 Bot direct chat, a C3 Bot topic (its group and topic keys), or any other Cloud Chat conversation by its channel id. Pure.
 */
object TopicsLinks {
    fun of(channelId: String, feedDmId: String, feedTopicKey: (String) -> String?, feedGroup: String): String {
        val l = com.diegonmarcos.superapp.devtools.PageLink
        if (channelId == feedDmId) return l.build(SiOpen.DM)
        val t = feedTopicKey(channelId)
        if (t != null && feedGroup.isNotEmpty()) return l.build(SiOpen.TOPIC, feedGroup, t)
        return l.build(SiOpen.CHAT, channelId)
    }
}

/** #2092 true while the app is on screen (the host sets it from the lifecycle): a message that arrives then is drawn, not notified. */
object TopicsForeground { @Volatile var on = false }

/** #2092 Files: the name and bytes of a picked document, and saving a downloaded attachment to the phone's Downloads. */
object TopicsFiles {
    /** The largest file sent to a Cloud Chat conversation. */
    const val MAX_SEND = 20 * 1024 * 1024
    const val OUTBOX_FILE = "si-topics-outbox.json"

    /**
     * #2103 P5 ONE size limit per destination, the same as its server's: a C3 Bot chat takes what the feed stores
     * (build.json::topics.feed.max_file_bytes, the relay's MAX_FILE and c3-public-api's MAX_FILE_BYTES: 5 MB); any other chat [MAX_SEND].
     */
    fun maxFor(channelId: String, decl: TopicsDecl): Int =
        if (channelId.startsWith(FeedBackend.FEED_PREFIX) && decl.feedMaxFileBytes > 0) decl.feedMaxFileBytes else MAX_SEND

    sealed interface Picked {
        data class Ok(val name: String, val bytes: ByteArray) : Picked
        data class TooBig(val name: String, val size: Long, val max: Int) : Picked
        data object Unreadable : Picked
    }

    /** The display name and bytes of [uri], or why not: over [max] (the size is checked before the bytes are read when the provider says it). */
    fun pick(ctx: Context, uri: Uri, max: Int): Picked = runCatching {
        var name = "file"; var size = -1L
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) { name = c.getString(0) ?: "file"; if (!c.isNull(1)) size = c.getLong(1) }
        }
        if (size > max) return Picked.TooBig(name, size, max)
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return Picked.Unreadable
        if (bytes.size > max) Picked.TooBig(name, bytes.size.toLong(), max) else Picked.Ok(name, bytes)
    }.getOrDefault(Picked.Unreadable)

    /** The display name and bytes of [uri]; null when it cannot be read or is over [MAX_SEND]. */
    fun read(ctx: Context, uri: Uri): Pair<String, ByteArray>? = (pick(ctx, uri, MAX_SEND) as? Picked.Ok)?.let { it.name to it.bytes }

    /** Saves [bytes] as [name] in Downloads and returns where it is (a content Uri) to open; null on failure. */
    fun save(ctx: Context, name: String, mime: String, bytes: ByteArray): Uri? = runCatching {
        val safe = name.replace(Regex("[^\\w.\\- ]+"), "_").ifEmpty { "file" }
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, safe); put(MediaStore.Downloads.MIME_TYPE, mime.ifEmpty { "application/octet-stream" }) }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return null
            uri
        } else {
            val dir = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: return null
            Uri.fromFile(File(dir, safe).also { it.writeBytes(bytes) })
        }
    }.getOrNull()

    fun open(ctx: Context, uri: Uri, mime: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime.ifEmpty { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/**
 * #2103 P1c the "the network changed" signal of the Topics screen: a source that is down is retried at once when the default network's
 * transports change (Wi-Fi, mobile, the mesh VPN up or down) or it comes back after a loss. The first report (the network that is there
 * when the screen opens) is not a change. Same comparison as libs:fleet-endpoints-android NetworkChangeWatch, whose single process
 * callback belongs to the fleet transport.
 */
object TopicsNetwork {
    fun watch(ctx: Context, onChange: () -> Unit): AutoCloseable {
        val cm = ctx.applicationContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return AutoCloseable { }
        var last: String? = null
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onLost(network: android.net.Network) { last = ""; onChange() }
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                val now = com.diegonmarcos.superapp.fleetendpoints.android.NetworkChangeWatch.signature(caps)
                val was = last; last = now
                if (was != null && was != now) onChange()
            }
        }
        return if (runCatching { cm.registerDefaultNetworkCallback(cb) }.isSuccess) AutoCloseable { runCatching { cm.unregisterNetworkCallback(cb) } } else AutoCloseable { }
    }
}
