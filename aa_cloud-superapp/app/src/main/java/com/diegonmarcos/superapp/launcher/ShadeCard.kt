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
import androidx.compose.ui.draw.alpha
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
import com.diegonmarcos.superapp.core.NotifyCardModel

/**
 * #2060 THE notification-centre card of Notify > Cards. Every card on All, Persistents and Background (the app groups, the
 * live alarm cards, the persistent summary lines, the badge cards, the background cards, the notification access line, the
 * archive timeline) is ONE composable, [NotifyCard], a replica of the Android shade's card (One UI 8 metrics, [NotifCard]):
 *  - the container: the translucent dark surface, 28 dp corners, full width ([ShadeCard.View] in its semantics);
 *  - the app row: the tinted app glyph, the app name, " • " time or state, then the card's own controls (the live dot) and
 *    the chevron that cycles the three states ([CardStage]) ([ShadeCard.Header] in its semantics);
 *  - the title, then the rows the stage allows (1 / 13 / all), then, expanded, the card's buttons ([NotifyCardButtons]).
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
 * #2088 the three states of EVERY Notify card, owned by [NotifyCard] so no page can differ: COLLAPSED shows the title and at
 * most 1 row (Android's collapsed notification), EXPANDED_1 at most 13 rows (Android's expanded big style), EXPANDED_2 every
 * row (this app's extra). The chevron cycles COLLAPSED -> EXPANDED_1 -> EXPANDED_2 -> COLLAPSED. The buttons show once expanded.
 * The limits are [NotifyCardModel]'s, the same the shared Android builders (FleetNotify, BackgroundApps) post with.
 */
internal enum class CardStage(val maxRows: Int) {
    COLLAPSED(NotifyCardModel.COLLAPSED_ROWS), EXPANDED_1(NotifyCardModel.EXPANDED_1_ROWS), EXPANDED_2(Int.MAX_VALUE);
    fun next(): CardStage = when (this) { COLLAPSED -> EXPANDED_1; EXPANDED_1 -> EXPANDED_2; EXPANDED_2 -> COLLAPSED }
    companion object {
        fun decode(raw: String?, default: CardStage): CardStage = values().firstOrNull { it.name == raw } ?: default
    }
}

/** One row of a card's body (a line of text, a progress bar, a table, a control row): what [CardStage] counts. */
internal typealias CardRow = @Composable () -> Unit

/** The semantics a card carries for the tests: its stage, whether it is drawn enabled, and each row's index. */
internal val NotifyCardStage = SemanticsPropertyKey<String>("NotifyCardStage")
internal val NotifyCardEnabled = SemanticsPropertyKey<Boolean>("NotifyCardEnabled")
internal val NotifyCardRow = SemanticsPropertyKey<Int>("NotifyCardRow")
private var SemanticsPropertyReceiver.notifyCardStage by NotifyCardStage
private var SemanticsPropertyReceiver.notifyCardEnabled by NotifyCardEnabled
private var SemanticsPropertyReceiver.notifyCardRow by NotifyCardRow

/** The surface of a card whose app is not running (#2088: the same card, gray). */
internal val NOTIFY_CARD_DISABLED = Color(0xFF26262A)

/**
 * THE card of Notify > Cards (see [ShadeCard]): the container, the app row (glyph, name, " • " time or state, [trailing]
 * controls, the chevron), the [title], the [rows] the [stage] allows, then (expanded) the [buttons] and the [footer].
 * [enabled] false draws the same card gray (an app not running). [onStage] is called with the next stage when the chevron
 * is tapped ([chevronClick] false: the caller's own header gesture moves it, the chevron only shows it). [footerAlways]: a
 * box of the OTHER pages (Cloudy Apps, Phone Apps, Inboxes) keeps its per-box action row in every state (#1068: a per-box
 * action is never out of reach); on the Cards pages (All, Persistents, Background) the buttons show once expanded.
 */
@Composable
internal fun NotifyCard(
    view: String,
    glyph: @Composable () -> Unit,
    appName: String,
    stage: CardStage,
    onStage: (CardStage) -> Unit,
    chevronTag: String,
    modifier: Modifier = Modifier,
    outer: Modifier = Modifier,
    inner: Modifier = Modifier,
    headerModifier: Modifier = Modifier,
    time: String? = null,
    title: String = "",
    titleTag: String? = null,
    enabled: Boolean = true,
    surface: Color = NotifCard.surface,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    chevronClick: Boolean = true,
    rows: List<CardRow> = emptyList(),
    buttons: List<NotifyCardButton> = emptyList(),
    buttonsTag: String? = null,
    accent: Color = NotifCard.title,
    footer: (@Composable () -> Unit)? = null,
    footerAlways: Boolean = false,
) {
    ShadeCardBox(view, modifier = Modifier.semantics { notifyCardStage = stage.name; notifyCardEnabled = enabled }.then(modifier),
        outer = outer, surface = if (enabled) surface else NOTIFY_CARD_DISABLED, backdrop = backdrop,
        inner = inner.then(if (enabled) Modifier else Modifier.alpha(0.5f))) {
        ShadeCardHeader(
            glyph = glyph, appName = appName, modifier = headerModifier, time = time, padding = ShadeCard.headerPad,
            trailing = {
                trailing()
                ShadeCardChevron(expanded = stage == CardStage.EXPANDED_2, tag = chevronTag,
                    onClick = if (chevronClick) ({ onStage(stage.next()) }) else null)
            },
        )
        if (title.isNotBlank()) Text(title, color = NotifCard.title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
            fontFamily = NotifCard.font, maxLines = if (stage == CardStage.COLLAPSED) 1 else 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = NotifCard.pad, end = NotifCard.pad, top = 6.dp).then(if (titleTag != null) Modifier.testTag(titleTag) else Modifier))
        rows.take(stage.maxRows).forEachIndexed { i, r ->
            Box(Modifier.fillMaxWidth().semantics { notifyCardRow = i }) { r() }
        }
        if (stage != CardStage.COLLAPSED) {
            NotifyCardButtons(buttons, accent, Modifier.padding(horizontal = NotifCard.pad).then(if (buttonsTag != null) Modifier.testTag(buttonsTag) else Modifier))
            footer?.invoke()
        } else if (footerAlways) footer?.invoke()
        Box(Modifier.height(12.dp))
    }
}

/** #1543 the red of a card line flagged alert (the AI badge's "runs out before reset"). */
internal val NOTIFY_CARD_ALERT = Color(0xFFFF5252)

/** One line of a card's text: label and value ([mono] preformatted, [alert] red), padded as the card's body. */
internal fun textRow(text: String, color: Color = NotifCard.body, tag: String? = null, maxLines: Int = 2, meta: Boolean = false): CardRow = {
    Text(text, color = color, fontSize = if (meta) NotifCard.metaSp else NotifCard.bodySp, fontFamily = NotifCard.font, maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = NotifCard.pad, end = NotifCard.pad, top = 2.dp).then(if (tag != null) Modifier.testTag(tag) else Modifier))
}

private fun progressRow(p: Float, tag: String?, accent: Color): CardRow = {
    Box(Modifier.padding(start = NotifCard.pad, end = NotifCard.pad, top = 10.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(NotifCard.pill)
        .then(if (tag != null) Modifier.testTag(tag) else Modifier)) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).height(6.dp).clip(CircleShape).background(accent))
    }
}

private fun quotesRow(lines: List<com.diegonmarcos.superapp.notificationcenter.BadgeCardData.Line>): CardRow = {
    Row(Modifier.fillMaxWidth().padding(start = NotifCard.pad, end = NotifCard.pad, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (l in lines) Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(NotifCard.pill)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Text(l.label, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, maxLines = 1)
            Text(l.value, color = NotifCard.title, fontSize = NotifCard.bodySp, fontWeight = FontWeight.SemiBold,
                fontFamily = NotifCard.font, maxLines = 1)
        }
    }
}

/** #1543 a preformatted line (the AI badge's weekly block): monospaced so its columns line up, red when the week runs out. */
private fun monoRow(l: com.diegonmarcos.superapp.notificationcenter.BadgeCardData.Line): CardRow = {
    Text(l.value, color = if (l.alert) NOTIFY_CARD_ALERT else NotifCard.body, fontSize = NotifCard.metaSp,
        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 2, softWrap = true,
        modifier = Modifier.fillMaxWidth().padding(start = NotifCard.pad, end = NotifCard.pad, top = 4.dp))
}

private fun labelRow(l: com.diegonmarcos.superapp.notificationcenter.BadgeCardData.Line): CardRow = {
    Row(Modifier.fillMaxWidth().padding(start = NotifCard.pad, end = NotifCard.pad, top = 6.dp)) {
        if (l.label.isNotBlank()) Text(l.label, color = NotifCard.meta, fontSize = NotifCard.bodySp,
            fontFamily = NotifCard.font, maxLines = 1, modifier = Modifier.padding(end = 10.dp))
        Text(l.value, color = if (l.alert) NOTIFY_CARD_ALERT else NotifCard.body, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/**
 * The rows of a card's text, as the Persistents badge card has always drawn them: the supporting text, the progress bar,
 * the sub text, then the lines (label and value; monospaced when preformatted; one row of tiles for quotes).
 */
internal fun textRows(
    sub: String = "",
    progress: Float? = null,
    progressTag: String? = null,
    accent: Color = NotifCard.title,
    subText: String = "",
    subTextTag: String? = null,
    lines: List<com.diegonmarcos.superapp.notificationcenter.BadgeCardData.Line> = emptyList(),
    quotes: Boolean = false,
    graphic: com.diegonmarcos.superapp.notificationcenter.CardGraphic.G? = null,
    graphicTag: String? = null,
): List<CardRow> {
    val out = mutableListOf<CardRow>()
    if (sub.isNotBlank()) out.add(textRow(sub))
    if (progress != null) out.add(progressRow(progress, progressTag, accent))
    // #2126 the graphic the badge's notification carries (a bar, or the forecast's columns), after the text it illustrates
    if (graphic != null) out.add(graphicRow(graphic, graphicTag))
    if (subText.isNotBlank()) out.add(textRow(subText, NotifCard.meta, subTextTag, meta = true))
    if (quotes) { if (lines.isNotEmpty()) out.add(quotesRow(lines)) }
    else for (l in lines) out.add(if (l.mono) monoRow(l) else labelRow(l))
    return out
}

/** One action of a card: its label, its icon (0: the label's initial in the circle) and what a tap does. */
internal data class NotifyCardButton(val label: String, val tag: String, @androidx.annotation.DrawableRes val icon: Int = 0,
    /** #2145 a mode's real state (null = not a toggle): filled while true. [enabled] false dims the button (a tap still runs its intent, which says why) and [note] is its reason. */
    val active: Boolean? = null, val enabled: Boolean = true, val note: String = "", val onClick: () -> Unit)

/** The card's actions, as the Persistents badge card has always drawn them: an icon in a tinted circle, the label under it. */
@Composable
private fun NotifyCardButtons(buttons: List<NotifyCardButton>, accent: Color, modifier: Modifier = Modifier) {
    if (buttons.isEmpty()) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (a in buttons) Column(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = a.label + (a.active?.let { if (it) ", on" else ", off" } ?: "") + (if (a.note.isNotEmpty()) ", ${a.note}" else "")
                }
                .alpha(if (a.enabled) 1f else 0.4f)
                .clickable(onClick = a.onClick)
                .padding(vertical = 4.dp)
                .testTag(a.tag),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val on = a.active == true
            Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) accent else accent.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                if (a.icon != 0) androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(BadgeActionIcon.resolve(ctx, a.icon)), null,
                    tint = if (on) NotifCard.surface else accent, modifier = Modifier.size(22.dp))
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
