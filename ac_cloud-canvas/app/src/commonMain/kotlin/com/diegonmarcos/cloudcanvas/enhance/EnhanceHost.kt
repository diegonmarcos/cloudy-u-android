package com.diegonmarcos.cloudcanvas.enhance

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

/** The pickers of the Draw Enhancer: a picture to enhance, save the result, choose the export folder. */
class EnhanceFiles(val upload: () -> Unit, val save: () -> Unit, val folder: () -> Unit)

/** Everything the Enhancers and Configs > AI ask of the device or the browser. */
interface EnhanceHost {
    /** True on the phone: what the page says about where the key is kept differs. */
    val onDevice: Boolean
    /** The palette's error ink (colors.xml app_error). */
    val errorColor: Color
    /** The choices of Configs > AI: model per task, quality, size, cost cap. */
    val choices: AiChoices

    /** The fleet model catalogue (models/catalogue.json); null when it cannot be read. */
    suspend fun catalogue(): String?

    /** The preset library (dataset enhance-presets); null until it is there. */
    @Composable
    fun presets(): PresetLibrary?

    /** The pickers; [load] receives the picked picture (null = not a picture), [write] saves the result's PNG. */
    @Composable
    fun files(load: (ImageBitmap?) -> Unit, write: ((String, ByteArray) -> Boolean) -> Unit): EnhanceFiles

    /** The picture scaled so its long side is at most [maxPx], as PNG bytes (JPEG when the PNG is over [maxBytes]). */
    suspend fun prepare(src: ImageBitmap, maxPx: Int, maxBytes: Int): ByteArray
    fun decode(bytes: ByteArray): ImageBitmap?

    /** One run of [model] over the picture. */
    suspend fun run(model: String, prompt: String, picture: ByteArray): EnhanceRequest.Result

    fun hasOwnKey(): Boolean
    fun saveOwnKey(v: String)
    fun clearOwnKey()
    /** Which key pays for a run, in one line. */
    suspend fun keyLine(): String
    /** The consent for sending pictures through the fleet's engine; null where no engine exists. */
    val pictureConsent: (() -> Unit)?
    /** Opens Configs > AI from the Enhancer. */
    fun openConfigs()
}
