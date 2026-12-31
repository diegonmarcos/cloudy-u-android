package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import io.github.alexzhirkevich.qrose.options.QrBrush
import io.github.alexzhirkevich.qrose.options.QrColors
import io.github.alexzhirkevich.qrose.options.QrErrorCorrectionLevel
import io.github.alexzhirkevich.qrose.options.brush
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
    override val vcardsJson: String,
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
    override fun QrImage(payload: String, description: String, modifier: Modifier, ink: QrInk) {
        val dark = QrBrush.brush { size ->
            if (ink.stops.size == 1) SolidColor(ink.stops[0]) else Brush.linearGradient(ink.stops, end = Offset(size, size))
        }
        val painter = rememberQrCodePainter(
            payload,
            colors = QrColors(dark = dark),
            errorCorrectionLevel = if (ink.high) QrErrorCorrectionLevel.High else QrErrorCorrectionLevel.Low,
        )
        // the quiet zone is the white ground around the modules
        Image(painter, contentDescription = description, modifier = modifier.background(Color.White).padding((ink.margin * 2).dp))
    }

    /** Chosen pictures are files on the phone. */
    override suspend fun localImage(path: String): ImageBitmap? = null

    /** The personal dataset lives with Cloud Account on the phone: not served to a page. */
    @Composable
    override fun qrManifest(): State<Served?> = remember { mutableStateOf(Served(null)) }

    override val hasSystemBack = false

    @Composable
    override fun BackHandler(onBack: () -> Unit) = Unit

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
