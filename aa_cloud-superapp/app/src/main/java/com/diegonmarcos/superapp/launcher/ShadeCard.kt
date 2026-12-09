package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * #2060 THE notification-centre card of Notify > Cards. All, Persistents and Background (and every other card on those
 * pages: the live alarm cards, the persistent summary, the timeline, the notification access line) draw their cards
 * through these functions alone, so the three views look exactly alike and as the Android shade does (One UI 8 metrics,
 * [NotifCard]):
 *  - [ShadeCardBox] the container: the translucent dark surface, 28 dp corners, full width;
 *  - [ShadeCardHeader] the app row: the tinted app glyph, the app name, " • " time or state, then the card's own trailing
 *    controls; or, in its one-line form ([title] set), the app name, the headline and the controls (an ongoing card folded);
 *  - [ShadeCardChevron] the expand / fold control (a chevron in a circle);
 *  - [ShadeCardEntry] one notification inside the card: title (semibold), text, extra lines;
 *  - [ShadeCardActions] the card's action pills.
 * Every container carries [ShadeCard.View] and every header [ShadeCard.Header] in its semantics, which is what the parity
 * test (NotifyShadeCard2060Test) reads on each page; test-notify-shade-card-2060.sh holds the sources to it with mutations.
 */
internal object ShadeCard {
    const val ALL = "all"
    const val PERSISTENT = "persistent"
    const val BACKGROUND = "background"
    /** The other Notify pages that share the card (Cloudy Apps, Phone Apps, Configs and the Archive). */
    const val OTHER = "other"

    /** Which view drew a card container (semantics). */
    val View = SemanticsPropertyKey<String>("ShadeCardView")
    /** The app name of a card header (semantics). */
    val Header = SemanticsPropertyKey<String>("ShadeCardHeader")

    /** The header's two paddings: the full card's app row, and the one-line (folded ongoing) form. */
    val headerPad = PaddingValues(start = NotifCard.pad, end = 12.dp, top = 12.dp, bottom = 2.dp)
    val linePad = PaddingValues(start = NotifCard.pad, end = 10.dp, top = 9.dp, bottom = 9.dp)
}

internal var SemanticsPropertyReceiver.shadeCardView by ShadeCard.View
internal var SemanticsPropertyReceiver.shadeCardHeader by ShadeCard.Header

/**
 * The card container. [outer] goes before the clip (a bottom gap); [modifier] after it (clicks, padding, test tags), so a
 * ripple stays inside the rounded corners. [backdrop] draws behind the content (the media card's album art).
 */
@Composable
internal fun ShadeCardBox(
    view: String,
    modifier: Modifier = Modifier,
    outer: Modifier = Modifier,
    surface: Color = NotifCard.surface,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(outer.fillMaxWidth().clip(NotifCard.shape).background(surface).semantics { shadeCardView = view }.then(modifier)) {
        backdrop?.invoke(this)
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/**
 * The card's app row. [time] follows the name after " • " (a time, "live", "not posted"); [title] turns the row into the
 * one-line form (name in grey, then the headline). [trailing] holds the card's own controls (state, "+N", the chevron).
 */
@Composable
internal fun ShadeCardHeader(
    glyph: @Composable () -> Unit,
    appName: String,
    modifier: Modifier = Modifier,
    time: String? = null,
    title: String? = null,
    titleTag: String? = null,
    titleWeight: FontWeight = FontWeight.SemiBold,
    padding: PaddingValues = if (title != null) ShadeCard.linePad else ShadeCard.headerPad,
    nameMax: Dp = if (title != null) 120.dp else 200.dp,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().semantics { shadeCardHeader = appName }.padding(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph()
        Text(appName, color = if (title != null) NotifCard.meta else NotifCard.title, fontSize = NotifCard.nameSp,
            fontWeight = FontWeight.Medium, fontFamily = NotifCard.font, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).widthIn(max = nameMax))
        if (time != null) Text(" • $time", color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1)
        if (title != null) Text(title, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = titleWeight,
            fontFamily = NotifCard.font, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 10.dp).then(if (titleTag != null) Modifier.testTag(titleTag) else Modifier))
        else Box(Modifier.weight(1f))
        trailing()
    }
}

/** The header's live dot (the app's tint while posted, grey otherwise). */
@Composable
internal fun ShadeCardDot(on: Boolean, tint: Color) {
    Box(Modifier.padding(start = 6.dp).size(8.dp).clip(CircleShape).background(if (on) tint else NotifCard.pill))
}

/** The expand / fold control: a chevron in a circle. [onClick] null draws it only (the whole header is the control). */
@Composable
internal fun ShadeCardChevron(expanded: Boolean, tag: String, onClick: (() -> Unit)? = null) {
    Box(
        Modifier.padding(start = 8.dp).size(28.dp).clip(CircleShape).background(NotifCard.pill)
            .semantics { role = Role.Button; contentDescription = if (expanded) "Collapse" else "Expand" }
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (expanded) "▴" else "▾", color = NotifCard.title, fontSize = 14.sp, fontFamily = NotifCard.font)
    }
}

/** One notification inside a card: its title, its text and any further lines (each a line of the expanded card). */
@Composable
internal fun ShadeCardEntry(
    title: String,
    modifier: Modifier = Modifier,
    text: String = "",
    lines: List<String> = emptyList(),
    meta: List<String> = emptyList(),
    textMaxLines: Int = 4,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = NotifCard.pad).padding(top = 6.dp)) {
        if (title.isNotBlank()) Text(title, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.SemiBold,
            fontFamily = NotifCard.font, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (text.isNotBlank()) Text(text, color = NotifCard.body, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font,
            maxLines = textMaxLines, overflow = TextOverflow.Ellipsis)
        lines.forEach { Text(it, color = NotifCard.body, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font) }
        meta.forEach { Text(it, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font) }
    }
}

/** One action pill of a card. */
internal data class ShadeAction(val label: String, val tag: String, val onClick: () -> Unit)

/** The card's action pills, One UI's row under the text (scrolls sideways when they do not fit). */
@Composable
internal fun ShadeCardActions(actions: List<ShadeAction>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    Row(modifier.fillMaxWidth().padding(start = NotifCard.pad, end = NotifCard.pad, top = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
        actions.forEach { a ->
            Box(
                Modifier.height(NotifCard.actionHeight).clip(NotifCard.actionShape).background(NotifCard.pill)
                    .semantics { role = Role.Button }.clickable(onClick = a.onClick)
                    .padding(horizontal = 14.dp).testTag(a.tag),
                contentAlignment = Alignment.Center,
            ) { Text(a.label, color = NotifCard.title, fontSize = NotifCard.actionSp, fontFamily = NotifCard.font, maxLines = 1) }
        }
    }
}

/** A thin divider between two entries of one card. */
@Composable
internal fun ShadeCardDivider() {
    Box(Modifier.padding(horizontal = NotifCard.pad).fillMaxWidth().height(0.7.dp).background(NotifCard.divider))
}
