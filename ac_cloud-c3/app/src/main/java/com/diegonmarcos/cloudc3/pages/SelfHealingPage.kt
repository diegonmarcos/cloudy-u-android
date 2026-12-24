package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import com.diegonmarcos.cloudc3.pages.HealthHeadroom as H

/** Test tags of the #2270 Self Healing System page. */
object HealingTags {
    const val PAGE = "healing_page"
    const val GRAPH = "healing_graph"
    const val DETAIL = "healing_detail"
    const val LEGEND = "healing_legend"
    fun fleet(name: String) = "healing_fleet_$name"
    fun node(label: String) = "healing_node_$label"
    fun tier(name: String) = "healing_tier_$name"
    fun band(name: String) = "healing_band_$name"
    fun step(name: String) = "healing_step_$name"
    fun risk(name: String) = "healing_risk_$name"
    fun guardrail(name: String) = "healing_guardrail_$name"
    const val MEMORY = "healing_memory"
}

private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.num(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull?.toFloat() ?: 0f
private fun JsonObject.objs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
private fun JsonObject.strs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

/** The state of a fleet entry: its declared words, or what the named live source answered ("no data" when it did not). */
fun healingState(entry: JsonObject, reads: Map<String, HealthBoard.Read>): String {
    val live = entry.str("live")
    if (live.isBlank()) return entry.str("state")
    fun body(p: String) = reads[p]?.body
    return when {
        live == "hosts" -> H.parseHosts(body(H.hosts(24)))?.let { hs -> "${hs.count { it.reachable != false }} of ${hs.size} VMs reachable now" }
        live == "events" -> body(H.EVENTS)?.let { H.events(it, null) }?.let { es -> "${es.size} change events read" + (es.lastOrNull()?.let { ", the last at ${HealthBoard.clock(it.t)}" } ?: "") }
        live.startsWith("container:") -> body(HealthBoard.SVC_UPTIME)?.let { HealthBoard.parseSvcUptime(it) }?.firstOrNull { it.name == live.removePrefix("container:") }
            ?.let { "${it.state}, ${it.restarts} restarts and ${it.ooms} OOM kills in 24 h" }
        else -> null
    } ?: "no data: the live source did not answer"
}

/** The logical size of the graph, as the design draws it. */
private const val GW = 1000f
private const val GH = 620f

@Composable
private fun groupInk(group: String): Color {
    val p = LocalKitPalette.current
    return when (group) { "cicd" -> p.accent; "obs" -> p.ok; "incident" -> p.warn; "heal" -> lerp(p.accent, p.bad, 0.5f); else -> p.bad }
}

@Composable
private fun Card(tag: String, title: String, lines: List<String>, onClick: (() -> Unit)? = null) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).background(p.surface, shape).border(1.dp, p.hairline, shape)
        .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)).padding(KitStoreRow.gap).testTag(tag)) {
        Text(title, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
        lines.filter { it.isNotBlank() }.forEach { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption) }
    }
}

/** The blackboard mesh: controllers on top, the agents as circles, events grey and commands green; a tap opens a node's detail. */
@Composable
private fun MeshGraph(doc: JsonObject, picked: Int?, onPick: (Int) -> Unit) {
    val p = LocalKitPalette.current
    val measurer = rememberTextMeasurer()
    val nodes = doc.objs("nodes")
    val inks = nodes.map { groupInk(it.str("group")) }
    val controllers = doc.objs("controllers")
    val telemetry = doc["telemetry"] as? JsonObject
    val edges = (doc["edges"] as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toInt() }?.takeIf { it.size == 2 } }
    Canvas(Modifier.fillMaxWidth().height(320.dp).padding(horizontal = KitStoreRow.padH).background(p.surface, RoundedCornerShape(KitStoreRow.gap))
        .pointerInput(nodes) {
            detectTapGestures { at ->
                val sx = size.width / GW; val sy = size.height / GH
                nodes.indices.minByOrNull { i -> (Offset(nodes[i].num("x") * sx, nodes[i].num("y") * sy) - at).getDistanceSquared() }?.let(onPick)
            }
        }.testTag(HealingTags.GRAPH)) {
        val sx = size.width / GW; val sy = size.height / GH
        fun at(i: Int) = Offset(nodes[i].num("x") * sx, nodes[i].num("y") * sy)
        fun curve(a: Offset, c: Offset, b: Offset, ink: Color) = drawPath(Path().apply { moveTo(a.x, a.y); quadraticTo(c.x, c.y, b.x, b.y) }, ink, style = Stroke(2f))
        edges.forEach { (i, j) -> if (i in nodes.indices && j in nodes.indices) curve(at(i), Offset((at(i).x + at(j).x) / 2, (at(i).y + at(j).y) / 2 - 15 * sy), at(j), p.textSecondary.copy(alpha = 0.4f)) }
        telemetry?.let { t ->
            val from = Offset(t.num("x") * sx, t.num("y") * sy)
            (t["targets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toInt() }.filter { it in nodes.indices }
                .forEach { curve(from, Offset(280 * sx, 500 * sy), at(it), p.textSecondary.copy(alpha = 0.3f)) }
            drawRoundRect(p.hairline, from - Offset(77 * sx, 25 * sy), Size(154 * sx, 50 * sy), CornerRadius(6f))
        }
        controllers.forEach { c ->
            val x = c.num("x") * sx
            (c["targets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.doubleOrNull?.toInt() }.filter { it in nodes.indices }
                .forEach { curve(Offset(x, 50 * sy), Offset(x, 120 * sy), at(it), p.ok.copy(alpha = 0.45f)) }
            drawRoundRect(p.ok, Offset(x - 55 * sx, 26 * sy), Size(110 * sx, 24 * sy), CornerRadius(5f))
            val m = measurer.measure(c.str("label"), TextStyle(color = p.textPrimary, fontSize = KitStoreRow.caption))
            drawText(m, topLeft = Offset((x - m.size.width / 2).coerceIn(0f, (size.width - m.size.width).coerceAtLeast(0f)), 0f))
        }
        nodes.forEachIndexed { i, n ->
            val r = n.num("r") * sx
            drawCircle(inks[i], r, at(i))
            if (i == picked) drawCircle(p.textPrimary, r + 4f, at(i), style = Stroke(3f))
            val m = measurer.measure((i + 1).toString(), TextStyle(color = p.tileInk, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center))
            drawText(m, topLeft = at(i) - Offset(m.size.width / 2f, m.size.height / 2f))
        }
    }
}

/** #2270 the Self Healing System: the declared design [doc] with the live state of the fleet agents that play its parts. */
@Composable
fun SelfHealingScreen(doc: JsonObject, reads: Map<String, HealthBoard.Read>, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    var picked by remember { mutableStateOf<Int?>(null) }
    val nodes = doc.objs("nodes")
    LazyColumn(Modifier.fillMaxSize().testTag(HealingTags.PAGE)) {
        item { HrTitle(doc.str("title")) }
        item { HrNote(doc.str("subtitle")) }
        item { HrTitle("The fleet today", "real agents and their state") }
        doc.objs("fleet").forEach { f ->
            item {
                val target = f.str("target")
                Card(HealingTags.fleet(f.str("name")), f.str("name"), listOf(f.str("role"), healingState(f, reads), if (target.isBlank()) "" else "Open ${f.str("target_label")} \u203A"),
                    if (target.isBlank()) null else ({ onOpen(target) }))
            }
        }
        item { HrTitle("Blackboard mesh", "tap a node") }
        item { MeshGraph(doc, picked) { picked = it } }
        item {
            val n = picked?.let { nodes.getOrNull(it) }
            if (n == null) HrNote("Tap a circle for what it does and which fleet agent plays it.", HealingTags.DETAIL)
            else Card(HealingTags.DETAIL, "${picked!! + 1}. ${n.str("label")}", listOf(n.str("desc"), n.str("fleet").ifBlank { "Illustrative: no fleet agent does this yet" }))
        }
        item {
            Column(Modifier.testTag(HealingTags.LEGEND)) {
                (doc["legend"] as? JsonArray).orEmpty().mapNotNull { it as? JsonArray }.forEach { l ->
                    val key = (l.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    Row(Modifier.padding(horizontal = KitStoreRow.padH), verticalAlignment = Alignment.CenterVertically) {
                        Text("\u25CF ", color = groupInk(key), fontSize = KitStoreRow.body)
                        Text((l.getOrNull(1) as? JsonPrimitive)?.contentOrNull.orEmpty(), color = p.textSecondary, fontSize = KitStoreRow.caption)
                    }
                }
                HrNote("Grey lines: asynchronous blackboard events. Green lines: orchestrator and human-in-the-loop channels.")
            }
        }
        nodes.forEachIndexed { i, n ->
            item { Card(HealingTags.node(n.str("label")), "${i + 1}. ${n.str("label")}", listOf(n.str("fleet").ifBlank { "Illustrative" }), { picked = i }) }
        }
        item { HrTitle("The 3-tier agent hierarchy") }
        doc.objs("tiers").forEach { t ->
            item { Card(HealingTags.tier(t.str("name")), t.str("name"), listOf("${t.str("kind")}. ${t.str("text")}") + t.strs("items").map { "\u2022 $it" } + t.str("fleet")) }
        }
        item { HrTitle("Architecture schema", "events flow down, evidence flows up") }
        doc.objs("bands").forEachIndexed { i, b ->
            item {
                val shape = RoundedCornerShape(KitStoreRow.gap)
                Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).background(p.surfaceSelected, shape).padding(KitStoreRow.gap)
                    .testTag(HealingTags.band(b.str("name")))) {
                    if (i > 0) Text("\u2193", color = p.textSecondary, fontSize = KitStoreRow.body, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Text(b.str("name"), color = p.textPrimary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold)
                    b.objs("boxes").forEach { x ->
                        Column(Modifier.fillMaxWidth().padding(top = KitStoreRow.tight).background(p.surface, shape).border(1.dp, p.hairline, shape).padding(KitStoreRow.tight)) {
                            Text(x.str("title"), color = p.textPrimary, fontSize = KitStoreRow.caption, fontWeight = FontWeight.SemiBold)
                            if (x.str("text").isNotBlank()) Text(x.str("text"), color = p.textSecondary, fontSize = KitStoreRow.caption)
                        }
                    }
                }
            }
        }
        item { HrTitle("Self-healing flow", "asynchronous, end to end") }
        doc.objs("flow").forEachIndexed { i, s ->
            item { Card(HealingTags.step(s.str("name")), "${i + 1}. ${s.str("name")} (${s.str("sub")})", listOf(s.str("text"), "Fleet: ${s.str("fleet")}")) }
        }
        item { HrTitle("Risk and guardrail gate") }
        doc.objs("risk").forEach { r -> item { Card(HealingTags.risk(r.str("name")), r.str("name"), listOf(r.str("text"))) } }
        item { HrTitle("Memory and token saving") }
        item { Card(HealingTags.MEMORY, "Shared blackboard and memory", doc.strs("memory").map { "\u2022 $it" }) }
        item { HrTitle("Critical guardrails") }
        doc.objs("guardrails").forEach { g -> item { Card(HealingTags.guardrail(g.str("name")), g.str("name"), listOf(g.str("text"), g.str("fleet"))) } }
    }
}

/** Obsv > Self Healing System and AGI > Apps: the same page, over the Health store's live answers. */
class SelfHealingFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current.applicationContext
        val doc = remember { ProjectsNav.attrs("self_healing")?.get("doc") as? JsonObject ?: JsonObject(emptyMap()) }
        val paths = remember { listOf(H.hosts(24), H.EVENTS, HealthBoard.SVC_UPTIME) }
        LaunchedEffect(Unit) {
            HealthStore.prime(ctx, paths)
            HealthStore.refresh(ctx, paths, force = false)
        }
        SelfHealingScreen(doc, HealthStore.reads) { (activity as? C3StackFragment.TargetListener)?.onTargetClicked(it) }
    }

    companion object { fun newInstance() = SelfHealingFragment() }
}
