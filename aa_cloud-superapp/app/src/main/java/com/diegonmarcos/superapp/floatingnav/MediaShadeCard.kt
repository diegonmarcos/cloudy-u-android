package com.diegonmarcos.superapp.floatingnav

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.support.v4.media.session.MediaSessionCompat
import androidx.core.app.NotificationCompat
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.core.NotifyCardModel
import com.diegonmarcos.superapp.notificationcenter.BadgeModel

/**
 * #2164 P6 the "Cloud SA - Media" notification of a live session: every field and action of the old plain card (small icon,
 * colour, Title, Artist, sub text, large icon, ongoing + delete intent, group, public visibility, Prev / Play-Pause / Next)
 * plus Heart and Shuffle, as a MediaStyle bound to the SuperApp's own session [token] so System UI draws the One UI player card.
 */
object MediaShadeCard {
    const val SUBTEXT = "Cloud SA - Media"
    /** Actions in card order; the compact view shows prev, play / pause, next. */
    val COMPACT = intArrayOf(1, 2, 3)

    class Model(val title: String, val artist: String, val art: Bitmap?, val playing: Boolean, val liked: Boolean, val shuffle: Boolean, val ongoing: Boolean)

    fun build(ctx: Context, channel: String, m: Model, token: MediaSessionCompat.Token?, pi: (String) -> PendingIntent,
              group: (NotificationCompat.Builder) -> NotificationCompat.Builder = { it }): NotificationCompat.Builder {
        val b = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(0xFF0A0A0A.toInt())
            .setContentTitle(m.title)
            .let { NotifyCardModel.collapsedOnly(it, listOf(m.artist)) }
            .setSubText(SUBTEXT)
            .setOnlyAlertOnce(true)
            .setOngoing(m.ongoing)
            .apply { if (m.ongoing) setDeleteIntent(pi("media:repost")) }
            .let(group)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (m.art != null) b.setLargeIcon(m.art)
        BadgeModel.add(b, listOf(
            BadgeModel.Action("like", if (m.liked) R.drawable.ic_music_heart_filled else R.drawable.ic_music_heart, if (m.liked) "Unlike" else "Like", pi("media:like")),
            BadgeModel.Action("prev", android.R.drawable.ic_media_previous, "Prev", pi("media:prev")),
            BadgeModel.Action(if (m.playing) "pause" else "play",
                if (m.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (m.playing) "Pause" else "Play", pi("media:playpause")),
            BadgeModel.Action("next", android.R.drawable.ic_media_next, "Next", pi("media:next")),
            BadgeModel.Action("shuffle", R.drawable.ic_shuffle, if (m.shuffle) "Shuffle off" else "Shuffle", pi("media:shuffle")),
        ))
        val style = androidx.media.app.NotificationCompat.MediaStyle().setShowActionsInCompactView(*COMPACT)
        if (token != null) style.setMediaSession(token)
        b.setStyle(style)
        return b
    }
}
