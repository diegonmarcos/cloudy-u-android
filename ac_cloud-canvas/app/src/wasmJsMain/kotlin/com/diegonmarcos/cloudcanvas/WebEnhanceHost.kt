package com.diegonmarcos.cloudcanvas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.diegonmarcos.cloudcanvas.draw.encodePng
import com.diegonmarcos.cloudcanvas.enhance.AiChoices
import com.diegonmarcos.cloudcanvas.enhance.EnhanceFiles
import com.diegonmarcos.cloudcanvas.enhance.EnhanceHost
import com.diegonmarcos.cloudcanvas.enhance.EnhanceRequest
import com.diegonmarcos.cloudcanvas.enhance.KeyState
import com.diegonmarcos.cloudcanvas.enhance.KeyValue
import com.diegonmarcos.cloudcanvas.enhance.PresetLibrary
import com.diegonmarcos.cloudcanvas.enhance.Secret
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.PickedFile
import com.diegonmarcos.cloudcanvas.models.ImageModels
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

@JsFun("(u) => fetch(u).then(r => r.ok ? r.text() : '')")
private external fun jsText(url: String): Promise<JsString>

/** A file the page was published with (build.json::web.static_assets); null when it is not there. */
private suspend fun published(path: String): String? = runCatching { jsText(path).await<JsString>().toString().ifEmpty { null } }.getOrNull()

private const val TIMEOUT_MS = 180_000
private const val KEY = "openrouter_key"

/** The browser's Enhancers: the run goes to OpenRouter with the user's own key; the presets and the catalogue are published with the page. */
class WebEnhanceHost(private val platform: AppPlatform, override val errorColor: Color, private val configs: () -> Unit) : EnhanceHost {
    private val store = platform.kv("canvas_ai")
    private val secret = platform.secure("canvas_ai_secret")

    override val onDevice = false
    override val choices = AiChoices(object : KeyValue {
        override fun get(key: String): String? = store.getString(key)
        override fun put(key: String, value: String?) { if (value == null) store.remove(key) else store.putString(key, value) }
    })

    override suspend fun catalogue(): String? = published("models/catalogue.json")

    @Composable
    override fun presets(): PresetLibrary? {
        var lib by remember { mutableStateOf<PresetLibrary?>(null) }
        LaunchedEffect(Unit) { lib = published("data/enhance-presets.json")?.let { PresetLibrary.parse(it) } }
        return lib
    }

    @Composable
    override fun files(load: (ImageBitmap?) -> Unit, write: ((String, ByteArray) -> Boolean) -> Unit): EnhanceFiles {
        val scope = rememberCoroutineScope()
        return EnhanceFiles(
            upload = { scope.launch { platform.files.pick(listOf("image/*"))?.let { load(picture(it.bytes)) } } },
            save = {
                var out: PickedFile? = null
                write { name, png -> out = PickedFile(name, "image/png", png); true }
                out?.let { f -> scope.launch { platform.files.export(f) } }
            },
            folder = { },
        )
    }

    /** The picked picture, at most 4096 pixels a side as the phone does. */
    private fun picture(bytes: ByteArray): ImageBitmap? = decode(bytes)?.let { full ->
        var sample = 1
        while (maxOf(full.width, full.height) / sample > 4096) sample *= 2
        if (sample == 1) full else scaled(full, full.width / sample, full.height / sample)
    }

    private fun scaled(src: ImageBitmap, width: Int, height: Int): ImageBitmap {
        val out = ImageBitmap(width, height)
        Canvas(out).drawImageRect(src, IntOffset.Zero, IntSize(src.width, src.height), IntOffset.Zero, IntSize(width, height), Paint().apply { filterQuality = FilterQuality.High })
        return out
    }

    override suspend fun prepare(src: ImageBitmap, maxPx: Int, maxBytes: Int): ByteArray {
        val long = maxOf(src.width, src.height)
        val bmp = if (long > maxPx) scaled(src, src.width * maxPx / long, src.height * maxPx / long) else src
        val px = IntArray(bmp.width * bmp.height)
        bmp.readPixels(px)
        val png = encodePng(bmp.width, bmp.height, px)
        if (png.size <= maxBytes) return png
        return Image.makeFromBitmap(bmp.asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, 88)?.bytes ?: png
    }

    override fun decode(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

    private fun ownKey(): Secret? = secret.getString(KEY)?.takeIf { it.isNotBlank() }?.let { Secret(it) }

    override suspend fun run(model: String, prompt: String, picture: ByteArray): EnhanceRequest.Result {
        val key = ownKey() ?: return EnhanceRequest.Result.Failure(EnhanceRequest.Kind.AUTH, "No OpenRouter key. Add one in Configs > AI.")
        val url = ImageModels.chatUrl(catalogue())
            ?: return EnhanceRequest.Result.Failure(EnhanceRequest.Kind.SERVER, "The model catalogue could not be read.")
        val mime = if (picture.size > 3 && picture[0] == 0x89.toByte()) "image/png" else "image/jpeg"
        val reply = platform.http.send(FleetRequest(
            url, method = "POST", bearer = key.reveal(), body = EnhanceRequest.body(model, prompt, EnhanceRequest.dataUrl(picture, mime)),
            contentType = "application/json", headers = mapOf("X-Title" to "Cloud Canvas"), anonymous = true, timeoutMs = TIMEOUT_MS,
        ))
        if (reply.code < 0) return EnhanceRequest.Result.Failure(EnhanceRequest.Kind.OFFLINE, "The request did not complete.")
        return EnhanceRequest.parse(reply.code, reply.body)
    }

    override fun hasOwnKey(): Boolean = ownKey() != null
    override fun saveOwnKey(v: String) { v.trim().takeIf { it.isNotEmpty() }?.let { secret.putString(KEY, it) } ?: secret.remove(KEY) }
    override fun clearOwnKey() = secret.remove(KEY)
    override suspend fun keyState(): KeyState = ownKey()?.let { KeyState(KeyState.Source.OWN, it) }
        ?: KeyState(KeyState.Source.NONE, why = "add your own OpenRouter key: the browser has no fleet engine")
    override val pictureConsent: (() -> Unit)? = null
    override fun openConfigs() = configs()
}
