package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.preloadFont

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(f) => { window.addEventListener('hashchange', () => f()); }")
private external fun jsOnHash(f: () -> Unit)

/** The browser's MainActivity: the shared AppRoot over the web screens. `#<page>/<mode>` in the address opens that screen. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)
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
            // The bundled font carries the glyphs (∈ √ ∫ ▾) the browser's default font lacks. Nothing is drawn until it is in: text laid out
            // before keeps its missing-glyph boxes.
            val loaded = preloadFont(Res.font.DejaVuSans).value ?: return@CompositionLocalProvider
            val font = remember(loaded) { FontFamily(loaded) }
            val resolver = LocalFontFamilyResolver.current
            var ready by remember { mutableStateOf(false) }
            LaunchedEffect(font) { resolver.preload(font); ready = true }
            if (ready) AppRoot(
                nav,
                appName = webStrings.getValue("app_name"),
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
