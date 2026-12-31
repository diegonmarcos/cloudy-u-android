package cld.camera.shared

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The playing video as its controls see it; times in milliseconds, [buffered] in percent. */
interface VideoControl {
    val position: Int
    val duration: Int
    val buffered: Int
    val playing: Boolean
    val canPause: Boolean get() = true
    val canRewind: Boolean get() = true
    val canForward: Boolean get() = true
    fun play()
    fun pause()
    fun seekTo(ms: Int)
}

/** The names of the buttons and their pictures, in the words of the platform. */
class VideoWords(
    val play: String, val pause: String, val rewind: String, val forward: String,
    val playIcon: Painter? = null, val pauseIcon: Painter? = null, val rewindIcon: Painter? = null, val forwardIcon: Painter? = null,
)

/** What the chrome asks of the screen around it: the bars come and go with the controls. */
class VideoEvents(val shown: () -> Unit = {}, val hidden: () -> Unit = {})

/** Whether the controls are up, and for how long; [ready] once the video can be controlled. */
class VideoChromeState {
    var ready by mutableStateOf(false)
    var visible by mutableStateOf(false)
        private set
    internal var timeout by mutableStateOf(0L)
    internal var shows by mutableStateOf(0)
    var topInset by mutableStateOf(0)
    var bottomInset by mutableStateOf(0)

    /** The shade follows the bars, which are up before the video is. */
    var shaded by mutableStateOf(true)

    internal var events = VideoEvents()

    /** Puts the controls up for [ms]; 0 leaves them up. */
    fun show(ms: Long = DEFAULT_MS) {
        if (!ready) return
        visible = true
        shaded = true
        timeout = ms
        shows++
        events.shown()
    }

    fun hide() {
        if (!visible) return
        visible = false
        shaded = false
        events.hidden()
    }

    fun toggle() = if (visible) hide() else show()

    companion object {
        const val DEFAULT_MS = 3000L
    }
}

const val VIDEO_REWIND_MS = 5000
const val VIDEO_FORWARD_MS = 15000
private const val SEEK_STEPS = 1000f

/** `h:mm:ss` from an hour on, `mm:ss` below it. */
fun videoTime(ms: Int): String {
    val total = ms.coerceAtLeast(0) / 1000
    fun two(n: Int) = n.toString().padStart(2, '0')
    val h = total / 3600
    val tail = "${two(total / 60 % 60)}:${two(total % 60)}"
    return if (h > 0) "$h:$tail" else tail
}

/**
 * Over the video: the shade under the bar, a tap that brings the controls up or takes them down, and the controls themselves:
 * rewind, play or pause, fast forward, and the time line with what is buffered.
 */
@Composable
fun VideoChrome(
    state: VideoChromeState, control: VideoControl, words: VideoWords, shade: Color?, events: VideoEvents,
    modifier: Modifier = Modifier, barHeight: Int = 60,
) {
    state.events = events
    val density = LocalDensity.current
    val shadeAlpha by animateFloatAsState(if (state.shaded) 1f else 0f, tween(300))
    Box(modifier.fillMaxSize().testTag("video_chrome").pointerInput(Unit) { detectTapGestures(onPress = { state.toggle() }) }) {
        if (shade != null) {
            val height = with(density) { state.topInset.toDp() } + barHeight.dp
            Box(Modifier.fillMaxWidth().height(height).alpha(shadeAlpha).background(shade).testTag("video_shade"))
        }
        if (state.visible) {
            VideoBar(
                state, control, words,
                Modifier.align(Alignment.BottomCenter).padding(bottom = with(density) { state.bottomInset.toDp() }),
            )
        }
    }
}

@Composable
private fun VideoBar(state: VideoChromeState, control: VideoControl, words: VideoWords, modifier: Modifier) {
    var tick by remember { mutableStateOf(0) }
    // the thumb while a finger holds it, in thousandths of the video; the bar stays as long as the finger does
    var held by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            tick++
        }
    }
    LaunchedEffect(state.shows, held != null) {
        if (held == null && state.timeout > 0) {
            delay(state.timeout)
            state.hide()
        }
    }
    // the player is not observable: every tick reads it again
    val position = tick.let { control.position }
    val duration = tick.let { control.duration }
    val playing = tick.let { control.playing }
    val buffered = tick.let { control.buffered }
    fun act(run: () -> Unit) {
        run()
        tick++
        state.show()
    }
    Column(modifier.fillMaxWidth().background(Color(0xCC000000)).pointerInput(Unit) { detectTapGestures() }.testTag("video_controls")) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
            VideoButton("video_rewind", words.rewind, words.rewindIcon, control.canRewind) {
                act { control.seekTo((control.position - VIDEO_REWIND_MS).coerceAtLeast(0)) }
            }
            VideoButton("video_play", if (playing) words.pause else words.play, if (playing) words.pauseIcon else words.playIcon, control.canPause) {
                act { if (control.playing) control.pause() else control.play() }
            }
            VideoButton("video_forward", words.forward, words.forwardIcon, control.canForward) {
                act { control.seekTo((control.position + VIDEO_FORWARD_MS).coerceAtMost(control.duration)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val at = held?.let { (duration * (it / SEEK_STEPS)).toInt() } ?: position
            Text(videoTime(at), color = Color.White, fontSize = 14.sp, modifier = Modifier.testTag("video_time"))
            val value = held ?: if (duration > 0) SEEK_STEPS * position / duration else 0f
            Slider(
                value = value.coerceIn(0f, SEEK_STEPS), valueRange = 0f..SEEK_STEPS,
                enabled = control.canRewind || control.canForward,
                onValueChange = {
                    held = it
                    if (duration > 0) control.seekTo((duration * (it / SEEK_STEPS)).toInt())
                },
                onValueChangeFinished = {
                    held = null
                    tick++
                    state.show()
                },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x33FFFFFF)),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp).testTag("video_seek").drawBehind {
                    drawRect(Color(0x66FFFFFF), Offset(0f, size.height - 4.dp.toPx()), Size(size.width * buffered / 100f, 2.dp.toPx()))
                },
            )
            Text(videoTime(duration), color = Color.White, fontSize = 14.sp, modifier = Modifier.testTag("video_duration"))
        }
    }
}

@Composable
private fun VideoButton(tag: String, label: String, icon: Painter?, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(56.dp, 48.dp).clickable(enabled = enabled, onClick = onClick).alpha(if (enabled) 1f else 0.3f)
            .testTag(tag).semantics { contentDescription = label },
        Alignment.Center,
    ) {
        if (icon != null) Image(icon, null, Modifier.size(32.dp), colorFilter = ColorFilter.tint(Color.White))
        else Text(label, color = Color.White, fontSize = 11.sp)
    }
}
