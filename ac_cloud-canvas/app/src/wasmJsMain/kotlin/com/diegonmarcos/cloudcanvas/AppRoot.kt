package com.diegonmarcos.cloudcanvas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFontFamilyResolver
import com.diegonmarcos.cloudcanvas.board.BoardStore
import com.diegonmarcos.cloudcanvas.painter.PainterStore
import com.diegonmarcos.cloudcanvas.store.IdbFiles
import com.diegonmarcos.cloudcanvas.ui.AiConfigsPage
import com.diegonmarcos.cloudcanvas.ui.BoardController
import com.diegonmarcos.cloudcanvas.ui.BoardScreen
import com.diegonmarcos.cloudcanvas.ui.PainterController
import com.diegonmarcos.cloudcanvas.ui.PainterScreen
import com.diegonmarcos.cloudcanvas.ui.CanvasHost
import com.diegonmarcos.cloudcanvas.ui.CanvasShell
import com.diegonmarcos.cloudcanvas.ui.DrawController
import com.diegonmarcos.cloudcanvas.ui.DrawScreen
import com.diegonmarcos.cloudcanvas.ui.EnhanceController
import com.diegonmarcos.cloudcanvas.ui.EnhanceScreen
import com.diegonmarcos.cloudcanvas.ui.PlayScreen
import com.diegonmarcos.cloudcanvas.ui.rememberPlayController
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val AI_PAGE = "ai"

/** The page's root: the shared shell over the browser's controllers. [start] is the address after `#`: a page id of build.json::ui, or `ai`. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val colors = remember { Json.parseToJsonElement(platform.docs.require("palette")).jsonObject.mapValues { (_, v) -> Color(v.jsonPrimitive.content.toLong(16)) } }
    fun color(name: String): Color = colors.getValue(name)
    val palette = KitPalette(
        surface = color("app_surface"),
        surfaceSelected = color("app_surface_raised"),
        textPrimary = color("app_text"),
        textSecondary = color("app_text_secondary"),
        accent = color("app_accent"),
        hairline = color("app_outline"),
        tileInk = color("app_on_accent"),
    )
    val nav = Decl.nav
    val first = remember { pageStart(nav, start) }
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        CloudKitTheme(palette) {
            val scope = rememberCoroutineScope()
            val fonts = LocalFontFamilyResolver.current
            var configs by remember { mutableStateOf(start == AI_PAGE) }
            val draw = remember { DrawController(platform.kv("canvas_draw"), fonts) }
            val play = rememberPlayController(first.demo, platform.docs.require("audio.default_engine"))
            val host = remember { WebEnhanceHost(platform, color("app_error")) { configs = true } }
            val enhance = remember { EnhanceController(host, draw, scope) }
            // the boards and the painting live in IndexedDB, which has to be read before the pages can open
            val board by produceState<BoardController?>(null) { value = BoardController(BoardStore(IdbFiles.open("cloud-canvas-boards")), fonts) }
            val painter by produceState<PainterController?>(null) { value = PainterController(PainterStore(IdbFiles.open("cloud-canvas-painter")), first.painter) }
            if (configs) Column(Modifier.fillMaxSize().background(color("app_background"))) {
                TextButton(onClick = { configs = false }) { Text("Back") }
                Text("Configs > AI", color = MaterialTheme.colorScheme.onSurface)
                AiConfigsPage(host, Modifier.weight(1f))
            } else CanvasShell(first, nav, CanvasHost(
                draw = { DrawScreen(draw, first.panel, it) },
                board = { m -> board?.let { BoardScreen(it, m) } },
                painter = { m -> painter?.let { PainterScreen(it, m) } },
                play = { PlayScreen(play, first.view, it) },
                enhance = { EnhanceScreen(enhance, first, it) },
                configs = { configs = true },
            ))
        }
    }
}

/** The address as the shell's start: a section id, or a page id of one of the sections. */
private fun pageStart(nav: NavDecl, id: String?): CanvasStart {
    val section = id?.let { at -> nav.section(at)?.id ?: nav.sections.firstOrNull { s -> s.pages.any { it.id == at } }?.id ?: at }
    val page = id?.takeIf { at -> section != null && nav.section(section)?.pages?.any { it.id == at } == true }
    return CanvasStart.of(section, null, null, false, null, page, null, emptyMap())
}
