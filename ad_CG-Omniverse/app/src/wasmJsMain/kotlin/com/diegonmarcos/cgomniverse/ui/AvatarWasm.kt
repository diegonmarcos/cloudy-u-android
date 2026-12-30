package com.diegonmarcos.cgomniverse.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.cgomniverse.Avatar
import com.diegonmarcos.cgomniverse.AvatarSpec
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.cgc.AiAnswer
import com.diegonmarcos.superapp.cgc.AiResult
import kotlinx.coroutines.delay

private const val SCENE_PAGE = "assets/avatar/index.html"

// Compose puts the iframe inside a shadow root, which document.querySelector does not enter
private const val JS_FRAME = """const find = (r) => { let f = r.querySelector('iframe[src$="assets/avatar/index.html"]'); if (f) return f;
  for (const e of r.querySelectorAll('*')) { if (e.shadowRoot && (f = find(e.shadowRoot))) return f; } return null; };
  const f = find(document); const w = f && f.contentWindow;"""

// the scene page takes its host from the page around it (assets/avatar/index.html): it has to be there before the frame loads
@JsFun("(post) => { window.cgcWebHost = { event: (s) => post(s) }; }")
private external fun jsHost(post: (String) -> Unit)

@JsFun("() => { delete window.cgcWebHost; }")
private external fun jsUnhost()

/** Hands the page its scene config once per load; true when it did. */
@JsFun("""(conf) => { $JS_FRAME if (!w || !w.cgcBoot || w.__booted) return false; w.__booted = true; w.cgcBoot(conf); return true; }""")
private external fun jsBoot(conf: String): Boolean

@JsFun("""(js) => { $JS_FRAME if (!w) return null;
  try { const r = w.eval(js); return r === undefined || r === null ? null : JSON.stringify(r); } catch (e) { return null; } }""")
private external fun jsEval(js: String): String?

internal actual val controlsOverScene: Boolean = false

@Composable
internal actual fun PlatformAvatarScene(spec: AvatarSpec, bottomCss: () -> Int, onScene: (AvatarScene?) -> Unit, onEvent: (String) -> Unit, modifier: Modifier) {
    val host = remember {
        jsHost { onEvent(it) }
        object : WebHost {
            override val url: String = jsAbsolute(SCENE_PAGE)
            override fun create(context: Any): Any = error("a browser draws the iframe of url")
        }
    }
    // the frame's hole in the canvas takes the size of the modifier chain's outside: padding goes on a box around it, or the
    // controls below the scene are erased with it
    Box(modifier) { HostedWebView(host, Modifier.fillMaxSize()) }
    LaunchedEffect(Unit) {
        val scene = object : AvatarScene {
            override fun run(js: String) { jsEval(js) }
            override fun stats(onResult: (String?) -> Unit) = onResult(jsEval("window.cgc?window.cgc.stats():null"))
        }
        var booted = false
        while (true) {
            // the controls sit beside the scene here, so no inset keeps the model clear of them; a reloaded frame boots again
            if (jsBoot(Avatar.sceneConfig(spec, 0, 0))) {
                if (booted) onEvent("{\"type\":\"reset\"}")
                booted = true
                onScene(scene)
            }
            delay(200)
        }
    }
    DisposableEffect(Unit) { onDispose { onScene(null); jsUnhost() } }
}

/** The model call goes through the Decisions Engine, an app on the phone: a browser holds no key and calls no model. */
@Composable
internal actual fun rememberAvatarServices(): AvatarServices = WebAvatarServices

private object WebAvatarServices : AvatarServices {
    override val aiNeedsPhone = "Describing your avatar needs the phone: the AI call is made there."

    /** A browser has no app backup to tell. */
    override fun changed() {}
    override fun hasKey(slot: String) = false
    override fun saveKey(slot: String, raw: String) = false
    override fun clearKey(slot: String) {}
    override suspend fun ask(spec: AvatarSpec, cfg: Map<String, String>, text: String) = AiAnswer(AiResult.NoEndpoint, AiAnswer.ROAD_NONE)
}

@Composable
internal actual fun avatarThumb(path: String?): ImageBitmap? = webImage(path?.let { "assets/avatar/$it" })
