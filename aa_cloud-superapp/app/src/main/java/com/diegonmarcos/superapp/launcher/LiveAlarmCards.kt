package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.clocktools.ClockEngine
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.notificationcenter.LiveAlarms

/** #2036 the test tags of the live alarm cards. */
internal object LiveAlarmTags {
    const val LIST = "notify:live-alarms"
    fun card(id: String) = "notify:live-alarm:$id"
    fun button(id: String, index: Int) = "notify:live-alarm:$id:button:$index"
}

/**
 * #2036 on top of the Notify page: one card per alarm that rings or waits on a snooze right now ([LiveAlarms]), with the
 * ring's own buttons (Stop, Snooze, +5 min, +10 min, Dismiss). Draws nothing while no alarm is live. It follows the
 * notification listener ([LiveAlarms.epoch]) and this app's own clock store (ClockEngine.changes).
 */
@Composable
internal fun LiveAlarmCards() {
    val ctx = LocalContext.current
    val epoch by LiveAlarms.epoch.collectAsState()
    val clock by ClockEngine.changes.collectAsState()
    val own = remember { runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault(ctx.packageName) }
    val cards = remember(epoch, clock) { runCatching { LiveAlarms.cards(ctx, own) }.getOrDefault(emptyList()) }
    if (cards.isEmpty()) return
    Column(Modifier.fillMaxWidth().testTag(LiveAlarmTags.LIST)) {
        for (c in cards) {
            // #2060 THE notification-centre card (NotifyCard, ShadeCard.kt): the app's glyph and name, ringing / snoozed, the
            // alarm's title and text, the ring's own buttons
            val tint = appTint(c.pkg, c.app)
            // #2088 the three states of THE card; a ringing alarm opens with its buttons (EXPANDED_1)
            var stage by remember(c.id) { mutableStateOf(CardStage.EXPANDED_1) }
            NotifyCard(
                ShadeCard.ALL,
                glyph = { AppGlyph(c.pkg, c.app, tint) },
                appName = c.app,
                stage = stage,
                onStage = { stage = it },
                chevronTag = LiveAlarmTags.card(c.id) + ":toggle",
                time = stringResource(if (c.snoozed) R.string.notify_live_alarm_snoozed else R.string.notify_live_alarm_ringing),
                title = c.title,
                outer = Modifier.padding(bottom = NotifCard.gap),
                modifier = Modifier.testTag(LiveAlarmTags.card(c.id)),
                trailing = { ShadeCardDot(true, tint) },
                rows = if (c.text.isNotBlank()) listOf(textRow(c.text)) else emptyList(),
                buttons = c.buttons.mapIndexed { i, b -> NotifyCardButton(b.label, LiveAlarmTags.button(c.id, i)) { runCatching { b.intent.send() } } },
                accent = tint,
            )
        }
    }
}
