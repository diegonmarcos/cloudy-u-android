package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.cloudcalc.res.DejaVuSans
import com.diegonmarcos.cloudcalc.res.Res
import com.diegonmarcos.cloudcalc.ui.CalcNav
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.WasmAppPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import org.jetbrains.compose.resources.Font

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(f) => { window.addEventListener('hashchange', () => f()); }")
private external fun jsOnHash(f: () -> Unit)

/** The browser's MainActivity: the shared AppRoot over the web screens. `#<page>/<mode>` in the address opens that screen. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    WasmFleetResources.strings = webStrings
    WasmFleetResources.colors = webColors
    val platform = WasmAppPlatform(MapDocs(webDocs))
    FleetPlatform.install(platform)
    ComposeViewport("root") {
        CompositionLocalProvider(LocalAppPlatform provides platform) {
            val nav = remember { CalcNav().also { openAt(it, jsHash()) } }
            val history = remember { WebHistory() }
            LaunchedEffect(nav) { jsOnHash { openAt(nav, jsHash()) } }
            // the bundled font carries the math glyphs (∈ √ ∫) the browser's default font lacks
            val font = FontFamily(Font(Res.font.DejaVuSans))
            val resolver = LocalFontFamilyResolver.current
            LaunchedEffect(font) { resolver.preload(font) }
            AppRoot(
                nav,
                appName = webStrings.getValue("app_name"),
                island = { entries, selected, onSelect, modifier, content ->
                    NavBarBottomHost(entries = entries, selectedId = selected, onSelect = onSelect, modifier = modifier, content = content)
                },
                fontFamily = font,
            ) { mode -> WebScreen(nav, mode, history) }
        }
    }
}

private fun openAt(nav: CalcNav, at: String) {
    val tab = at.substringBefore('/')
    if (Declarations.tabs.none { it.id == tab }) return
    nav.showSection(Declarations.sectionOf(tab))
    nav.tab = tab
    at.substringAfter('/', "").takeIf { it.isNotEmpty() }?.let { nav.modeByTab[tab] = it }
}
