package com.diegonmarcos.superapp.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.boards.device.DeviceBoardTable

/**
 * System info popup, shown when the user taps the RAM%, Storage%, CPU or FPS icon in the right status-strip cluster. #2033: a
 * THIN REFERENCE. The table it shows (Device, Android, App, Uptime, then every declared group) is Notify > Boards > Device's
 * ([DeviceBoardTable.DeviceTable], boards/device), the one implementation; this file only opens the dark-glass bubble under the tapped
 * icon, scrolls it and caps its height. It keeps no row or field list.
 */
object SystemInfoPopup {

    fun show(ctx: Context, anchor: View) {
        KitPopup.show(anchor, KitPopup.Align.END) { SystemInfoBubble(ctx) }
    }

    /** Under a Compose anchor whose window bounds are [rect]. */
    fun show(ctx: Context, host: View, rect: androidx.compose.ui.unit.IntRect) {
        KitPopup.show(host, rect, KitPopup.Align.END) { SystemInfoBubble(ctx) }
    }

    /** The bubble itself, split from [show] so it can be drawn without a window. */
    @Composable
    internal fun SystemInfoBubble(ctx: Context) {
        // Capped below the screen and scrolling: the grouped body is longer than one screenful (Running Services, 3 h memory).
        val maxH = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
        KitBubble(Modifier.heightIn(max = maxH).testTag("sysinfo:bubble"), scroll = rememberScrollState()) { DeviceBoardTable.DeviceTable(ctx) }
    }
}
