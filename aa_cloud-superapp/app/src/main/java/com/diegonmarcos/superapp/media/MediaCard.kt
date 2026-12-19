package com.diegonmarcos.superapp.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.apps.AppIcon
import com.diegonmarcos.superapp.ui.AppIconCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/** The pure maths of the wavy seek bar: the played part is a sine of [AMPLITUDE_DP] / [WAVELENGTH_DP], flat when paused. */
internal object WavyBar {
    const val AMPLITUDE_DP = 3f
    const val WAVELENGTH_DP = 20f

    /** Played fraction = position / duration, 0 without a duration, clamped to [0, 1]. */
    fun fraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    /** The wave's height: full while playing, none (a straight line) when paused. */
    fun amplitudeDp(playing: Boolean): Float = if (playing) AMPLITUDE_DP else 0f

    /** The line's offset from its centre at [x] (any one unit for x, amplitude and wavelength). */
    fun yAt(x: Float, phase: Float, amplitude: Float, wavelength: Float): Float =
        amplitude * sin((2.0 * PI * x / wavelength - phase).toFloat())
}

/** Everything the card draws, as plain values: [MusicControlsCard] fills it from the live session, a test from a fake one. */
internal data class MediaCardUi(
    val title: String, val artist: String, val art: Bitmap?, val dimmed: Boolean,
    val iconPkg: String?, val appIcon: Drawable?,
    val live: Boolean, val playing: Boolean,
    val routeIcon: Int = R.drawable.ic_route_speaker, val routeLabel: String = "", val volume: String = "",
    val positionMs: Long = 0L, val durationMs: Long = 0L,
    val shuffleOn: Boolean = false,
    /** #2205 the player's repeat mode and, when it takes none, why the button is disabled. */
    val repeat: MediaHub.Repeat = MediaHub.Repeat.OFF, val repeatReason: String? = null,
    val liked: Boolean = false, val likeSupported: Boolean = false,
    val accessReason: String? = null,
    val sessions: List<MediaHub.Session> = emptyList(), val currentKey: String? = null, val targetKey: String? = null,
)

internal class MediaCardActions(
    val onPrev: () -> Unit = {}, val onPlay: () -> Unit = {}, val onNext: () -> Unit = {},
    val onSeek: (Long) -> Unit = {}, val onShuffle: () -> Unit = {}, val onRepeat: () -> Unit = {}, val onLike: () -> Unit = {},
    val onPickSession: (String) -> Unit = {},
)

private val SHADOW = TextStyle(shadow = Shadow(Color.Black, Offset(0f, 2f), 4f))
private val BLUE = Color(0xFF8AB4F8)
private val CHIP = Color(0x33FFFFFF)

/** The whole Samsung-style media card (rounded 28dp, sharp art, device + output switch, title line, wavy seek bar, controls). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaCardBody(ctx: Context, ui: MediaCardUi, on: MediaCardActions, close: () -> Unit) {
    val dm = ctx.resources.displayMetrics
    val switcher = ui.sessions.size > 1
    val reason = ui.accessReason != null
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.width((dm.widthPixels * 0.92f / dm.density).dp)
        .height((MusicControlsPopup.POPUP_HEIGHT_DP + (if (switcher) MusicControlsPopup.SWITCHER_DP else 0) + (if (reason) MusicControlsPopup.REASON_DP else 0)).dp)
        .clip(shape).background(Color.Black).border(1.dp, Color(0x33FFFFFF), shape).testTag("music:card")) {
        ui.art?.let {
            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().testTag("music:art"))
        }
        // #2205 The art is drawn SHARP (cropped to fill, no blur); a vertical scrim keeps the white text legible: light over the picture,
        // darker behind the title, seek bar and controls at the bottom; heavier when it is only the last session.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            if (ui.dimmed) listOf(Color(0x99000000), Color(0xCC000000)) else listOf(Color(0x1A000000), Color(0x59000000), Color(0xB3000000))))
            .testTag(if (ui.dimmed) "music:dimmed" else "music:scrim"))
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
            // Top: the output device (small, white), the session volume, the output-switch icon.
            Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ui.live) RouteRow(ctx, ui.routeIcon, ui.routeLabel, Modifier.widthIn(max = MusicBadgeLayout.ROUTE_MAX_DP.dp))
                Spacer(Modifier.weight(1f))
                Icon(painterResource(R.drawable.ic_output_switch), contentDescription = "Output", tint = Color.White,
                    modifier = Modifier.size(28.dp).clickable { MediaHub.openOutputSwitcher(ctx, ui.iconPkg ?: ctx.packageName); close() }.padding(3.dp)
                        .testTag("music:output"))
            }
            // Centered line: <source app icon> Title • Artist (or the empty state).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp).clickable(enabled = ui.iconPkg != null) {
                    runCatching {
                        val intent = ctx.packageManager.getLaunchIntentForPackage(ui.iconPkg!!)
                        if (intent != null) ctx.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    close()
                }.testTag("music:app-icon")) { AppIcon(ui.appIcon, 20.dp) }
                val line = if (ui.artist.isBlank() || ui.title.isBlank()) ui.title.ifBlank { ui.artist } else "${ui.title} \u2022 ${ui.artist}"
                Text(line, color = Color(0xFFF5F5F5), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, textAlign = TextAlign.Center,
                    style = SHADOW.copy(fontSize = 14.sp), modifier = Modifier.weight(1f, fill = false).padding(start = 6.dp).basicMarquee().testTag("music:title"))
            }
            if (reason) {
                // No notification-listener access: the reason + a shortcut to grant it (never a dead card).
                Text(ui.accessReason.orEmpty(), color = Color(0xFFFFC46B), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, style = SHADOW.copy(fontSize = 10.sp),
                    modifier = Modifier.fillMaxWidth().clickable { MediaHub.openListenerSettings(ctx); close() }.testTag("music:access"))
            }
            SeekSection(ui, on)
            if (switcher) SessionSwitcher(ctx, ui, on.onPickSession)
            ControlRow(ctx, ui, on, close)
            MediaAppIcons(ctx, ui.playing, close)  // #1810 always visible, greyscale (own icon, no colour) while playing
        }
    }
}

/** The wavy seek bar and the elapsed / total times under it. Tap or drag seeks (committed on release). */
@Composable
private fun SeekSection(ui: MediaCardUi, on: MediaCardActions) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = WavyBar.fraction(ui.positionMs, ui.durationMs)
    val shown = dragging ?: fraction
    val pad = 10.dp
    val padPx = with(LocalDensity.current) { pad.toPx() }
    val duration = ui.durationMs
    fun frac(x: Float, w: Float) = MusicBadgeLayout.seekFraction(x - padPx, w - 2 * padPx)
    Box(Modifier.fillMaxWidth().height(MusicBadgeLayout.WAVE_LINE_DP.dp)
        .pointerInput(duration) {
            detectTapGestures { o -> if (duration > 0L) on.onSeek((duration * frac(o.x, size.width.toFloat())).toLong()) }
        }
        .pointerInput(duration) {
            detectHorizontalDragGestures(
                onDragStart = { o -> dragging = frac(o.x, size.width.toFloat()) },
                onHorizontalDrag = { ch, _ -> dragging = frac(ch.position.x, size.width.toFloat()) },
                onDragEnd = { val f = dragging; dragging = null; if (f != null && duration > 0L) on.onSeek((duration * f).toLong()) },
                onDragCancel = { dragging = null },
            )
        }
        .semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            stateDescription = if (ui.playing) "playing" else "paused"
        }
        .testTag("music:progress")) {
        WavyLine(shown, ui.playing, Modifier.fillMaxSize().padding(horizontal = pad).testTag("music:waves"))
    }
    val pos = if (dragging != null && duration > 0L) (duration * shown).toLong() else ui.positionMs
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(MusicControlsPopup.formatTime(pos.coerceAtLeast(0L)), color = Color(0xFFBDBDBD), fontSize = 10.sp, modifier = Modifier.testTag("music:elapsed"))
        Spacer(Modifier.weight(1f))
        Text(ui.volume, color = Color(0xFFBDBDBD), fontSize = 10.sp, modifier = Modifier.testTag("music:volume"))
        Spacer(Modifier.weight(1f))
        Text(if (duration > 0L) MusicControlsPopup.formatTime(duration) else "--:--", color = Color(0xFFBDBDBD), fontSize = 10.sp,
            modifier = Modifier.testTag("music:total"))
    }
}

@Composable
private fun rememberWavePhase(playing: Boolean): State<Float> {
    if (!playing) return remember { mutableFloatStateOf(0f) }
    val t = rememberInfiniteTransition(label = "wave")
    return t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "phase")
}

/** Light-blue sine up to [played], flat grey after it, round thumb with a white border. The sine animates while playing and flattens when paused. */
@Composable
private fun WavyLine(played: Float, playing: Boolean, modifier: Modifier) {
    val amp by animateFloatAsState(WavyBar.amplitudeDp(playing), tween(300), label = "amp")
    val phase = rememberWavePhase(playing)
    Canvas(modifier) {
        val w = size.width; val cy = size.height / 2f
        val stroke = 3.dp.toPx(); val px = w * played
        val a = amp.dp.toPx(); val wl = WavyBar.WAVELENGTH_DP.dp.toPx()
        drawLine(Color(0xFF8A8A8A), Offset(px, cy), Offset(w, cy), strokeWidth = stroke, cap = StrokeCap.Round)
        val path = Path().apply {
            moveTo(0f, cy + WavyBar.yAt(0f, phase.value, a, wl))
            var x = 0f
            while (x < px) { x = (x + 2f).coerceAtMost(px); lineTo(x, cy + WavyBar.yAt(x, phase.value, a, wl)) }
        }
        drawPath(path, BLUE, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val ty = cy + WavyBar.yAt(px, phase.value, a, wl)
        drawCircle(Color.White, 9.dp.toPx(), Offset(px, ty))
        drawCircle(BLUE, 6.5.dp.toPx(), Offset(px, ty))
    }
}

/** Shazam | heart | prev | play/pause | next | shuffle | repeat. Prev, play and next sit in translucent round chips; the rest are bare. */
@Composable
private fun ControlRow(ctx: Context, ui: MediaCardUi, on: MediaCardActions, close: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_music_recognise, MusicBadgeLayout.SIDE_DP, "music:shazam", Color.White) {
            val intent = ctx.packageManager.getLaunchIntentForPackage(MusicControlsPopup.SHAZAM_PKG)
                ?: android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=${MusicControlsPopup.SHAZAM_PKG}"))
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(intent) }
            close()
        }
        Spacer(Modifier.width(6.dp))
        // Like: the session's heart rating / custom action when it has one, dimmed when it has neither (the tap still toggles the look).
        Glyph(if (ui.liked) R.drawable.ic_music_heart_filled else R.drawable.ic_music_heart, MusicBadgeLayout.SIDE_DP, "music:heart", null,
            alpha = if (ui.likeSupported) 1f else 0.45f, onClick = on.onLike)
        Spacer(Modifier.width(6.dp))
        Chip(android.R.drawable.ic_media_previous, MusicBadgeLayout.TRANSPORT_DP, "music:prev", on.onPrev)
        Spacer(Modifier.width(6.dp))
        Chip(if (ui.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, MusicBadgeLayout.PLAY_DP, "music:play", on.onPlay)
        Spacer(Modifier.width(6.dp))
        Chip(android.R.drawable.ic_media_next, MusicBadgeLayout.TRANSPORT_DP, "music:next", on.onNext)
        Spacer(Modifier.width(6.dp))
        Glyph(R.drawable.ic_shuffle, MusicBadgeLayout.SIDE_DP, "music:shuffle", if (ui.shuffleOn) BLUE else Color.White, onClick = on.onShuffle)
        Spacer(Modifier.width(6.dp))
        // #2205 Repeat: one tap repeats this track, the next repeats all, the next turns it off; the glyph follows the player's state.
        // A player that takes no repeat mode: the button is dimmed, does nothing, and a tap says why.
        Glyph(repeatIcon(ui.repeat), MusicBadgeLayout.SIDE_DP, "music:repeat", if (ui.repeat == MediaHub.Repeat.OFF) Color.White else BLUE,
            alpha = if (ui.repeatReason == null) 1f else 0.35f,
            onClick = if (ui.repeatReason == null) on.onRepeat else { { android.widget.Toast.makeText(ctx, ui.repeatReason, android.widget.Toast.LENGTH_SHORT).show() } })
    }
}

/** #2205 The repeat glyph per state: repeat-one, repeat (all), repeat-off. */
internal fun repeatIcon(r: MediaHub.Repeat): Int = when (r) {
    MediaHub.Repeat.ONE -> R.drawable.ic_repeat_one
    MediaHub.Repeat.ALL -> R.drawable.ic_repeat
    MediaHub.Repeat.OFF -> R.drawable.ic_repeat_off
}

@Composable
private fun Glyph(res: Int, sizeDp: Int, tag: String, tint: Color?, alpha: Float = 1f, onClick: () -> Unit) {
    val m = Modifier.size(sizeDp.dp).alpha(alpha).clickable(onClick = onClick).padding(6.dp).testTag(tag)
    if (tint != null) Icon(painterResource(res), contentDescription = null, tint = tint, modifier = m)
    else Image(painterResource(res), contentDescription = null, modifier = m)
}

@Composable
private fun Chip(res: Int, sizeDp: Int, tag: String, onClick: () -> Unit) {
    Icon(painterResource(res), contentDescription = null, tint = Color.White,
        modifier = Modifier.size(sizeDp.dp).clip(CircleShape).background(CHIP).clickable(onClick = onClick).padding((sizeDp / 4).dp).testTag(tag))
}

/** #1810 the streaming apps' launcher icons: ALWAYS shown. Playing: each app icon in greyscale; else the apps' own icons.
 *  Tap opens the app (or its Play listing) and closes. */
@Composable
private fun MediaAppIcons(ctx: Context, playing: Boolean, close: () -> Unit) {
    if (!MusicBadgeLayout.mediaAppsVisible(playing)) return
    val mono = MusicBadgeLayout.mediaAppsMonochrome(playing)
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("music:idle-apps")) {
            for ((i, pkg) in MusicControlsPopup.IDLE_LAUNCH_PKGS.withIndex()) {
                val icon by produceState<Drawable?>(AppIconCache.cached(pkg), pkg) {
                    if (value == null) value = withContext(Dispatchers.IO) { AppIconCache.load(ctx, pkg) }
                }
                Box(Modifier.padding(start = if (i > 0) 10.dp else 0.dp).size(22.dp).clickable {
                    val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
                        ?: android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$pkg"))
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(intent) }
                    close()
                }.testTag("music:idle:$pkg")) {
                    // #1810 playing: the app's OWN icon with its colour removed (saturation 0), never a tint.
                    if (icon != null) AppIcon(icon, 22.dp, colorFilter = if (mono) MusicBadgeLayout.GREYSCALE else null)
                    else Icon(painterResource(R.drawable.ic_music_recognise), null, tint = Color(0xCCFFFFFF))
                }
            }
        }
    }
}

/** Top-left: where the audio goes (icon + device name, small white). On bluetooth the row is a tap target for the buds companion app. */
@Composable
private fun RouteRow(ctx: Context, icon: Int, label: String, modifier: Modifier = Modifier) {
    val bt = icon == R.drawable.ic_route_bluetooth
    Row(modifier.clip(RoundedCornerShape(8.dp)).then(if (bt) Modifier.clickable { MusicBadgeLayout.openBudsApp(ctx, label) } else Modifier)
        .testTag("music:route-row"), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = Color.White, modifier = Modifier.size(12.dp))
        Text(MusicBadgeLayout.routeLabel(label), color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = SHADOW.copy(fontSize = 11.sp), modifier = Modifier.padding(start = 5.dp).testTag("music:route"))
    }
}

/** #1635: every active media session as a chip (app icon + track); tap drives that session from now on. */
@Composable
private fun SessionSwitcher(ctx: Context, ui: MediaCardUi, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()).testTag("music:sessions"),
        verticalAlignment = Alignment.CenterVertically) {
        for ((i, s) in ui.sessions.withIndex()) {
            val icon by produceState<Drawable?>(AppIconCache.cached(s.pkg), s.pkg) {
                if (value == null) value = withContext(Dispatchers.IO) { AppIconCache.load(ctx, s.pkg) }
            }
            val on = s.key == (ui.currentKey ?: ui.targetKey)
            val chip = RoundedCornerShape(10.dp)
            Row(Modifier.padding(start = if (i > 0) 6.dp else 0.dp).height(22.dp).clip(chip)
                .background(if (on) Color(0x66B794F4) else Color(0x33FFFFFF)).clickable { onPick(s.key) }
                .padding(horizontal = 6.dp).testTag("music:session:${s.pkg}"), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(icon, 14.dp)
                Text((if (s.playing) "\u25B6 " else "") + s.title.ifBlank { s.pkg.substringAfterLast('.') },
                    color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp).width(96.dp))
            }
        }
    }
}
