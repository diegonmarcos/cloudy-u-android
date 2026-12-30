package com.diegonmarcos.hardtechbiomed.ui

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.await
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.js.JsString
import kotlin.js.Promise

/** The viewer page, served as a file next to the app (build.json::web.static_assets). */
private const val VIEWER_URL = "assets/cad/viewer.html"

/** github.com's /raw/ redirect carries no CORS header: a browser reads the same public file from the raw host. */
internal actual fun platformDataUrl(base: String): String =
    if (base.startsWith("https://github.com/")) base.replace("https://github.com/", "https://raw.githubusercontent.com/").replace("/raw/main/", "/main/") else base

internal actual fun platformBioEngine(): BioEngine = WasmBioEngine()

// Compose puts the iframe inside a shadow root, which document.querySelector does not enter
private const val JS_FRAME = """const find = (r) => { let f = r.querySelector('iframe[src$="assets/cad/viewer.html"]'); if (f) return f;
  for (const e of r.querySelectorAll('*')) { if (e.shadowRoot && (f = find(e.shadowRoot))) return f; } return null; };
  const f = find(document); const w = f && f.contentWindow;"""

// an iframe reports its src absolute: a relative one would differ on every update and reload the page under the model
@JsFun("(u) => new URL(u, document.baseURI).href")
private external fun jsAbsolute(url: String): String

// Compose re-orders its interop elements with insertBefore, and a browser reloads an iframe re-inserted that way: the viewer lost its
// model right after showing it. moveBefore keeps the document alive (not in every browser yet, hence the recovery in the engine).
@JsFun("""() => { if (window.__fleetMoves || !Element.prototype.moveBefore) return; window.__fleetMoves = true;
  const insert = Node.prototype.insertBefore;
  Node.prototype.insertBefore = function (n, ref) { if (n.parentNode === this && n.isConnected) { this.moveBefore(n, ref || null); return n; } return insert.call(this, n, ref); }; }""")
private external fun jsKeepFrames()

/** The viewer page is loaded and has no host: the first load, or a reload. */
@JsFun("""() => { $JS_FRAME return !!(w && w.cadOpen && w.__cad && !w.CadHost); }""")
private external fun jsUnattached(): Boolean

// the page is same-origin: once its functions exist, give it the host it posts to
@JsFun("""(post) => { $JS_FRAME
  if (!w || !w.cadOpen || !w.__cad) return false; if (!w.CadHost) { w.CadHost = { post: (s) => post(s) }; post(JSON.stringify({ type: 'ready' })); } return true; }""")
private external fun jsAttach(post: (String) -> Unit): Boolean

@JsFun("""(js) => { $JS_FRAME if (!w) return null;
  try { const r = w.eval(js); return r === undefined || r === null ? 'null' : JSON.stringify(r); } catch (e) { return null; } }""")
private external fun jsEval(js: String): String?

@JsFun("""(url, sha) => fetch(url, { credentials: 'omit' }).then(async r => { if (!r.ok) return 'error:HTTP ' + r.status;
  const b = await r.arrayBuffer(); const d = new Uint8Array(await crypto.subtle.digest('SHA-256', b));
  const h = Array.from(d, x => x.toString(16).padStart(2, '0')).join(''); if (h !== sha) return 'error:the file does not match its declared sha256';
  return URL.createObjectURL(new Blob([b], { type: 'model/gltf-binary' })); }).catch(e => 'error:' + e.message)""")
private external fun jsModel(url: String, sha: String): Promise<JsString>

/** The same viewer page in an iframe ([url], drawn by HostedWebView); the model is fetched, verified and handed over as a blob address. */
private class WasmBioEngine : BioEngine {
    private val scope = MainScope()
    private var model: String? = null
    override var onEvent: (String) -> Unit = {}
    override var onRecovered: () -> Unit = {}
    override val url: String = jsAbsolute(VIEWER_URL)

    init {
        jsKeepFrames()
        scope.launch {
            var attached = false
            while (true) {
                delay(200)
                if (!jsUnattached()) continue
                if (attached) { onRecovered(); delay(500) }   // a reloaded page starts over, as a dead renderer does on the phone
                attached = jsAttach { onEvent(it) }
            }
        }
    }

    override fun create(context: Any): Any = error("a browser draws the iframe of url")

    override fun evaluate(js: String, done: ((String?) -> Unit)?) {
        val r = jsEval(js)
        done?.invoke(r)
    }

    override suspend fun fetchModel(base: String, path: String, sha256: String): String {
        val r = jsModel(base + path, sha256).await<JsString>().toString()
        if (r.startsWith("error:")) error(r.removePrefix("error:"))
        model = r
        return r
    }

    /** A page cannot read back what the browser composited. */
    override suspend fun screenPct(): Double = -1.0

    override fun writeSnapshot(name: String, dataUrl: String) {}

    /** Only the phone's 'host' presentation draws frames, and it is never stepped to without a screen measurement. */
    override fun decodeFrame(bytes: ByteArray): ImageBitmap? = null

    override fun dispose() { scope.cancel() }
}
