package com.diegonmarcos.cgomniverse.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cgomniverse.Avatar
import com.diegonmarcos.cgomniverse.AvatarSpec
import com.diegonmarcos.cgomniverse.GraphicsStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.diegonmarcos.cgomniverse.parseObject
import com.diegonmarcos.cgomniverse.str
import com.diegonmarcos.cgomniverse.bool
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.delay
import com.diegonmarcos.superapp.cgc.AiAnswer
import com.diegonmarcos.superapp.cgc.AiResult
import com.diegonmarcos.superapp.cgc.CgcCategory
import com.diegonmarcos.superapp.cgc.CgcOption
import com.diegonmarcos.superapp.cgc.CgcSpec

/** Where the configuration is kept: its own small store, the one file Android's backup rules (res/xml) take. */
const val AVATAR_PREFS = "avatar"
private const val AVATAR_KEY = "config"

/** The editor's test tags (Tags in AppShell keeps the page's and the scene's). */
object AvatarTags {
    const val HOME = "avatar_home"
    const val ROTATE = "avatar_rotate"
    const val EXPORT = "avatar_export"
    const val EXPORT_GLB = "avatar_export_glb"
    const val EXPORT_PNG = "avatar_export_png"
    const val AI = "avatar_ai"
    const val SHEET = "avatar_sheet"
    const val HANDLE = "avatar_sheet_handle"
    const val LOADING = "avatar_loading"
    const val TOOLS = "avatar_tools"
    const val DEBUG = "avatar_debug"
    const val DEBUG_PANEL = "avatar_debug_panel"
    const val STATS = "avatar_stats"
    const val STATS_HUD = "avatar_stats_hud"
    fun category(id: String) = "avatar_cat_$id"
    fun card(category: String, id: String) = "avatar_card_${category}_$id"
}

// MetaPerson Creator's mobile layout and palette, replicated (layout only: no code or asset of theirs is used).
private val Scene = Color(0xFF121212)
private val SheetBg = Color(0xFF242424)
private val BarBg = Color(0xFF1B1B1B)
private val Chip = Color(0xFF2E2E2E)
private val Purple = Brush.linearGradient(listOf(Color(0xFF7A2FF7), Color(0xFFB13FE0)))
private val CardWhite = Color(0xFFFFFFFF)
private val Muted = Color(0xFF9A9A9A)

/** The declared icon names of data/avatar.json to their glyphs. */
private fun iconFor(name: String): ImageVector = when (name) {
    "outfit" -> Icons.Filled.Checkroom
    "body" -> Icons.Filled.AccessibilityNew
    "skin" -> Icons.Filled.Palette
    "features" -> Icons.Filled.LocalFlorist
    "head" -> Icons.Filled.Face
    "hair" -> Icons.Filled.ContentCut
    "glasses" -> Icons.Filled.Visibility
    "presets" -> Icons.Filled.Groups
    "animations" -> Icons.AutoMirrored.Filled.DirectionsRun
    "background" -> Icons.Filled.Landscape
    else -> Icons.Filled.AutoAwesome
}

/**
 * The Avatar editor, laid out like MetaPerson Creator's mobile editor: the owner's avatar full screen on a dark stage
 * (libs:cgc-3d over three.js in a WEB_WORLD view: drag rotates, pinch zooms), a collapsible toolbar at the bottom (Home, AI, Rotate, Export
 * GLB / PNG, Debugger, graphics Stats HUD), over it a sheet (drag handle, the category's title, a row of option cards) and a bar of
 * category icons (the 3D Background picker is one of them). Everything shown comes from data/avatar.json; a category without an engine yet shows its cards as coming soon. Every
 * change is saved at once and announced to Android's backup.
 */
@Composable
fun AvatarPage() {
    val density = LocalDensity.current
    val spec = Avatar.declared
    // #1373 launch freeze: nothing heavy on the main thread. The store is read off it (the defaults show meanwhile) and
    // the scene is created only after the page's first frame is on screen, behind the loading state.
    val store = LocalAppPlatform.current.kv(AVATAR_PREFS)
    var restored by remember { mutableStateOf(false) }
    val services = rememberAvatarServices()
    val scope = rememberCoroutineScope()
    var cfg by remember { mutableStateOf(Avatar.load(spec, null)) }
    var showScene by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val saved = withContext(Dispatchers.Default) { store.getString(AVATAR_KEY) }
        cfg = Avatar.load(spec, saved); restored = true
    }
    LaunchedEffect(Unit) { withFrameNanos { }; withFrameNanos { }; showScene = true }
    var catId by rememberSaveable { mutableStateOf(spec.categories.lastOrNull()?.id.orEmpty()) }
    var sheetOpen by rememberSaveable { mutableStateOf(true) }
    var exportOpen by remember { mutableStateOf(false) }
    var aiOpen by remember { mutableStateOf(false) }
    var toolsOpen by rememberSaveable { mutableStateOf(true) }
    var statsOn by rememberSaveable { mutableStateOf(false) }
    var debugOpen by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<GraphicsStats.Stats?>(null) }
    var events by remember { mutableStateOf(listOf<String>()) }
    var scene by remember { mutableStateOf<AvatarScene?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var rotating by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var bottomPx by remember { mutableStateOf(0) }
    var hudPx by remember { mutableStateOf(0) }
    fun css(px: Int) = (px / density.density).toInt()

    fun update(next: Map<String, String>) {
        if (next == cfg) return
        cfg = next
        if (restored) store.putString(AVATAR_KEY, Avatar.save(next))
        services.changed()
    }
    fun js(code: String) { scene?.run("window.cgc&&($code)") }

    LaunchedEffect(cfg, loaded) { if (loaded) js("window.cgc.apply(" + JsonPrimitive(Avatar.sceneOps(spec, cfg)).toString() + ")") }
    // the tools moved into the bottom bar: nothing is pinned at the top any more, the bar's height (toolbar included) is the bottom inset
    LaunchedEffect(bottomPx, loaded) {
        if (loaded && controlsOverScene) js("window.cgc.apply({insets:{top:0,bottom:${css(bottomPx)}}})")
    }
    // the debug HUD / panel poll cgc.js stats() twice a second while shown (three.js renderer.info, free and exact)
    LaunchedEffect(statsOn, debugOpen, loaded) {
        if (!loaded || !(statsOn || debugOpen)) return@LaunchedEffect
        while (true) {
            scene?.stats { stats = GraphicsStats.parseAvatar(it) }
            delay(500)
        }
    }
    LaunchedEffect(note) { if (note != null) { delay(2600); note = null } }

    fun onSceneEvent(json: String) {
        val e = parseObject(json) ?: return
        events = (events + e.toString().take(90)).takeLast(8)
        when (e.str("type")) {
            "loaded" -> loaded = true
            "reset" -> loaded = false
            "camera" -> rotating = e.bool("autoRotate")
            "stored" -> note = spec.text("saved") + ": " + e.str("name")
            "store_failed", "error" -> note = spec.text("ai_failed")
        }
    }

    Box(Modifier.fillMaxSize().background(Scene).testTag(Tags.AVATAR)) {
        if (showScene) PlatformAvatarScene(
            spec, bottomCss = { css(bottomPx) }, onScene = { scene = it }, onEvent = ::onSceneEvent,
            modifier = sceneModifier(with(density) { (if (statsOn) hudPx else 0).toDp() }, with(density) { bottomPx.toDp() }, aiOpen || debugOpen)
                .testTag(Tags.AVATAR_SCENE),
        )
        if (!loaded) Column(
            Modifier.align(Alignment.Center).testTag(AvatarTags.LOADING),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(color = Color(0xFFB13FE0), strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
            Text(spec.text("loading"), color = Muted, fontSize = 13.sp)
        }

        // bottom: the sheet (handle, title, cards) over the category bar
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bottomPx = it.height }) {
            val cat = spec.category(catId)
            // the former top icons as a small collapsible toolbar above the sheet (collapsed: just the chevron). Tags are unchanged.
            if (exportOpen && toolsOpen) Row(Modifier.align(Alignment.End).padding(end = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PurplePill(spec.text("export_glb"), AvatarTags.EXPORT_GLB) { exportOpen = false; js("window.cgc.exportGLB('avatar.glb')") }
                PurplePill(spec.text("export_png"), AvatarTags.EXPORT_PNG) { exportOpen = false; js("window.cgc.snapshotPNG('avatar.png')") }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (toolsOpen) {
                    SquareButton(Icons.Outlined.Home, spec.text("home"), AvatarTags.HOME) { exportOpen = false; js("window.cgc.apply({camera:'reset'})") }
                    if (spec.ai != null) SquareButton(Icons.Filled.AutoAwesome, spec.text("ai"), AvatarTags.AI) { aiOpen = !aiOpen; exportOpen = false }
                    SquareButton(Icons.Filled.Autorenew, spec.text("rotate"), AvatarTags.ROTATE, active = rotating) {
                        js("window.cgc.apply({autoRotate:${!rotating}})")
                    }
                    SquareButton(Icons.Filled.FileDownload, spec.text("export"), AvatarTags.EXPORT, active = exportOpen) { exportOpen = !exportOpen }
                    SquareButton(Icons.Filled.BugReport, spec.text("debug"), AvatarTags.DEBUG, active = debugOpen) { debugOpen = !debugOpen }
                    SquareButton(Icons.Filled.Speed, spec.text("stats"), AvatarTags.STATS, active = statsOn) { statsOn = !statsOn }
                }
                Spacer(Modifier.weight(1f))
                SquareButton(if (toolsOpen) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp, spec.text("tools"), AvatarTags.TOOLS) {
                    toolsOpen = !toolsOpen; if (!toolsOpen) exportOpen = false
                }
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(SheetBg)
                    .testTag(AvatarTags.SHEET),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(28.dp).testTag(AvatarTags.HANDLE)
                        .clickable { sheetOpen = !sheetOpen }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures { _, dy -> if (dy > 12) sheetOpen = false else if (dy < -12) sheetOpen = true }
                        },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(width = 44.dp, height = 5.dp).clip(CircleShape).background(Color(0xFF5A5A5A))) }
                if (sheetOpen && cat != null) {
                    Text(cat.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 24.dp, bottom = 14.dp))
                    val soon = Avatar.soon(spec, cat.id)
                    val listState = rememberLazyListState()
                    LaunchedEffect(cat.id) {
                        val i = cat.options.indexOfFirst { it.id == cfg[cat.id] }
                        if (i > 0) listState.scrollToItem(i)
                    }
                    LazyRow(
                        state = listState, contentPadding = PaddingValues(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(cat.options, key = { it.id }) { o ->
                            OptionCard(spec, cat, o, selected = !soon && cfg[cat.id] == o.id, soon = soon) {
                                update(Avatar.set(spec, cfg, cat.id, o.id))
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
            Row(
                Modifier.fillMaxWidth().background(BarBg).padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // one equal slot per category, so all ten fit a 360 dp phone (fixed 44 dp tiles pushed the last off-screen)
                spec.categories.forEach { c ->
                    val on = c.id == catId
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(if (spec.categories.size > 9) 34.dp else 40.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Color.Black else Color.Transparent)
                                .clickable { catId = c.id; sheetOpen = true }.testTag(AvatarTags.category(c.id)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(iconFor(c.icon), contentDescription = c.label, tint = Color.White, modifier = Modifier.size(if (spec.categories.size > 9) 22.dp else 26.dp)) }
                    }
                }
            }
        }

        if (aiOpen && spec.ai != null) {
            AiPanel(spec, services, Modifier.align(Alignment.TopCenter).padding(top = 24.dp, start = 16.dp, end = 16.dp),
                onClose = { aiOpen = false }) { text, done ->
                scope.launch {
                    val a = services.ask(spec, cfg, text)
                    val r = a.result
                    val road = when (a.road) {
                        AiAnswer.ROAD_ENGINE -> " · " + spec.text("ai_via_engine")
                        AiAnswer.ROAD_OWN_KEY -> " · " + spec.text("ai_via_key")
                        else -> ""
                    }
                    when (r) {
                        is AiResult.Applied -> {
                            update(r.config)
                            r.applied.keys.lastOrNull()?.let { catId = it }
                            done(spec.text("ai_applied") + road + ": " + r.applied.entries.joinToString { it.key + " " + it.value }.ifEmpty { "-" })
                        }
                        AiResult.NoKey -> done(a.engineWhy?.let { spec.text("ai_engine_skipped") + " (" + it + "). " }.orEmpty() + spec.text("ai_no_key"))
                        else -> done(spec.text("ai_failed") + road + " (" + r::class.simpleName + (if (r is AiResult.Http) " " + r.code else "") + ")")
                    }
                }
            }
        }

        if (statsOn) StatsHud(stats, Modifier.align(Alignment.TopStart).onSizeChanged { hudPx = it.height }.padding(start = 10.dp, top = 10.dp).testTag(AvatarTags.STATS_HUD))
        if (debugOpen) Column(
            Modifier.align(Alignment.TopCenter).padding(top = 24.dp, start = 16.dp, end = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Color(0xE61B1B1B)).padding(14.dp).testTag(AvatarTags.DEBUG_PANEL),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(spec.text("debug"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("×", color = Muted, fontSize = 22.sp, modifier = Modifier.clickable { debugOpen = false }.padding(horizontal = 8.dp))
            }
            GraphicsStats.lines(stats).forEach { Text(it, color = Color(0xFFB6FFB6), fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
            Text("scene events", color = Muted, fontSize = 11.sp)
            events.takeLast(5).forEach { Text(it, color = Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1) }
        }

        note?.let {
            Text(
                it, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(if (controlsOverScene) Alignment.Center else Alignment.TopCenter).clip(RoundedCornerShape(12.dp)).background(Color(0xE6303030))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/** The scene fills the page; where nothing may be drawn over it, it keeps clear of the HUD and the sheet and gives way to an open panel. */
private fun sceneModifier(top: Dp, bottom: Dp, panelOpen: Boolean): Modifier = when {
    controlsOverScene -> Modifier.fillMaxSize()
    panelOpen -> Modifier.size(0.dp)
    else -> Modifier.fillMaxSize().padding(top = top, bottom = bottom)
}

/** The geeky HUD: dark translucent monospace, never takes a touch (the scene stays draggable beneath it). */
@Composable
private fun StatsHud(s: GraphicsStats.Stats?, modifier: Modifier) {
    Column(modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 6.dp)) {
        GraphicsStats.lines(s).forEach { Text(it, color = Color(0xFFB6FFB6), fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1) }
    }
}

@Composable
private fun SquareButton(icon: ImageVector, label: String, tag: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).then(if (active) Modifier.background(Purple) else Modifier.background(Chip))
            .clickable(onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp)) }
}

@Composable
private fun PurplePill(label: String, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.width(72.dp).height(44.dp).clip(RoundedCornerShape(14.dp)).background(Purple).clickable(onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}

/** One option card: a white tile (the selected one purple) with the option's thumbnail or colour, or its label. */
@Composable
private fun OptionCard(spec: AvatarSpec, cat: CgcCategory, o: CgcOption, selected: Boolean, soon: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.size(86.dp).clip(shape)
            .then(if (selected) Modifier.background(Purple) else Modifier.background(if (soon) Color(0xFFE6E6E6) else CardWhite))
            .clickable(enabled = !soon, onClick = onClick).testTag(AvatarTags.card(cat.id, o.id)),
        contentAlignment = Alignment.Center,
    ) {
        val img = avatarThumb(o.thumb)
        val isColor = cat.kind == CgcSpec.KIND_COLOR || cat.kind == CgcSpec.KIND_TINT
        when {
            img != null -> Image(img, contentDescription = o.label, modifier = Modifier.fillMaxSize().padding(4.dp).alpha(if (soon) 0.35f else 1f))
            isColor -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val c = o.color
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(if (c != null) hexColor(c) else Color.Transparent)
                        .border(2.dp, if (c == null) Color(0xFFBDBDBD) else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (c == null) Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Color(0xFF8A8A8A), modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.height(6.dp))
                Text(o.label, color = if (selected) Color.White else Color(0xFF444444), fontSize = 11.sp)
            }
            else -> Text(o.label, color = if (selected) Color.White else Color(0xFF333333).copy(alpha = if (soon) 0.5f else 1f),
                fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        }
        if (soon) Text(
            spec.text("soon"), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).clip(RoundedCornerShape(6.dp))
                .background(Color(0xCC7A2FF7)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * "Describe your avatar": the free text, the user's own OpenRouter key (stored encrypted, never shown again), the result. #2217 A5:
 * the Decisions Engine makes the call first (it holds the fleet key), so the own key is optional: it answers only when the engine
 * did not make the call, and the result names the road that answered.
 */
@Composable
private fun AiPanel(spec: AvatarSpec, keys: AvatarServices, modifier: Modifier, onClose: () -> Unit, run: (String, (String) -> Unit) -> Unit) {
    val slot = spec.ai?.keySlot.orEmpty()
    var text by rememberSaveable { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(false) }
    LaunchedEffect(slot) { hasKey = withContext(Dispatchers.Default) { keys.hasKey(slot) } } // Keystore off the main thread
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SheetBg).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(spec.text("ai"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("×", color = Muted, fontSize = 22.sp, modifier = Modifier.clickable(onClick = onClose).padding(horizontal = 6.dp))
        }
        val needsPhone = keys.aiNeedsPhone
        if (needsPhone != null) Text(needsPhone, color = Muted, fontSize = 12.sp) else {
            OutlinedTextField(value = text, onValueChange = { text = it }, placeholder = { Text(spec.text("ai_hint")) },
                modifier = Modifier.fillMaxWidth(), minLines = 2)
            if (hasKey) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(spec.text("ai_key_saved"), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text(spec.text("ai_key_clear"), color = Color(0xFFB98CFF), fontSize = 12.sp,
                        modifier = Modifier.clickable { keys.clearKey(slot); hasKey = false })
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text(spec.text("ai_key")) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.weight(1f))
                    Box(Modifier.height(48.dp).clip(RoundedCornerShape(14.dp)).background(Purple)
                        .clickable { if (keys.saveKey(slot, key)) { key = ""; hasKey = true } }.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center) { Text(spec.text("ai_key_save"), color = Color.White, fontSize = 13.sp) }
                }
            }
            Box(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(Purple)
                    .clickable(enabled = !busy && text.isNotBlank()) {
                        busy = true; status = spec.text("ai_working")
                        run(text) { status = it; busy = false }
                    },
                contentAlignment = Alignment.Center,
            ) { Text(spec.text("ai_go"), color = Color.White, fontWeight = FontWeight.Bold) }
            status?.let { Text(it, color = Muted, fontSize = 12.sp) }
        }
    }
}

/** "#RRGGBB" or "#AARRGGBB" of data/avatar.json. */
internal fun hexColor(hex: String): Color = hex.removePrefix("#").let { Color((if (it.length == 6) "FF$it" else it).toLong(16)) }
