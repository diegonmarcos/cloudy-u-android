package com.diegonmarcos.superapp.launcher

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.notificationcenter.BadgeCardData
import com.diegonmarcos.superapp.ui.Haptics
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** #2055 test tags of Notify > Cards > Background. */
object BackgroundTags {
    const val PANEL = "bg:panel"
    const val SUMMARY = "bg:summary"
    const val LISTENER_OFF = "bg:listener-off"
    fun row(pkg: String) = "bg:row:$pkg"
    fun state(pkg: String) = "bg:state:$pkg"
    fun card(pkg: String, i: Int) = "bg:card:$pkg:$i"
    fun action(pkg: String, label: String) = "bg:action:$pkg:$label"
    fun open(pkg: String) = "bg:open:$pkg"
    fun settings(pkg: String) = "bg:settings:$pkg"
    /** #2060 the app's subtitle row (name, state, Open, Notifications), as Persistents titles its sections */
    fun header(pkg: String) = "bg:header:$pkg"
    /** #2060 one card's app row, its fold control and its one-line (folded) headline, as a Persistents badge card has them */
    fun cardHeader(pkg: String, i: Int) = "bg:card-header:$pkg:$i"
    fun toggle(pkg: String, i: Int) = "bg:toggle:$pkg:$i"
    fun collapsed(pkg: String, i: Int) = "bg:collapsed:$pkg:$i"
    /** #2060 where a card's fold is remembered (BadgeCollapse's store, apart from the badge ids) */
    fun foldKey(pkg: String, i: Int) = "bg:$pkg:$i"
}

/**
 * #2055 kind=background_apps: one row per fleet app with background cards ([BackgroundSection]). Re-read every 2 s while
 * shown (the shade moves on its own: a sync starts, a VPN stops), and on every change the notification listener records.
 */
@Composable
internal fun BackgroundAppsBody(refreshMs: Long = 2_000L) {
    val ctx = LocalContext.current
    var snap by remember { mutableStateOf(runCatching { BackgroundSection.snapshot(ctx) }.getOrNull()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(refreshMs)
            snap = runCatching { BackgroundSection.snapshot(ctx) }.getOrNull() ?: snap
        }
    }
    BackgroundAppsList(snap ?: BackgroundSection.Snapshot(emptyList(), false))
}

@Composable
internal fun BackgroundAppsList(s: BackgroundSection.Snapshot) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().testTag(BackgroundTags.PANEL), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
        val running = s.rows.count { it.state == BackgroundSection.State.RUNNING }
        Text(stringResource(R.string.bg_summary, s.rows.size, running, s.rows.sumOf { it.liveCount }),
            color = NotifCard.meta, fontSize = NotifCard.metaSp, modifier = Modifier.padding(horizontal = 8.dp).testTag(BackgroundTags.SUMMARY))
        if (!s.listenerConnected) {
            // #2060 THE notification-centre card (NotifyCard): this app's card, the missing access as its text, the grant its button
            val own = remember { runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault(ctx.packageName) }
            val tint = appTint(ctx.packageName, own)
            NotifyCard(ShadeCard.BACKGROUND, glyph = { AppGlyph(ctx.packageName, own, tint) }, appName = own,
                modifier = Modifier.testTag(BackgroundTags.LISTENER_OFF), inner = Modifier.padding(bottom = 14.dp),
                trailing = { ShadeCardDot(false, tint) }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = NotifCard.pad)) {
                    NotifyCardText(headline = "", sub = stringResource(R.string.bg_listener_off))
                    NotifyCardButtons(listOf(NotifyCardButton(stringResource(R.string.bg_listener_grant), "bg:listener-grant") {
                        // #2056 (perms guard P7) the notification access is granted in Configs > Perms only: the pill opens it at that row
                        runCatching { com.diegonmarcos.superapp.perms.PermsLink.open(ctx, "notifications", listOf("notification_listener")) }
                    }), tint)
                }
            }
        }
        if (s.rows.isEmpty()) Text(stringResource(R.string.bg_none), color = NotifCard.body, fontSize = NotifCard.bodySp, modifier = Modifier.padding(8.dp))
        s.rows.forEach { BackgroundRow(it) }
    }
}

/**
 * #2060 one fleet app, laid out as Persistents lays out a badge section: a subtitle row (the app's name, its state, Open and
 * Notifications, then its package and the not-declared marker), then ONE card per background card of the app, each THE
 * notification-centre card ([NotifyCard], the very composable of a Persistents badge card): the app's glyph and name,
 * " • live" or " • not posted", the live dot and the fold chevron; opened, the title large, the text, the sub text, the
 * lines and the card's own buttons ([NotifyCardText], [NotifyCardButtons]); folded, the one-line form. The fold is
 * remembered per card. Nothing the row drew before is lost.
 */
@Composable
private fun BackgroundRow(r: BackgroundSection.Row) {
    val ctx = LocalContext.current
    val (stateText, stateTint) = when (r.state) {
        BackgroundSection.State.RUNNING -> stringResource(R.string.bg_state_running, r.liveCount) to Color(0xFF66BB6A)
        BackgroundSection.State.IDLE -> stringResource(R.string.bg_state_idle) to NotifCard.meta
        BackgroundSection.State.NOT_INSTALLED -> stringResource(R.string.bg_state_not_installed) to Color(0xFFE57373)
    }
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag(BackgroundTags.row(r.pkg)),
        verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
        Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp).testTag(BackgroundTags.header(r.pkg))) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, color = NotifCard.meta, fontSize = NotifCard.nameSp, fontWeight = FontWeight.Medium,
                    fontFamily = NotifCard.font, maxLines = 1)
                Text("  ·  ", color = NotifCard.meta, fontSize = NotifCard.metaSp, maxLines = 1)
                Text(stateText, color = stateTint, fontSize = NotifCard.metaSp, maxLines = 1,
                    modifier = Modifier.weight(1f).testTag(BackgroundTags.state(r.pkg)))
                if (r.state != BackgroundSection.State.NOT_INSTALLED) {
                    BgPill(stringResource(R.string.bg_open), BackgroundTags.open(r.pkg)) {
                        runCatching { ctx.packageManager.getLaunchIntentForPackage(r.pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(ctx::startActivity) }
                    }
                    Box(Modifier.padding(start = 6.dp))
                    BgPill(stringResource(R.string.bg_notifications), BackgroundTags.settings(r.pkg)) {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, r.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }
            }
            Text(r.pkg + if (r.declared) "" else "  ·  " + stringResource(R.string.bg_not_declared),
                color = if (r.declared) NotifCard.meta else Color(0xFFFFB74D), fontSize = NotifCard.metaSp)
        }
        r.cards.indices.forEach { i -> androidx.compose.runtime.key(i) { BackgroundCard(r, i) } }
    }
}

/** #2060 one card of a Background app: THE notification-centre card, opened or folded, exactly as a Persistents badge card. */
@Composable
private fun BackgroundCard(r: BackgroundSection.Row, i: Int) {
    val ctx = LocalContext.current
    val hostView = LocalView.current
    val pkg = r.pkg
    val c = r.cards[i]
    val l = c.live
    val d = c.decl
    var collapsed by remember(pkg, i) { mutableStateOf(BadgeCollapse.isCollapsed(ctx, BackgroundTags.foldKey(pkg, i))) }
    val flip: () -> Unit = { Haptics.tap(hostView); collapsed = !collapsed; BadgeCollapse.set(ctx, BackgroundTags.foldKey(pkg, i), collapsed) }
    val tint = appTint(pkg, r.label)
    val title = if (l != null) l.title.ifBlank { d?.label ?: l.channel } else d?.label.orEmpty()
    val glyph: @Composable () -> Unit = { AppGlyph(pkg, r.label, tint) }
    val card = Modifier.semantics(mergeDescendants = true) {}.testTag(BackgroundTags.card(pkg, i))
    if (collapsed) {
        NotifyCard(ShadeCard.BACKGROUND, glyph = glyph, appName = r.label, modifier = card.clickable(onClick = flip),
            oneLine = title.ifBlank { if (l != null) "live" else "not posted" }, oneLineTag = BackgroundTags.collapsed(pkg, i),
            headerModifier = Modifier.testTag(BackgroundTags.cardHeader(pkg, i)),
            trailing = {
                ShadeCardDot(l != null, tint)
                ShadeCardChevron(expanded = false, tag = BackgroundTags.toggle(pkg, i), onClick = flip)
            })
        return
    }
    // what the card is: the declared card (or "not declared"), its channel, foreground / ongoing / hub and when it was posted
    val sub: String
    val subText: String
    val lines = mutableListOf<BadgeCardData.Line>()
    val buttons = mutableListOf<NotifyCardButton>()
    if (l != null) {
        val flags = listOfNotNull(
            if (l.foreground) stringResource(R.string.bg_flag_foreground) else null,
            if (l.ongoing) stringResource(R.string.bg_flag_ongoing) else null,
            if (l.hub) stringResource(R.string.bg_flag_hub) else null,
            if (l.at > 0) stringResource(R.string.bg_posted_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(l.at))) else null,
        )
        sub = l.text
        subText = stringResource(R.string.bg_card_meta, d?.label ?: stringResource(R.string.bg_card_undeclared), l.channel) +
            (if (flags.isEmpty()) "" else "  ·  " + flags.joinToString("  ·  "))
        l.lines.forEach { lines += BadgeCardData.Line("", it) }
        d?.what?.takeIf { it.isNotBlank() }?.let { lines += BadgeCardData.Line("", it) }
        l.actions.forEach { a -> buttons += NotifyCardButton(a.label, BackgroundTags.action(pkg, a.label)) { runCatching { a.intent?.send() } } }
    } else {
        sub = if (d != null) stringResource(R.string.bg_card_not_posted, d.channel) else ""
        subText = d?.what.orEmpty()
        if (d != null && d.controls.isNotEmpty()) lines += BadgeCardData.Line("", stringResource(R.string.bg_controls_declared, d.controls.joinToString(", ")))
    }
    NotifyCard(ShadeCard.BACKGROUND, glyph = glyph, appName = r.label, time = if (l != null) "live" else "not posted",
        modifier = card, inner = Modifier.padding(bottom = 14.dp), headerModifier = Modifier.testTag(BackgroundTags.cardHeader(pkg, i)),
        trailing = {
            ShadeCardDot(l != null, tint)
            ShadeCardChevron(expanded = true, tag = BackgroundTags.toggle(pkg, i), onClick = flip)
        }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = NotifCard.pad)) {
            NotifyCardText(headline = title, sub = sub, subText = subText, lines = lines)
            NotifyCardButtons(buttons, tint)
        }
    }
}

@Composable
private fun BgPill(label: String, tag: String, onClick: () -> Unit) {
    Text(label, color = NotifCard.title, fontSize = NotifCard.actionSp,
        modifier = Modifier.clip(NotifCard.actionShape).background(NotifCard.pill).clickable(onClick = onClick)
            .height(NotifCard.actionHeight).padding(horizontal = 14.dp, vertical = 8.dp).testTag(tag))
}
