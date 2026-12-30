package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudcanvas.CanvasStart
import com.diegonmarcos.cloudcanvas.Decl
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.navbarbottom.NavBarBottom
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.navbartop2.SecondRowIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.themebg.themeBackground

/** The test tags the shell is driven by. */
object Tags {
    const val SHELL = "canvas_shell"
    const val DRAW = "canvas_draw"
    const val PLAY = "canvas_play"
    const val ENHANCE = "canvas_enhance"
    const val MUSIC = "canvas_music"
    const val BOARD = "canvas_board"
    const val PAINTER = "canvas_painter"
}

/** What the shell asks of its host (the APK's AndroidCanvas, the page's AppRoot): one slot per page and the gear. */
class CanvasHost(
    val draw: @Composable (Modifier) -> Unit,
    val board: @Composable (Modifier) -> Unit,
    val painter: @Composable (Modifier) -> Unit,
    val play: @Composable (Modifier) -> Unit,
    val enhance: @Composable (Modifier) -> Unit,
    val configs: () -> Unit,
)

/**
 * The shell: the shared first row (Profile opens Cloud Account, the gear opens the fleet's Configs General | Perms | About) over the page of the
 * selected section, and the shared bottom nav Draw | Painter | Board | Play | Enhancers (#1808). Which sections exist is build.json::ui, read through [Decl.nav]. Both pages keep their
 * state in the shell, so a drawing and a mix survive a switch. #1787 a section with two or more pages (Draw: Draw | Board) shows them as the
 * fleet's second row (NavBarTopSecondRow); the title hierarchy names the page. #1808 Enhancers uses the same mechanism for
 * Draw Enhancer | Music Enhancer.
 */
@Composable
fun CanvasShell(start: CanvasStart, decl: NavDecl, host: CanvasHost) {
    var selected by rememberSaveable { mutableStateOf(start.section?.takeIf { decl.section(it) != null } ?: decl.default()?.id ?: Decl.SECTION_DRAW) }
    val section = decl.section(selected) ?: return
    // the open page of each section with sibling pages (Draw: draw | board), kept across section switches
    var pages by rememberSaveable { mutableStateOf(mapOf<String, String>().let { m -> start.page?.let { m + (selected to it) } ?: m }) }
    val page = pages[selected]?.takeIf { p -> section.pages.any { it.id == p } } ?: section.pages.firstOrNull()?.id
    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                NavBarTopFirstRowScaffold(
                    title = section.label,
                    hierarchy = titleHierarchy(section, page.takeIf { section.pages.size > 1 }),
                    sections = decl.sections,
                    onNavigate = { e ->
                        if (e.depth == 0 && decl.section(e.sectionId) != null) selected = e.sectionId
                        else if (e.depth >= 1 && decl.section(e.sectionId)?.pages?.any { it.id == e.id } == true) { selected = e.sectionId; pages = pages + (e.sectionId to e.id) }
                    },
                    onAccount = rememberAccountLauncher(),
                    onConfigs = host.configs,
                    dark = true,
                ) {
                    Column(Modifier.fillMaxSize().testTag(Tags.SHELL)) {
                        if (section.pages.size > 1) NavBarTopSecondRow(
                            pages = section.pages,
                            selectedId = page,
                            onSelect = { p -> pages = pages + (selected to p.id) },
                            underTopChrome = false,
                            dark = true,
                            // #1808 Music Enhancer is still the coming-soon placeholder: its glyph is greyed in the Enhancers second row
                            iconFor = { p -> if (selected == Decl.SECTION_ENHANCE && p.id == Decl.PAGE_MUSIC) DimPainter(rememberVectorPainter(SecondRowIcons.vector(p.icon)), PLACEHOLDER_ALPHA) else null },
                        )
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when (selected) {
                                Decl.SECTION_PAINTER -> host.painter(Modifier.testTag(Tags.PAINTER))
                                // #1808 nav: Board's own entry shows the same Board page (one controller) as Draw > Board
                                Decl.SECTION_BOARD -> host.board(Modifier.testTag(Tags.BOARD))
                                Decl.SECTION_PLAY -> host.play(Modifier.testTag(Tags.PLAY))
                                // #1808 nav: Enhancers, second row Draw Enhancer | Music Enhancer
                                Decl.SECTION_ENHANCE -> if (page == Decl.PAGE_MUSIC) MusicScreen(Modifier.testTag(Tags.MUSIC)) else host.enhance(Modifier.testTag(Tags.ENHANCE))
                                else -> if (page == Decl.PAGE_BOARD) host.board(Modifier.testTag(Tags.BOARD)) else host.draw(Modifier.testTag(Tags.DRAW))
                            }
                        }
                    }
                }
            }
            // #1787 the Music Enhancer placeholder is greyed by dimming its glyph INSIDE the island (DimPainter). The old veil was a
            // translucent app-background box over the last 22% of the whole bar slot, insets included, which drew a dark block in the
            // bottom-right corner of every page (outside the island, over the gesture bar).
            // #1808 nav: Music Enhancer is a page of Enhancers now, greyed in that second row (iconFor above), so no bar entry is dimmed
            NavBarBottom(
                entries = decl.islandEntries(),
                selectedId = selected,
                onSelect = { e -> selected = e.id },
                dark = true,
            )
        }
    }
}

/** How visible a placeholder's glyph is in the bottom nav (the Music Enhancer entry, coming soon). */
const val PLACEHOLDER_ALPHA = 0.38f

/** A painter drawn at [alpha]: greys one bottom-nav glyph without painting anything outside the island. The tint (colour filter) passes through. */
class DimPainter(private val inner: androidx.compose.ui.graphics.painter.Painter, private val alpha: Float) : androidx.compose.ui.graphics.painter.Painter() {
    private var filter: androidx.compose.ui.graphics.ColorFilter? = null
    override val intrinsicSize: androidx.compose.ui.geometry.Size get() = inner.intrinsicSize
    override fun applyColorFilter(colorFilter: androidx.compose.ui.graphics.ColorFilter?): Boolean { filter = colorFilter; return true }
    override fun androidx.compose.ui.graphics.drawscope.DrawScope.onDraw() { with(inner) { draw(size, alpha, filter) } }
}
