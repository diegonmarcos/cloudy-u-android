package com.diegonmarcos.superapp.boards.battery

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.battery.BatteryReport
import com.diegonmarcos.superapp.battery.BatteryRepository
import com.diegonmarcos.superapp.battery.BatteryRows
import com.diegonmarcos.superapp.battery.R as BatteryR
import com.diegonmarcos.superapp.boards.StatusGroups
import com.diegonmarcos.superapp.ui.KitBubble
import com.diegonmarcos.superapp.ui.KitPopup
import kotlinx.coroutines.delay

/**
 * #2033 THE Battery table: what the status bar's battery dropdown shows (tap the battery icon). It draws the battery SoT's report
 * ([BatteryRepository.report]) through [BatteryRows.popup] - the same values the Battery badge and Configs > About > Battery
 * print, computed once in libs:battery, which keeps the shared model - then the declared since-last-charge groups
 * (build.json::home_status_bar.dropdowns[right_battery], drawn by [StatusGroups]):
 *
 *   Battery                                   Battery stats >
 *   NOW               level, state + source, current, power, rate (%/h · W),
 *                     to empty / to full, voltage, temperature, health
 *   ───────────────
 *   SINCE LAST CHARGE unplugged, used, average (%/h · W), to empty at avg,
 *                     screen on / off   (SINCE PLUGGED IN while on power)
 *   ───────────────
 *   Since Last Charge - Usage Infos, Since Last Charge - Per-App Usage (ADB channel)
 *
 * Notify > Boards > Battery draws it ([BatteryBoard]); the launcher's battery dropdown ([show]) is a thin reference that draws this same
 * composable in its scrolling bubble. The table moved here from libs:battery (BatteryEstimatePopup), which no other app used.
 * While on screen it re-reads every [REFRESH_MS], so the smoothed "now" settles in front of the user.
 */
object BatteryBoardTable {
    const val REFRESH_MS = 2_000L
    const val BOARD_TAG = "board:battery:table"

    /** Swapped by tests: the report the table draws (null = unavailable). */
    @Volatile internal var reportSource: (Context) -> BatteryReport? = { c -> runCatching { BatteryRepository.report(c) }.getOrNull() }

    /**
     * The table, emitted into the caller's Column. [openStats] opens Configs > About > Battery (null hides the link);
     * [groups] false leaves the declared since-last-charge groups out (tests of the estimate block alone).
     */
    @Composable
    internal fun BatteryTable(openStats: (() -> Unit)?, groups: Boolean = true) {
        val ctx = LocalContext.current
        // Re-read every REFRESH_MS while the table is composed (it leaves composition when its surface closes).
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(REFRESH_MS); tick++ } }
        val report = remember(tick) { reportSource(ctx) }
        val white = colorResource(BatteryR.color.battery_text)
        val dim = colorResource(BatteryR.color.battery_text_dim)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Battery", color = white, fontSize = 16.sp, fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).testTag("battable:title"))
            if (openStats != null) {
                Text("Battery stats ›", color = colorResource(BatteryR.color.battery_link), fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { openStats() }
                        .padding(start = 10.dp, top = 4.dp, bottom = 4.dp).testTag("battable:stats"))
            }
        }
        if (report == null) {
            Text("Battery state unavailable", color = white, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.testTag("battable:unavailable"))
        } else BatteryRows.popup(report).forEachIndexed { i, sec ->
            if (i > 0) {
                // The full-width 1 dp line between two sections, with 8 dp above the next header.
                Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp).height(1.dp)
                    .background(colorResource(BatteryR.color.battery_popup_divider)))
            }
            Text(sec.title, color = dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp).testTag("battable:section:${sec.title}"))
            for (row in sec.rows) {
                Text("${row.label}: ${row.value}", color = white, fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("battable:row:${row.label}"))
            }
        }
        // The since-last-charge usage from batterystats (the declared right_battery groups), after the battery SoT's sections.
        if (groups) StatusGroups.Groups(ctx, StatusGroups.BATTERY, "batdd")
    }

    /** #2033 Notify > Boards > Battery: the whole table in the dropdown's own bubble, as wide as the board. */
    @Composable
    internal fun BatteryBoard(openStats: (() -> Unit)?) {
        KitBubble(Modifier.fillMaxWidth().testTag(BOARD_TAG)) { BatteryTable(openStats) }
    }

    /** The dropdown's bubble (split from [show] so it can be drawn without a window): the table, scrolling, capped at ~85% of the screen. */
    @Composable
    internal fun Bubble(openStats: (() -> Unit)?) {
        val dm = LocalContext.current.resources.displayMetrics
        val d = dm.density
        KitBubble(Modifier.widthIn(min = (dm.widthPixels * 0.5f / d).dp).heightIn(max = (dm.heightPixels * 0.85f / d).dp).testTag("batpop:bubble"),
            scroll = rememberScrollState()) { BatteryTable(openStats) }
    }

    /** The status bar's battery dropdown: this table under the battery icon, its right edge on the icon's. */
    fun show(anchor: View, openStats: (() -> Unit)?) {
        KitPopup.show(anchor, KitPopup.Align.END) { close -> Bubble(openStats = openStats?.let { go -> { close(); go() } }) }
    }
}
