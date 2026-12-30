@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package cld.camera.shared

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.fleet.emoji.EmojiFallback
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.WasmAppPlatform

@JsFun("() => location.hash.slice(1)")
private external fun jsHash(): String

@JsFun("(h) => { location.hash = h; }")
private external fun jsSetHash(h: String)

@JsFun("(f) => { window.addEventListener('hashchange', () => f()); }")
private external fun jsOnHash(f: () -> Unit)

/** What is on screen, for the headless walk (the canvas has no DOM to query). */
@JsFun("(s) => { document.body.dataset.cameraPage = s; }")
private external fun jsShown(s: String)

/** The browser's MainActivity: the shared CameraApp over getUserMedia. `#<mode>`, `#gallery`, `#view/<name>` or `#settings/<category>`. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val platform = WasmAppPlatform(MapDocs(webDocs))
    FleetPlatform.install(platform)
    val camera = WebCamera()
    ComposeViewport("root") {
        CompositionLocalProvider(LocalAppPlatform provides platform) {
            var route by remember { mutableStateOf(jsHash()) }
            LaunchedEffect(Unit) { jsOnHash { route = jsHash() } }
            EmojiFallback {
                CameraApp(platform, camera, webDocs.getValue("app_name"), route) { jsSetHash(it) }
                LaunchedEffect(route) { jsShown(route) }
            }
        }
    }
}
