package com.diegonmarcos.cloudcanvas.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudcanvas.BuildConfig
import com.diegonmarcos.cloudcanvas.CanvasStart
import com.diegonmarcos.cloudcanvas.Decl
import com.diegonmarcos.cloudcanvas.configs.AndroidEnhanceHost
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsActivity
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsEntries
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage

/** The phone's side of the shell: the sections' controllers (kept across a section switch) and the pages that need Android. */
@Composable
fun AndroidCanvas(start: CanvasStart) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val draw = rememberDrawController()
    val play = rememberPlayController(start.demo, BuildConfig.AUDIO_DEFAULT_ENGINE)
    val host = remember { AndroidEnhanceHost(ctx.applicationContext) { ctx.startActivity(Intent(ctx, FleetConfigsActivity::class.java).putExtra(FleetConfigsActivity.EXTRA_PAGE, "ai")) } }
    val enhance = remember { EnhanceController(host, draw, scope) }
    val board = remember { BoardController(ctx.applicationContext).also { it.startTool = start.tool } }
    val painter = remember { PainterController(ctx.applicationContext).also { it.query = start.painter } }
    CanvasShell(start, Decl.nav, CanvasHost(
        draw = { DrawScreen(draw, start.panel, it) },
        board = { BoardScreen(board, it) },
        painter = { PainterScreen(painter, it) },
        play = { PlayScreen(play, start.view, it) },
        enhance = { EnhanceScreen(enhance, start, it) },
        configs = { FleetConfigsEntries.open(ctx, FleetConfigsPage.General) },
    ))
}
