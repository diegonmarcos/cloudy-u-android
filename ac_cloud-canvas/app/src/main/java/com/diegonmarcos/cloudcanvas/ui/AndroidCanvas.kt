package com.diegonmarcos.cloudcanvas.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import com.diegonmarcos.cloudcanvas.board.BoardStore
import com.diegonmarcos.cloudcanvas.painter.PainterStore
import java.io.File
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
    val fonts = LocalFontFamilyResolver.current
    val board = remember { BoardController(BoardStore(File(ctx.applicationContext.filesDir, "boards")), fonts, start.tool) }
    val painter = remember { PainterController(PainterStore(File(ctx.applicationContext.filesDir, "painter")), start.painter) }
    CanvasShell(start, Decl.nav, CanvasHost(
        draw = { DrawScreen(draw, start.panel, it) },
        board = { BoardScreen(board, it) },
        painter = { PainterScreen(painter, it) },
        play = { PlayScreen(play, start.view, it) },
        enhance = { EnhanceScreen(enhance, start, it) },
        configs = { FleetConfigsEntries.open(ctx, FleetConfigsPage.General) },
    ))
}
