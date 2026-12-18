package com.diegonmarcos.superapp.media

import android.content.Context
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.diegonmarcos.superapp.R

/**
 * #2164 P6 the SuperApp's OWN media session, the one the "Cloud SA - Media" notification is bound to so System UI draws it
 * natively as the player card (blurred art, output device, seek bar, transport). It mirrors the active source controller
 * (MediaHub / MediaProxy.activeController): metadata with art and duration, playback state with position, and heart /
 * shuffle as custom actions. Transport, seek, rating and the custom actions are forwarded to the source through
 * [MediaHub.send]. Binding the source token directly would merge our entry into the player's own card, hence a mirror.
 */
class MediaSessionMirror(private val ctx: Context, private val source: () -> MediaController?, private val onChange: () -> Unit = {},
                          private val send: (MediaHub.Action, MediaController?, Long) -> Unit = { a, c, ms -> MediaHub.send(ctx, a, c, ms) }) {

    private val main = Handler(Looper.getMainLooper())
    @Volatile var liked = false; private set
    @Volatile var shuffle = false; private set
    @Volatile private var likeKind: MediaHub.Like = MediaHub.Like.None

    /** Everything that reaches the session (card buttons, headset keys, Bluetooth) is forwarded to the source through [send] (MediaHub.send). */
    internal val callback = object : MediaSession.Callback() {
            override fun onPlay() { send(MediaHub.Action.PLAY, source(), 0L) }
            override fun onPause() { send(MediaHub.Action.PAUSE, source(), 0L) }
            override fun onSkipToNext() { send(MediaHub.Action.NEXT, source(), 0L) }
            override fun onSkipToPrevious() { send(MediaHub.Action.PREV, source(), 0L) }
            override fun onSeekTo(pos: Long) { send(MediaHub.Action.SEEK, source(), pos); onChange() }
            override fun onSetRating(rating: Rating) { setLiked(rating.hasHeart() || rating.isThumbUp) }
            override fun onCustomAction(action: String, extras: Bundle?) {
                when (action) { ACTION_LIKE -> toggleLike(); ACTION_SHUFFLE -> toggleShuffle() }
            }
    }

    val session: MediaSession = MediaSession(ctx, "Cloud SA - Media").apply {
        setRatingType(Rating.RATING_HEART)
        setCallback(callback)
    }

    /** Heart: the source's custom like action when it has one, else its heart rating; the look toggles locally. */
    fun toggleLike() = setLiked(!liked)

    private fun setLiked(on: Boolean) {
        liked = on
        val c = source()
        if (c != null) runCatching {
            when (val l = likeKind) {
                is MediaHub.Like.Custom -> c.transportControls.sendCustomAction(l.id, null)
                else -> c.transportControls.setRating(Rating.newHeartRating(on))
            }
        }
        onChange()
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        send(if (shuffle) MediaHub.Action.SHUFFLE_ON else MediaHub.Action.SHUFFLE_OFF, source(), 0L)
        onChange()
    }

    /** Mirror [c] into the session (null: inactive). Cheap, main thread; the shuffle read (binder) runs off it. */
    fun sync(c: MediaController?) {
        if (c == null) { runCatching { session.isActive = false }; return }
        likeKind = MediaHub.likeOf(c)
        val md = c.metadata
        val src = md?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
        if (src != null && src.isRated) liked = src.hasHeart() || src.isThumbUp
        runCatching {
            session.setMetadata(buildMetadata(md, if (md?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()) "Now playing" else null, liked))
            session.setPlaybackState(buildState(c.playbackState, shuffle, liked, likeKind.supported))
            session.isActive = true
        }
        Thread {
            val sh = MediaHub.shuffleOn(ctx, c)
            if (sh != null && sh != shuffle) { shuffle = sh; main.post { runCatching { session.setPlaybackState(buildState(c.playbackState, shuffle, liked, likeKind.supported)) }; onChange() } }
        }.start()
    }

    fun release() { runCatching { session.isActive = false; session.release() } }

    companion object {
        const val ACTION_LIKE = "cloud.sa.media.like"
        const val ACTION_SHUFFLE = "cloud.sa.media.shuffle"

        private const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SET_RATING

        /** Pure: the source's metadata copied whole (title, artist, album, art, duration), a missing title replaced by [fallbackTitle]. */
        fun buildMetadata(src: MediaMetadata?, fallbackTitle: String?, liked: Boolean): MediaMetadata {
            val b = if (src != null) MediaMetadata.Builder(src) else MediaMetadata.Builder()
            if (fallbackTitle != null) b.putString(MediaMetadata.METADATA_KEY_TITLE, fallbackTitle)
            if (src?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) == null) src?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?.let { b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            b.putRating(MediaMetadata.METADATA_KEY_USER_RATING, Rating.newHeartRating(liked))
            return b.build()
        }

        /** Pure: the source's state, position and speed with seek / skip / rating actions and the heart + shuffle custom actions. */
        fun buildState(src: PlaybackState?, shuffle: Boolean, liked: Boolean, likeSupported: Boolean): PlaybackState {
            val b = PlaybackState.Builder()
                .setActions(ACTIONS)
                .setState(src?.state?.takeIf { it != PlaybackState.STATE_NONE } ?: PlaybackState.STATE_PAUSED,
                    src?.position ?: 0L, src?.playbackSpeed ?: 1f, src?.lastPositionUpdateTime?.takeIf { it > 0 } ?: android.os.SystemClock.elapsedRealtime())
            b.addCustomAction(PlaybackState.CustomAction.Builder(ACTION_LIKE, if (liked) "Unlike" else "Like",
                if (liked) R.drawable.ic_music_heart_filled else R.drawable.ic_music_heart).build())
            b.addCustomAction(PlaybackState.CustomAction.Builder(ACTION_SHUFFLE, if (shuffle) "Shuffle off" else "Shuffle", R.drawable.ic_shuffle).build())
            return b.build()
        }
    }
}
