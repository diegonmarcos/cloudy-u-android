package com.diegonmarcos.cloudme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.diegonmarcos.fleet.platform.FleetReply
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

object HeritageTags {
    const val TREE = "heritage_tree"
    const val FAN = "heritage_fan"
    const val JSON = "heritage_json"
    const val EDITOR = "heritage_editor"
    const val EMPTY = "heritage_empty"
    const val SEARCH = "heritage_search"
    const val STATUS = "heritage_status"
    fun card(id: String) = "heritage_card_$id"
    fun tab(view: String) = "heritage_tab_$view"
}

/** A file the phone's picker returned: [text] null when it could not be read; [toEditor] loads it into the JSON editor instead of storing it. */
class HeritageIncoming(val text: String?, val toEditor: Boolean)

private val Canvas0 = Color(0xFF0B0F17)
private val Header = Color(0xFF111827)
private val Elevated = Color(0xFF161F30)
private val CardBg = Color(0xFF151D2E)
private val CardGray = Color(0xFF121824)
private val Input = Color(0xFF0D1320)
private val Line = Color(0xFF334155)
private val Ink = Color(0xFFE2E8F0)
private val Sub = Color(0xFF94A3B8)
private val Muted = Color(0xFF64748B)
private val Amber = Color(0xFFF59E0B)
private val Male = Color(0xFF38BDF8)
private val Female = Color(0xFFF472B6)
private val Alive = Color(0xFF10B981)
private val Danger = Color(0xFFFB7185)

private val PRESETS = listOf(
    Triple("Ocean Blue & Rose", "#0ea5e9", "#f43f5e"), Triple("Emerald & Amber", "#10b981", "#f59e0b"), Triple("Indigo & Coral", "#6366f1", "#fb7185"),
    Triple("Teal & Violet", "#14b8a6", "#a855f7"), Triple("Cobalt & Gold", "#3b82f6", "#eab308"),
)

private fun Hsl.color() = Color.hsl(h, s / 100f, l / 100f)
private fun Hsl.fill() = Color.hsl(h, min(65f, s * 0.65f) / 100f, max(14f, min(25f, l * 0.35f)) / 100f)
private fun hexColor(hex: String) = Color(0xFF000000 or (hex.removePrefix("#").toLongOrNull(16) ?: 0L))

/** The published copy of the tree: [cached] is the last one read, [fetch] the current one (throws with the reason), [keep] caches it. */
class HeritageSource(val cached: () -> String?, val fetch: suspend () -> String, val keep: (String) -> Unit)

/** #2467 the published tree: [url] is public, read with no credential; [fallback] (the private copy, null where no credential reaches it) only when that fails. */
suspend fun heritageFetch(url: String, get: suspend (String) -> FleetReply, fallback: suspend () -> String? = { null }): String {
    val r = get(url)
    if (r.ok) return r.body
    return fallback() ?: error(if (r.code < 0) r.body else "HTTP ${r.code}")
}

/**
 * #2467 the Heritage page: the attachment's Tree, Fan and JSON views. [source] is read at start; [stored] holds the phone's
 * edits, merged over it, and [save] keeps them on this phone only; [pick] asks for a JSON file (the answer comes back as
 * [incoming]); [export] writes one.
 */
@Composable
fun HeritageScreen(
    stored: () -> String?,
    save: (String) -> Unit,
    pick: (toEditor: Boolean) -> Unit,
    export: (String) -> Unit,
    incoming: HeritageIncoming?,
    modifier: Modifier = Modifier,
    source: HeritageSource? = null,
) {
    var loading by remember { mutableStateOf(true) }
    var doc by remember { mutableStateOf<HeritageDoc?>(null) }
    var error by remember { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf("tree") }
    var gens by rememberSaveable { mutableStateOf(6) }
    var colorMode by rememberSaveable { mutableStateOf(false) }
    var father by rememberSaveable { mutableStateOf(PRESETS[0].second) }
    var mother by rememberSaveable { mutableStateOf(PRESETS[0].third) }
    var query by remember { mutableStateOf("") }
    var hit by remember { mutableStateOf<String?>(null) }
    var centerOn by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf("") }
    var editor by remember { mutableStateOf("") }

    fun apply(next: HeritageDoc, say: String = "") {
        doc = next
        error = ""
        save(next.encode())
        if (view == "json") editor = next.encode()
        if (say.isNotEmpty()) toast = say
    }

    LaunchedEffect(Unit) {
        fun read(text: () -> String?) = runCatching { text()?.let(HeritageDoc::parse) }
        val mine = read(stored).onFailure { error = "The stored tree is unreadable: ${it.message}" }.getOrNull()
        val base = source?.let { read(it.cached).getOrNull() }
        doc = mine ?: base
        editor = doc?.encode().orEmpty()
        loading = source != null && doc == null
        if (source == null) return@LaunchedEffect
        try {
            val text = source.fetch()
            val theirs = HeritageDoc.parse(text)
            val shown = doc?.encode().orEmpty()
            // read again: an edit may have been saved while the fetch ran
            val edited = read(stored).getOrNull()
            val next = if (edited == null) theirs else HeritageDoc.merge(base, edited, theirs)
            if (edited != null) save(next.encode())
            source.keep(text)
            doc = next
            if (editor == shown) editor = next.encode()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "Not loaded from cloud-me-pub-shared: ${e.message?.lineSequence()?.first()}"
        }
        loading = false
    }
    LaunchedEffect(incoming) {
        val file = incoming ?: return@LaunchedEffect
        val text = file.text
        if (text == null) { error = "Not imported: unreadable file"; return@LaunchedEffect }
        if (file.toEditor) { editor = text; toast = "Loaded: tap Apply Changes" }
        else runCatching { HeritageDoc.parse(text) }.onSuccess { apply(it, "Imported") }.onFailure { error = "Not imported: ${it.message}" }
    }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(2200); toast = "" } }

    fun show(next: String) {
        if (next == "json") editor = doc?.encode().orEmpty()
        view = next
    }

    Box(modifier.fillMaxSize().background(Canvas0)) {
        val d = doc
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().background(Header).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Family Tree", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    if (d != null) Text("${d.people.size} people", color = Sub, fontSize = 11.sp)
                    Spacer(Modifier.weight(1f))
                    listOf("tree" to "Tree View", "fan" to "Fan View", "json" to "JSON").forEach { (id, label) ->
                        Chip(label, on = view == id, Modifier.testTag(HeritageTags.tab(id))) { show(id) }
                    }
                }
                if (d != null) {
                    Field(query, { query = it; if (it.isBlank()) hit = null }, "Find a person...", Modifier.fillMaxWidth().testTag(HeritageTags.SEARCH))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Menu("Family", d.familyNames + ("__new__" to "+ Create New Family..."), d.activeId) {
                            hit = null
                            apply(if (it == "__new__") d.newFamily() else d.switchFamily(it))
                        }
                        Menu("Focus", d.people.values.sortedBy { it.name.lowercase() }.map { it.id to it.label }, d.focusId) { hit = null; apply(d.focus(it)) }
                        if (view == "fan") {
                            Menu("Generations", (4..7).map { "$it" to "$it" }, "$gens") { gens = it.toInt() }
                            Chip(if (colorMode) "Color Mode" else "Classic", on = colorMode) { colorMode = !colorMode }
                        }
                        Chip("Import data", on = false) { pick(false) }
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip("Import data", on = false) { pick(false) } }
                Text("heritage.data.json (cloud-me-pub-shared), loaded at start. Edits are saved on this device only.", color = Muted, fontSize = 10.sp)
                if (error.isNotEmpty()) Text(error, color = Danger, fontSize = 12.sp, modifier = Modifier.testTag(HeritageTags.STATUS))
                val hits = if (d == null || query.isBlank() || hit != null && d.person(hit)?.label == query) emptyList() else {
                    val q = query.trim().lowercase()
                    d.people.values.filter { q in it.name.lowercase() || q in it.firstName.lowercase() }.take(12)
                }
                if (hits.isNotEmpty()) Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    hits.forEach { p ->
                        Row(Modifier.fillMaxWidth().clickable { hit = p.id; query = p.label; centerOn = p.id; if (view == "json") show("tree") }.padding(8.dp)) {
                            Text(p.label, color = Ink, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text(p.birthYear.ifEmpty { if (p.alive) "Alive" else "Deceased" }, color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> Center { Text("Loading the family tree...", color = Sub) }
                    view == "json" -> JsonView(editor, { editor = it }, d, pick, export) { next -> apply(next, "Applied JSON changes") }
                    d == null -> Center {
                        Column(Modifier.testTag(HeritageTags.EMPTY).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("No family tree on this phone", color = Ink, fontWeight = FontWeight.Bold)
                            Text("heritage.data.json of cloud-me-pub-shared loads at start, or import the file.", color = Sub, fontSize = 12.sp, textAlign = TextAlign.Center)
                            Chip("Import data", on = true) { pick(false) }
                            Chip("Create New Family", on = false) { apply(HeritageDoc.blank()) }
                        }
                    }
                    else -> Stage(
                        d, view == "fan", gens, colorMode, father, mother, hit, centerOn, { centerOn = null },
                        onColors = { f, m -> father = f; mother = m },
                        onPerson = { editing = it },
                        onAddParent = { child, female -> d.addParent(child, female).let { apply(it.doc, "Added " + if (female) "Mother" else "Father"); editing = it.id } },
                    )
                }
            }
        }
        if (toast.isNotEmpty()) Text(
            toast, color = Color.White, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp).clip(RoundedCornerShape(50)).background(Color(0xFF1E293B)).padding(horizontal = 14.dp, vertical = 7.dp),
        )
        val id = editing
        val p = d?.person(id)
        if (d != null && id != null && p != null) PersonSheet(
            p,
            onClose = { editing = null },
            onFocus = { editing = null; apply(d.focus(id), "Focus updated") },
            onFather = { d.addParent(id, false).let { apply(it.doc, "Added Father"); editing = it.id } },
            onMother = { d.addParent(id, true).let { apply(it.doc, "Added Mother"); editing = it.id } },
            onSpouse = { d.addSpouse(id).let { apply(it.doc, "Added Spouse"); editing = it.id } },
            onChild = { d.addChild(id).let { apply(it.doc, "Added Child"); editing = it.id } },
            onDelete = { val next = d.delete(id); if (next == null) toast = "Select another Focus person first" else { editing = null; apply(next, "Deleted person") }; Unit },
            onSave = { editing = null; apply(d.save(id, it), "Saved") },
        )
    }
}

@Composable
private fun Center(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }

@Composable
private fun Chip(label: String, on: Boolean, modifier: Modifier = Modifier, color: Color = Ink, onClick: () -> Unit) {
    Text(
        label, color = if (on) Amber else color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(7.dp)).background(if (on) Amber.copy(alpha = 0.16f) else Elevated)
            .border(1.dp, if (on) Amber.copy(alpha = 0.45f) else Line, RoundedCornerShape(7.dp)).clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 6.dp),
    )
}

@Composable
private fun Menu(label: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Chip("$label: ${options.firstOrNull { it.first == selected }?.second.orEmpty()} ▾", on = false, Modifier.widthIn(max = 260.dp)) { open = true }
        DropdownMenu(open, { open = false }) {
            options.forEach { (id, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(id) }) }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    BasicTextField(
        value, onChange, singleLine = true, textStyle = TextStyle(color = Ink, fontSize = 13.sp), cursorBrush = SolidColor(Amber),
        modifier = modifier.clip(RoundedCornerShape(7.dp)).background(Input).border(1.dp, Line, RoundedCornerShape(7.dp)).padding(horizontal = 9.dp, vertical = 7.dp),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = Muted, fontSize = 13.sp); inner() } },
    )
}

// ---- the pan and zoom stage (tree and fan) ----

/** Screen = (tx, ty) + layout units * density * s. */
private data class View2(val tx: Float, val ty: Float, val s: Float)

private fun View2.zoom(factor: Float, around: Offset, pan: Offset = Offset.Zero): View2 {
    val ns = (s * factor).coerceIn(0.0005f, 4f)
    return View2(around.x - (around.x - tx) * ns / s + pan.x, around.y - (around.y - ty) * ns / s + pan.y, ns)
}

@Composable
private fun Stage(
    doc: HeritageDoc, fan: Boolean, gens: Int, colorMode: Boolean, father: String, mother: String, hit: String?, centerOn: String?, centered: () -> Unit,
    onColors: (String, String) -> Unit, onPerson: (String) -> Unit, onAddParent: (child: String, female: Boolean) -> Unit,
) {
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    var tf by remember { mutableStateOf(View2(0f, 0f, 1f)) }
    var palette by remember { mutableStateOf(false) }
    var tip by remember { mutableStateOf<String?>(null) }
    var fitTick by remember { mutableStateOf(0) }
    val layout = remember(doc) { treeLayout(doc) }
    val ped = remember(doc) { pedigree(doc) }
    val slots = remember(doc, gens) { fanSlots(doc, gens) }
    val outer = FAN_RINGS[gens - 1].second
    // the fan's centre inside its box of [boxW] x [boxH]
    val cx = outer + 50
    val boxW = if (fan) (outer + 50) * 2 else layout.width
    val boxH = if (fan) outer + 220 else layout.height

    fun fit() {
        if (size.width == 0) return
        val bw = max(120f, boxW) * density
        val bh = max(120f, boxH) * density
        val s = min(1.2f, min((size.width - 32 * density) / bw, (size.height - 32 * density) / bh)).coerceAtLeast(0.0005f)
        tf = View2(size.width / 2f - boxW / 2 * density * s, size.height / 2f - boxH / 2 * density * s, s)
    }
    fun nodeOf(id: String): Pt? = if (!fan) layout.nodes[id]?.let { Pt(it.x, it.y + CARD_H / 2) } else {
        val ahn = slots.entries.firstOrNull { it.value == id }?.key
        if (ahn == null) null else if (ahn == 1) Pt(cx, cx) else {
            val g = ahn.toString(2).length
            val count = 1 shl (g - 1)
            val mid = FAN_START + (ahn - count + 0.5f) * FAN_SPAN / count
            val r = (FAN_RINGS[g - 1].first + FAN_RINGS[g - 1].second) / 2
            Pt(cx + r * cos(mid * PI.toFloat() / 180), cx + r * sin(mid * PI.toFloat() / 180))
        }
    }
    fun center(id: String, scale: Float) {
        val pt = nodeOf(id) ?: return
        tf = View2(size.width / 2f - pt.x * density * scale, size.height / 2f - pt.y * density * scale, scale)
    }

    LaunchedEffect(size, fan, doc.activeId, doc.focusId, gens, fitTick) { fit() }
    LaunchedEffect(centerOn, size) {
        if (centerOn != null && size.width > 0) { center(centerOn, max(tf.s, 0.85f)); centered() }
    }

    val measurer = rememberTextMeasurer(cacheSize = 512)
    val now by rememberUpdatedState(Triple(tf, slots, doc))
    Box(
        Modifier.fillMaxSize().clipToBounds().testTag(if (fan) HeritageTags.FAN else HeritageTags.TREE).onSizeChanged { size = it }
            .pointerInput(Unit) { detectTransformGestures { centroid, pan, zoom, _ -> tf = tf.zoom(zoom, centroid, pan); tip = null } }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type != PointerEventType.Scroll) continue
                        val c = e.changes.first()
                        tf = tf.zoom(if (c.scrollDelta.y < 0) 1.13f else 0.88f, c.position)
                        c.consume()
                    }
                }
            }
            .pointerInput(fan, gens) {
                if (!fan) return@pointerInput
                fun slotAt(at: Offset): Int? {
                    val (view, _, _) = now
                    val x = (at.x - view.tx) / (density * view.s) - cx
                    val y = (at.y - view.ty) / (density * view.s) - cx
                    return fanHit(hypot(x, y), atan2(y, x) * 180 / PI.toFloat(), gens)
                }
                detectTapGestures(
                    onLongPress = { at -> tip = slotAt(at)?.let { now.second[it] } },
                    onTap = { at ->
                        val ahn = slotAt(at) ?: return@detectTapGestures
                        val id = now.second[ahn]
                        val child = now.second[ahn / 2]
                        tip = null
                        if (id != null) onPerson(id) else if (child != null) onAddParent(child, ahn % 2 == 1)
                    },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            withTransform({ translate(tf.tx, tf.ty); scale(density * tf.s, density * tf.s, Offset.Zero) }) {
                if (fan) drawFan(doc, slots, gens, cx, colorMode, father, mother, hit, measurer)
                else drawEdges(doc, layout, ped, father, mother)
            }
        }
        if (!fan) Cards(doc, layout, ped, father, mother, hit, tf, onPerson)
        doc.person(tip)?.let { p ->
            Column(Modifier.align(Alignment.TopStart).padding(8.dp).widthIn(max = 260.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xF50F172A)).border(1.dp, Line, RoundedCornerShape(9.dp)).clickable { tip = null }.padding(10.dp)) {
                Text(p.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(marks(p), fontSize = 11.sp)
                Text(years(p), color = Sub, fontSize = 11.sp)
                Text(places(p), color = Sub, fontSize = 11.sp)
            }
        }
        if (palette) PalettePanel(father, mother, onColors, Modifier.align(Alignment.BottomEnd).padding(end = 62.dp, bottom = 90.dp)) { palette = false }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 90.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xEB111827)).border(1.dp, Line, RoundedCornerShape(11.dp)).padding(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val mid = Offset(size.width / 2f, size.height / 2f)
            Dock("🎨", "Lineage Color Palette") { palette = !palette }
            Dock("🎯", "Center on Focus") { center(doc.focusId, 0.9f) }
            Dock("⛶", "Fit All") { fitTick++ }
            Dock("+", "Zoom In") { tf = tf.zoom(1.25f, mid) }
            val pct = tf.s * 100
            Text(if (pct >= 10) "${pct.roundToInt()}%" else "${(pct * 100).roundToInt() / 100f}%", color = Sub, fontSize = 10.sp)
            Dock("−", "Zoom Out") { tf = tf.zoom(0.8f, mid) }
        }
    }
}

@Composable
private fun Dock(glyph: String, label: String, onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(7.dp)).background(Elevated).clickable(onClickLabel = label, onClick = onClick).testTag(label), contentAlignment = Alignment.Center) {
        Text(glyph, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PalettePanel(father: String, mother: String, onColors: (String, String) -> Unit, modifier: Modifier, onClose: () -> Unit) {
    Column(modifier.width(248.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xF7111827)).border(1.dp, Line, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text("Lineage Color Palette", color = Ink, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("×", color = Muted, fontSize = 18.sp, modifier = Modifier.clickable(onClick = onClose))
        }
        Menu("Preset", PRESETS.map { it.first to it.first }, PRESETS.firstOrNull { it.second == father && it.third == mother }?.first.orEmpty()) { name ->
            PRESETS.first { it.first == name }.let { onColors(it.second, it.third) }
        }
        ColorRow("Father's Line", father, listOf("F", "FF", "FM", "FFM"), father, mother) { onColors(it, mother) }
        ColorRow("Mother's Line", mother, listOf("M", "MF", "MM", "MMF"), father, mother) { onColors(father, it) }
    }
}

@Composable
private fun ColorRow(label: String, value: String, paths: List<String>, father: String, mother: String, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).background(hexColor(value)))
        Field(text, { text = it; if (it.matches(Regex("#[0-9a-fA-F]{6}"))) onChange(it.lowercase()) }, "#rrggbb", Modifier.width(86.dp))
        Column {
            Text(label, color = Sub, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                paths.forEach { Box(Modifier.size(11.dp).clip(CircleShape).background(branchShade(it, father, mother).color())) }
            }
        }
    }
}

// ---- tree view ----

private fun DrawScope.drawEdges(doc: HeritageDoc, layout: TreeLayout, ped: HeritagePedigree, father: String, mother: String) {
    fun shade(id: String?, fallback: String) = branchShade(ped.paths[id] ?: fallback, father, mother).color()
    fun line(path: Path, color: Color, pedLine: Boolean) {
        if (pedLine) {
            drawPath(path, color.copy(alpha = 0.22f), style = Stroke(7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, color, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else drawPath(path, Line, style = Stroke(1.5f, join = StrokeJoin.Round))
    }
    fun path(vararg pts: Pair<Float, Float>) = Path().apply { pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) } }
    val drawn = HashSet<String>()
    // the uncoloured lines first, so a pedigree line is never crossed out
    for (e in layout.edges.sortedBy { it.family in ped.families }) {
        val f = e.father?.let { layout.nodes[it] }
        val m = e.mother?.let { layout.nodes[it] }
        val inPed = e.family in ped.families
        if (e.couple) {
            if (f == null || m == null || !drawn.add("cp:${e.father}:${e.mother}")) continue
            val y = f.y + CARD_H / 2
            val x1 = min(f.x, m.x) + CARD_W / 2
            val x2 = max(f.x, m.x) - CARD_W / 2
            if (inPed) {
                val mid = (x1 + x2) / 2
                val cf = shade(e.father, "F")
                line(path(x1 to y, mid to y), cf, true)
                line(path(mid to y, x2 to y), shade(e.mother, "M"), true)
                drawCircle(Color(0xFFF8FAFC), 3.4f, Offset(mid, y))
                drawCircle(cf, 3.4f, Offset(mid, y), style = Stroke(1.5f))
            } else line(path(x1 to y, x2 to y), Line, false)
        } else {
            val child = e.child ?: continue
            val c = layout.nodes[child] ?: continue
            if ((f == null && m == null) || !drawn.add("ch:${e.family}:$child")) continue
            val sx = if (f != null && m != null) (f.x + m.x) / 2 else (f ?: m)!!.x
            val sy = if (f != null && m != null) f.y + CARD_H / 2 else (f ?: m)!!.y + CARD_H
            val my = if (e.collateral) c.y - 22 else sy + (c.y - sy) * 0.56f
            val pedLine = inPed && child in ped.paths
            val color = if (child == doc.focusId) Amber else shade(child, "F")
            line(path(sx to sy, sx to my, c.x to my, c.x to c.y), color, pedLine)
            if (pedLine) drawCircle(color, 3f, Offset(c.x, c.y))
        }
    }
}

@Composable
private fun Cards(doc: HeritageDoc, layout: TreeLayout, ped: HeritagePedigree, father: String, mother: String, hit: String?, tf: View2, onPerson: (String) -> Unit) {
    val base = LocalDensity.current
    val ids = layout.nodes.keys.toList()
    // a card is a fixed box: the phone's font scale does not apply inside it
    CompositionLocalProvider(LocalDensity provides Density(base.density, 1f)) {
        Layout(content = {
            ids.forEach { id ->
                val p = doc.person(id) ?: return@forEach
                val path = ped.paths[id]
                Card(p, id == doc.focusId, path != null, path?.let { branchShade(it, father, mother).color() }, id == hit) { onPerson(id) }
            }
        }) { measurables, constraints ->
            val card = Constraints.fixed(CARD_W.dp.roundToPx(), CARD_H.dp.roundToPx())
            val placed = measurables.map { it.measure(card) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placed.forEachIndexed { i, place ->
                    val at = layout.nodes.getValue(ids[i])
                    place.placeWithLayer(IntOffset.Zero) {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = tf.s
                        scaleY = tf.s
                        translationX = tf.tx + (at.x - CARD_W / 2) * density * tf.s
                        translationY = tf.ty + at.y * density * tf.s
                    }
                }
            }
        }
    }
}

private fun marks(p: HeritagePerson): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = if (p.female) Female else Male, fontWeight = FontWeight.Bold)) { append(if (p.female) "♀ " else "♂ ") }
    withStyle(SpanStyle(color = if (p.alive) Alive else Sub)) { append(if (p.alive) "● " else "✝ ") }
    append(flags(p.citizenships).ifEmpty { "🏳" })
}

private fun years(p: HeritagePerson) = "★${p.birthYear.ifEmpty { "YYYY" }} ✝${if (p.alive) "—" else p.deathYear.ifEmpty { "YYYY" }}"
private fun place(city: String, country: String) = city.ifEmpty { "City" } + "/" + isoToFlag(country).ifEmpty { "Country" }
private fun places(p: HeritagePerson) = "📍${place(p.birthCity, p.birthCountry)} 🪦${if (p.alive) "—" else place(p.deathCity, p.deathCountry)}"

@Composable
private fun Card(p: HeritagePerson, focus: Boolean, inPed: Boolean, shade: Color?, hit: Boolean, onClick: () -> Unit) {
    val gender = if (p.female) Female else Male
    val edge = when { hit || focus -> Amber; inPed -> gender; else -> Line }
    val width = if (hit || focus) 2.5f else 1.5f
    Column(
        Modifier.testTag(HeritageTags.card(p.id)).clip(RoundedCornerShape(10.dp))
            .background(if (focus) Color(0xFF1A2336) else if (inPed) CardBg else CardGray)
            .drawBehind {
                if (shade != null) drawRect(shade, size = Size(size.width, 3.dp.toPx()))
                drawRoundRect(
                    edge, cornerRadius = CornerRadius(10.dp.toPx()),
                    style = Stroke(width.dp.toPx() * 2, pathEffect = if (p.unknownAncestor) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null),
                )
            }
            .clickable(onClick = onClick).padding(horizontal = 7.dp).padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF0F172A)).border(2.dp, if (focus) Amber else if (inPed) gender else Line, CircleShape), contentAlignment = Alignment.Center) {
            Text(initials(p), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(p.short, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(marks(p), fontSize = 11.sp, maxLines = 1)
        CardRow("★ " + p.birthYear.ifEmpty { "YYYY" }, "✝ " + if (p.alive) "—" else p.deathYear.ifEmpty { "YYYY" })
        CardRow("📍" + place(p.birthCity, p.birthCountry), "🪦" + if (p.alive) "—" else place(p.deathCity, p.deathCountry))
        Spacer(Modifier.weight(1f))
        Text("⌄", color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().height(18.dp))
    }
}

@Composable
private fun CardRow(left: String, right: String) {
    Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
        listOf(left, right).forEach {
            Text(it, color = Color(0xFFCBD5E1), fontSize = 9.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
}

// ---- fan view ----

private class Ring(val name: Float, val mark: Float, val line: Float, val nameChars: Int, val placeChars: Int)

private val RING_TEXT = listOf(
    Ring(10f, 8.2f, 11.5f, 22, 22), Ring(9f, 7.5f, 10.2f, 18, 19), Ring(7.8f, 6.5f, 9f, 15, 16),
    Ring(6.8f, 5.7f, 7.8f, 13, 14), Ring(5.8f, 4.9f, 6.7f, 11, 13), Ring(4.9f, 4.2f, 5.6f, 9, 11),
)

/** Lines of text centred on [at] and turned [degrees]; sizes are layout units, whatever the phone's font scale. */
private fun DrawScope.label(measurer: TextMeasurer, at: Offset, degrees: Float, lines: List<Pair<AnnotatedString, TextStyle>>) {
    // the canvas is already scaled to layout units, so measure at density 1: 1 sp = 1 unit
    val measured = lines.map { (text, style) -> measurer.measure(text, style, softWrap = false, density = Density(1f, 1f)) }
    val height = measured.sumOf { it.size.height }
    withTransform({ translate(at.x, at.y); rotate(degrees, Offset.Zero) }) {
        var y = -height / 2f
        for (m in measured) {
            drawText(m, topLeft = Offset(-m.size.width / 2f, y))
            y += m.size.height
        }
    }
}

private fun DrawScope.drawFan(
    doc: HeritageDoc, slots: Map<Int, String>, gens: Int, c: Float, colorMode: Boolean, father: String, mother: String, hit: String?,
    measurer: TextMeasurer,
) {
    fun rect(r: Float) = Rect(c - r, c - r, c + r, c + r)
    for (g in gens downTo 2) {
        val (inner, outer) = FAN_RINGS[g - 1]
        val count = 1 shl (g - 1)
        val span = FAN_SPAN / count
        val text = RING_TEXT[g - 2]
        for (i in 0 until count) {
            val ahn = count + i
            val p = doc.person(slots[ahn])
            val shade = branchShade(ahnPath(ahn), father, mother)
            val a0 = FAN_START + i * span
            val wedge = Path().apply {
                arcTo(rect(outer), a0, span, true)
                arcTo(rect(inner), a0 + span, -span, false)
                close()
            }
            drawPath(wedge, if (p == null) Color(0xFF0F1522) else if (colorMode) shade.fill() else CardBg)
            drawPath(wedge, if (p != null && p.id == hit) Amber else Color(0xFF263248), style = Stroke(if (p != null && p.id == hit) 2.5f else 1f, pathEffect = if (p?.unknownAncestor == true) PathEffect.dashPathEffect(floatArrayOf(4f, 3f)) else null))
            if (p == null) continue
            drawArc(shade.color(), a0 + 0.15f, span - 0.3f, false, Offset(c - outer + 1.5f, c - outer + 1.5f), Size((outer - 1.5f) * 2, (outer - 1.5f) * 2), style = Stroke(2.8f))
            val mid = a0 + span / 2
            val r = (inner + outer) / 2
            val at = Offset(c + r * cos(mid * PI.toFloat() / 180), c + r * sin(mid * PI.toFloat() / 180))
            val turn = if (g <= 3) mid + 90 else if (mid < -90) mid + 180 else mid
            label(
                measurer, at, turn,
                listOf(
                    AnnotatedString(truncate(p.short, text.nameChars)) to TextStyle(color = Color(0xFFF1F5F9), fontSize = text.name.sp, fontWeight = FontWeight.Bold),
                    marks(p) to TextStyle(color = Ink, fontSize = text.mark.sp),
                    AnnotatedString(years(p)) to TextStyle(color = Sub, fontSize = text.mark.sp),
                    AnnotatedString(truncate(places(p), text.placeChars)) to TextStyle(color = Muted, fontSize = text.mark.sp),
                ),
            )
        }
    }
    val p = doc.person(doc.focusId) ?: return
    drawCircle(Color(0xFF172033), FAN_RINGS[0].second, Offset(c, c))
    drawCircle(Amber, FAN_RINGS[0].second, Offset(c, c), style = Stroke(if (p.id == hit) 4f else 2.4f))
    label(
        measurer, Offset(c, c), 0f,
        listOf(
            AnnotatedString(truncate(p.short, 18)) to TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold),
            marks(p) to TextStyle(color = Ink, fontSize = 9.5.sp),
            AnnotatedString(years(p)) to TextStyle(color = Color(0xFFCBD5E1), fontSize = 8.5.sp),
            AnnotatedString(truncate(places(p), 22)) to TextStyle(color = Sub, fontSize = 8.sp),
        ),
    )
}

// ---- JSON view ----

@Composable
private fun JsonView(text: String, onText: (String) -> Unit, doc: HeritageDoc?, pick: (Boolean) -> Unit, export: (String) -> Unit, onApply: (HeritageDoc) -> Unit) {
    val clip = LocalClipboardManager.current
    val parsed = remember(text) { runCatching { HeritageDoc.parse(text) } }
    Column(Modifier.fillMaxSize().testTag(HeritageTags.JSON)) {
        Row(Modifier.fillMaxWidth().background(Header).horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                parsed.fold({ "Valid JSON · ${it.people.size} people" }, { "Invalid: ${it.message?.lineSequence()?.first()}" }),
                color = if (parsed.isSuccess) Alive else Danger, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
            Chip("Apply Changes", on = true) { parsed.getOrNull()?.let(onApply) }
            Chip("Format", on = false) {
                runCatching { parseJson(text) }.onSuccess { onText(prettyJson(it)) }
            }
            Chip("Copy", on = false) { clip.setText(AnnotatedString(text)) }
            Chip("Download .json", on = false) { export(doc?.encode() ?: text) }
            Chip("Import .json", on = false) { pick(true) }
        }
        BasicTextField(
            text, onText, textStyle = TextStyle(color = Color(0xFF6EE7B7), fontSize = 11.sp, fontFamily = FontFamily.Monospace), cursorBrush = SolidColor(Amber),
            modifier = Modifier.weight(1f).fillMaxWidth().testTag(HeritageTags.EDITOR).verticalScroll(rememberScrollState()).padding(PaddingValues(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 96.dp)),
        )
    }
}

// ---- the person sheet ----

@Composable
private fun PersonSheet(
    p: HeritagePerson, onClose: () -> Unit, onFocus: () -> Unit, onFather: () -> Unit, onMother: () -> Unit, onSpouse: () -> Unit, onChild: () -> Unit,
    onDelete: () -> Unit, onSave: (HeritageEdit) -> Unit,
) {
    var e by remember(p.id) { mutableStateOf(HeritageEdit.of(p)) }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Header).border(1.dp, Line, RoundedCornerShape(13.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("×", color = Muted, fontSize = 20.sp, modifier = Modifier.clickable(onClick = onClose).padding(4.dp))
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip("Set as Focus", on = true, onClick = onFocus)
                    Chip("+ Add Father", on = false, onClick = onFather)
                    Chip("+ Add Mother", on = false, onClick = onMother)
                    Chip("+ Add Spouse", on = false, onClick = onSpouse)
                    Chip("+ Add Child", on = false, onClick = onChild)
                }
                Labeled("First Name", e.firstName) { e = e.copy(firstName = it) }
                Labeled("Full Name", e.name) { e = e.copy(name = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Gender", color = Sub, fontSize = 11.sp)
                    Chip("Male (♂)", on = !e.female) { e = e.copy(female = false) }
                    Chip("Female (♀)", on = e.female) { e = e.copy(female = true) }
                    Chip(if (e.alive) "☑ Living" else "☐ Living", on = e.alive) { e = e.copy(alive = !e.alive) }
                }
                Labeled("Birth Year", e.birthYear, "YYYY") { e = e.copy(birthYear = it) }
                Labeled("Death Year", e.deathYear, "YYYY") { e = e.copy(deathYear = it) }
                Labeled("Birth City", e.birthCity, "City") { e = e.copy(birthCity = it) }
                Labeled("Birth Country (ISO2) " + isoToFlag(e.birthCountry), e.birthCountry, "BR, ES") { e = e.copy(birthCountry = it.take(2)) }
                Labeled("Death City", e.deathCity, "City") { e = e.copy(deathCity = it) }
                Labeled("Death Country (ISO2) " + isoToFlag(e.deathCountry), e.deathCountry, "BR, ES") { e = e.copy(deathCountry = it.take(2)) }
                Labeled("Citizenships (comma ISO2) " + flags(e.citizenships.split(',')), e.citizenships, "BR, ES") { e = e.copy(citizenships = it) }
                Labeled("Notes", e.notes, "Notes...") { e = e.copy(notes = it) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Delete", on = false, color = Danger, onClick = onDelete)
                Spacer(Modifier.weight(1f))
                Chip("Cancel", on = false, onClick = onClose)
                Chip("Save Changes", on = true) { onSave(e) }
            }
        }
    }
}

@Composable
private fun Labeled(label: String, value: String, hint: String = "", onChange: (String) -> Unit) {
    Column {
        Text(label, color = Sub, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Field(value, onChange, hint, Modifier.fillMaxWidth())
    }
}
