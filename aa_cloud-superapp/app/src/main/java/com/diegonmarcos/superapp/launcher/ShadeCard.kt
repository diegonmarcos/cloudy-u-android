package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * #2060 THE notification-centre card of Notify > Cards. Every card on All, Persistents and Background (the app groups, the
 * live alarm cards, the persistent summary lines, the badge cards, the background cards, the notification access line, the
 * archive timeline) is ONE composable, [NotifyCard], a replica of the Android shade's card (One UI 8 metrics, [NotifCard]):
 *  - the container: the translucent dark surface, 28 dp corners, full width ([ShadeCard.View] in its semantics);
 *  - the app row: the tinted app glyph, the app name, " • " time or state, then the card's own controls (the live dot, the
 *    expand chevron [ShadeCardChevron]); or, in its one-line form (`oneLine` set: a folded card), the app name, the headline
 *    and the controls ([ShadeCard.Header] in its semantics);
 *  - the body: [NotifyCardText] (headline, text, progress, sub text, lines) and [NotifyCardButtons] (the card's actions).
 * The container and the app row are private to this file, so no page can assemble a card of its own: NotifyCardOne2086Test
 * renders the three pages and fails on any text drawn outside a NotifyCard, test-notify-shade-card-2060.sh holds the
 * sources to it with mutations.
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
private fun ShadeCardBox(
    view: String,
    modifier: Modifier = Modifier,
    outer: Modifier = Modifier,
    surface: Color = NotifCard.surface,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    inner: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(outer.fillMaxWidth().clip(NotifCard.shape).background(surface).semantics { shadeCardView = view }.then(modifier)) {
        backdrop?.invoke(this)
        Column(Modifier.fillMaxWidth().then(inner), content = content)
    }
}

/**
 * THE card of Notify > Cards (see [ShadeCard]): the container, the app row and the body, in that order, on every page.
 * [oneLine] set draws the app row in its one-line form (a folded card: app name, headline, controls). [trailing] holds the
 * card's controls (state, "+N", the live dot, the chevron). [inner] wraps the app row and the body (a test tag over both).
 */
@Composable
internal fun NotifyCard(
    view: String,
    glyph: @Composable () -> Unit,
    appName: String,
    modifier: Modifier = Modifier,
    outer: Modifier = Modifier,
    inner: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
    time: String? = null,
    oneLine: String? = null,
    oneLineTag: String? = null,
    oneLineWeight: FontWeight = FontWeight.SemiBold,
    headerPadding: PaddingValues? = null,
    surface: Color = NotifCard.surface,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    body: @Composable ColumnScope.() -> Unit = {},
) {
    ShadeCardBox(view, modifier = modifier, outer = outer, surface = surface, backdrop = backdrop, inner = inner) {
        ShadeCardHeader(
            glyph = glyph, appName = appName, modifier = headerModifier, time = time, title = oneLine, titleTag = oneLineTag,
            titleWeight = oneLineWeight, padding = headerPadding ?: if (oneLine != null) ShadeCard.linePad else ShadeCard.headerPad,
            trailing = trailing,
        )
        body()
    }
}

/** #1543 the red of a card line flagged alert (the AI badge's "runs out before reset"). */
internal val NOTIFY_CARD_ALERT = Color(0xFFFF5252)

/**
 * The text of a card, as the Persistents badge card has always drawn it: the headline large, the supporting text, the
 * progress bar, the sub text, then the lines (label and value; monospaced when preformatted; tiles for quotes).
 */
@Composable
internal fun NotifyCardText(
    headline: String,
    sub: String = "",
    progress: Float? = null,
    progressTag: String? = null,
    accent: Color = NotifCard.title,
    subText: String = "",
    subTextTag: String? = null,
    lines: List<com.diegonmarcos.superapp.notificationcenter.BadgeCardData.Line> = emptyList(),
    quotes: Boolean = false,
) {
    if (headline.isNotBlank()) Text(headline, color = NotifCard.title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
        fontFamily = NotifCard.font, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 6.dp))
    if (sub.isNotBlank()) Text(sub, color = NotifCard.body, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font,
        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    progress?.let { p ->
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(NotifCard.pill)
            .then(if (progressTag != null) Modifier.testTag(progressTag) else Modifier)) {
            Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).height(6.dp).clip(CircleShape).background(accent))
        }
    }
    if (subText.isNotBlank()) Text(subText, color = NotifCard.meta,
        fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp).then(if (subTextTag != null) Modifier.testTag(subTextTag) else Modifier))
    if (quotes) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in lines) Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(NotifCard.pill)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(l.label, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1)
                Text(l.value, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.SemiBold,
                    fontFamily = NotifCard.font, maxLines = 1)
            }
        }
    } else for (l in lines) if (l.mono) {
        // #1543 a preformatted line (the AI badge's weekly block): monospaced so its columns line up, red when the
        // week runs out before its reset.
        Text(l.value, color = if (l.alert) NOTIFY_CARD_ALERT else NotifCard.body, fontSize = NotifCard.metaSp,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 2, softWrap = true,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    } else Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        if (l.label.isNotBlank()) Text(l.label, color = NotifCard.meta, fontSize = NotifCard.bodySp,
            fontFamily = NotifCard.font, maxLines = 1, modifier = Modifier.padding(end = 10.dp))
        Text(l.value, color = if (l.alert) NOTIFY_CARD_ALERT else NotifCard.body, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** One action of a card: its label, its icon (0: the label's initial in the circle) and what a tap does. */
internal data class NotifyCardButton(val label: String, val tag: String, @androidx.annotation.DrawableRes val icon: Int = 0, val onClick: () -> Unit)

/** The card's actions, as the Persistents badge card has always drawn them: an icon in a tinted circle, the label under it. */
@Composable
internal fun NotifyCardButtons(buttons: List<NotifyCardButton>, accent: Color, modifier: Modifier = Modifier) {
    if (buttons.isEmpty()) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (a in buttons) Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                .semantics(mergeDescendants = true) { role = Role.Button; contentDescription = a.label }
                .clickable(onClick = a.onClick)
                .padding(vertical = 4.dp)
                .testTag(a.tag),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                if (a.icon != 0) androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(BadgeActionIcon.resolve(ctx, a.icon)), null,
                    tint = accent, modifier = Modifier.size(22.dp))
                else Text(a.label.trim().take(1).uppercase(), color = accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = NotifCard.font)
            }
            Text(a.label, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

/**
 * The card's app row. [time] follows the name after " • " (a time, "live", "not posted"); [title] turns the row into the
 * one-line form (name in grey, then the headline). [trailing] holds the card's own controls (state, "+N", the chevron).
 */
@Composable
private fun ShadeCardHeader(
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

/** A thin divider between two entries of one card. */
@Composable
internal fun ShadeCardDivider() {
    Box(Modifier.padding(horizontal = NotifCard.pad).fillMaxWidth().height(0.7.dp).background(NotifCard.divider))
}
