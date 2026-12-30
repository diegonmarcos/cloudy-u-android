@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package cld.camera.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.viewinterop.WebElementView
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.Promise
import kotlinx.browser.document
import kotlinx.coroutines.await
import org.jetbrains.skia.Image
import org.w3c.dom.HTMLElement

/** One stream, one video element and one recorder for the page: window.__cam. */
@JsFun(
    """(front, audio) => (async () => {
  const c = window.__cam || (window.__cam = {});
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) return 'This browser has no camera access';
  if (c.stream) c.stream.getTracks().forEach(t => t.stop());
  try { c.stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: front ? 'user' : 'environment', width: { ideal: 4096 }, height: { ideal: 2160 } }, audio: audio }); }
  catch (e) { c.stream = null; return e && e.name === 'NotAllowedError' ? 'Missing permission Camera' : 'No camera'; }
  if (!c.video) { c.video = document.createElement('video'); c.video.muted = true; c.video.playsInline = true; c.video.autoplay = true; c.video.style.cssText = 'width:100%;height:100%;object-fit:contain'; }
  c.video.srcObject = c.stream; c.video.style.transform = c.mirror ? 'scaleX(-1)' : 'none'; if (c.box && c.video.parentNode !== c.box) c.box.prepend(c.video); try { await c.video.play(); } catch (e) {}
  return '';
})()""",
)
private external fun jsStart(front: Boolean, audio: Boolean): Promise<JsString>

@JsFun("() => { const c = window.__cam; if (c && c.stream) { c.stream.getTracks().forEach(t => t.stop()); c.stream = null; } }")
private external fun jsStop()

@JsFun(
    """(box, grid, mirror) => { const c = window.__cam || (window.__cam = {}); c.box = box; c.mirror = mirror;
  if (c.video) { if (c.video.parentNode !== box) { box.prepend(c.video); c.video.play().catch(() => {}); } c.video.style.transform = mirror ? 'scaleX(-1)' : 'none'; }
  let g = box.querySelector('.grid'); if (!g) { g = document.createElement('div'); g.className = 'grid'; g.style.cssText = 'position:absolute;inset:0;pointer-events:none;background-image:linear-gradient(to right,transparent 33.2%,#fff8 33.3%,transparent 33.5%,transparent 66.5%,#fff8 66.6%,transparent 66.8%),linear-gradient(to bottom,transparent 33.2%,#fff8 33.3%,transparent 33.5%,transparent 66.5%,#fff8 66.6%,transparent 66.8%)'; box.appendChild(g); }
  g.style.display = grid ? 'block' : 'none'; }""",
)
private external fun jsShow(box: HTMLElement, grid: Boolean, mirror: Boolean)

@JsFun(
    """() => { const c = window.__cam; const t = c && c.stream && c.stream.getVideoTracks()[0]; const k = t && t.getCapabilities ? t.getCapabilities() : {};
  const z = k.zoom || {}, e = k.exposureCompensation || {}; return [z.min || 0, z.max || 0, k.torch ? 1 : 0, e.min || 0, e.max || 0].join(','); }""",
)
private external fun jsCaps(): String

@JsFun(
    """(name, value) => { const c = window.__cam; const t = c && c.stream && c.stream.getVideoTracks()[0]; if (!t) return;
  const o = {}; o[name] = name === 'torch' ? value > 0 : value; t.applyConstraints({ advanced: [o] }).catch(() => {}); }""",
)
private external fun jsApply(name: String, value: Float)

@JsFun(
    """(quality, mirror) => { const c = window.__cam; const v = c && c.video; if (!v || !v.videoWidth || !c.stream) return '';
  const k = document.createElement('canvas'); k.width = v.videoWidth; k.height = v.videoHeight; const x = k.getContext('2d');
  if (mirror) { x.translate(k.width, 0); x.scale(-1, 1); } x.drawImage(v, 0, 0);
  const u = k.toDataURL('image/jpeg', quality); return u.substring(u.indexOf(',') + 1); }""",
)
private external fun jsShot(quality: Float, mirror: Boolean): String

@JsFun(
    """(bits) => { const c = window.__cam; if (!c || !c.stream || !window.MediaRecorder) return false;
  c.parts = []; try { c.rec = new MediaRecorder(c.stream, { videoBitsPerSecond: bits }); } catch (e) { return false; }
  c.rec.ondataavailable = e => { if (e.data && e.data.size) c.parts.push(e.data); }; c.rec.start(); return true; }""",
)
private external fun jsRecord(bitsPerSecond: Int): Boolean

@JsFun(
    """() => new Promise(res => { const c = window.__cam; if (!c || !c.rec || c.rec.state === 'inactive') { res(''); return; }
  c.rec.onstop = async () => { const mime = c.rec.mimeType || 'video/webm'; const u = new Uint8Array(await new Blob(c.parts).arrayBuffer()); let s = '';
    for (let i = 0; i < u.length; i += 32768) s += String.fromCharCode.apply(null, u.subarray(i, i + 32768)); res(mime + '\n' + btoa(s)); };
  c.rec.stop(); })""",
)
private external fun jsFinish(): Promise<JsString>

@JsFun(
    """() => (async () => { if (!('BarcodeDetector' in window)) return '!This browser has no barcode detector; the installed app scans with ZXing';
  const c = window.__cam; if (!c || !c.video || !c.video.videoWidth) return '';
  try { const r = await new BarcodeDetector().detect(c.video); return r.length ? r[0].rawValue : ''; } catch (e) { return ''; } })()""",
)
private external fun jsScan(): Promise<JsString>

@OptIn(ExperimentalEncodingApi::class)
class WebCamera : CameraBackend {
    override suspend fun start(front: Boolean, audio: Boolean): String = jsStart(front, audio).await<JsString>().toString()

    override fun stop() = jsStop()

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    override fun Preview(modifier: Modifier, grid: Boolean, mirror: Boolean) {
        WebElementView(
            factory = {
                (document.createElement("div") as HTMLElement).apply {
                    style.position = "relative"
                    style.width = "100%"
                    style.height = "100%"
                }
            },
            modifier = modifier,
            update = { jsShow(it, grid, mirror) },
        )
    }

    override fun caps(): CameraCaps {
        val v = jsCaps().split(',').map { it.toFloatOrNull() ?: 0f }
        return CameraCaps(v[0], v[1], v[2] > 0f, v[3], v[4])
    }

    override fun apply(constraint: String, value: Float) = jsApply(constraint, value)

    override suspend fun photo(quality: Float, mirror: Boolean): Shot? = jsShot(quality, mirror).takeIf { it.isNotEmpty() }?.let { Shot(Base64.decode(it), "image/jpeg") }

    override fun startRecording(bitsPerSecond: Int): Boolean = jsRecord(bitsPerSecond)

    override suspend fun stopRecording(): Shot? {
        val answer = jsFinish().await<JsString>().toString()
        val data = answer.substringAfter('\n', "")
        return if (data.isEmpty()) null else Shot(Base64.decode(data), answer.substringBefore('\n'))
    }

    override suspend fun scan(): String? = jsScan().await<JsString>().toString().ifEmpty { null }

    override fun decode(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
}
