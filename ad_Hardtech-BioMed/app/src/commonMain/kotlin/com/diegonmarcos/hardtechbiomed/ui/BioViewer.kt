package com.diegonmarcos.hardtechbiomed.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.hardtechbiomed.BioParse
import com.diegonmarcos.hardtechbiomed.ViewerHealth
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import com.diegonmarcos.hardtechbiomed.long
import com.diegonmarcos.hardtechbiomed.number
import com.diegonmarcos.hardtechbiomed.parseElement
import com.diegonmarcos.hardtechbiomed.parseObject
import com.diegonmarcos.hardtechbiomed.platformBaked
import com.diegonmarcos.hardtechbiomed.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The viewer's fixed height: the WebView fills it, so its surface is never a collapsed (zero-height) one. */
private const val VIEWER_HEIGHT_DP = 340
private const val LOAD_TIMEOUT_S = 40
/** The name of the viewer's store (its presentation fallback). */
private const val PREFS = "biomed_viewer"
private const val PREF_PRESENT = "present"
private const val PREF_BUILD = "present_build"

private data class Paint(val pct: Double, val w: Int, val h: Int, val gl: String)

/** What a pick on the stage reports: the node's name, its label and its body system (the glTF extras the model carries). */
data class Picked(val name: String, val label: String, val system: String)

/**
 * The handle of one viewer: the scene drives it (highlight, focus, layers, camera) once [shown]; the viewer sets [engine] and flips [shown].
 * Every call is a page function of libs:cad-core's viewer (assets/cad/viewer.js), run on the main thread.
 */
@Stable
class BioViewerController {
    internal var engine: BioEngine? = null
    var shown by mutableStateOf(false)
        internal set
    /** The last state line of the viewer, for the screen under it. */
    var status by mutableStateOf("")
        internal set
    /** Bumped by every highlight: the viewer then writes a canvas snapshot of the new state (the emulator proof pulls it). */
    var snapKey by mutableStateOf(0)
        private set
    private fun run(js: String) { engine?.evaluate(js) }
    fun highlight(spec: List<String>, isolate: Boolean = false) { snapKey++; run(BioParse.highlightJs(spec, isolate)) }
    fun focus(spec: List<String>) = run(BioParse.focusJs(spec))
    fun show(spec: List<String>, on: Boolean) = run(BioParse.showJs(spec, on))
    fun fit() = run("window.cadFit&&window.cadFit()")
    fun reset() = run("window.cadReset&&window.cadReset()")
    fun view(name: String) = run("window.cadView&&window.cadView('$name')")
    fun wire(on: Boolean) = run("window.cadWireframe&&window.cadWireframe($on)")
}

/**
 * What the viewer needs from its host: the web view that runs libs:cad-core's page, the model file it opens and, on the phone, the measurement of
 * what reaches the screen. Twin: platformBioEngine() in src/androidMain (the WebView) and src/wasmJsMain (an iframe of the same page).
 */
interface BioEngine : WebHost {
    /** The page's events, one JSON object each. */
    var onEvent: (String) -> Unit

    /** The web view was replaced (a dead renderer): the page starts over. */
    var onRecovered: () -> Unit

    /** Runs [js] in the page; [done] gets the result JSON-encoded, as a WebView's evaluateJavascript hands it back. */
    fun evaluate(js: String, done: ((String?) -> Unit)? = null)

    /** The model at [base] + [path], fetched once and verified by [sha256]: the address the page opens. */
    suspend fun fetchModel(base: String, path: String, sha256: String): String

    /** The share of the viewer ON THE SCREEN that is not background; -1 when it cannot be measured. */
    suspend fun screenPct(): Double

    /** Keeps a canvas snapshot (a data URL) as a file the emulator proof pulls; nothing on the web. */
    fun writeSnapshot(name: String, dataUrl: String)

    /** The bytes of a frame the page drew, as an image (the 'host' presentation). */
    fun decodeFrame(bytes: ByteArray): ImageBitmap?

    fun dispose()
}

private sealed class ViewState {
    data object Fetching : ViewState()
    data object Loading : ViewState()
    data object Shown : ViewState()
    data class Failed(val why: String) : ViewState()
}

/**
 * The 3D stage of one model: libs:cad-core's viewer page (three.js) in the platform's [BioEngine], the model fetched ONCE at run time from the declared model base
 * (verified by its sha256; never baked into the APK) and drawn by libs:cad-mesh. The WebView presentation fallback of Hardtech-CAD (#1658/#1664) is the
 * same here: a model painted but not on the screen steps to the 2D canvas, then to an app-drawn frame. [onPick] gets the part under a tap.
 */
@OptIn(ExperimentalEncodingApi::class)
@Composable
fun BioViewer(
    controller: BioViewerController, name: String, path: String, sha256: String, modifier: Modifier = Modifier,
    onPick: (Picked?) -> Unit = {}, onShown: () -> Unit = {},
) {
    val p = LocalKitPalette.current
    val platform = LocalAppPlatform.current
    val prefs = remember(platform) { platform.kv(PREFS) }
    val engine = remember { platformBioEngine() }
    val baked = remember { platformBaked() }
    val build = baked.versionCode.toString() + "-" + baked.gitShortSha
    var state by remember(path) { mutableStateOf<ViewState>(ViewState.Fetching) }
    var ready by remember { mutableStateOf(false) }
    var file by remember(path) { mutableStateOf<String?>(null) }
    var triangles by remember(path) { mutableStateOf(-1L) }
    var paint by remember(path) { mutableStateOf<Paint?>(null) }
    var screen by remember(path) { mutableStateOf(-1.0) }
    var stage by remember(path) { mutableStateOf("") }
    var progress by remember(path) { mutableStateOf("") }
    var lastProgress by remember(path) { mutableStateOf(0L) }
    var present by remember { mutableStateOf(ViewerHealth.start(prefs.getString(PREF_PRESENT), prefs.getString(PREF_BUILD), build)) }
    var lastGesture by remember { mutableStateOf(0L) }
    var hostFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    val onEvent by rememberUpdatedState { e: JsonObject, _: String ->
        when (e.str("type")) {
            "ready" -> {
                ready = true
                val pr = present
                if (pr != ViewerHealth.Present.WEBGL) engine.evaluate("window.cadPresent&&window.cadPresent('${pr.js}')")
                Unit
            }
            "shown" -> { state = ViewState.Shown; triangles = e.long("triangles", -1L); controller.shown = true; onShown() }
            "painted" -> paint = Paint(e.number("pct", -1.0), e.long("w").toInt(), e.long("h").toInt(), e.str("gl"))
            "progress" -> { progress = e.str("text"); lastProgress = FleetClock.nowMs() }
            "error" -> state = ViewState.Failed(e.str("message"))
            else -> Unit
        }
        Unit
    }
    androidx.compose.runtime.SideEffect {
        engine.onEvent = { json -> parseObject(json)?.let { onEvent(it, json) } }
        engine.onRecovered = { ready = false; controller.shown = false; present = ViewerHealth.Present.WEBGL }
        controller.engine = engine
    }
    fun pollStage() {
        engine.evaluate("JSON.stringify(window.cadDiag&&window.cadDiag())") { v -> decodeJs(v)?.let { stage = parseObject(it)?.str("stage").orEmpty() } }
    }
    LaunchedEffect(path) {
        controller.shown = false
        file = runCatching { engine.fetchModel(platformDataUrl(baked.modelsBase), path, sha256) }
            .onFailure { state = ViewState.Failed(it.message ?: it::class.simpleName.orEmpty()) }.getOrNull()
        if (file != null) state = ViewState.Loading
    }
    LaunchedEffect(ready, file) {
        val f = file ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        val arg = buildJsonObject { put("lib", "mesh"); put("url", f); put("format", "glb") }
        engine.evaluate("window.cadOpen&&window.cadOpen($arg)")
        kotlinx.coroutines.delay(20000)
        // The proof pulls this PNG (cache/cad-snapshot-<id>.png) with run-as: a WebView screenshot does not capture WebGL on an emulator.
        engine.evaluate("window.cadSnapshot&&window.cadSnapshot()") { v -> engine.writeSnapshot("cad-snapshot-$name.png", v.orEmpty().trim('"')) }
        kotlinx.coroutines.delay((LOAD_TIMEOUT_S - 20) * 1000L)
        while (state == ViewState.Loading && FleetClock.nowMs() - lastProgress < LOAD_TIMEOUT_S * 1000L) kotlinx.coroutines.delay(1000)
        if (state == ViewState.Loading) state = ViewState.Failed("still loading after $LOAD_TIMEOUT_S s" + if (stage.isNotBlank()) " (viewer stage: $stage)" else "")
    }
    LaunchedEffect(path, state) { while (state == ViewState.Loading) { kotlinx.coroutines.delay(1000); pollStage() } }
    // the canvas after a highlight (a topic, a pick, or cleared): written next to the first snapshot as cad-snapshot-<model>-topic.png
    LaunchedEffect(controller.snapKey) {
        if (controller.snapKey == 0 || !controller.shown) return@LaunchedEffect
        kotlinx.coroutines.delay(3000)
        engine.evaluate("window.cadSnapshot&&window.cadSnapshot()") { v -> engine.writeSnapshot("cad-snapshot-$name-topic.png", v.orEmpty().trim('"')) }
    }
    // the page painted the model into its framebuffer: now measure what the SCREEN shows of it, and step to the next presentation when it shows none
    LaunchedEffect(path, paint) {
        val pt = paint ?: return@LaunchedEffect
        var cur = present
        while (true) {
            kotlinx.coroutines.delay(450)
            var s = engine.screenPct()
            if (ViewerHealth.lost(pt.pct, s)) { kotlinx.coroutines.delay(700); s = engine.screenPct() }
            screen = s
            val n = ViewerHealth.next(cur, pt.pct, s)
            if (n == null) {
                if (ViewerHealth.lost(pt.pct, s)) state = ViewState.Failed("the model is rendered (${pt.pct}% of the ${pt.w}x${pt.h} canvas) but nothing of it reaches the screen, through any presentation")
                break
            }
            cur = n; present = n
            prefs.putString(PREF_PRESENT, n.js); prefs.putString(PREF_BUILD, build)
            engine.evaluate("window.cadPresent&&window.cadPresent('${n.js}')")
        }
    }
    LaunchedEffect(present) {
        if (present != ViewerHealth.Present.HOST) { hostFrame = null; return@LaunchedEffect }
        var last = -1
        while (true) {
            engine.evaluate("window.cadFrameShot&&window.cadFrameShot($last)") { v ->
                val shot = decodeJs(v) ?: return@evaluate
                runCatching {
                    engine.decodeFrame(Base64.decode(shot.substringAfter("base64,")))?.let { hostFrame = it; last = shot.substringBefore('|').toInt() }
                }
            }
            kotlinx.coroutines.delay(ViewerHealth.pullDelayMs(FleetClock.nowMs() - lastGesture))
        }
    }
    LaunchedEffect(path) {
        kotlinx.coroutines.delay(10000)
        if (!ready && state !is ViewState.Shown) state = ViewState.Failed("the viewer page did not become ready in 10 s")
    }
    DisposableEffect(Unit) { onDispose { controller.engine = null; controller.shown = false; engine.dispose() } }
    val line = when (val s = state) {
        ViewState.Shown -> ViewerHealth.line("shown", stage, present, triangles, paint?.w ?: 0, paint?.h ?: 0, paint?.pct ?: -1.0, screen, paint?.gl.orEmpty())
        is ViewState.Failed -> ViewerHealth.line("failed", stage, present, triangles, 0, 0, -1.0, screen, "", s.why)
        else -> ViewerHealth.line("loading", stage, present, triangles, 0, 0, -1.0, screen, "")
    }
    androidx.compose.runtime.SideEffect { controller.status = line }

    Box(modifier.fillMaxWidth().height(VIEWER_HEIGHT_DP.dp).background(Color(0xFF0E1116)).border(1.dp, p.hairline, RoundedCornerShape(14.dp)).testTag("viewer")) {
        HostedWebView(engine, Modifier.fillMaxSize())
        hostFrame?.let { Image(it, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize().testTag("viewer_host_frame")) }
        // THE touch surface (as Hardtech-CAD's): Compose takes every gesture and forwards it to the page's camera. One finger orbits, a pinch
        // zooms, two fingers pan, a double tap fits, a single tap picks the part under the finger.
        Box(Modifier.fillMaxSize().testTag("viewer_touch")
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { engine.evaluate("window.cadFit&&window.cadFit()") },
                    onTap = { o ->
                        val w = size.width.coerceAtLeast(1); val h = size.height.coerceAtLeast(1)
                        engine.evaluate("window.cadPick&&window.cadPick(${o.x / w},${o.y / h})") { v ->
                            val j = decodeJs(v)?.let { parseObject(it) }
                            onPick(j?.let { Picked(it.str("name"), it.str("label"), it.str("system")) })
                        }
                    },
                )
            }
            .pointerInput(Unit) {
                val d = density
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var last: Offset? = null
                    var lastCount = 0
                    do {
                        val ev = awaitPointerEvent()
                        val down = ev.changes.filter { it.pressed }
                        val c = down.size
                        val moved = ev.changes.any { it.positionChange() != Offset.Zero }
                        if (c > 0 && moved) {
                            val centroid = ev.calculateCentroid(useCurrent = true)
                            val delta = if (c == 1) down[0].positionChange() else if (last != null && lastCount == c) centroid - last!! else Offset.Zero
                            val zoom = if (c >= 2) ev.calculateZoom() else 1f
                            val calls = ViewerHealth.gesture(c, delta.x / d, delta.y / d, zoom)
                            if (calls.isNotEmpty()) { engine.evaluate(calls.joinToString(";")); lastGesture = FleetClock.nowMs() }
                            ev.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
                        }
                        last = if (c > 0) ev.calculateCentroid(useCurrent = true) else null
                        lastCount = c
                    } while (ev.changes.any { it.pressed })
                }
            })
        val overlay = when (val s = state) {
            ViewState.Fetching -> "Fetching $name…"
            ViewState.Loading -> progress.ifBlank { "Loading $name…" }
            ViewState.Shown -> null
            is ViewState.Failed -> "Could not show this model: ${s.why}"
        }
        if (overlay != null) Text(overlay, color = if (state is ViewState.Failed) p.warn else p.textSecondary, fontSize = BioType.body, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(20.dp).testTag("viewer_status"))
    }
}

/** The string a WebView's evaluateJavascript hands back for a JS string result: a JSON string literal; null for "null" / blank. */
internal fun decodeJs(v: String?): String? {
    if (v.isNullOrBlank() || v == "null") return null
    return (parseElement(v) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() && it != "null" }
}

@Composable
internal fun BioRenderLine(controller: BioViewerController) {
    val p = LocalKitPalette.current
    Text(controller.status, color = p.textSecondary.copy(alpha = 0.75f), fontSize = BioType.caption, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("viewer_render"))
}

/** The base address the model files are read from on this target. */
internal expect fun platformDataUrl(base: String): String

internal expect fun platformBioEngine(): BioEngine
