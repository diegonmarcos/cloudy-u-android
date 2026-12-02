package com.diegonmarcos.superapp.boards.device

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.diegonmarcos.superapp.BuildConfig
import com.diegonmarcos.superapp.boards.StatusGroups
import com.diegonmarcos.superapp.system.AppProcessUptime
import com.diegonmarcos.superapp.ui.KitBubble
import com.diegonmarcos.superapp.uikit.KitStoreRow

/**
 * #2033 THE Resources-Device table: what the status bar's right "System" dropdown shows (tap R / S / C / F). Header: Device,
 * Android, App, Uptime. Body: one block per group declared in build.json::home_status_bar.dropdowns[right_system], headed by its
 * status bar icon (Device Profile Scan, then the Profiling Trackers), drawn by [StatusGroups]. Notify > Boards > Device draws it
 * ([DeviceBoard]); the launcher's dropdown (ui/SystemInfoPopup) is a thin reference that draws this same composable in its scrolling
 * bubble. It emits its rows into the caller's Column.
 */
object DeviceBoardTable {
    const val BOARD_TAG = "board:device:table"
    /** The header fields, in order (the test's field ids). */
    val HEADER_FIELDS = listOf("Device", "Android", "App", "Uptime")

    private val DIM = Color(0xAAFFFFFF)

    @Composable
    internal fun DeviceTable(ctx: Context) {
        val values = listOf(
            "${Build.MANUFACTURER} · ${Build.MODEL}",
            "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            "${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHORT_SHA} · ${BuildConfig.BUILD_TIMESTAMP}",
            readUptime(),
        )
        HEADER_FIELDS.forEachIndexed { i, f ->
            Cap(f, Modifier.testTag("devtable:label:$f"), color = DIM)
            Cap(values[i], Modifier.testTag("devtable:value:$f"), bold = i == 0)
        }
        // One block per declared group, headed by its status-bar icon (build.json::home_status_bar.dropdowns[right_system]).
        StatusGroups.Groups(ctx, StatusGroups.SYSTEM, "sysdd")
    }

    /** #2033 Notify > Boards > Device: the whole table in the dropdown's own bubble, as wide as the board. */
    @Composable
    internal fun DeviceBoard() {
        val ctx = LocalContext.current
        KitBubble(Modifier.fillMaxWidth().testTag(BOARD_TAG)) { DeviceTable(ctx) }
    }

    @Composable
    private fun Cap(t: String, modifier: Modifier = Modifier, color: Color = Color.White, bold: Boolean = false) =
        Text(t, modifier, color = color, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, fontWeight = if (bold) FontWeight.Bold else null)

    private fun readUptime(): String {
        // AppProcessUptime exposes startedAtElapsed (an absolute
        // elapsed-realtime anchor); compute the delta to "now" here.
        // SystemClock.elapsedRealtime ticks through Doze so the count
        // doesn't reset on screen-off.
        val ms = (SystemClock.elapsedRealtime() - AppProcessUptime.startedAtElapsed)
            .coerceAtLeast(0L)
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return when {
            h > 0 -> "%d h %02d min".format(h, m)
            m > 0 -> "%d min %02d s".format(m, sec)
            else  -> "%d s".format(sec)
        }
    }
}
