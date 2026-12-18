package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.notificationcenter.BadgeCardData
import com.diegonmarcos.superapp.notificationcenter.BadgeDeclaration
import com.diegonmarcos.superapp.notificationcenter.AppSplit
import com.diegonmarcos.superapp.notificationcenter.AppSwitches
import com.diegonmarcos.superapp.notificationcenter.BadgeServices
import com.diegonmarcos.superapp.notificationcenter.NotifySections
import com.diegonmarcos.superapp.notificationcenter.NotifyTitle
import com.diegonmarcos.superapp.notificationcenter.NotifyGroups
import com.diegonmarcos.superapp.ui.Haptics

/**
 * #1068 — the top of the Notify page: every declared badge as a One UI live / ongoing card, in the order build.json
 * ranks them (`card.rank` in `ui.notification_center.producers`; the shade's own group order is untouched). One list, one source: [BadgeDeclaration.badges] over [BadgeServices.declared]; a card exists for
 * every entry, drawn from [BadgeCardData] (the badge providers' real data), so a badge added to build.json is a card
 * here with no edit. No control lives on a card except the actions the badge's own notification carries (BadgeModel: every one, as an icon button): the switches, Launch and customisation are in the page's Settings
 * section at the very bottom.
 */
internal object BadgeCardTags {
    const val LIST = "badge-cards"
    /** The "City - Sun 08.11.2026 - 12:17" line on top of the page. */
    const val TITLE = "badge-title"
    /** One Cloudy / Phone sub-group of an app section. */
    fun sub(sectionId: String, subId: String) = "badge-sub:$sectionId:$subId"
    fun appSwitch(sectionId: String, pkg: String) = "badge-app:$sectionId:$pkg"
    fun card(id: String) = "badge-card:$id"
    /** The subtitle of a section (a shade group id). */
    fun section(groupId: String) = "badge-section:$groupId"
    fun progress(id: String) = "badge-card-progress:$id"
    /** #2126 the graphic (bar or columns) of a persistent card, read back from its notification. */
    fun graphic(id: String) = "badge-card-graphic:$id"
    /** One action button of a card (an icon button); [actionId] is the id the badge's own notification action carries. */
    fun action(id: String, actionId: String) = "badge-card-action:$id:$actionId"
    fun actions(id: String) = "badge-card-actions:$id"
    /** The sub-text line (the notification's sub text). */
    fun subText(id: String) = "badge-card-subtext:$id"
    /** #1672 the collapse / expand control of a card, and the one-line collapsed body. */
    fun toggle(id: String) = "badge-card-toggle:$id"
    fun collapsed(id: String) = "badge-card-collapsed:$id"
    fun expanded(id: String) = "badge-card-expanded:$id"
    /** #1907 the app-name row (the card's title) and the Weather card's rows / detail view. */
    fun title(id: String) = "badge-card-title:$id"
    fun weatherRow(id: String, rowId: String) = "badge-card-weather-row:$id:$rowId"
    fun weatherDetailToggle(id: String) = "badge-card-weather-detail-toggle:$id"
    fun weatherDetail(id: String) = "badge-card-weather-detail:$id"
    /** #1672 one ongoing line of a badge in the All page's summary. */
    fun summary(id: String) = "badge-summary:$id"
    const val SUMMARY = "badge-summary"
    /** #1794 the All page summary: a category subtitle, a badge's whole box, its arrow, and its two shade states. */
    fun summarySection(groupId: String) = "badge-summary-section:$groupId"
    fun summaryBox(id: String) = "badge-summary-box:$id"
    fun summaryArrow(id: String) = "badge-summary-arrow:$id"
    fun summaryFirst(id: String) = "badge-summary-first:$id"
    fun summarySecond(id: String) = "badge-summary-second:$id"
    /** #1672 the Media badge's MediaHub session line. */
    fun mediaHub(id: String) = "badge-media-hub:$id"
}

/**
 * #1672 every badge card has a COLLAPSED view (one line: icon, name, key value) and an EXPANDED one (everything). The
 * choice is the owner's, per badge, and survives the launcher restarts (committed, not applied). Default: expanded,
 * which is what the page drew before #1672.
 */
internal object BadgeCollapse {
    private const val PREFS = "notify_badge_collapse"
    private fun p(ctx: android.content.Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
    /** #2088 the card's stage ([CardStage]); a card stored only as folded (before #2088) reads COLLAPSED, else [default]. */
    fun stage(ctx: android.content.Context, id: String, default: CardStage = CardStage.EXPANDED_1): CardStage = runCatching {
        val raw = p(ctx).getString("stage:$id", null)
        if (raw != null) CardStage.decode(raw, default) else if (p(ctx).getBoolean(id, false)) CardStage.COLLAPSED else default
    }.getOrDefault(default)
    fun setStage(ctx: android.content.Context, id: String, s: CardStage) {
        runCatching { p(ctx).edit().putString("stage:$id", s.name).putBoolean(id, s == CardStage.COLLAPSED).commit() }
    }
    fun isCollapsed(ctx: android.content.Context, id: String): Boolean = stage(ctx, id) == CardStage.COLLAPSED
    fun set(ctx: android.content.Context, id: String, collapsed: Boolean) =
        setStage(ctx, id, if (collapsed) CardStage.COLLAPSED else CardStage.EXPANDED_1)
}

/** One section of the Notify page: a shade group (build.json `groups`) and its badges, in the group's member order. */
internal data class BadgeSection(val id: String, val title: String, val badges: List<BadgeDeclaration.Badge>)

/**
 * The page's sections: the SAME groups the shade bundles badges into ([NotifyGroups.ordered], the owner's order, default =
 * build.json order), each with its members in declared order. A badge in no group goes last under no title. One list
 * decides both the shade grouping and the page, so they cannot disagree.
 */
internal fun badgeSections(ctx: android.content.Context): List<BadgeSection> {
    val all = BadgeDeclaration.badges(BadgeServices.declared)
    val byId = all.associateBy { it.id }
    val seen = mutableSetOf<String>()
    val out = mutableListOf<BadgeSection>()
    // #1672 the PAGE order (Media, Me Infos, Device Infos, Actions) is build.json's page_order, not the shade order the
    // owner may have moved: the page must read the same on every phone. A group page_order omits still comes, after.
    val shade = NotifyGroups.ordered(ctx)
    val groups = NotifySections.pageGroupOrder(NotifySections.pageOrder, shade.map { it.id })
        .mapNotNull { id -> shade.firstOrNull { it.id == id } }
    for (g in groups) {
        val m = BadgeDeclaration.rankOrder(all, g.members.mapNotNull { byId[it] }).filter { seen.add(it.id) }
        if (m.isNotEmpty()) out += BadgeSection(g.id, g.label, m)
    }
    val rest = BadgeDeclaration.rankOrder(all, all.filter { it.id !in seen })
    if (rest.isNotEmpty()) out += BadgeSection("", "", rest)
    return out
}

/** The declared badges in display order: section by section. */
internal fun orderedBadges(ctx: android.content.Context): List<BadgeDeclaration.Badge> =
    badgeSections(ctx).flatMap { it.badges }

@Composable
internal fun BadgeCards(summary: Boolean = false) {
    val ctx = LocalContext.current
    val sections = remember { badgeSections(ctx).map { s -> s to s.badges.map { BadgeCardData.read(ctx, it) } } }
    val city = remember { NotifyTitle.cityOf(ctx) }
    val title by androidx.compose.runtime.produceState(NotifyTitle.format(city, System.currentTimeMillis())) {
        while (true) {
            value = NotifyTitle.format(NotifyTitle.cityOf(ctx), System.currentTimeMillis())
            kotlinx.coroutines.delay(com.diegonmarcos.superapp.system.LowPowerMode.scaled(30_000L)) // #1687
        }
    }
    Column(Modifier.fillMaxWidth().testTag(BadgeCardTags.LIST), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
        // "City - Sun 08.11.2026 - 12:17": the city is the Weather badge's resolved place.
        Text(title, color = NotifCard.title, fontSize = NotifCard.titleSp, fontWeight = FontWeight.SemiBold,
            fontFamily = NotifCard.font, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp).testTag(BadgeCardTags.TITLE))
        if (summary) {
            // #1672 the All page: the persistent badges as Android shows ongoing items - one line each, on top, in
            // section order; the full cards are the Persistent Badges sub-page. #1794 grouped under the same declared
            // categories (a subtitle per section), and each line opens in two steps to the badge's two shade states.
            Column(Modifier.fillMaxWidth().testTag(BadgeCardTags.SUMMARY), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((s, cards) in sections) androidx.compose.runtime.key(s.id) {
                    if (s.title.isNotBlank()) SectionHeader(s.title, BadgeCardTags.summarySection(s.id))
                    // #2060 every line is THE notification-centre card (NotifyCard), in its one-line form
                    for (d in cards) androidx.compose.runtime.key(d.badge.id) { SummaryBadgeLine(d) }
                }
            }
            Box(Modifier.height(NotifCard.gap))
            return@Column
        }
        // #1672 only the four badge sections are drawn here; the app lists of `app_sections` (Cloud / Phone Publisher,
        // Apps Keep Alive) moved into the page's Configs, and the notifications themselves follow as page blocks.
        for ((s, cards) in sections) androidx.compose.runtime.key(s.id) {
            // A plain subtitle, not a control: sections do not collapse; each CARD does (#1672).
            if (s.title.isNotBlank()) SectionHeader(s.title, BadgeCardTags.section(s.id))
            for (d in cards) androidx.compose.runtime.key(d.badge.id) { BadgeCard(d) }
        }
        Box(Modifier.height(NotifCard.gap))
    }
}

@Composable
private fun SectionHeader(text: String, tag: String) =
    Text(text, color = NotifCard.meta, fontSize = NotifCard.nameSp, fontWeight = FontWeight.Medium,
        fontFamily = NotifCard.font, maxLines = 1, modifier = Modifier.padding(start = 4.dp, top = 6.dp).testTag(tag))

/**
 * Cloud Publisher / Phone Publisher / Apps Keep Alive (#1603): its own header, then its app rows — READ-ONLY on the
 * viewer (#1603a: the Notify page the user reads carries NO switches on any card or section). A push section carries a
 * `filter` (cloudy | phone) and draws the one matching AppSplit side as a flat list — no inner sub-header, the section
 * label already names the side. The keep-alive section has no filter and keeps its two labelled sub-groups (Cloudy,
 * Phone). The owner's per-app on/off lives in Settings' flat declared-badge list (BadgePanes), never here.
 */
@Composable
internal fun AppSectionBlock(sec: NotifySections.AppSection) {
    val ctx = LocalContext.current
    val apps = remember { AppSwitches.knownApps(ctx) }
    val (cloudy, phone) = remember(apps) { AppSplit.split(apps) }
    SectionHeader(sec.label, BadgeCardTags.section(sec.id))
    // A filtered push section is ONE flat block of its side; otherwise the declared sub-groups, each a block.
    val blocks: List<Triple<String, String?, List<Pair<String, String>>>> =
        if (sec.filter.isNotBlank())
            listOf(Triple(sec.filter, null, if (sec.filter == AppSplit.CLOUDY) cloudy else phone))
        else sec.subs.map { Triple(it.id, it.label, if (it.id == AppSplit.CLOUDY) cloudy else phone) }
    for ((subId, subLabel, rows) in blocks) {
        // #2060 / #2088 THE notification-centre card (NotifyCard): the sub-group's name is its app row, one row per app
        var stage by androidx.compose.runtime.remember(sec.id, subId) { androidx.compose.runtime.mutableStateOf(CardStage.EXPANDED_2) }
        val appRows: List<CardRow> = if (rows.isEmpty()) listOf(textRow("No apps yet"))
            // Read-only: the app name only. No Switch, no mutable state — the viewer shows WHAT the shade groups, it does not control it.
            else rows.map { (_, label) -> textRow(label, NotifCard.title, maxLines = 1) }
        NotifyCard(ShadeCard.OTHER, glyph = { Icon(painterResource(Sections.iconResFor(ctx, "ic_settings")), null,
                tint = NotifCard.meta, modifier = Modifier.size(NotifCard.headerIcon)) },
            appName = subLabel ?: sec.label, stage = stage, onStage = { stage = it }, chevronTag = BadgeCardTags.sub(sec.id, subId) + ":toggle",
            modifier = Modifier.testTag(BadgeCardTags.sub(sec.id, subId)), rows = appRows)
    }
}


private fun accentOf(d: BadgeCardData.Data): Color =
    runCatching { Color(android.graphics.Color.parseColor(d.badge.card.accent)) }.getOrDefault(Color(0xFF8AB4F8))

/** #2088 Persistents: the badge's card, in the stage the owner left it (default EXPANDED_1), remembered per badge. */
@Composable
internal fun BadgeCard(d: BadgeCardData.Data) {
    val ctx = LocalContext.current
    val hostView = androidx.compose.ui.platform.LocalView.current
    var stage by androidx.compose.runtime.remember(d.badge.id) {
        androidx.compose.runtime.mutableStateOf(BadgeCollapse.stage(ctx, d.badge.id))
    }
    BadgeCardBody(d, stage, ShadeCard.PERSISTENT, BadgeCardTags.card(d.badge.id), BadgeCardTags.title(d.badge.id), BadgeCardTags.toggle(d.badge.id)) { s ->
        Haptics.tap(hostView); stage = s; BadgeCollapse.setStage(ctx, d.badge.id, s)
    }
}

/**
 * #1935 / #2088 THE badge card: the one builder both Notify pages draw, from the same [BadgeCardData.Data] (read back from the
 * badge's own posted notification, so the card and the Android notification are one model). Persistents draws it for every
 * badge ([BadgeCard]); the All page draws the very same function for each summary line ([SummaryBadgeLine]). Nothing about a
 * badge's fields or actions is declared twice. The three states are [NotifyCard]'s: COLLAPSED = the headline and the first
 * row (Android's collapsed notification), EXPANDED_1 = up to 13 rows and the buttons (Android's expanded), EXPANDED_2 = all.
 */
@Composable
internal fun BadgeCardBody(
    d: BadgeCardData.Data,
    stage: CardStage,
    view: String,
    cardTag: String,
    headerTag: String,
    chevronTag: String,
    gesture: Modifier = Modifier,
    onStage: (CardStage) -> Unit,
) {
    val ctx = LocalContext.current
    val hostView = androidx.compose.ui.platform.LocalView.current
    val accent = accentOf(d)
    val icon = remember(d.badge.icon) { Sections.iconResFor(ctx, d.badge.icon) }
    val tap = d.open
    // #1603 Samsung-UI media card: the album art, dimmed, fills the card behind the transport; a scrim keeps the text
    // readable. Only for the media kind, and only when the posted notification carried art — otherwise a plain surface.
    val weather = d.badge.id == com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService.BADGE_ID
    val art = if (d.badge.card.kind == "media") d.albumArt?.asImageBitmap() else null
    // The rows: the supporting line, the progress, the notification's sub text (a bare "Cloud SA - X" is only the app name
    // the header already shows), the lines; the Media session line, the idle Media row; the Weather day timelines.
    // #1907 the Weather card draws NOTHING between its title and the graphic: the value, the sub line, the hourly lines and
    // the progress live in its detail view ([WeatherDetail]) under the rows.
    val rows = mutableListOf<CardRow>()
    if (!weather) rows += textRows(
        sub = d.sub.ifBlank { d.note },
        progress = d.progress, progressTag = BadgeCardTags.progress(d.badge.id), accent = accent,
        subText = if (!d.subText.startsWith("Cloud SA - ")) d.subText else "", subTextTag = BadgeCardTags.subText(d.badge.id),
        lines = d.lines, quotes = d.badge.card.kind == "quotes",
        graphic = d.graphic, graphicTag = BadgeCardTags.graphic(d.badge.id),
    )
    if (d.badge.card.kind == "media") rows += padded { MediaHubLine(d.badge.id) }
    d.idle?.let { m -> rows += padded { IdleMediaRow(d.badge.id, m, hostView) } }
    // #1734 the Weather badge's expanded view also carries the day timelines (the same composable the date dropdown draws).
    if (weather) rows += padded {
        com.diegonmarcos.superapp.daytimelines.DayTimelinesCard(Modifier.padding(top = 6.dp), NotifCard.title, NotifCard.meta) { snap ->
            WeatherRowsBlock(d.badge.id, snap)
            WeatherDetail(d)
        }
    }
    // #2126 the forecast's vertical bars (one per day), the same graphic the Weather notification carries.
    if (weather) d.graphic?.let { rows += graphicRow(it, BadgeCardTags.graphic(d.badge.id)) }
    // #2060 / #2088 THE notification-centre card (NotifyCard, ShadeCard.kt): the same composable as All and Background
    NotifyCard(
        view,
        glyph = { Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(NotifCard.headerIcon)) },
        appName = d.appName,
        stage = stage,
        onStage = onStage,
        chevronTag = chevronTag,
        time = if (d.live) "live" else "not posted",
        title = if (weather && stage != CardStage.COLLAPSED) "" else d.headline.ifBlank { if (d.live) "live" else "not posted" },
        titleTag = if (stage == CardStage.COLLAPSED) BadgeCardTags.collapsed(d.badge.id) else null,
        modifier = gesture.then(if (tap != null) Modifier.clickable {
                Haptics.tap(hostView); runCatching { tap.send() }
            } else Modifier)
            .testTag(cardTag),
        inner = if (stage != CardStage.COLLAPSED) Modifier.testTag(BadgeCardTags.expanded(d.badge.id)) else Modifier,
        headerModifier = Modifier.testTag(headerTag),
        surface = if (art != null) Color(0xFF15151A) else NotifCard.surface,
        backdrop = {
            if (art != null) {
                androidx.compose.foundation.Image(art, null, Modifier.matchParentSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop, alpha = 0.45f)
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.38f)))
            }
        },
        // The app-name row of a One UI notification: small tinted icon, name, state, the live dot (then the chevron).
        trailing = { ShadeCardDot(d.live, accent) },
        rows = rows,
        buttons = actionButtons(d, hostView),
        buttonsTag = BadgeCardTags.actions(d.badge.id),
        accent = accent,
    )
}

/** A row drawn with the card's side padding. */
private fun padded(content: @Composable () -> Unit): CardRow = { Box(Modifier.fillMaxWidth().padding(horizontal = NotifCard.pad)) { content() } }

/** #1907 the seven Weather rows under the graphic: two columns, the label small over the value. */
@Composable
private fun WeatherRowsBlock(id: String, snap: com.diegonmarcos.superapp.daytimelines.DayRepo.Snapshot?) {
    val rows = remember(snap) { com.diegonmarcos.superapp.daytimelines.WeatherRows.rows(snap) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        for (r in rows) Row(Modifier.fillMaxWidth().padding(top = 6.dp).testTag(BadgeCardTags.weatherRow(id, r.id))) {
            for (c in listOf(r.left, r.right)) Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text(c.label, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font)
                Text(c.value, color = NotifCard.title, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font)
            }
        }
    }
}

/**
 * #1907 the detail view of the Weather card: what used to sit between the title and the graphic (the headline value with
 * its place, the day's range line, the info line, the progress and the hour-by-hour readings). Closed by default; open when
 * the card has a button (a missing position: the sentence that explains the button lives here). Nothing is dropped.
 */
@Composable
private fun WeatherDetail(d: BadgeCardData.Data) {
    var open by androidx.compose.runtime.remember(d.badge.id) { androidx.compose.runtime.mutableStateOf(d.actions.isNotEmpty()) }
    Text((if (open) "▾ " else "▸ ") + "Details", color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font,
        modifier = Modifier.padding(top = 8.dp).clickable { open = !open }.testTag(BadgeCardTags.weatherDetailToggle(d.badge.id)))
    if (!open) return
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).testTag(BadgeCardTags.weatherDetail(d.badge.id))) {
        Text(d.headline, color = NotifCard.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = NotifCard.font,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        val sub = d.sub.ifBlank { d.note }
        if (sub.isNotBlank()) Text(sub, color = NotifCard.body, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font, modifier = Modifier.padding(top = 2.dp))
        if (d.subText.isNotBlank() && !d.subText.startsWith("Cloud SA - ")) Text(d.subText, color = NotifCard.meta,
            fontSize = NotifCard.metaSp, fontFamily = NotifCard.font, modifier = Modifier.padding(top = 2.dp))
        d.progress?.let { p ->
            Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(NotifCard.pill)) {
                Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).height(6.dp).clip(CircleShape).background(NotifCard.body))
            }
        }
        for (l in d.lines) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            if (l.label.isNotBlank()) Text(l.label, color = NotifCard.meta, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font,
                modifier = Modifier.padding(end = 10.dp))
            Text(l.value, color = NotifCard.body, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * #1672 / #1794 / #2088 one persistent badge on the All page: THE badge card ([BadgeCardBody]) in the All page's own stage
 * (default COLLAPSED: the headline and its first row, as Android shows an ongoing card folded). The chevron and a swipe DOWN
 * on the card take the same step ([BadgeExpansion.next]); the card's tap does what the badge's notification does.
 */
@Composable
private fun SummaryBadgeLine(d: BadgeCardData.Data) {
    val ctx = LocalContext.current
    val hostView = androidx.compose.ui.platform.LocalView.current
    var stage by androidx.compose.runtime.remember(d.badge.id) {
        androidx.compose.runtime.mutableStateOf(BadgeExpansion.stage(ctx, d.badge.id))
    }
    val step: () -> Unit = {
        Haptics.tap(hostView); stage = BadgeExpansion.next(stage); BadgeExpansion.set(ctx, d.badge.id, stage)
    }
    val swipePx = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    // A swipe DOWN on the box: watched on the Initial pass and never consumed, so the card's tap and the page's own scroll
    // keep working; only a finished, mostly vertical, long enough downward drag takes the step.
    val swipe = Modifier.pointerInput(d.badge.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var last = down.position
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                last = c.position
                if (!c.pressed) break
            }
            if (BadgeExpansion.isSwipeDown(last.y - down.position.y, last.x - down.position.x, swipePx)) step()
        }
    }
    BadgeCardBody(d, BadgeExpansion.card(stage), ShadeCard.ALL, BadgeCardTags.summaryBox(d.badge.id), BadgeCardTags.summary(d.badge.id),
        BadgeCardTags.summaryArrow(d.badge.id), gesture = swipe) { step() }
}

/** #1672 a Media badge button id -> the MediaHub action it is, or null for one MediaHub does not model (left to its intent). */
internal fun mediaActionOf(id: String): com.diegonmarcos.superapp.media.MediaHub.Action? {
    val k = id.lowercase()
    return when {
        "prev" in k || "back" in k -> com.diegonmarcos.superapp.media.MediaHub.Action.PREV
        "next" in k || "skip" in k || "forward" in k -> com.diegonmarcos.superapp.media.MediaHub.Action.NEXT
        "pause" in k && "play" in k -> com.diegonmarcos.superapp.media.MediaHub.Action.PLAY_PAUSE
        "pause" in k -> com.diegonmarcos.superapp.media.MediaHub.Action.PAUSE
        "play" in k -> com.diegonmarcos.superapp.media.MediaHub.Action.PLAY
        else -> null
    }
}

/** #1672 the Media badge's live line from [com.diegonmarcos.superapp.media.MediaHub.state]: the session the island and the
 *  badge both control, or the reason nothing can be controlled. Collected, not polled. */
@Composable
private fun MediaHubLine(id: String) {
    val st by com.diegonmarcos.superapp.media.MediaHub.state.collectAsState()
    val t = st.target
    val text = when {
        t != null -> listOf(t.title, t.artist).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { t.pkg } +
            if (t.playing) " · playing" else " · paused"
        else -> st.reason.orEmpty()
    }
    if (text.isNotBlank()) Text(text, color = NotifCard.meta, fontSize = NotifCard.metaSp, fontFamily = NotifCard.font,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 6.dp).testTag(BadgeCardTags.mediaHub(id)))
}

/** #1894 the idle Media badge: the buds status line and the three buttons (Buds, Player, Play last). */
@Composable
private fun IdleMediaRow(id: String, m: com.diegonmarcos.superapp.media.IdleMediaBadge.Model, hostView: android.view.View) {
    val ctx = LocalContext.current
    Text(com.diegonmarcos.superapp.media.IdleMediaBadge.budsLine(m.buds), color = NotifCard.meta, fontSize = NotifCard.metaSp,
        fontFamily = NotifCard.font, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 6.dp).testTag("badge-idle-buds:$id"))
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).testTag("badge-idle-actions:$id"), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (b in m.buttons) {
            val label = com.diegonmarcos.superapp.media.IdleMediaBadge.label(b)
            val on = b != com.diegonmarcos.superapp.media.IdleMediaBadge.Button.PLAY_LAST || m.playEnabled
            Text(label, color = NotifCard.title, fontSize = NotifCard.bodySp, fontFamily = NotifCard.font, maxLines = 1,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(NotifCard.pill)
                    .semantics { role = Role.Button; contentDescription = label }
                    .clickable(enabled = on) { Haptics.tap(hostView); com.diegonmarcos.superapp.media.IdleMediaBadge.run(ctx, m, b) }
                    .padding(horizontal = 8.dp, vertical = 10.dp).testTag("badge-idle:$id:$label"))
        }
    }
}

/**
 * Every action the badge's notification carries, as a button of THE card (icon, label under it, same PendingIntent). The
 * list is [BadgeCardData.Data.actions], read from the notification itself: this function has no list of its own.
 */
private fun actionButtons(d: BadgeCardData.Data, hostView: android.view.View): List<NotifyCardButton> = d.actions.map { a ->
    NotifyCardButton(a.label, BadgeCardTags.action(d.badge.id, a.id), icon = a.icon, active = a.active, enabled = a.enabled, note = a.note) {
        Haptics.tap(hostView)
        // #1672 the Media badge drives the SAME session as the Island Media Card: MediaHub picks the target at tap
        // time (#1648 Tidal / Spotify rule) and falls back to a media key; it never throws.
        val m = if (d.badge.card.kind == "media") mediaActionOf(a.id) else null
        if (m != null) runCatching { com.diegonmarcos.superapp.media.MediaHub.send(hostView.context, m) }
        else runCatching { a.intent.send() }
    }
}
