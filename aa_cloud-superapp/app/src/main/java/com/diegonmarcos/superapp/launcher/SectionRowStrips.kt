package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.PageTabs
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.uikit.LocalKitPalette

internal object SectionRowTags {
    fun label(id: String) = "section-row-label:$id"
    fun strip(id: String) = "section-row-strip:$id"
}

/** How far a strip was shifted left to sit on the shared line, px (pure; unit-tested): the free half minus the strip's own start inset, never negative. */
internal fun stripShiftPx(stripWidthPx: Int, pillsSpanPx: Int, startInsetPx: Int): Int =
    ((stripWidthPx - pillsSpanPx) / 2 - startInsetPx).coerceAtLeast(0)

/**
 * #1848 / #2017 A section's `row_groups`: one tab strip per group over the one pane (Notify: Cards, Boards A, Boards B).
 *
 * #2033 The strips are LEFT-ALIGNED ON ONE VERTICAL LINE: the first chip of every strip starts at the same x. Two things moved
 * them apart before: the row labels have different widths ("Cards" / "Boards"), and libs:bottomnav centres a strip that is
 * narrower than its viewport. So (1) every label takes the widest label's width, and (2) a strip narrower than its viewport is
 * shifted left by its free half ([stripShiftPx]), which puts its first chip where a strip that fills the viewport already has
 * it: [START_INSET] from the strip's edge. The shift is read from what the lib actually laid out (the first and last pill's
 * bounds, by their public [PageTabsTags]), not from a copy of its sizes, and it does not depend on how far a strip is scrolled.
 * [align] false draws the strips as the lib centres them (the test's mutation).
 */
@Composable
internal fun SectionRowStrips(
    rows: List<Sections.RowGroup>,
    pages: List<Sections.Page>,
    selected: String?,
    onTab: (NavPage) -> Unit,
    align: Boolean = true,
) {
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val labelWidth = remember(rows, style, density) {
        with(density) { rows.maxOfOrNull { measurer.measure(it.label, style, maxLines = 1).size.width }?.toDp() ?: 0.dp }
    }
    val view = LocalView.current
    val shifts = remember { mutableStateMapOf<String, Int>() }
    val insetPx = with(density) { START_INSET.roundToPx() }
    val rowPages = rows.associate { g -> g.id to g.pageIds.mapNotNull { id -> pages.firstOrNull { it.id == id } } }
    val settle = {
        if (align) runCatching {
            val nodes = (view as? RootForTest)?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled = false).orEmpty()
            fun node(tag: String) = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
            for (g in rows) {
                val ps = rowPages[g.id].orEmpty()
                val strip = node(SectionRowTags.strip(g.id)); val first = ps.firstOrNull()?.let { node(PageTabsTags.tab(it.id)) }
                val last = ps.lastOrNull()?.let { node(PageTabsTags.tab(it.id)) }
                if (strip == null || first == null || last == null) continue
                val span = (last.boundsInRoot.right - first.boundsInRoot.left).toInt()
                val shift = stripShiftPx(strip.size.width, span, insetPx)
                if (shifts[g.id] != shift) shifts[g.id] = shift
            }
        }
    }
    Column(Modifier.fillMaxWidth().onGloballyPositioned { settle() }) {
        for (g in rows) {
            Row(Modifier.fillMaxWidth().onGloballyPositioned { settle() }, verticalAlignment = Alignment.CenterVertically) {
                Text(g.label, color = LocalKitPalette.current.textSecondary, style = style, maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(start = 10.dp).then(if (align) Modifier.width(labelWidth) else Modifier).testTag(SectionRowTags.label(g.id)))
                PageTabs(rowPages[g.id].orEmpty().map(Sections::navPage), selected, onSelect = onTab,
                    modifier = Modifier.weight(1f).offset { IntOffset(-(shifts[g.id] ?: 0), 0) }.testTag(SectionRowTags.strip(g.id)),
                    underTopChrome = false, flushTop = true, fitText = true)
            }
        }
    }
}

/** Where a strip that fills its viewport starts its first chip: libs:bottomnav's strip padding (4 dp) plus pill margin (3 dp). */
internal val START_INSET = 7.dp
