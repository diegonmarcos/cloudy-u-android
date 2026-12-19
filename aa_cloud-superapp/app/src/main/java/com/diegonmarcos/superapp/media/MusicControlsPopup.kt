@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.diegonmarcos.superapp.media
import com.diegonmarcos.superapp.R

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.apps.AppIcon
import com.diegonmarcos.superapp.ui.AppIconCache
import com.diegonmarcos.superapp.ui.KitPopup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Samsung One-UI-style now-playing controls popup, anchored under
 * the Island Media Card. Three rows:
 *   1. App icon (left, 48dp — tap → open the playing app) + title
 *      stack (title + artist).
 *   2. SeekBar progress with elapsed / total time underneath.
 *   3. Centered transport buttons — prev | play/pause | next.
 *
 * Lifecycle — show() builds + presents; dismiss() tears down all
 * callbacks + the 1-second tick handler. Re-show is idempotent;
 * an existing popup is dismissed before a new one is built so the
 * caller doesn't have to track state.
 *
 * MediaController source — we DON'T re-walk MediaSessionManager;
 * the caller (MainActivity) passes the currently-playing
 * [MediaController] from [NowPlayingMonitor.currentController].
 * That keeps notification-listener access checks in one place and
 * means the popup never has to deal with permission errors.
 *
 * If the controller dies mid-popup (the app stops publishing the
 * session), playback callbacks fall silent and the SeekBar stops
 * advancing — fine for a transient UI; the user dismisses + the
 * island also flips GONE via [NowPlayingMonitor].
 */
class MusicControlsPopup(private val ctx: Context) {

    private var closer: (() -> Unit)? = null

    fun show(
        anchor: View,
        controller: MediaController?,
        playingPackage: String?,
    ) {
        dismiss()
        // NOTE: controller/playingPackage may be NULL — nothing is playing. We STILL open the popup (user wants the tap to
        // work even when idle); it just renders an empty "Nothing playing" card with inert controls.
        closer = KitPopup.show(anchor, KitPopup.Align.CENTER) { close -> MusicControlsCard(ctx, controller, playingPackage, close) }
    }

    fun dismiss() {
        closer?.invoke()
        closer = null
    }

    companion object {
        /** Fixed popup height in dp — the compact landscape box that ends just after the transport buttons. */
        internal const val POPUP_HEIGHT_DP = 204

        /** #1635: extra height for the session switcher row, shown when more than one media session is active. */
        internal const val SWITCHER_DP = 30

        /** Extra height for the "no notification access" reason line. */
        internal const val REASON_DP = 14

        /** Shazam package — the leftmost popup button launches it. */
        internal const val SHAZAM_PKG = "com.shazam.android"

        /** Quick-launch streaming apps shown beside "Nothing playing" in the idle popup state. Order = display order. */
        internal val IDLE_LAUNCH_PKGS = listOf(
            "com.aspiro.tidal",                       // Tidal
            "com.spotify.music",                      // Spotify
            "com.google.android.apps.youtube.music",  // YT Music ("Google Music")
            "com.google.android.youtube",             // YouTube
            "com.vimeo.android.videoapp",             // Vimeo
        )

        internal fun formatTime(ms: Long): String {
            val totalSec = ms / 1000L
            val m = totalSec / 60L
            val s = totalSec % 60L
            return "%02d:%02d".format(m, s)
        }
    }
}

/** What the card shows of the session: metadata, art, play state, heart. Fed by the controller's callbacks. */
private class MusicSnapshot(c: MediaController?) {
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var art by mutableStateOf<Bitmap?>(null)
    var playing by mutableStateOf(false)

    init { refreshMetadata(c); refreshState(c) }

    fun refreshMetadata(c: MediaController?) {
        val md = c?.metadata
        title = md?.let {
            it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        }?.takeIf { it.isNotBlank() } ?: ""
        artist = md?.let {
            it.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        }?.takeIf { it.isNotBlank() } ?: ""
        // Album cover → full-bleed card BACKGROUND. Prefer ALBUM_ART, fall back to ART, then DISPLAY_ICON; none → the black card.
        art = md?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }
    }

    fun refreshState(c: MediaController?) { playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING }
}

/** The card, split from [MusicControlsPopup.show] so it can be drawn without a window. Stateful: it follows the live session
 *  and feeds the stateless [MediaCardBody]. */
@Composable
internal fun MusicControlsCard(ctx: Context, initialController: MediaController?, initialPackage: String?, close: () -> Unit) {
    // #1635: the card follows the LIVE session list (MediaHub) instead of the controller captured when the island was
    // tapped: a session that ends, restarts or is switched in the session row re-binds the card, and every control is
    // sent through MediaHub.send, which re-resolves the live controller at the moment of the tap.
    val hub by MediaHub.state.collectAsState()
    var controller by remember(initialController) { mutableStateOf(initialController) }
    LaunchedEffect(hub) {
        val live = MediaHub.current(controller)
        if (live !== controller && (live != null || hub.access == MediaHub.Access.GRANTED)) controller = live
    }
    val playingPackage = controller?.packageName ?: initialPackage
    val snap = remember(controller) { MusicSnapshot(controller) }
    val routeState = remember { mutableStateOf(Route(R.drawable.ic_route_speaker, "")) }
    // Nothing playing: the persisted last session (package, track, art, position) - art dimmed, Play resumes it.
    val last = remember(controller) { if (controller == null) LastMediaSession.load(ctx) else null }
    // Registered while the card is composed, unregistered with it - the old attach/detachController.
    DisposableEffect(controller) {
        val bound = controller
        val cb = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) { snap.refreshState(bound) }
            override fun onMetadataChanged(metadata: MediaMetadata?) { snap.refreshMetadata(bound) }
        }
        bound?.let { runCatching { it.registerCallback(cb, Handler(Looper.getMainLooper())) } }
        onDispose { bound?.let { runCatching { it.unregisterCallback(cb) } } }
    }
    var faved by remember(controller) {
        mutableStateOf(runCatching {
            controller?.metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)?.takeIf { it.isRated }?.hasHeart() == true
        }.getOrDefault(false))
    }
    var shuffle by remember(controller) { mutableStateOf(false) }
    var repeat by remember(controller) { mutableStateOf(MediaHub.Repeat.OFF) }
    var repeatReason by remember(controller) { mutableStateOf<String?>(null) }
    val like = remember(controller, snap.playing) { controller?.let { MediaHub.likeOf(it) } ?: MediaHub.Like.None }

    // The ticker: position (extrapolated while playing), duration, route, volume and the session's shuffle state, every 500 ms.
    var nowPos by remember(controller) { mutableStateOf(0L) }
    var duration by remember(controller) { mutableStateOf(0L) }
    var volume by remember(controller) { mutableStateOf("") }
    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        var tick = 0
        while (true) {
            duration = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val state = c.playbackState
            nowPos = if (state != null && state.state == PlaybackState.STATE_PLAYING) {
                val elapsed = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
                state.position + (elapsed * state.playbackSpeed).toLong()
            } else state?.position ?: 0L
            if (tick++ % 2 == 0) {
                // AudioManager / session binder reads off the composition (main) coroutine.
                val (r, v, sh) = withContext(Dispatchers.IO) { Triple(routeOf(ctx), volumeLabel(ctx, c), MediaHub.shuffleOn(ctx, c)) }
                r?.let { routeState.value = it }
                volume = v
                sh?.let { shuffle = it }
                // #2205 the player's repeat mode, read back every second: a change made in the player itself shows here
                val rp = withContext(Dispatchers.IO) { MediaHub.repeatOf(ctx, c) }
                rp?.let { repeat = it }
                repeatReason = if (MediaHub.repeatSupported(c.playbackState?.actions, rp)) null else "${c.packageName.substringAfterLast('.')} does not support repeat"

            }
            delay(500L)
        }
    }

    val iconPkg = playingPackage ?: last?.pkg
    val icon by produceState<android.graphics.drawable.Drawable?>(null, iconPkg) {
        value = iconPkg?.let { withContext(Dispatchers.IO) { AppIconCache.load(ctx, it) } }
    }
    val live = controller != null
    val ui = MediaCardUi(
        title = if (live) snap.title else (last?.title ?: "Nothing playing"),
        artist = if (live) snap.artist else last?.artist.orEmpty(),
        art = snap.art ?: last?.art, dimmed = last != null,
        iconPkg = iconPkg, appIcon = icon, live = live, playing = snap.playing,
        routeIcon = routeState.value.icon, routeLabel = routeState.value.label, volume = volume,
        positionMs = if (live) nowPos else (last?.positionMs ?: 0L), durationMs = if (live) duration else (last?.durationMs ?: 0L),
        shuffleOn = shuffle, repeat = repeat, repeatReason = repeatReason, liked = faved, likeSupported = like.supported,
        accessReason = if (!live && hub.access == MediaHub.Access.MISSING) hub.reason else null,
        sessions = if (hub.sessions.size > 1) hub.sessions else emptyList(),
        currentKey = controller?.let(MediaHub::keyOf), targetKey = hub.targetKey,
    )
    MediaCardBody(ctx, ui, MediaCardActions(
        onPrev = { MediaHub.send(ctx, MediaHub.Action.PREV, controller) },
        onPlay = {
            // Live session: play / pause it; none: one tap restarts the last Tidal / Spotify session.
            if (controller == null && last != null && MediaHub.current() == null) LastMediaSession.resume(ctx)
            else MediaHub.send(ctx, MediaHub.Action.PLAY_PAUSE, controller)
        },
        onNext = { MediaHub.send(ctx, MediaHub.Action.NEXT, controller) },
        onSeek = { ms -> controller?.let { MediaHub.send(ctx, MediaHub.Action.SEEK, it, ms) } },
        onShuffle = {
            shuffle = !shuffle
            MediaHub.send(ctx, if (shuffle) MediaHub.Action.SHUFFLE_ON else MediaHub.Action.SHUFFLE_OFF, controller)
        },
        onRepeat = {
            repeat = repeat.next()
            MediaHub.send(ctx, repeat.action(), controller)
        },
        // Favourite (heart): the session's custom like action when it has one, else its heart rating (setRating); the look toggles locally.
        onLike = {
            faved = !faved
            controller?.let { c ->
                when (val l = like) {
                    is MediaHub.Like.Custom -> runCatching { c.transportControls.sendCustomAction(l.id, null) }
                    else -> runCatching { c.transportControls.setRating(android.media.Rating.newHeartRating(faved)) }
                }
            }
        },
        onPickSession = { key ->
            MediaHub.select(key)
            MediaHub.controller(key)?.let { controller = it }
        },
    ), close)
}

internal class Route(val icon: Int, val label: String)

/** Where audio is going NOW: bluetooth (by the headset's name when known) / headphones / the phone speaker. Uses the
 *  deprecated-but-accurate "is audio going there NOW" booleans (they reflect the ACTIVE route, unlike getDevices). */
@Suppress("DEPRECATION")
private fun routeOf(ctx: Context): Route? {
    val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return null
    return when {
        am.isBluetoothA2dpOn -> {
            val name = runCatching {
                am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull {
                        it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
                    }?.productName?.toString()
            }.getOrNull()?.takeIf { it.isNotBlank() }
            Route(R.drawable.ic_route_bluetooth, name ?: "Bluetooth")
        }
        am.isWiredHeadsetOn -> Route(R.drawable.ic_route_headphones, "Headphones")
        else -> Route(R.drawable.ic_route_speaker, "Phone speaker")
    }
}

/** Session volume as a percent. Prefers the MediaController's own PlaybackInfo (accurate for LOCAL and REMOTE/cast sessions);
 *  falls back to the system STREAM_MUSIC volume when the session publishes none. */
private fun volumeLabel(ctx: Context, c: MediaController): String {
    val info = c.playbackInfo
    val pct = if (info != null && info.maxVolume > 0) {
        (info.currentVolume * 100f / info.maxVolume).toInt()
    } else {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        val max = am?.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) ?: 0
        val cur = am?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) ?: 0
        if (max > 0) cur * 100 / max else return ""
    }
    return "Vol $pct%"
}
