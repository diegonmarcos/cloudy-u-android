package cld.camera.shared

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.FleetFile
import com.diegonmarcos.fleet.platform.PlatformActions
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun Chip(label: String, selected: Boolean = false, tag: String = "", onClick: () -> Unit) {
    val p = LocalKitPalette.current
    Text(
        label, color = p.textPrimary, fontSize = 13.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (selected) p.surfaceSelected else p.surface)
            .clickable(onClick = onClick).testTag(tag).padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Line(title: String, sub: String = "", action: String = "", onAction: () -> Unit = {}, onClick: (() -> Unit)? = null) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 14.dp, vertical = 7.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.textPrimary, fontSize = 14.sp)
            if (sub.isNotEmpty()) Text(sub, color = p.textSecondary, fontSize = 11.sp)
        }
        if (action.isNotEmpty()) Chip(action, onClick = onAction)
    }
}

/** The viewfinder of [mode]: the preview, the option row, zoom and the shutter. */
@Composable
internal fun CapturePage(state: CameraState, camera: CameraBackend, options: Options, mode: String, family: String, onRoute: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var failure by remember { mutableStateOf("") }
    var started by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var note by remember(mode) { mutableStateOf("") }
    var countdown by remember { mutableStateOf(0) }
    var torch by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(1f) }
    var exposure by remember { mutableStateOf(0f) }
    var scanned by remember(mode) { mutableStateOf("") }
    val video = family == "video"
    val scanning = family == "qr_scan" || family == "scanner"

    LaunchedEffect(state.front, video, state.audio) {
        started = false
        failure = camera.start(state.front, video && state.audio)
        started = failure.isEmpty()
    }
    DisposableEffect(Unit) { onDispose { camera.stop() } }
    LaunchedEffect(started, mode) {
        while (started && scanning) {
            val found = camera.scan()
            if (found != null) {
                if (found.startsWith("!")) {
                    note = found.removePrefix("!")
                    break
                }
                scanned = found
            }
            delay(600)
        }
    }

    fun shoot() {
        scope.launch {
            if (video) {
                if (!recording) {
                    recording = camera.startRecording(state.videoMbps * 1_000_000)
                    note = if (recording) "Recording" else "This browser cannot record video"
                } else {
                    recording = false
                    val shot = camera.stopRecording()
                    note = if (shot != null) "Saved ${state.save(shot)}" else "Nothing was recorded"
                }
            } else {
                for (left in state.timer downTo 1) { countdown = left; delay(1000) }
                countdown = 0
                val shot = camera.photo(state.quality / 100f, state.front && state.mirror)
                if (shot == null) {
                    note = "No picture: the camera is not ready"
                } else {
                    val name = state.save(shot)
                    note = "Saved $name"
                    if (state.preview) onRoute("view/$name")
                }
            }
        }
    }

    val caps = if (started) camera.caps() else CameraCaps()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        OptionBar(
            options.categories.map { OptionIcon(it.id, it.title, it.short) },
            onPick = { onRoute("settings/${options.categories[it].id}") }, modifier = Modifier.fillMaxWidth().height(48.dp),
        )
        when (mode) {
            "objects", "vr" -> Line("Object detection and face filters", "They run the detector built into the installed app; the preview below is the plain camera.")
            "face_retouch", "portrait", "night", "hdr", "auto" -> Line("Camera extension", "Vendor extensions belong to the phone's camera service; the browser captures a plain photo.")
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (failure.isNotEmpty()) Text(failure, color = LocalKitPalette.current.textPrimary, modifier = Modifier.testTag("camera_failure"))
            else camera.Preview(Modifier.fillMaxSize(), state.grid, state.front && state.mirror)
        }
        if (scanned.isNotEmpty()) ScannedValue(state.actions, scanned) { scanned = "" }
        if (note.isNotEmpty()) Text(note, color = LocalKitPalette.current.textPrimary, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
        if (caps.zoomMax > caps.zoomMin) {
            val presets = remember { ZoomState() }
            LaunchedEffect(zoom, caps.zoomMin, caps.zoomMax) { presets.update(zoom, caps.zoomMin, caps.zoomMax) }
            ZoomPresetBar(options.zoomPresets, presets, onPick = { zoom = it; camera.apply("zoom", it) })
        }
        ChipRow {
            if (caps.torch) Chip("Torch", selected = torch) { torch = !torch; camera.apply("torch", if (torch) 1f else 0f) }
            if (caps.exposureMax > caps.exposureMin) {
                Chip("EV -") { exposure = (exposure - 1f).coerceAtLeast(caps.exposureMin); camera.apply("exposureCompensation", exposure) }
                Chip("EV +") { exposure = (exposure + 1f).coerceAtMost(caps.exposureMax); camera.apply("exposureCompensation", exposure) }
            }
            Chip("Grid", selected = state.grid) { state.toggleGrid() }
            if (!video) Chip("Timer ${state.timer}s", selected = state.timer > 0) { state.cycleTimer() }
            if (video) Chip("Audio", selected = state.audio) { state.toggleAudio() }
        }
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("Gallery (${state.captures.size})", tag = "gallery") { onRoute("gallery") }
            val shutter = if (countdown > 0) "$countdown" else if (video) (if (recording) "Stop" else "Record") else if (scanning) "Capture" else "Shutter"
            Chip(shutter, selected = true, tag = "shutter") { shoot() }
            Chip("Flip", tag = "flip") { state.flip() }
        }
    }
}

/** The scan result the phone shows in its dialog, here above the shutter: an address opens, any value copies and shares. */
@Composable
private fun ScannedValue(actions: PlatformActions, value: String, onClose: () -> Unit) {
    val p = LocalKitPalette.current
    val address = textLinks(value).singleOrNull()?.takeIf { it.start == 0 && it.end == value.length }
    ScanResultCard(
        title = "Scan Result", value = value, ink = p.textPrimary, field = p.surface,
        copy = ScanAction("Copy to clipboard") { actions.copy("text", value) },
        share = ScanAction("Share QR Text") { actions.share(value) },
        open = address?.let { link -> ScanAction("Open with") { actions.openUrl(link.url) } },
    )
    Chip("Close", onClick = onClose)
}

@Composable
private fun rememberPicture(state: CameraState, camera: CameraBackend, name: String): ImageBitmap? {
    var bitmap by remember(name) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(name) { if (name.endsWith(".jpg")) bitmap = state.read(name)?.let(camera::decode) }
    return bitmap
}

private fun nameOf(file: FleetFile): String = file.path.substringAfterLast('/')

private val DETAIL_LABELS = FileDetailLabels(
    "File Name: ", "File Path: ", "File Size: ", "Resolution: ", "Duration: ", "File Created On: ", "Last Modified On: ", "Not Found",
)

/** The capture time a file of this camera carries in its name (IMG_yyyyMMdd-HHmm_n). */
private fun capturedAt(name: String): String? = Regex("_(\\d{4})(\\d{2})(\\d{2})-(\\d{2})(\\d{2})_").find(name)
    ?.destructured?.let { (y, m, d, h, min) -> "$y-$m-$d $h:$min" }

/** The captures of this browser, newest first. */
@Composable
internal fun GalleryPage(state: CameraState, camera: CameraBackend, onRoute: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize().testTag("gallery_list")) {
        item { Line("Stored in this browser", "Pictures and videos stay in this site's private storage; Download copies one to the device.") }
        if (state.captures.isEmpty()) item { Line("No captures yet", "Take a picture and it appears here") }
        items(state.captures.toList()) { file ->
            val name = nameOf(file)
            Row(Modifier.fillMaxWidth().clickable { onRoute("view/$name") }.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val picture = rememberPicture(state, camera, name)
                if (picture != null) Image(picture, name, Modifier.size(64.dp), contentScale = ContentScale.Crop)
                else Box(Modifier.size(64.dp).background(LocalKitPalette.current.surface), Alignment.Center) { Text(name.substringBefore('_'), color = LocalKitPalette.current.textSecondary) }
                Column(Modifier.weight(1f)) {
                    Text(name, color = LocalKitPalette.current.textPrimary, fontSize = 13.sp)
                    Text("${file.size / 1024} KB", color = LocalKitPalette.current.textSecondary, fontSize = 11.sp)
                }
                Chip("Download") { scope.launch { state.download(name) } }
            }
        }
    }
}

/** What a browser can do with a capture: its details, a copy on the device, and deleting it. */
private val WEB_ACTIONS = listOf(
    GalleryButton(GalleryAction.DELETE, "Delete"), GalleryButton(GalleryAction.INFO, "Info"), GalleryButton(GalleryAction.SHARE, "Download"),
)

/** One capture: the picture in the gallery's pager (a video is downloaded to be played), older and newer, download and delete. */
@Composable
internal fun ViewerPage(state: CameraState, camera: CameraBackend, arg: String, onRoute: (String) -> Unit) {
    // `view/<name>/info` is the capture's File Details
    val name = arg.substringBefore('/')
    val info = arg.substringAfter('/', "") == "info"
    val scope = rememberCoroutineScope()
    val names = state.captures.map(::nameOf)
    val at = names.indexOf(name)
    var deleting by remember(name) { mutableStateOf(false) }
    val ink = LocalKitPalette.current.textPrimary
    val screen = remember { GalleryScreenState(at.coerceAtLeast(0)) }
    // the address and the pager follow each other: Newer and Older turn the page, a swipe writes the address
    LaunchedEffect(at) { if (at >= 0 && screen.current != at) screen.jumpTo(at) }
    LaunchedEffect(screen.current) { names.getOrNull(screen.current)?.let { if (at >= 0 && it != name) onRoute("view/$it") } }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            val file = state.captures.getOrNull(at)
            if (info && file != null) {
                val picture = rememberPicture(state, camera, name)
                val details = FileDetails(
                    name = name, path = "Stored in this browser: captures/$name", bytes = file.size,
                    resolution = picture?.let { "${it.width}x${it.height}" }, video = !name.endsWith(".jpg"), durationText = null,
                    created = capturedAt(name), modified = null,
                )
                FileDetailsCard(fileDetailRows(details, DETAIL_LABELS), LocalKitPalette.current.textPrimary)
            } else if (at < 0) Text("No such capture", color = ink)
            else GalleryPager(
                names.map { GallerySlideItem(it, !it.endsWith(".jpg"), if (it.endsWith(".jpg")) "Loading" else "A video: download it to play it") },
                screen, GalleryWords("Preview", "Play video"), GalleryEvents(), Modifier.fillMaxSize(),
            ) { key -> if (key.endsWith(".jpg")) state.read(key)?.let(camera::decode) else null }
        }
        ChipRow {
            Chip("Gallery") { onRoute("gallery") }
            if (at > 0) Chip("Newer") { onRoute("view/${names[at - 1]}") }
            if (at >= 0 && at < names.lastIndex) Chip("Older") { onRoute("view/${names[at + 1]}") }
        }
        if (at >= 0 && deleting) {
            DeleteConfirm(
                "Are you sure?", "Do you really want to delete this file ($name)?", "Delete", "Cancel", ink, LocalKitPalette.current.accent,
                onDelete = { deleting = false; scope.launch { state.delete(name); onRoute("gallery") } },
                onCancel = { deleting = false },
            )
        } else if (at >= 0) {
            GalleryToolbar(WEB_ACTIONS, ink, "More Options") {
                when (it) {
                    GalleryAction.INFO -> onRoute(if (info) "view/$name" else "view/$name/info")
                    GalleryAction.SHARE -> scope.launch { state.download(name) }
                    GalleryAction.DELETE -> deleting = true
                    GalleryAction.EDIT, GalleryAction.EDIT_WITH, GalleryAction.SCAN_CONTENTS -> Unit
                }
            }
        }
    }
}

/** Every declared option category with every option: a control where the browser can do it, the reason where it cannot. */
@Composable
internal fun SettingsPage(state: CameraState, camera: CameraBackend, options: Options, open: String, onRoute: (String) -> Unit) {
    val current = open.ifEmpty { options.categories.firstOrNull()?.id.orEmpty() }
    // the camera's own categories, then the fleet-default tail every app's Configs strip ends with
    val tabs = remember(options) { FleetConfigsExtensions.withTail(options.categories.map { NavPage(it.id, it.short, "settings") }) }
    Column(Modifier.fillMaxSize()) {
        NavBarTopSecondRow(tabs, current, onSelect = { onRoute("settings/${it.id}") }, dark = true, underTopChrome = false)
        if (isFleetConfigsPage(current)) {
            FleetConfigsPageBody(current, onAppConfigs = { onRoute("settings") })
            return@Column
        }
        val category = options.categories.firstOrNull { it.id == current }
        Column(Modifier.fillMaxSize().testTag("settings:$current")) {
            Line(category?.title ?: "No such category")
            val rows = category?.options.orEmpty().map { webOption(state, it, onRoute) }
            OptionList(rows.map { it.first }, LocalKitPalette.current.textPrimary, Modifier.weight(1f)) { rows[it].second() }
        }
    }
}

/** An option in the browser: its value and what a tap does, or why the browser leaves it alone. */
private fun webOption(state: CameraState, option: OptionRow, onRoute: (String) -> Unit): Pair<OptionState, () -> Unit> {
    fun on(value: Boolean) = if (value) "On" else "Off"
    fun acts(value: String, sub: String = "", run: () -> Unit) =
        OptionState(option.name, listOf(value, sub).filter { it.isNotEmpty() }.joinToString(". "), true) to run
    fun fixed(why: String) = OptionState(option.name, why, false) to {}
    val viewfinder = { onRoute("camera") }
    return when (option.action) {
        "grid" -> acts(on(state.grid)) { state.toggleGrid() }
        "timer" -> acts("${state.timer}s") { state.cycleTimer() }
        "audio" -> acts(on(state.audio), "Recorded with the video") { state.toggleAudio() }
        "photo_quality" -> acts("${state.quality}%", "JPEG quality") { state.cycleQuality() }
        "video_quality" -> acts("${state.videoMbps} Mbps", "Video bit rate") { state.cycleVideo() }
        "save_image_preview" -> acts(on(state.preview), "Open the picture after it is taken") { state.togglePreview() }
        "flip" -> acts("Flip", if (state.front) "Front camera" else "Back camera") { state.flip() }
        "self_illum" -> acts(on(state.mirror), "Mirror the front camera") { state.toggleMirror() }
        "gallery" -> acts("Open") { onRoute("gallery") }
        "zoom", "torch", "exposure_comp" -> acts("Viewfinder", "On the viewfinder, when this camera reports it", viewfinder)
        "mode_auto", "mode_night", "mode_portrait", "hdr", "mode_scene" -> acts("Viewfinder", "The phone's camera extensions", viewfinder)
        "strip_exif" -> fixed("Always: a picture taken in a browser carries no EXIF data")
        "" -> fixed(option.reason.ifEmpty { "Always on in the installed app" })
        else -> fixed("Set in the installed app")
    }
}
