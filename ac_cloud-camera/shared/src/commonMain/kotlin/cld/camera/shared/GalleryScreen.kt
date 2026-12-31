package cld.camera.shared

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private const val DOUBLE_TAP_MS = 200L
private const val ZOOM_MS = 300
private const val FADE_MS = 300
private const val MESSAGE_MS = 2750L
private const val PAGE_MIN_SCALE = 0.75f
private const val TAP_PX = 3f
private val EASE = Easing { (cos((it + 1) * PI) / 2 + 0.5).toFloat() }

/** A capture as a page of the gallery: [unreadable] is what the page says when its picture cannot be had. */
class GallerySlideItem(val key: String, val video: Boolean, val unreadable: String)

/** The names and the play mark of the pages, in the words of the platform. */
class GalleryWords(val preview: String, val playVideo: String, val play: Painter? = null)

/** What the pages ask of the screen around them. */
class GalleryEvents(
    val toggleUi: () -> Unit = {}, val showUi: () -> Unit = {}, val hideUi: () -> Unit = {},
    /** The capture is back at its fitted size. */
    val unzoomed: () -> Unit = {},
    val play: (page: Int) -> Unit = {},
)

/** What the platform holds of the gallery on screen: the page, the chrome, the zoom and the message. */
class GalleryScreenState(start: Int = 0) {
    var current by mutableStateOf(start)
        internal set
    internal var jump by mutableStateOf<Int?>(null)

    /** The chrome around the capture: the background and the shade follow it. */
    var uiVisible by mutableStateOf(true)

    /** The zoom of the capture that is not at its fitted size; 1 with none. */
    var scale by mutableStateOf(1f)
        internal set
    var offset by mutableStateOf(Offset.Zero)
        internal set
    internal var zoomedKey by mutableStateOf<String?>(null)
    internal var pinching by mutableStateOf(false)
    var topInset by mutableStateOf(0)
    var bottomInset by mutableStateOf(0)

    var message by mutableStateOf("")
        private set
    internal var messageCount by mutableStateOf(0)

    fun jumpTo(page: Int) {
        current = page
        jump = page
    }

    fun show(text: String) {
        message = text
        messageCount++
    }

    internal fun clearMessage() { message = "" }
}

/**
 * The gallery: the captures side by side, the shade under the bar, the message over the bottom edge. [load] gives a capture's picture,
 * null when it cannot be read.
 */
@Composable
fun GalleryScreen(
    slides: List<GallerySlideItem>, state: GalleryScreenState, words: GalleryWords, background: Color, shade: Color?,
    messageField: Color, messageInk: Color, events: GalleryEvents, modifier: Modifier = Modifier, barHeight: Int = 60,
    load: suspend (String) -> ImageBitmap?,
) {
    val back by animateColorAsState(if (state.uiVisible) background else Color.Black, tween(FADE_MS))
    val shadeAlpha by animateFloatAsState(if (state.uiVisible) 1f else 0f, tween(FADE_MS))
    val density = LocalDensity.current
    Box(modifier.fillMaxSize().background(back).testTag("gallery_screen")) {
        GalleryPager(slides, state, words, events, Modifier.fillMaxSize(), load)
        if (shade != null) {
            val height = with(density) { state.topInset.toDp() } + barHeight.dp
            Box(Modifier.fillMaxWidth().height(height).alpha(shadeAlpha).background(shade).testTag("gallery_shade"))
        }
        LaunchedEffect(state.messageCount) {
            if (state.message.isNotEmpty()) {
                delay(MESSAGE_MS)
                state.clearMessage()
            }
        }
        if (state.message.isNotEmpty()) {
            Snackbar(
                Modifier.align(Alignment.BottomCenter).padding(bottom = with(density) { state.bottomInset.toDp() }).padding(12.dp)
                    .testTag("gallery_message"),
                containerColor = messageField, contentColor = messageInk,
            ) { Text(state.message, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** The captures side by side; a swipe turns the page while the capture on it is at its fitted size. */
@Composable
fun GalleryPager(
    slides: List<GallerySlideItem>, state: GalleryScreenState, words: GalleryWords, events: GalleryEvents, modifier: Modifier = Modifier,
    load: suspend (String) -> ImageBitmap?,
) {
    if (slides.isEmpty()) return
    val count = rememberUpdatedState(slides.size)
    val pager: PagerState = rememberPagerState(state.current.coerceIn(0, slides.lastIndex)) { count.value }
    LaunchedEffect(state.jump) {
        state.jump?.let {
            pager.scrollToPage(it)
            state.jump = null
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.drop(1).collect { if (state.jump == null) state.current = it }
    }
    // the page a gallery opens on has nothing to announce while it loads, a later one says it is coming
    val first = remember { slides[state.current.coerceIn(0, slides.lastIndex)].key }
    HorizontalPager(
        pager, modifier.testTag("gallery_pager"), beyondViewportPageCount = 1, key = { slides[it].key },
        userScrollEnabled = state.zoomedKey == null && !state.pinching,
    ) { page ->
        val slide = slides[page]
        Box(
            // under the page before it: the next one, invisible over this one at rest, must not take its touches
            Modifier.fillMaxSize().zIndex(-page.toFloat()).graphicsLayer {
                // the page coming in from the right rises from behind the one leaving
                val position = (page - pager.currentPage) - pager.currentPageOffsetFraction
                if (position > 1f) alpha = 0f
                else if (position > 0f) {
                    alpha = 1f - position
                    translationX = size.width * -position
                    val s = PAGE_MIN_SCALE + (1f - PAGE_MIN_SCALE) * (1f - position)
                    scaleX = s
                    scaleY = s
                }
            },
        ) { GalleryPage(slide, slide.key == first, state, words, events, { events.play(page) }, load) }
    }
}

private class Loaded(val picture: ImageBitmap?)

@Composable
private fun GalleryPage(
    slide: GallerySlideItem, first: Boolean, state: GalleryScreenState, words: GalleryWords, events: GalleryEvents,
    onPlay: () -> Unit, load: suspend (String) -> ImageBitmap?,
) {
    var loaded by remember(slide.key) { mutableStateOf<Loaded?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val box = size
    LaunchedEffect(slide.key) { loaded = Loaded(load(slide.key)) }
    val picture = loaded?.picture
    val now = rememberUpdatedState(events)
    val zoom = remember(slide.key) {
        GalleryZoom(
            onZoomed = { state.zoomedKey = slide.key; now.value.hideUi() },
            onUnzoomed = { state.zoomedKey = null; now.value.showUi(); now.value.unzoomed() },
            onMoved = { state.scale = it.scale; state.offset = Offset(it.x, it.y) },
        )
    }
    DisposableEffect(slide.key) {
        onDispose {
            if (state.zoomedKey == slide.key) {
                state.zoomedKey = null
                state.scale = 1f
                state.offset = Offset.Zero
            }
        }
    }
    SideEffect {
        if (picture != null) zoom.layout(box.width.toFloat(), box.height.toFloat(), picture.width.toFloat(), picture.height.toFloat())
    }
    val scope = rememberCoroutineScope()
    val video = slide.video && picture != null
    val zoomable = !slide.video && picture != null
    val play = rememberUpdatedState(onPlay)
    val name = if (video) words.playVideo else words.preview
    Box(
        Modifier.fillMaxSize().onSizeChanged { size = it }.clipToBounds()
            .semantics {
                if (picture != null) contentDescription = name
                onClick { if (video) play.value() else now.value.toggleUi(); true }
            }
            .testTag("gallery_slide:${slide.key}")
            .pointerInput(slide.key, zoomable, video) {
                var lastTap = Long.MIN_VALUE / 2
                var single: Job? = null
                var animation: Job? = null

                fun animateTo(px: Float, py: Float, from: Float, to: Float) {
                    animation?.cancel()
                    animation = scope.launch { animate(from, to, animationSpec = tween(ZOOM_MS, easing = EASE)) { v, _ -> zoom.scaleTo(px, py, v) } }
                }

                fun tapped(at: Offset, time: Long) {
                    if (time - lastTap <= DOUBLE_TAP_MS) {
                        single?.cancel()
                        if (zoomable) {
                            if (zoom.scale != 1f) animateTo(this.size.width / 2f, this.size.height / 2f, zoom.scale, 1f)
                            else animateTo(at.x, at.y, 1f, GalleryZoom.DOUBLE_TAP)
                        }
                    } else {
                        single = scope.launch { delay(DOUBLE_TAP_MS); now.value.toggleUi() }
                    }
                    lastTap = time
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var last = down.position
                    var fingers = 1
                    var several = false
                    var taken = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        var mine = false
                        fingers = pressed.size
                        if (fingers >= 2 && picture != null) {
                            if (!several) {
                                several = true
                                state.pinching = true
                                animation?.cancel()
                                if (!zoomable) now.value.showUi()
                            }
                            if (zoomable) {
                                val factor = event.calculateZoom()
                                val centre = event.calculateCentroid()
                                if (factor != 1f && centre.isSpecified) zoom.scaleBy(centre.x, centre.y, factor)
                            }
                            event.changes.forEach { it.consume() }
                            mine = true
                        }
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change != null && change.pressed && !several && zoomable && zoom.scale != 1f) {
                            val move = change.position - last
                            zoom.drag(move.x, move.y)
                            change.consume()
                            mine = true
                        }
                        if (change != null) last = change.position
                        // the pager took the finger: this is a swipe, not a tap
                        val after = awaitPointerEvent(PointerEventPass.Final)
                        if (!mine && after.changes.any { it.isConsumed }) taken = true
                        if (event.changes.none { it.pressed }) {
                            state.pinching = false
                            val up = change ?: event.changes.first()
                            val moved = up.position - down.position
                            val slop = if (zoomable) TAP_PX else viewConfiguration.touchSlop
                            if (!several && !taken && kotlin.math.abs(moved.x) < slop && kotlin.math.abs(moved.y) < slop) {
                                if (video) play.value()
                                tapped(up.position, up.uptimeMillis)
                            }
                            break
                        }
                    }
                }
            },
        Alignment.Center,
    ) {
        if (picture != null) {
            Canvas(Modifier.fillMaxSize()) {
                withTransform({
                    translate(zoom.x, zoom.y)
                    scale(zoom.fit * zoom.scale, zoom.fit * zoom.scale, Offset.Zero)
                }) { drawImage(picture) }
            }
            if (video) {
                val mark = words.play
                if (mark != null) Image(mark, null, Modifier.size(64.dp).testTag("gallery_play"))
            }
        } else {
            val text = if (loaded != null) slide.unreadable else if (first) "" else "\u2026"
            if (text.isNotEmpty()) {
                Text(text, color = Color(0xFFCCCCCC), fontSize = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.testTag("gallery_placeholder"))
            }
        }
    }
}
