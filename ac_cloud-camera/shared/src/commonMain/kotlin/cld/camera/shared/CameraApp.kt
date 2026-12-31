package cld.camera.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottom
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette

private val PALETTE = KitPalette(
    surface = Color(0xFF1B1B1F), surfaceSelected = Color(0xFF33333A), textPrimary = Color.White, textSecondary = Color(0x99FFFFFF),
    accent = Color(0xFF4C8DFF), hairline = Color(0x33FFFFFF), tileInk = Color.Black,
)

/** The pages that are not camera modes: the captures, one capture, the settings. */
private const val GALLERY = "gallery"
private const val VIEW = "view"
private const val SETTINGS = "settings"

/**
 * The camera outside the phone, over the same declarations the APK reads: the modes of build.json::ui on the island and their strip, the
 * option categories of res/xml/camera_options.xml in the settings, the captures and one capture. [route] is a mode id, `gallery`,
 * `view/<name>` (`view/<name>/info` for its details), `settings` or `settings/<category>`; [onRoute] writes it back. The first row is Url | Home AI Settings (no viewfinder
 * settings icon).
 */
@Composable
fun CameraApp(platform: AppPlatform, camera: CameraBackend, appName: String, route: String, onRoute: (String) -> Unit) {
    val decl = remember { NavDecl.parse(platform.docs.require("ui.sections"), platform.docs.require("ui.bottom_nav"), platform.docs.require("ui.default_section")) }
    val options = remember { Options.parse(platform.docs.require("options")) }
    val state = remember { CameraState(platform) }
    LaunchedEffect(Unit) { state.reload() }

    val head = route.substringBefore('/')
    val arg = route.substringAfter('/', "")
    val modes = decl.sections.flatMap { s -> s.pages.map { it.id to s.id } }.toMap()
    val default = platform.docs.require("ui.default_section")
    // a route names a mode (a section, or a flavour of the photo family) or one of the three other pages
    val page = if (head == GALLERY || head == VIEW || head == SETTINGS || head in modes || decl.section(head) != null) head else default
    val family = modes[page] ?: page.takeIf { decl.section(it) != null }
    val flavours = family?.let { decl.section(it)?.pages }.orEmpty()
    val mode = if (page == family && flavours.isNotEmpty()) flavours.first().id else page

    CloudKitTheme(PALETTE) {
        Column(Modifier.fillMaxSize().themeBackground(dark = true)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                NavBarTopFirstRowScaffold(
                    title = when (page) { GALLERY -> "Gallery"; VIEW -> arg.substringBefore('/'); SETTINGS -> "Settings"; else -> decl.section(family.orEmpty())?.label ?: appName },
                    hierarchy = emptyList(),
                    onNavigate = { e -> onRoute(if (e.depth == 0) e.sectionId else e.id) },
                    sections = decl.sections,
                    appName = appName,
                    onAccount = rememberAccountLauncher(),
                    onConfigs = { onRoute(SETTINGS) },
                    dark = true,
                ) {
                    Column(Modifier.fillMaxSize()) {
                        if (flavours.isNotEmpty()) NavBarTopSecondRow(flavours, mode, onSelect = { onRoute(it.id) }, dark = true, underTopChrome = false)
                        Box(Modifier.fillMaxSize().fleetPage(route).testTag("camera:web:$page")) {
                            when (page) {
                                GALLERY -> GalleryPage(state, camera, onRoute)
                                VIEW -> ViewerPage(state, camera, arg, onRoute)
                                SETTINGS -> SettingsPage(state, camera, options, arg, onRoute)
                                else -> CapturePage(state, camera, options, mode, family ?: mode, onRoute)
                            }
                        }
                    }
                }
            }
            NavBarBottom(entries = decl.islandEntries(), selectedId = family, onSelect = { onRoute(it.id) }, dark = true)
        }
    }
}
