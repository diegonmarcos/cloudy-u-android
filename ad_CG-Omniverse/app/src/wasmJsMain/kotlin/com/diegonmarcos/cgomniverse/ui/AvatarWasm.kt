package com.diegonmarcos.cgomniverse.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.cgomniverse.Avatar
import com.diegonmarcos.cgomniverse.AvatarSpec
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.cgc.AiAnswer
import com.diegonmarcos.superapp.cgc.AiResult
import com.diegonmarcos.superapp.cgc.HttpReply
import com.diegonmarcos.superapp.cgc.OpenRouterAvatar
import kotlinx.coroutines.delay

private const val SCENE_PAGE = "assets/avatar/index.html"
private const val KEY_STORE = "cg_omniverse_ai_keys"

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
    HostedWebView(host, modifier)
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

/** No relay in a browser (the Decisions Engine is an app on the phone): the person's own key, direct, over the same request and reading. */
@Composable
internal actual fun rememberAvatarServices(): AvatarServices {
    val platform = LocalAppPlatform.current
    return remember(platform) { WebAvatarServices(platform) }
}

private class WebAvatarServices(private val platform: AppPlatform) : AvatarServices {
    private val keys = platform.secure(KEY_STORE)

    /** A browser has no app backup to tell. */
    override fun changed() {}
    override fun hasKey(slot: String) = !keys.getString(slot).isNullOrBlank()
    override fun saveKey(slot: String, raw: String): Boolean {
        val v = raw.trim()
        if (slot.isEmpty() || v.isEmpty() || v.any { it.isWhitespace() || it.code < 32 }) return false
        keys.putString(slot, v)
        return true
    }
    override fun clearKey(slot: String) = keys.remove(slot)

    override suspend fun ask(spec: AvatarSpec, cfg: Map<String, String>, text: String): AiAnswer {
        val ai = spec.ai
        if (ai == null || ai.endpoint.isBlank() || ai.model.isBlank()) return AiAnswer(AiResult.NoEndpoint, AiAnswer.ROAD_NONE)
        val key = keys.getString(ai.keySlot)?.trim()
        if (key.isNullOrEmpty()) return AiAnswer(AiResult.NoKey, AiAnswer.ROAD_NONE)
        val headers = buildMap {
            if (ai.referer.isNotEmpty()) put("HTTP-Referer", ai.referer)
            if (ai.title.isNotEmpty()) put("X-Title", ai.title)
        }
        val engine = Avatar.engine(spec)
        val reply = platform.http.send(FleetRequest(ai.endpoint, method = "POST", bearer = key, body = OpenRouterAvatar.request(spec, text, engine).toString(),
            contentType = "application/json", headers = headers, anonymous = true, timeoutMs = 60_000))
        val result = if (reply.code < 0) AiResult.Network(reply.body) else OpenRouterAvatar.read(spec, cfg, HttpReply(reply.code, reply.body), engine)
        return AiAnswer(result, AiAnswer.ROAD_OWN_KEY)
    }
}

@Composable
internal actual fun avatarThumb(path: String?): ImageBitmap? = webImage(path?.let { "assets/avatar/$it" })
