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
import com.diegonmarcos.cloudcalc.ui.CalcSession
import com.diegonmarcos.cloudcalc.ui.ConvertSearchBox
import com.diegonmarcos.cloudcalc.ui.LocalCalcApi
import com.diegonmarcos.cloudcalc.ui.LocalCalcHost
import com.diegonmarcos.cloudcalc.ui.LocalCalcSession
import com.diegonmarcos.cloudcalc.ui.LocalControlProbe
import com.diegonmarcos.fleet.emoji.EmojiFallback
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

/** The controls drawn right now, for the headless walk (document.body.dataset.calcControls). */
@JsFun("(s) => { document.body.dataset.calcControls = s; }")
private external fun jsControls(s: String)

private val drawn = mutableMapOf<String, Int>()

private fun record(tag: String, on: Boolean) {
    val n = (drawn[tag] ?: 0) + if (on) 1 else -1
    if (n > 0) drawn[tag] = n else drawn.remove(tag)
    jsControls(drawn.keys.joinToString(" "))
}

/** The browser's MainActivity: the shared AppRoot over the web screens. `#<page>/<mode>` in the address opens that screen. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)
fun main() {
    WasmFleetResources.strings = webStrings
    WasmFleetResources.colors = webColors
    val platform = WasmAppPlatform(MapDocs(webDocs))
    FleetPlatform.install(platform)
    ComposeViewport("root") {
        CompositionLocalProvider(LocalAppPlatform provides platform, LocalControlProbe provides ::record) {
            val session = remember { CalcSession(platform.kv("calc")) }
            val engine = remember { WebRates(platform).engine }
            val host = remember { WebHost(platform) }
            val nav: CalcNav = remember { session.also { openAt(it, jsHash()) } }
            LaunchedEffect(nav) { jsOnHash { openAt(nav, jsHash()) } }
            // The bundled font carries the glyphs (∈ √ ∫ ▾) the browser's default font lacks. Nothing is drawn until it is in: text laid out
            // before keeps its missing-glyph boxes.
            val loaded = preloadFont(Res.font.DejaVuSans).value ?: return@CompositionLocalProvider
            val font = remember(loaded) { FontFamily(loaded) }
            val resolver = LocalFontFamilyResolver.current
            var ready by remember { mutableStateOf(false) }
            LaunchedEffect(font) { resolver.preload(font); ready = true }
            if (ready) EmojiFallback { CompositionLocalProvider(LocalCalcApi provides engine, LocalCalcSession provides session, LocalCalcHost provides host) { AppRoot(
                nav,
                appName = webStrings.getValue("app_name"),
                fontFamily = font,
                // A page of converters starts with the box that finds any category, unit or alias.
                pageHeader = { modes -> if (modes.any { it.kind in ConvertSearch.KINDS }) ConvertSearchBox(modes) },
            ) { mode -> WebScreen(mode) } } }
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
