package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.superapp.uikit.MapRect
import com.diegonmarcos.superapp.uikit.Squarify

private val MAP_HEIGHT = 340.dp
private val HUES = floatArrayOf(262f, 208f, 150f, 38f, 0f, 320f, 180f, 90f)

/** One hue per top block (stable across zooms: [tops] is the whole map's), lighter the deeper the block. */
private fun blockColor(node: DeployMapModel.Node, tops: List<String>, depth: Int): Color =
    Color.hsl(HUES[tops.indexOf(node.top).coerceAtLeast(0) % HUES.size], 0.7f, (0.62f + depth * 0.08f).coerceAtMost(0.84f))

/**
 * #2466 the map: breadcrumb back, the shown block's children as squarified blocks with their own children inside, and the legend
 * (name, value, share). A tap on a block with something inside zooms into it; a container block or a long press opens its row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeployTreemap(
    root: DeployMapModel.Node,
    metric: DeployMapModel.Metric,
    page: DeploysModel.Page,
    zoom: List<String>,
    onZoom: (List<String>) -> Unit,
    onOpen: (String) -> Unit,
) {
    val p = LocalKitPalette.current
    val path = DeployMapModel.walk(root, zoom)
    val shown = path.last()
    val here = path.drop(1).map { it.name }
    val tops = root.kids.map { it.name }.sorted()
    val fmt = { v: Double -> DeployMapModel.valueText(metric, page, v) }
    fun act(node: DeployMapModel.Node, rel: List<String>) = if (node.kids.isNotEmpty()) onZoom(here + rel) else onOpen(node.key)
    fun open(node: DeployMapModel.Node): Unit = if (node.key.isNotBlank()) onOpen(node.key) else node.kids.firstOrNull()?.let { open(it) } ?: Unit

    Column(Modifier.fillMaxWidth().testTag(DeploysTags.MAP)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH), verticalAlignment = Alignment.CenterVertically) {
            path.forEachIndexed { i, n -> DeployChip(n.name, i == path.size - 1, DeploysTags.crumb(i)) { onZoom(here.take(i)) } }
            if (path.size > 1) DeployChip("Back", false, DeploysTags.MAP_UP) { onZoom(here.dropLast(1)) }
        }
        Text("${shown.name} \u00B7 ${fmt(shown.value)} \u00B7 ${DeployMapModel.share(shown.value, root.value)} of ${fmt(root.value)}", color = p.textPrimary,
            fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH).testTag(DeploysTags.MAP_TOTAL))
        BoxWithConstraints(Modifier.fillMaxWidth().height(MAP_HEIGHT).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            val w = maxWidth.value.toDouble(); val h = maxHeight.value.toDouble()
            @Composable
            fun block(n: DeployMapModel.Node, r: MapRect, depth: Int, rel: List<String>) {
                Box(
                    Modifier.offset(r.x.toFloat().dp, r.y.toFloat().dp).size(r.w.toFloat().dp, r.h.toFloat().dp).background(blockColor(n, tops, depth)).border(1.dp, p.tileInk)
                        .combinedClickable(onClick = { act(n, rel) }, onLongClick = { open(n) }).testTag(DeploysTags.block(rel.joinToString("/"))),
                ) {
                    if (r.w >= 40 && r.h >= 14) Text(
                        if (depth == 0 && n.kids.isNotEmpty()) "${n.name} \u00B7 ${fmt(n.value)}" else "${n.name}\n${fmt(n.value)} \u00B7 ${DeployMapModel.share(n.value, shown.value)}",
                        color = p.tileInk, fontSize = KitStoreRow.caption, fontWeight = FontWeight.SemiBold, maxLines = if (depth == 0 && n.kids.isNotEmpty()) 1 else 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 3.dp),
                    )
                }
            }
            val top = shown.kids.filter { it.value > 0 }
            Squarify.layout(top.map { it.value }, MapRect(0.0, 0.0, w, h)).zip(top).forEach { (r, n) ->
                block(n, r, 0, listOf(n.name))
                val inner = MapRect(r.x + 3, r.y + 16, r.w - 6, r.h - 19)
                val kids = n.kids.filter { it.value > 0 }
                if (kids.isNotEmpty() && inner.w > 20 && inner.h > 14) Squarify.layout(kids.map { it.value }, inner).zip(kids).forEach { (kr, k) -> block(k, kr, 1, listOf(n.name, k.name)) }
            }
        }
        Text("Tap a block to zoom in; a container block or a long press opens its row.", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
    }
}

/** One legend row of the map: swatch, name, value, share. */
@Composable
fun DeployTreemapLegend(l: DeployMapModel.Legend, root: DeployMapModel.Node, value: String, onTap: () -> Unit) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onTap).padding(start = KitStoreRow.padH + (l.depth * 18).dp, end = KitStoreRow.padH, top = 4.dp, bottom = 4.dp).testTag(DeploysTags.legend(l.path.joinToString("/"))),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(11.dp).background(blockColor(l.node, root.kids.map { it.name }.sorted(), l.depth)))
        Text(l.name, color = p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = KitStoreRow.gap))
        Text(value, color = p.textPrimary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, textAlign = TextAlign.End, modifier = Modifier.width(84.dp))
        Text(l.share, color = p.textPrimary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
    }
}
