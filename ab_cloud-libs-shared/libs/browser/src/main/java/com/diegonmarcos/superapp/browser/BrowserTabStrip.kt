package com.diegonmarcos.superapp.browser

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.io.File

/**
 * #886 the strip of tabs under the address bar: the pinned tabs first, then the CURRENT tab's group (the loose tabs when
 * it is in none), and a + that opens a new tab inside the same group. #2372 a tab is a rectangular card with its title,
 * a close button and an underline on the active one (a pinned tab is a compact icon), a long-press opens its menu and
 * "Move it" lifts it for drag-to-reorder. Pure of decisions: [BrowserStripRules] says what is shown; the host owns every action.
 */
object BrowserStripRules {
    /** The tabs the strip draws, in draw order; normal and private tabs never mix. */
    fun visible(all: List<BrowserTab>, current: BrowserTab?): List<BrowserTab> {
        current ?: return emptyList()
        val shown = BrowserTabOrder.sort(all).filter { it.isPrivate == current.isPrivate && (it.pinned || it.group == current.group) }
        return if (shown.any { it.key == current.key }) shown else shown + current
    }

    /** The whole store's order after the strip was rearranged: the strip's tabs trade places among themselves, nobody else moves. */
    fun reordered(allKeys: List<String>, stripKeys: List<String>): List<String> {
        val moving = stripKeys.filter { it in allKeys }
        val next = moving.iterator()
        return allKeys.map { if (it in moving) next.next() else it }
    }

    /** The tab to show once [key] is closed: its right neighbour, else its left one; null when it was alone. */
    fun neighbour(shown: List<BrowserTab>, key: String): BrowserTab? {
        val i = shown.indexOfFirst { it.key == key }
        return if (i < 0) null else shown.getOrNull(i + 1) ?: shown.getOrNull(i - 1)
    }

    /** The one letter drawn when a tab has no favicon (yet): the site's first letter, else the title's. */
    fun letter(tab: BrowserTab): String {
        val s = BrowserTabGroups.siteLabel(tab.url).ifEmpty { tab.displayTitle }.trim()
        return s.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserTabStrip(
    tabs: List<BrowserTab>,
    activeKey: String,
    groupName: String,
    groupColor: Int,
    onSelect: (BrowserTab) -> Unit,
    onNew: () -> Unit,
    /** #1401 Page-Tools: the icon at the far right of the tab row, after the tabs (null = none). */
    onTools: (() -> Unit)? = null,
    onLongPress: (BrowserTab) -> Unit = {},
    onClose: (BrowserTab) -> Unit = {},
    /** #2372 the tab "Move it" lifted; null = not moving. */
    movingKey: String? = null,
    /** The strip's keys as dropped. */
    onMoved: (List<String>) -> Unit = {},
) {
    val p = LocalKitPalette.current
    val move = rememberRowMove(tabs.map { it.key }, movingKey, onMoved) { from, i -> tabs[i].pinned == tabs[from].pinned }
    Row(Modifier.fillMaxWidth().height(TAB_ROW_ICON_TARGET_DP.dp).background(StripStyle.tabRow(p)), verticalAlignment = Alignment.CenterVertically) {
    Row(
        Modifier.weight(1f).then(move.row).horizontalScroll(rememberScrollState(), enabled = movingKey == null)
            .padding(horizontal = 8.dp).testTag("browser:strip"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (groupName.isNotBlank()) {
            Text(groupName, color = Color(groupColor), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                modifier = Modifier.padding(end = 8.dp).testTag("browser:strip:group"))
        }
        tabs.forEachIndexed { i, t ->
            key(t.key) {
                val active = t.key == activeKey
                val bmp = remember(t.iconPath) {
                    t.iconPath.takeIf { it.isNotBlank() && File(it).isFile }
                        ?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
                }
                val accent = if (t.group.isNotBlank() && groupName.isNotBlank()) Color(groupColor) else p.accent
                val inView = remember { BringIntoViewRequester() }
                LaunchedEffect(active) { if (active) inView.bringIntoView() }
                Box(
                    move.item(i).bringIntoViewRequester(inView).padding(end = 4.dp)
                        .height(StripStyle.TAB_DP.dp)
                        .width(if (t.pinned) StripStyle.PINNED_DP.dp else StripStyle.CARD_DP.dp)
                        .clip(StripStyle.tabShape)
                        .background(StripStyle.tabCard(p, active))
                        .combinedClickable(
                            onClick = { if (movingKey == null) onSelect(t) else onMoved(tabs.map { it.key }) },
                            // no long-press while moving: it would swallow a held drag of the lifted tab
                            onLongClick = if (movingKey == null) ({ onLongPress(t) }) else null,
                        )
                        .semantics { contentDescription = if (t.pinned) "Pinned tab ${t.displayTitle}" else "Tab ${t.displayTitle}" }
                        .testTag("browser:strip:tab"),
                ) {
                    // the close sits at the card's far end, so its (widened) touch target never reaches the card's middle
                    Row(Modifier.align(Alignment.Center).then(if (t.pinned) Modifier else Modifier.fillMaxWidth().padding(start = 8.dp)), verticalAlignment = Alignment.CenterVertically) {
                        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(16.dp), contentScale = ContentScale.Fit)
                        else Text(BrowserStripRules.letter(t), color = p.textPrimary, style = MaterialTheme.typography.labelLarge)
                        if (!t.pinned) {
                            Text(t.displayTitle, color = if (active) p.textPrimary else p.textSecondary, style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 6.dp))
                            Box(
                                Modifier.width(30.dp).fillMaxHeight().clickable(onClickLabel = "Close tab") { onClose(t) }.testTag("browser:strip:close"),
                                contentAlignment = Alignment.Center,
                            ) { Text("\u2715", color = p.textSecondary, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    if (active) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(accent).testTag("browser:strip:underline"))
                }
            }
        }
        Box(
            Modifier.size(TAB_ROW_ICON_TARGET_DP.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, p.hairline, RoundedCornerShape(8.dp))
                .clickable(onClick = onNew).testTag("browser:strip:new"),
            contentAlignment = Alignment.Center,
        ) { Text("+", color = p.textPrimary, style = MaterialTheme.typography.titleLarge) }
    }
    if (onTools != null) BrowserTabRowToolsIcon(onTools)
    }
}

/**
 * #1401 the Page-Tools icon of the tab row (far right, after the tabs). It replaced the page-level ⋮: the app bar's
 * ⋮ opens the app's Configs, like every fleet app. Drawn alone at the row's end when the tab strip is switched off.
 * #1840 the size of the first row's icons ([TAB_ROW_ICON_TARGET_DP] target, [TAB_ROW_ICON_GLYPH_DP] glyph), and a grey,
 * theme-tinted wrench vector instead of the former colourful emoji glyph (an emoji ignores the theme; a vector takes the palette's secondary ink).
 */
@Composable
fun BrowserTabRowToolsIcon(onTap: () -> Unit) {
    val p = LocalKitPalette.current
    Box(
        Modifier.padding(horizontal = 2.dp).size(TAB_ROW_ICON_TARGET_DP.dp).clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = PAGE_TOOLS_LABEL, onClick = onTap)
            .semantics { contentDescription = PAGE_TOOLS_LABEL }.testTag(TAB_ROW_TOOLS_TAG),
        contentAlignment = Alignment.Center,
    ) { Icon(PageToolsIcon, contentDescription = null, tint = p.textSecondary, modifier = Modifier.size(TAB_ROW_ICON_GLYPH_DP.dp)) }
}

/** #1840 the entry's one name: the tab row's icon, its content description, the sheet's title. */
const val PAGE_TOOLS_LABEL = "Page-Tools"

/** #1840 the tab row's icons are the first row's icons: the touch target and the glyph of libs:ui-nav-bars TopFirstRowSpec (ICON_TARGET 44 dp, ICON 24 dp; a test holds them equal). */
const val TAB_ROW_ICON_TARGET_DP = 44
const val TAB_ROW_ICON_GLYPH_DP = 24

/** #1840 a monochrome wrench (the Material "build" glyph, 24 x 24), a vector so the theme tints it. */
val PageToolsIcon: ImageVector by lazy {
    ImageVector.Builder("PageTools", 24.dp, 24.dp, 24f, 24f).addPath(
        PathParser().parsePathString(
            "M22.7 19l-9.1-9.1c.9-2.3.4-5-1.5-6.9-2-2-5-2.4-7.4-1.3L9 6 6 9 1.6 4.7C.4 7.1.9 10.1 2.9 12.1c1.9 1.9 4.6 2.4 6.9 1.5l9.1 9.1c.4.4 1 .4 1.4 0l2.3-2.3c.5-.4.5-1.1.1-1.4z",
        ).toNodes(),
        fill = SolidColor(Color.Black),
    ).build()
}

/** #1401 the test tag of the tab row's Page-Tools icon (UI tests and the emulator walk find it by this). */
const val TAB_ROW_TOOLS_TAG = "browser:tabrow:tools"

/**
 * #2372 what keeps the two rows apart in any palette: tabs are rectangular cards on the selected-surface band, favourites
 * are round chips, lower, on the app's surface.
 */
object StripStyle {
    const val TAB_DP = 40
    const val PINNED_DP = 40
    const val CARD_DP = 144
    const val BAR_DP = 36
    const val CHIP_DP = 30
    val tabShape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
    val chipShape = CircleShape
    fun tabRow(p: KitPalette): Color = p.surfaceSelected
    fun tabCard(p: KitPalette, active: Boolean): Color = if (active) p.surface else p.surface.copy(alpha = 0.45f)
    fun favBar(p: KitPalette): Color = p.surface
}

/** #2372 drag-to-reorder along one row, pure: where the lifted item lands. */
object RowDrag {
    /** [widths] of the row's items; the item at [from] was dragged by [dx]. It passes a neighbour once past its middle, only while [allowed]. */
    fun target(widths: List<Float>, from: Int, dx: Float, allowed: (Int) -> Boolean): Int {
        if (from !in widths.indices) return from
        val step = if (dx > 0) 1 else -1
        var to = from
        var left = kotlin.math.abs(dx)
        while (to + step in widths.indices && allowed(to + step) && left > widths[to + step] / 2) {
            left -= widths[to + step]
            to += step
        }
        return to
    }

    fun <T> moved(items: List<T>, from: Int, to: Int): List<T> =
        if (from !in items.indices || to !in items.indices) items else items.toMutableList().also { it.add(to, it.removeAt(from)) }
}

/** [row] goes on the row and takes the drag; [item] places item i. */
internal class RowMove(val row: Modifier, val item: (Int) -> Modifier)

/**
 * While [moving], a drag anywhere on the row moves the lifted item, its neighbours make room, and letting go reports the new
 * key order. The row reads the gesture in the Initial pass, before any chip's own click handling can claim it.
 */
@Composable
internal fun rememberRowMove(keys: List<String>, moving: String?, onMoved: (List<String>) -> Unit, allowed: (from: Int, to: Int) -> Boolean): RowMove {
    val widths = remember { mutableStateMapOf<String, Int>() }
    var dx by remember(moving) { mutableFloatStateOf(0f) }
    val from = keys.indexOf(moving)
    fun landing() = if (from < 0) -1 else RowDrag.target(keys.map { (widths[it] ?: 0).toFloat() }, from, dx) { allowed(from, it) }
    val to = landing()
    // worked out at release time: the last moves before the finger lifts may not have been recomposed yet
    val drop by rememberUpdatedState { onMoved(RowDrag.moved(keys, from, landing())) }
    val gap = (moving?.let { widths[it] } ?: 0).toFloat()
    val row = if (from < 0) Modifier else Modifier.pointerInput(moving) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            down.consume()
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                val up = !change.pressed
                dx += change.positionChange().x
                change.consume()
                if (up) { drop(); break }
            }
        }
    }
    return RowMove(row) { i ->
        val lifted = i == from
        val shift = when {
            from < 0 -> 0f
            lifted -> dx
            i in (from + 1)..to -> -gap
            i in to until from -> gap
            else -> 0f
        }
        Modifier.onSizeChanged { widths[keys[i]] = it.width }
            .zIndex(if (lifted) 1f else 0f)
            .graphicsLayer {
                translationX = shift
                if (lifted) { scaleX = 1.12f; scaleY = 1.12f; shadowElevation = 12f }
            }
    }
}
