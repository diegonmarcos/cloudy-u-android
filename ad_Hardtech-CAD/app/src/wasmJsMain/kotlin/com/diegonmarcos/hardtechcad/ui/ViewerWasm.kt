package com.diegonmarcos.hardtechcad.ui

import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.hardtechcad.platformImage
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.await
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.js.JsString
import kotlin.js.Promise

/** The viewer page, served as a file next to the app (build.json::web.static_assets). */
private const val VIEWER_URL = "assets/cad/viewer.html"

// Compose puts the iframes inside a shadow root, which document.querySelector does not enter; each engine drives the frame it claimed
private const val JS_FRAME = """const all = (r, out) => { r.querySelectorAll('iframe[src$="assets/cad/viewer.html"]').forEach((f) => out.push(f));
  r.querySelectorAll('*').forEach((e) => { if (e.shadowRoot) all(e.shadowRoot, out); }); return out; };
  const frames = all(document, []);
  const f = frames.find((x) => x.__cadOwner === id) || frames.find((x) => !x.__cadOwner); if (f) f.__cadOwner = id;
  const w = f && f.contentWindow;"""

// an iframe reports its src absolute: a relative one would differ on every update and reload the page under the model
@JsFun("(u) => new URL(u, document.baseURI).href")
private external fun jsAbsolute(url: String): String

/** The viewer page is loaded and has no host: the first load, or a reload. */
@JsFun("(id) => { $JS_FRAME return !!(w && w.cadOpen && w.__cad && !w.CadHost); }")
private external fun jsUnattached(id: Int): Boolean

// the page is same-origin: once its functions exist, give it the host it posts to
@JsFun("(id, post) => { $JS_FRAME if (!w || !w.cadOpen || !w.__cad) return false; if (!w.CadHost) { w.CadHost = { post: (s) => post(s) }; post(JSON.stringify({ type: 'ready' })); } return true; }")
private external fun jsAttach(id: Int, post: (String) -> Unit): Boolean

@JsFun("(id, js) => { $JS_FRAME if (!w) return null; try { const r = w.eval(js); return r === undefined || r === null ? 'null' : JSON.stringify(r); } catch (e) { return null; } }")
private external fun jsEval(id: Int, js: String): String?

@JsFun("(id) => { $JS_FRAME return f ? f.clientWidth + ',' + f.clientHeight : ''; }")
private external fun jsSize(id: Int): String

@JsFun("""(url, sha) => fetch(url, { credentials: 'omit' }).then(async r => { if (!r.ok) return 'error:HTTP ' + r.status;
  const b = await r.arrayBuffer(); const d = new Uint8Array(await crypto.subtle.digest('SHA-256', b));
  const h = Array.from(d, x => x.toString(16).padStart(2, '0')).join(''); if (h !== sha) return 'error:the file does not match its declared sha256';
  return URL.createObjectURL(new Blob([b])); }).catch(e => 'error:' + e.message)""")
private external fun jsModel(url: String, sha: String): Promise<JsString>

private var engines = 0

/** The same viewer page in an iframe ([url], drawn by HostedWebView); a model not packed with the page is fetched, verified and handed over as a blob address. */
internal class WasmCadEngine : CadEngine {
    private val id = ++engines
    private val scope = MainScope()
    override var onEvent: (String) -> Unit = {}
    override var onRecovered: () -> Unit = {}
    override val url: String = jsAbsolute(VIEWER_URL)

    init {
        scope.launch {
            var attached = false
            while (true) {
                delay(200)
                if (!jsUnattached(id)) continue
                if (attached) { onRecovered(); delay(500) }   // a reloaded page starts over, as a dead renderer does on the phone
                attached = jsAttach(id) { onEvent(it) }
            }
        }
    }

    override fun create(context: Any): Any = error("a browser draws the iframe of url")

    override fun evaluate(js: String, done: ((String?) -> Unit)?) {
        val r = jsEval(id, js)
        done?.invoke(r)
    }

    override suspend fun fetchModel(base: String, path: String, format: String, sha256: String): String {
        val r = jsModel(base + path, sha256).await<JsString>().toString()
        if (r.startsWith("error:")) error(r.removePrefix("error:"))
        return r
    }

    override fun bundledUrl(asset: String): String = jsAbsolute("assets/$asset")

    override fun surface(): CadSurface? = jsSize(id).split(',').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }
        ?.let { CadSurface(it[0], it[1], it[0] > 0 && it[1] > 0, true) }

    /** A page cannot read back what the browser composited. */
    override suspend fun screenPct(): Double = -1.0

    override fun writeSnapshot(name: String, dataUrl: String) {}

    override fun decodeFrame(bytes: ByteArray): ImageBitmap? = platformImage(bytes)

    override fun dispose() { scope.cancel() }
}
