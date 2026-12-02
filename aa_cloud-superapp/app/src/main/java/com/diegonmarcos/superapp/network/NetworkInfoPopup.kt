package com.diegonmarcos.superapp.network

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.boards.network.NetworkBoardTable
import com.diegonmarcos.superapp.ui.KitBubble
import com.diegonmarcos.superapp.ui.KitPopup

/**
 * The status bar's network dropdown (tap a left-cluster icon). #2033: a THIN REFERENCE. The table it shows - every section and
 * the declared Network table - is Notify > Boards > Network's ([NetworkBoardTable.FullTable], boards/network), the one implementation;
 * this file only opens the bubble under the tapped icon, scrolls it and caps its size. It keeps no row, section or field list.
 */
object NetworkInfoPopup {
    // Section keys: the strip passes the tapped icon's key so the bubble opens on that section.
    const val CELLULAR = NetworkSections.CELLULAR; const val WIFI = NetworkSections.WIFI; const val MESH = NetworkSections.MESH
    const val KDE = NetworkSections.KDE; const val BLUETOOTH = NetworkSections.BLUETOOTH; const val ADB = NetworkSections.ADB
    const val DATA = NetworkSections.DATA; const val HOTSPOT = NetworkSections.HOTSPOT; const val GPS = NetworkSections.GPS
    const val WEBS = NetworkSections.WEBS; const val SSHD = NetworkSections.SSHD

    /** Is the phone on the mesh: the board table's reading (one truth for the WG icon, its dots and the table). Blocking. */
    fun wgLink(ctx: Context): WgLink.Reading = NetworkBoardTable.wgLink(ctx)
    fun wgLink(ctx: Context, vpnTransport: Boolean): WgLink.Reading = NetworkBoardTable.wgLink(ctx, vpnTransport)

    fun show(ctx: Context, anchor: View, focus: String? = null) {
        // Pin the BOX's LEFT EDGE to the screen's left edge (matching Battery/SysInfo's right-edge alignment on the other
        // side), whichever strip icon was tapped; it sits flush under the strip.
        KitPopup.show(anchor, KitPopup.Align.EDGE) { close -> NetworkBubble(ctx, focus, close) }
    }

    /** Under a Compose anchor whose window bounds are [rect]. */
    fun show(ctx: Context, host: View, rect: androidx.compose.ui.unit.IntRect, focus: String? = null) {
        KitPopup.show(host, rect, KitPopup.Align.EDGE) { close -> NetworkBubble(ctx, focus, close) }
    }

    /** The bubble, split from [show] so it can be drawn without a window: the board's table in a scrolling bubble. */
    @Composable
    internal fun NetworkBubble(ctx: Context, focus: String?, dismiss: () -> Unit) {
        val dm = ctx.resources.displayMetrics
        val d = dm.density
        val scroll = rememberScrollState()
        var viewportPx by remember { mutableIntStateOf(0) }
        // The sections outgrow a phone screen: the bubble scrolls, capped at ~85% of the screen height. At least half the
        // screen wide so the (wider) mesh rows + data read comfortably.
        KitBubble(
            Modifier.widthIn(min = (dm.widthPixels * 0.5f / d).dp).heightIn(max = (dm.heightPixels * 0.85f / d).dp)
                .onSizeChanged { viewportPx = it.height }.testTag("netpop:bubble"),
            scroll = scroll,
        ) {
            NetworkBoardTable.FullTable(ctx, focus, dismiss, scroll, viewportPx = { viewportPx })
        }
    }
}
