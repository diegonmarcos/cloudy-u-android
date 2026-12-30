package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import org.jetbrains.skia.Image as SkiaImage

@JsFun("(u) => fetch(u).then(r => r.ok ? r.arrayBuffer() : new ArrayBuffer(0)).then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return btoa(s); })")
private external fun jsBytes(url: String): Promise<JsString>

/** A file input; resolves to "name\ntext", empty when nothing was picked. */
@JsFun("(mime) => new Promise(done => { const i = document.createElement('input'); i.type = 'file'; if (mime !== '*/*') i.accept = mime; i.onchange = () => { const f = i.files[0]; if (!f) return done(''); f.text().then(t => done(f.name + '\\n' + t)); }; i.oncancel = () => done(''); i.click(); })")
private external fun jsPick(mime: String): Promise<JsString>

@JsFun("(m) => window.alert(m)")
private external fun jsAlert(message: String)

@JsFun("(u) => { window.open(u, '_blank', 'noopener'); }")
private external fun jsOpen(url: String)

@JsFun("(s) => encodeURIComponent(s)")
private external fun jsEncode(s: String): String

/**
 * #2490 the browser's side of the wallet: the same mock records from the page's own document, images fetched beside the page, localStorage
 * through [prefs]. The served private datasets live on the phone (Cloud Account), so they read as not served here.
 */
class WalletWebEnv(
    override val prefs: WalletPrefs,
    override val walletJson: String,
    private val openMeApp: () -> Unit,
) : WalletEnv {
    override val versionName = "web"
    override val packageName = "com.diegonmarcos.cloudwallet"
    private val images = HashMap<String, ImageBitmap>()

    @OptIn(ExperimentalEncodingApi::class)
    override suspend fun image(name: String, targetWidth: Int): ImageBitmap? = images[name] ?: runCatching {
        SkiaImage.makeFromEncoded(Base64.decode(jsBytes(walletImagePath(name)).await<JsString>().toString())).toComposeImageBitmap()
    }.getOrNull()?.also { images[name] = it }

    @Composable
    override fun QrImage(payload: String, description: String, modifier: Modifier) {
        Image(rememberQrCodePainter(payload), contentDescription = description, modifier = modifier)
    }

    override fun openUrl(url: String) = jsOpen(url)
    override fun openMap(place: String) = jsOpen("https://www.openstreetmap.org/search?query=" + jsEncode(place))
    override fun openMe() = openMeApp()
    override fun toast(message: String) = jsAlert(message)

    @Composable
    override fun rememberTextPicker(mime: String, onPicked: (name: String, text: String) -> Unit): () -> Unit {
        val scope = rememberCoroutineScope()
        return {
            scope.launch {
                val picked = jsPick(mime).await<JsString>().toString()
                if (picked.isNotEmpty()) onPicked(picked.substringBefore('\n'), picked.substringAfter('\n'))
            }
        }
    }

    @Composable
    override fun contact(): State<QrcodesContact?> = remember { mutableStateOf(null) }

    @Composable
    override fun payDetails(): State<Map<String, PayDetails.Private>?> = remember { mutableStateOf(null) }

    /** IMAP and self-update are the phone's: nothing to draw. */
    @Composable
    override fun PlatformConfig(host: WalletHost?, onImported: () -> Unit) = Unit
}
