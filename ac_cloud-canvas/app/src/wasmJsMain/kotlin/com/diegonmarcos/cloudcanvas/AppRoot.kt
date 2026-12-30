package com.diegonmarcos.cloudcanvas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab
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
            // Configs: the fleet's shared screen with every page it draws (General, Notifications, Cache & Data, Perms, About and the rest of
            // the default set) and this app's own AI tab; [configs] is the page it is open on
            var configs by remember { mutableStateOf(start?.takeIf { it == AI_PAGE || it in FleetConfigsExtensions.TAIL_IDS || it in FleetConfigsExtensions.PAGE_IDS }) }
            val draw = remember { DrawController(platform.kv("canvas_draw"), fonts) }
            val play = rememberPlayController(first.demo, platform.docs.require("audio.default_engine"))
            val host = remember { WebEnhanceHost(platform, color("app_error")) { configs = AI_PAGE } }
            remember(host) { FleetConfigsExtensions.register(FleetConfigsTab(AI_PAGE, "AI", "auto_awesome") { AiConfigsPage(host) }) }
            val enhance = remember { EnhanceController(host, draw, scope) }
            // the boards and the painting live in IndexedDB, which has to be read before the pages can open
            val board by produceState<BoardController?>(null) { value = BoardController(BoardStore(IdbFiles.open("cloud-canvas-boards")), fonts) }
            val painter by produceState<PainterController?>(null) { value = PainterController(PainterStore(IdbFiles.open("cloud-canvas-painter")), first.painter) }
            configs?.let { open ->
                FleetConfigsScreen(FleetConfigsPage.General, dark = true, onDismiss = { configs = null }, onAppConfigs = {}, startId = open)
            }
            CanvasShell(first, nav, CanvasHost(
                draw = { DrawScreen(draw, first.panel, it) },
                board = { m -> board?.let { BoardScreen(it, m) } },
                painter = { m -> painter?.let { PainterScreen(it, m) } },
                play = { PlayScreen(play, first.view, it) },
                enhance = { EnhanceScreen(enhance, first, it) },
                configs = { configs = FleetConfigsPage.General.id },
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
