package com.diegonmarcos.cloudcanvas.configs

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.diegonmarcos.cloudcanvas.enhance.AiChoices
import com.diegonmarcos.cloudcanvas.enhance.AiSettings
import com.diegonmarcos.cloudcanvas.enhance.EngineRoute
import com.diegonmarcos.cloudcanvas.enhance.EnhanceClient
import com.diegonmarcos.cloudcanvas.enhance.EnhanceFiles
import com.diegonmarcos.cloudcanvas.enhance.EnhanceHost
import com.diegonmarcos.cloudcanvas.enhance.EnhanceRequest
import com.diegonmarcos.cloudcanvas.enhance.PresetLibrary
import com.diegonmarcos.cloudcanvas.ui.Folders
import com.diegonmarcos.cloudlib.canvas.core.R
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The phone's side of Configs > AI and the Enhancers (a Configs source: settings parity #2484 reads its texts): encrypted own key else the fleet's decisions engine, the served presets, the system pickers. */
class AndroidEnhanceHost(
    private val ctx: Context,
    /** #1799 the image call without an own key: the fleet's decisions engine. */
    private val engine: EngineRoute.Engine = EngineRoute.link(ctx),
    private val configs: () -> Unit = {},
) : EnhanceHost {
    private val settings = AiSettings(ctx)

    override val onDevice = true
    override val errorColor: Color get() = Color(ContextCompat.getColor(ctx, R.color.app_error))
    override val choices: AiChoices get() = settings.choices

    override suspend fun catalogue(): String? = withContext(Dispatchers.IO) {
        runCatching { ctx.assets.open("models/catalogue.json").bufferedReader().use { it.readText() } }.getOrNull()
    }

    @Composable
    override fun presets(): PresetLibrary? {
        val lib by remember { FleetData.observe(ctx, "enhance-presets", own = true) { PresetLibrary.parse(it) } }.collectAsState(initial = null)
        return lib
    }

    @Composable
    override fun files(load: (ImageBitmap?) -> Unit, write: ((String, ByteArray) -> Boolean) -> Unit): EnhanceFiles {
        val activity = LocalContext.current
        fun writeInto(tree: Uri) = write { name, png -> Folders.write(activity, tree, name, "image/png", png) != null }
        val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) load(read(uri)) }
        val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) { Folders.remember(activity, "enhance", uri); writeInto(uri) }
        }
        return EnhanceFiles(
            upload = { pickImage.launch("image/*") },
            save = { val t = Folders.saved(activity, "enhance"); if (t == null) pickFolder.launch(null) else writeInto(t) },
            folder = { pickFolder.launch(null) },
        )
    }

    private fun read(uri: Uri): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()?.asImageBitmap()

    override suspend fun prepare(src: ImageBitmap, maxPx: Int, maxBytes: Int): ByteArray =
        withContext(Dispatchers.IO) { EnhanceClient.prepare(src.asAndroidBitmap(), maxPx, maxBytes) }

    override fun decode(bytes: ByteArray): ImageBitmap? = EnhanceClient.decode(bytes)?.asImageBitmap()

    // #1799 the app's own key (Configs > AI) runs the call here, as before; without one the fleet's decisions engine
    // runs it with the fleet Account's key, which this app never reads. A missing key is the engine's no_key, shown as before.
    override suspend fun run(model: String, prompt: String, picture: ByteArray): EnhanceRequest.Result = withContext(Dispatchers.IO) {
        val own = settings.ownKey()
        if (own != null) EnhanceClient.run(ctx, own, model, prompt, picture) else EngineRoute.run(engine, model, prompt, picture)
    }

    override fun hasOwnKey() = settings.hasOwnKey()
    override fun saveOwnKey(v: String) = settings.saveOwnKey(v)
    override fun clearOwnKey() = settings.clearOwnKey()

    override suspend fun keyLine(): String = withContext(Dispatchers.IO) {
        val r = settings.resolve()
        when (r.source) {
            AiSettings.Source.OWN -> "Using this app's own key " + r.key
            AiSettings.Source.FLEET -> "Using the fleet Account's OpenRouter key (held by the fleet's AI engine; this app never reads it)"
            AiSettings.Source.NONE -> "No key yet (" + r.why + ")"
        }
    }

    override val pictureConsent: (() -> Unit)? = { EngineRoute.openConsent(ctx) }
    override fun openConfigs() = configs()
}
