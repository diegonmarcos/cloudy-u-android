package com.diegonmarcos.superapp.uikit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/*
 * #2084 THE quick-settings kit: the Samsung One UI quick panel drawn as reusable pieces, so every Actions sub-page (and any
 * other page that wants the look) is built from one drawing of each element instead of its own copy.
 *
 *   KitQsPillTile        wide pill: big round icon on the left, title, a second line with the state or detail (Wi-Fi / Bluetooth)
 *   KitQsToggleGrid      one big rounded container holding a grid of round icon toggles, label under each, 4 per row
 *   KitQsToggle          one cell of that grid: active = accent fill, inactive = the dark surfaceSelected fill
 *   KitQsSlider          a large rounded slider bar with an optional round button beside it (brightness + night, volume + mute)
 *   KitQsMultiColumnCard a dense rounded card split into columns (Calls | Messages | Mobile data)
 *   KitQsMediumTile      a rounded medium tile with a round icon, laid two per row by KitQsTwoColumns (Smart View, Modes)
 *   KitQsRoundButton     a round icon-only button, laid in a row by KitQsRoundButtonRow
 *   KitQsContainer       the big rounded container alone, around a section that keeps its own rows
 *   KitQsHeader          #2177 the panel's top line: time and date on the left, round edit / power / settings buttons on the right
 *   KitQsExpandableGrid  #2177 the round-toggle block with its drag handle: two rows collapsed, the whole set expanded
 *   KitQsMediaCard       #2177 the media player card: title, artist and the previous / play-pause / next round buttons
 *   KitQsDropdown        #2177 a collapsed-by-default rounded group, one header line that opens the rows under it
 *   KitQsCompactRow      #2177 one dense row of such a group: small disc, label, what was read, the state; tap toggles
 *
 * Colours come from LocalKitPalette only (accent, surface, surfaceSelected, textPrimary, textSecondary, hairline): the
 * kit holds no colour literal, so every theme recolours the panel from its own declaration. Sizes are the KitQs tokens.
 * Behaviour stays with the caller: each piece takes the caller's modifier (its clicks, semantics and test tags) and draws.
 */

/** The panel's dimensions, stated once. */
object KitQs {
    val gap: Dp = 10.dp
    val radius: Dp = 28.dp
    val pillHeight: Dp = 72.dp
    val pillDisc: Dp = 40.dp
    val mediumDisc: Dp = 36.dp
    /** The toggle's disc and its icon: the fleet's icon plate rule (a plate at most [PLATE_MARGIN] wider than its icon). */
    val toggleDisc: Dp = 30.dp
    val barIcon: Dp = 22.dp
    val sliderHeight: Dp = 56.dp
    val roundButton: Dp = 44.dp
    /** #2177 the header's and the media card's small round buttons, the dropdown's dense row */
    val headerButton: Dp = 36.dp
    val compactDisc: Dp = 26.dp
    val compactRow: Dp = 38.dp
    val PLATE_MARGIN: Dp = 8.dp
    val pad: Dp = 14.dp
    const val COLUMNS = 4
    /** The slider's filled part: the accent at this strength, so its label stays readable over it. */
    const val SLIDER_FILL_ALPHA = 0.55f
}

/** The page: a column of quick-settings blocks spaced like the One UI panel. */
@Composable
fun KitQsPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(KitQs.gap), content = content)
}

/**
 * The round plate of every element: the accent when active, the dark surface when not. The icon fills the plate up to
 * [KitQs.PLATE_MARGIN] (the plate hugs its icon); [text] stands in for a missing icon.
 */
@Composable
fun KitQsDisc(icon: Painter?, active: Boolean, size: Dp, modifier: Modifier = Modifier, text: String? = null) {
    val p = LocalKitPalette.current
    // On: the accent (One UI's lilac) with the palette's lit-tile ink; off: the dark selected surface with the primary text.
    val ink = if (active) p.tileInk else p.textPrimary
    Box(modifier.size(size).clip(CircleShape).background(if (active) p.accent else p.surfaceSelected),
        contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(size - KitQs.PLATE_MARGIN))
        else if (!text.isNullOrBlank()) Text(text, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1,
            textAlign = TextAlign.Center)
    }
}

/**
 * Wide pill: big round icon on the left, [title], and [detail] (the state or what it is connected to) under it. [below]
 * adds more lines under the detail (a status light, a reason); [trailing] puts controls at the right end (a stepper's
 * round buttons). The caller's [modifier] carries its own semantics and tags; [onClick] / [onLongClick] make it a button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KitQsPillTile(
    title: String,
    detail: String,
    icon: Painter?,
    active: Boolean,
    modifier: Modifier = Modifier,
    discModifier: Modifier = Modifier,
    discSize: Dp = KitQs.pillDisc,
    enabled: Boolean = true,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    below: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val p = LocalKitPalette.current
    val click = if (onClick != null || onLongClick != null) Modifier.combinedClickable(
        enabled = enabled, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onClick = { onClick?.invoke() },
    ) else Modifier
    Row(
        modifier.heightIn(min = KitQs.pillHeight).clip(RoundedCornerShape(KitQs.radius)).background(p.surface).then(click)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KitQsDisc(icon, active, discSize, discModifier, text = if (icon == null) title.take(1) else null)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, color = p.textSecondary, style = MaterialTheme.typography.labelSmall,
                maxLines = 4, overflow = TextOverflow.Ellipsis)
            below?.invoke(this)
        }
        trailing?.invoke(this)
    }
}

/** One big rounded container (the panel's toggle box) around any [content]: a section that keeps its own rows. */
@Composable
fun KitQsContainer(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(KitQs.radius)).background(p.surface).padding(KitQs.pad), content = content)
}

/** A rounded medium tile with a round icon (Smart View, Modes): a [KitQsPillTile] with the smaller disc. */
@Composable
fun KitQsMediumTile(
    title: String,
    detail: String,
    icon: Painter?,
    active: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    below: (@Composable ColumnScope.() -> Unit)? = null,
) = KitQsPillTile(title, detail, icon, active, modifier, discSize = KitQs.mediumDisc, enabled = enabled, onClick = onClick,
    below = below)

/** [items] two per row, equal width and equal height (the pill and medium tile rows of the panel). */
@Composable
fun <T> KitQsTwoColumns(items: List<T>, modifier: Modifier = Modifier, cell: @Composable (T, Modifier) -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(KitQs.gap)) {
        for (pair in items.chunked(2)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(KitQs.gap)) {
            for (item in pair) cell(item, Modifier.weight(1f).fillMaxHeight())
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** One big rounded container holding [items] as a grid, [columns] per row (4, as One UI); a short last row starts left. */
@Composable
fun <T> KitQsToggleGrid(
    items: List<T>,
    modifier: Modifier = Modifier,
    columns: Int = KitQs.COLUMNS,
    cell: @Composable (T, Modifier) -> Unit,
) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(KitQs.radius)).background(p.surface).padding(KitQs.pad),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (line in items.chunked(columns.coerceAtLeast(1))) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            for (item in line) cell(item, Modifier.weight(1f))
            repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** One round icon toggle of [KitQsToggleGrid]: the disc, [label] under it, then [below] (status, detail). */
@Composable
fun KitQsToggle(
    label: String,
    icon: Painter?,
    active: Boolean,
    modifier: Modifier = Modifier,
    discModifier: Modifier = Modifier,
    discSize: Dp = KitQs.toggleDisc,
    below: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val p = LocalKitPalette.current
    Column(modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        KitQsDisc(icon, active, discSize, discModifier, text = if (icon == null) label.take(1) else null)
        Text(label, color = p.textPrimary, style = MaterialTheme.typography.labelMedium, maxLines = 2,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        below?.invoke(this)
    }
}

/**
 * A large rounded slider bar: [label] (and [icon]) inside it, the filled part up to [value], drag or tap to move it.
 * [onValueChange] follows the finger; [onValueChangeFinished] fires on release, so a caller writes once per gesture.
 * It answers accessibility as a slider (progress range + set progress). [button] is the round button beside it.
 */
@Composable
fun KitQsSlider(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    barModifier: Modifier = Modifier,
    icon: Painter? = null,
    button: (@Composable () -> Unit)? = null,
) {
    val p = LocalKitPalette.current
    val span = (max - min).coerceAtLeast(1)
    val fraction = ((value - min).toFloat() / span).coerceIn(0f, 1f)
    var widthPx by remember { mutableIntStateOf(1) }
    val change by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onValueChangeFinished)
    fun at(x: Float): Int = min + ((x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f) * span).roundToInt()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            barModifier.weight(1f).height(KitQs.sliderHeight).clip(RoundedCornerShape(KitQs.radius)).background(p.surfaceSelected)
                .onSizeChanged { widthPx = it.width }
                .pointerInput(min, max) { detectTapGestures { o -> change(at(o.x)); finish() } }
                .pointerInput(min, max) {
                    detectHorizontalDragGestures(onDragEnd = { finish() }, onDragCancel = { finish() }) { c, _ ->
                        c.consume(); change(at(c.position.x))
                    }
                }
                .semantics(mergeDescendants = true) {
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), min.toFloat()..max.toFloat())
                    setProgress { t -> change(t.roundToInt().coerceIn(min, max)); finish(); true }
                },
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(p.accent.copy(alpha = KitQs.SLIDER_FILL_ALPHA)))
            Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = p.textPrimary, modifier = Modifier.size(KitQs.barIcon))
                    Spacer(Modifier.width(10.dp))
                }
                Text(label, color = p.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        if (button != null) {
            Spacer(Modifier.width(12.dp))
            button()
        }
    }
}

/** A round icon-only button (or a short [text] when there is no icon); [active] lights it with the accent. */
@Composable
fun KitQsRoundButton(
    icon: Painter?,
    description: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    text: String? = null,
    size: Dp = KitQs.roundButton,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val click = if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier
    KitQsDisc(icon, active, size,
        modifier.semantics { contentDescription = description; if (onClick != null) role = Role.Button }.clip(CircleShape).then(click),
        text = text)
}

/** A row of [KitQsRoundButton]s. */
@Composable
fun KitQsRoundButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(KitQs.gap), verticalAlignment = Alignment.CenterVertically,
        content = content)
}

/** One column of [KitQsMultiColumnCard]: an optional round icon, a title over its lines, tagged [tag] when given. */
class KitQsColumn(val title: String, val lines: List<String>, val tag: String = "", val icon: Painter? = null, val active: Boolean = false)

/** A dense rounded card split into columns by hairlines (Calls | Messages | Mobile data). */
@Composable
fun KitQsMultiColumnCard(columns: List<KitQsColumn>, modifier: Modifier = Modifier) {
    val p = LocalKitPalette.current
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(KitQs.radius)).background(p.surface)
        .padding(vertical = 12.dp)) {
        columns.forEachIndexed { i, c ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(p.hairline))
            Column(Modifier.weight(1f).padding(horizontal = 6.dp).then(if (c.tag.isNotEmpty()) Modifier.testTag(c.tag) else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally) {
                // #2169 the split info card: a round icon over the title, so each column reads as its own small tile
                if (c.icon != null) KitQsDisc(c.icon, c.active, KitQs.mediumDisc, Modifier.padding(bottom = 4.dp))
                Text(c.title, color = p.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                for (l in c.lines) Text(l, color = p.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** One round button of [KitQsHeader] / [KitQsMediaCard]: the caller's modifier carries its tag. */
class KitQsAction(val icon: Painter?, val description: String, val modifier: Modifier = Modifier, val active: Boolean = false, val text: String? = null,
    val onClick: () -> Unit)

/** #2177 The top line of the One UI panel: [time] large over [date], the small round [actions] (edit, power, settings) at the right. */
@Composable
fun KitQsHeader(time: String, date: String, actions: List<KitQsAction>, modifier: Modifier = Modifier, timeModifier: Modifier = Modifier) {
    val p = LocalKitPalette.current
    Row(modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(time, color = p.textPrimary, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = timeModifier)
            Text(date, color = p.textSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        for (a in actions) {
            Spacer(Modifier.width(8.dp))
            KitQsRoundButton(a.icon, a.description, a.modifier, active = a.active, text = a.text, size = KitQs.headerButton, onClick = a.onClick)
        }
    }
}

/**
 * #2177 The rounded block of round toggles with its drag handle: [columns] per row, [collapsedRows] rows while collapsed, every item once
 * [expanded]. The handle at the bottom opens it on a tap or a downward drag and closes it on an upward drag; it only shows when there is
 * more than the collapsed rows hold. [handleModifier] carries the handle's tag.
 */
@Composable
fun <T> KitQsExpandableGrid(
    items: List<T>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
    columns: Int = KitQs.COLUMNS,
    collapsedRows: Int = 2,
    cell: @Composable (T, Modifier) -> Unit,
) {
    val p = LocalKitPalette.current
    val cap = columns.coerceAtLeast(1) * collapsedRows
    val shown = if (expanded) items else items.take(cap)
    val change by rememberUpdatedState(onExpandedChange)
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(KitQs.radius)).background(p.surface).padding(horizontal = KitQs.pad, vertical = 10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (line in shown.chunked(columns.coerceAtLeast(1))) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                for (item in line) cell(item, Modifier.weight(1f))
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (items.size > cap) Box(
            handleModifier.fillMaxWidth().height(22.dp)
                .pointerInput(expanded) { detectTapGestures { change(!expanded) } }
                .pointerInput(expanded) {
                    var total = 0f
                    detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = {
                        if (total > 12f) change(true) else if (total < -12f) change(false)
                    }) { c, dy -> c.consume(); total += dy }
                }
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = if (expanded) "Collapse the toggles" else "Expand the toggles"
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.width(40.dp).height(4.dp).clip(CircleShape).background(p.textSecondary)) }
    }
}

/** One transport button of [KitQsMediaCard]. */
class KitQsMediaButton(val icon: Painter?, val description: String, val modifier: Modifier = Modifier, val text: String? = null,
    val active: Boolean = false, val enabled: Boolean = true, val onClick: () -> Unit)

/** #2177 The media player card: [icon] disc, [title] over [subtitle], the [buttons] (previous, play-pause, next) at the right. */
@Composable
fun KitQsMediaCard(
    title: String,
    subtitle: String,
    icon: Painter?,
    active: Boolean,
    buttons: List<KitQsMediaButton>,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalKitPalette.current
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(KitQs.radius)).background(p.surface).then(click).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        KitQsDisc(icon, active, KitQs.pillDisc, text = if (icon == null) title.take(1) else null)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.textPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = p.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
        for (b in buttons) {
            Spacer(Modifier.width(6.dp))
            KitQsRoundButton(b.icon, b.description, b.modifier, active = b.active, text = b.text, size = KitQs.headerButton, enabled = b.enabled,
                onClick = b.onClick)
        }
    }
}

/**
 * #2177 A rounded group that is collapsed until its header line is tapped: [title] with [summary] (how many are on) and a chevron. The
 * rows go in [content], composed only while [expanded] (a collapsed group costs one line). [headerModifier] carries the header's tag.
 */
@Composable
fun KitQsDropdown(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(KitQs.radius)).background(p.surface)) {
        Row(headerModifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = KitQs.pad, vertical = 12.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = if (expanded) "Expanded" else "Collapsed"
            }, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = p.textPrimary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(summary, color = p.textSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Text(if (expanded) "▴" else "▾", color = p.accent, style = MaterialTheme.typography.titleSmall)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp), content = content)
    }
}

/** #2177 A small heading between the rows of a [KitQsDropdown] (the topic of the rows under it). */
@Composable
fun KitQsGroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = LocalKitPalette.current.accent, style = MaterialTheme.typography.labelSmall, maxLines = 1,
        modifier = modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp, bottom = 2.dp))
}

/**
 * #2177 One dense row: a small disc, the [label] over what was read ([detail], one line), and the [status] word at the right. A tap
 * calls [onClick], a long press [onLongClick]; [note] (a missing grant) replaces the detail in the warning colour when given.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KitQsCompactRow(
    label: String,
    status: String,
    detail: String,
    icon: Painter?,
    active: Boolean,
    modifier: Modifier = Modifier,
    discModifier: Modifier = Modifier,
    statusModifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalKitPalette.current
    val click = if (onClick != null || onLongClick != null) Modifier.combinedClickable(
        enabled = enabled, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onClick = { onClick?.invoke() }) else Modifier
    Row(modifier.fillMaxWidth().heightIn(min = KitQs.compactRow).clip(RoundedCornerShape(14.dp)).then(click).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        KitQsDisc(icon, active, KitQs.compactDisc, discModifier, text = if (icon == null) label.take(1) else null)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = p.textPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, color = p.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(status, color = if (active) p.accent else p.textSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            modifier = statusModifier)
    }
}
