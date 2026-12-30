@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalEncodingApi::class)

package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.PickedFile
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.launch

/** A picture as the script hands it over: a data URL. */
private fun BoardController.importDataUrl(url: String) {
    val mime = url.substringAfter("data:").substringBefore(';')
    runCatching { importImage(Base64.decode(url.substringAfter("base64,")), mime) }.onFailure { message = "That file could not be read." }
}

/** The browser: the file picker, drop and paste of pictures, a download for exports and the async clipboard. */
@Composable
actual fun rememberBoardHost(ctl: BoardController): BoardHost {
    val files = LocalAppPlatform.current.files
    val scope = rememberCoroutineScope()
    DisposableEffect(ctl) {
        val stop = watchDrops { ctl.importDataUrl(it) }
        onDispose { stop() }
    }
    return BoardHost(
        pickImages = { pickImages { ctl.importDataUrl(it) } },
        savePng = { name, png ->
            scope.launch { ctl.message = if (files.export(PickedFile(name, "image/png", png))) "Saved $name" else "The browser refused the download." }
        },
        copyPng = { png -> copyImage(Base64.encode(png)) { ctl.message = "The browser refused the clipboard." } },
        copyText = { copyText(it) },
        paste = { onText -> readClipboard({ ctl.importDataUrl(it) }, onText) },
    )
}

@JsFun("""(give) => { const i = document.createElement('input'); i.type = 'file'; i.accept = 'image/*'; i.multiple = true;
  i.onchange = () => { for (const f of i.files) { const r = new FileReader(); r.onload = () => give(r.result); r.readAsDataURL(f); } }; i.click(); }""")
private external fun pickImages(give: (String) -> Unit)

@JsFun("""(give) => {
  const read = list => { for (const f of list) if (f.type.startsWith('image/')) { const r = new FileReader(); r.onload = () => give(r.result); r.readAsDataURL(f); } };
  const over = e => e.preventDefault();
  const drop = e => { e.preventDefault(); read(e.dataTransfer.files); };
  const paste = e => read(e.clipboardData.files);
  addEventListener('dragover', over); addEventListener('drop', drop); addEventListener('paste', paste);
  return () => { removeEventListener('dragover', over); removeEventListener('drop', drop); removeEventListener('paste', paste); };
}""")
private external fun watchDrops(give: (String) -> Unit): () -> Unit

@JsFun("""(b64, fail) => { try { const bytes = Uint8Array.from(atob(b64), c => c.charCodeAt(0));
  navigator.clipboard.write([new ClipboardItem({ 'image/png': new Blob([bytes], { type: 'image/png' }) })]).catch(() => fail()); } catch (e) { fail(); } }""")
private external fun copyImage(b64: String, fail: () -> Unit)

@JsFun("(text) => { navigator.clipboard && navigator.clipboard.writeText(text).catch(() => {}); }")
private external fun copyText(text: String)

/** Pictures arrive through the paste event (watchDrops); the key press only needs the text. */
@JsFun("(image, text) => { navigator.clipboard && navigator.clipboard.readText().then(t => text(t)).catch(() => {}); }")
private external fun readClipboard(image: (String) -> Unit, text: (String) -> Unit)
