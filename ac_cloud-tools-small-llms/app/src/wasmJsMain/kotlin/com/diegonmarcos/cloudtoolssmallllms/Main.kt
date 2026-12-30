@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudtoolssmallllms

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.cloudtoolssmallllms.data.AppDef
import com.diegonmarcos.cloudtoolssmallllms.data.AppRun
import com.diegonmarcos.cloudtoolssmallllms.data.AppsState
import com.diegonmarcos.cloudtoolssmallllms.data.ModelsData
import com.diegonmarcos.cloudtoolssmallllms.data.StepRun
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.WasmAppPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(f) => { window.addEventListener('hashchange', () => f()); }")
private external fun jsOnHash(f: () -> Unit)

/** What is on screen, for the headless walk (the canvas has no DOM to query). */
@JsFun("(s) => { document.body.dataset.toolsPage = s; }")
private external fun jsShown(s: String)

/** Why a section cannot act in a browser. */
private fun reason(section: String): String = when (section) {
    "ai" -> "The chat calls the models with the token the phone keeps under its Android Keystore"
    "store" -> "Installing and loading models acts on the phone's runtime and on the fleet Ollama, which only the mesh reaches"
    "sensors" -> "The sensor list and the live graphs read the phone's sensors and radios"
    "settings" -> "The token, the router, the workers and the permissions are kept on the phone"
    else -> error("no browser reason for the section $section")
}

@Composable
private fun NeedsPhone(title: String, section: String) {
    // the kit's drawing reads a kit palette, which this app's theme does not provide: hand it the theme's own colours
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalKitPalette provides KitPalette(c.surface, c.surfaceVariant, c.onSurface, c.onSurfaceVariant, c.primary, c.outline, c.onPrimary)) {
        KitUnavailable(title, reason(section))
    }
}

/** The Apps page's state in a browser: everything is browsable; a run says where the models are called from. */
private class WebApps(override val models: ModelsData, private val openAi: () -> Unit) : AppsState {
    override var appFilter by mutableStateOf(models.appFilters.first().id)
    override var appId by mutableStateOf<String?>(null)
    override var appRun by mutableStateOf<AppRun?>(null)
        private set

    override fun closeApp() {
        appId = null
        appRun = null
    }

    override fun runApp(a: AppDef, input: String) {
        if (input.isBlank()) return
        appRun = AppRun(a.id, a.pipeline.map { StepRun(it.macro, it.models.firstOrNull(), null, "not run: needs the phone, which holds the token", null) }, null, false)
    }

    override fun tryInAi(model: String) = openAi()
}

/** The browser's MainActivity: the shared AppRoot. `#<section>/<page>` in the address opens that page. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    WasmFleetResources.strings = webStrings
    WasmFleetResources.colors = webColors
    val platform = WasmAppPlatform(MapDocs(webDocs))
    FleetPlatform.install(platform)
    val nav = NavDecl.parse(platform.docs.require("ui.sections"), platform.docs.require("ui.bottom_nav"), platform.docs.require("ui.default_section"))
    val models = ModelsData(platform.docs.require(ModelsData.DATASET))
    ComposeViewport("root") {
        CompositionLocalProvider(LocalAppPlatform provides platform) {
            var at by remember { mutableStateOf(jsHash()) }
            val apps = remember { WebApps(models) { at = "ai" } }
            LaunchedEffect(Unit) { jsOnHash { at = jsHash() } }
            val section = at.substringBefore('/').takeIf { nav.section(it) != null } ?: nav.default()?.id ?: nav.bottomNav.first()
            val pages = nav.section(section)?.pages.orEmpty()
            val page = pages.firstOrNull { it.id == at.substringAfter('/', "") }?.id ?: pages.firstOrNull()?.id
            AppRoot(platform, nav, webStrings.getValue("app_name"), apps, section, page, onOpen = { s, p -> at = if (p == null) s else "$s/$p" }) { s ->
                NeedsPhone(nav.section(s)?.label ?: s, s)
            }
            LaunchedEffect(section, page) { jsShown("$section/${page.orEmpty()}") }
        }
    }
}
