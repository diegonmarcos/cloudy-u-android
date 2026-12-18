package com.diegonmarcos.superapp.floatingnav

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.support.v4.media.session.MediaSessionCompat
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.media.MediaSessionMirror
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2164 P6 the "Cloud SA - Media" notification is a MediaStyle bound to the SuperApp's own session so System UI draws the
 * One UI player card.
 *
 *   S1 MediaStyle template, a session token (the mirror's), the five actions heart / prev / play-pause / next / shuffle
 *   S2 parity with the old plain card: channel, small icon, colour, Title, Artist, sub text, large icon, ongoing + delete
 *      intent, public visibility, Prev / Play-Pause / Next kept with the same labels and targets
 *   S3 the mirror session carries metadata with art and duration and a playback state with position, speed, seek and the
 *      heart / shuffle custom actions
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaShadeCardTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val mirrors = mutableListOf<MediaSessionMirror>()
    @After fun tearDown() = mirrors.forEach { it.release() }

    private fun pi(t: String) = PendingIntent.getBroadcast(ctx, t.hashCode(), Intent(t), PendingIntent.FLAG_IMMUTABLE)
    private fun mirror() = MediaSessionMirror(ctx, { null }).also { mirrors += it }
    private fun token(m: MediaSessionMirror) = MediaSessionCompat.Token.fromToken(m.session.sessionToken)
    private val art = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)

    private fun card(playing: Boolean = true, ongoing: Boolean = true, tok: MediaSessionCompat.Token? = token(mirror())): Notification =
        MediaShadeCard.build(ctx, "floating_nav_media", MediaShadeCard.Model("Song", "Band", art, playing, false, false, ongoing), tok, ::pi).build()

    @Test fun s1_media_style_token_and_five_actions() {
        val n = card()
        assertEquals("android.app.Notification\$MediaStyle", n.extras.getString(Notification.EXTRA_TEMPLATE))
        assertNotNull(n.extras.get(Notification.EXTRA_MEDIA_SESSION))
        assertEquals(listOf("Like", "Prev", "Pause", "Next", "Shuffle"), n.actions.map { it.title.toString() })
        assertEquals(intArrayOf(1, 2, 3).toList(), n.extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS)!!.toList())
    }

    @Test fun s2_parity_with_the_old_plain_card() {
        val n = card(playing = false)
        assertEquals("floating_nav_media", n.channelId)
        assertEquals(R.drawable.ic_stat_notify, n.smallIcon.resId)
        assertEquals(0xFF0A0A0A.toInt(), n.color)
        assertEquals("Song", n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Band", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("Cloud SA - Media", n.extras.getString(Notification.EXTRA_SUB_TEXT))
        assertNotNull(n.getLargeIcon())
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertNotNull(n.deleteIntent)
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        // the three old actions keep label and order; paused shows Play
        assertEquals(listOf("Prev", "Play", "Next"), n.actions.map { it.title.toString() }.filter { it in setOf("Prev", "Play", "Next") })
        // not ongoing (not persistent, not playing): no delete intent, swipeable, as before
        val idle = card(playing = false, ongoing = false)
        assertNull(idle.deleteIntent)
        assertEquals(0, idle.flags and Notification.FLAG_ONGOING_EVENT)
    }

    @Test fun s3_session_has_metadata_with_art_and_duration_and_state_with_position() {
        val src = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Song").putString(MediaMetadata.METADATA_KEY_ARTIST, "Band")
            .putBitmap(MediaMetadata.METADATA_KEY_ART, art).putLong(MediaMetadata.METADATA_KEY_DURATION, 180_000L).build()
        val md = MediaSessionMirror.buildMetadata(src, null, true)
        assertEquals("Song", md.getString(MediaMetadata.METADATA_KEY_TITLE))
        assertNotNull(md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)) // art promoted so the card blurs it as the background
        assertEquals(180_000L, md.getLong(MediaMetadata.METADATA_KEY_DURATION))
        assertEquals("Now playing", MediaSessionMirror.buildMetadata(null, "Now playing", false).getString(MediaMetadata.METADATA_KEY_TITLE))

        val srcState = PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 42_000L, 1f, 1000L).build()
        val st = MediaSessionMirror.buildState(srcState, true, true, true)
        assertEquals(PlaybackState.STATE_PLAYING, st.state)
        assertEquals(42_000L, st.position)
        assertEquals(1f, st.playbackSpeed, 0f)
        assertTrue(st.actions and PlaybackState.ACTION_SEEK_TO != 0L)
        assertEquals(listOf(MediaSessionMirror.ACTION_LIKE, MediaSessionMirror.ACTION_SHUFFLE), st.customActions.map { it.action })
    }

    @Test fun s4_state_carries_update_time_and_transport_actions() {
        val st = MediaSessionMirror.buildState(PlaybackState.Builder().setState(PlaybackState.STATE_PAUSED, 5_000L, 1.5f, 777L).build(), false, false, false)
        assertEquals(777L, st.lastPositionUpdateTime)
        assertEquals(1.5f, st.playbackSpeed, 0f)
        for (a in longArrayOf(PlaybackState.ACTION_PLAY, PlaybackState.ACTION_PAUSE, PlaybackState.ACTION_PLAY_PAUSE,
            PlaybackState.ACTION_SKIP_TO_NEXT, PlaybackState.ACTION_SKIP_TO_PREVIOUS, PlaybackState.ACTION_SEEK_TO)) assertTrue(st.actions and a != 0L)
    }

    @Test fun s5_session_is_active_while_a_source_plays_and_inactive_when_it_ends() {
        val srcSession = android.media.session.MediaSession(ctx, "src").also { it.isActive = true }
        try {
            val src = android.media.session.MediaController(ctx, srcSession.sessionToken)
            val m = mirror()
            m.sync(src)
            assertTrue(m.session.isActive)
            m.sync(null) // the source ended: the mirror goes inactive and MediaProxy posts the idle badge
            assertTrue(!m.session.isActive)
        } finally { srcSession.release() }
    }

    @Test fun s6_headset_and_card_buttons_are_forwarded_through_media_hub() {
        val got = mutableListOf<Pair<com.diegonmarcos.superapp.media.MediaHub.Action, Long>>()
        val m = MediaSessionMirror(ctx, { null }, {}, { a, _, ms -> got += a to ms }).also { mirrors += it }
        m.callback.onPlay(); m.callback.onPause(); m.callback.onSkipToNext(); m.callback.onSkipToPrevious(); m.callback.onSeekTo(9_000L)
        m.callback.onCustomAction(MediaSessionMirror.ACTION_SHUFFLE, null)
        val A = com.diegonmarcos.superapp.media.MediaHub.Action
        assertEquals(listOf(A.PLAY to 0L, A.PAUSE to 0L, A.NEXT to 0L, A.PREV to 0L, A.SEEK to 9_000L, A.SHUFFLE_ON to 0L), got)
    }
}
