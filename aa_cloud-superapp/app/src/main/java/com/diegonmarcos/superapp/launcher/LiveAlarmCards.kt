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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
            Column(
                Modifier.fillMaxWidth().padding(bottom = NotifCard.gap).clip(NotifCard.shape).background(NotifCard.surface)
                    .padding(NotifCard.pad).testTag(LiveAlarmTags.card(c.id)),
            ) {
                Text(
                    c.app + " · " + stringResource(if (c.snoozed) R.string.notify_live_alarm_snoozed else R.string.notify_live_alarm_ringing),
                    color = NotifCard.meta, fontSize = NotifCard.nameSp, maxLines = 1,
                )
                Text(c.title, color = NotifCard.title, fontSize = NotifCard.titleSp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (c.text.isNotBlank()) Text(c.text, color = NotifCard.body, fontSize = NotifCard.bodySp, maxLines = 2)
                Row(
                    Modifier.fillMaxWidth().padding(top = NotifCard.gap).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(NotifCard.gap),
                ) {
                    c.buttons.forEachIndexed { i, b ->
                        Box(
                            Modifier.height(NotifCard.actionHeight).clip(NotifCard.actionShape).background(NotifCard.pill)
                                .clickable { runCatching { b.intent.send() } }
                                .padding(horizontal = NotifCard.pad).testTag(LiveAlarmTags.button(c.id, i)),
                            contentAlignment = Alignment.Center,
                        ) { Text(b.label, color = NotifCard.title, fontSize = NotifCard.actionSp, maxLines = 1) }
                    }
                }
            }
        }
    }
}
