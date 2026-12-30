package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.cloudcanvas.draw.ExportNames
import com.diegonmarcos.cloudcanvas.draw.encodePng
import com.diegonmarcos.cloudcanvas.enhance.EnhanceHost
import com.diegonmarcos.cloudcanvas.enhance.EnhanceRequest
import com.diegonmarcos.cloudcanvas.enhance.PresetLibrary
import com.diegonmarcos.cloudcanvas.enhance.PromptExpander
import com.diegonmarcos.cloudcanvas.enhance.Task
import com.diegonmarcos.cloudcanvas.models.ImageModel
import com.diegonmarcos.cloudcanvas.models.ImageModels
import com.diegonmarcos.fleet.platform.FleetClock
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** [v] in US dollars with [digits] decimals (common code has no String.format). */
fun usd(v: Double, digits: Int): String {
    var unit = 1L
    repeat(digits) { unit *= 10 }
    val n = (v * unit).roundToLong()
    return "$" + (n / unit) + "." + (n % unit).toString().padStart(digits, '0')
}

/** The state of the Draw Enhancer page, held by the shell: the input picture, the chosen preset, the editable expanded prompt, the run and its result. */
class EnhanceController(
    val host: EnhanceHost,
    private val draw: DrawController,
    private val scope: CoroutineScope,
) {
    var input by mutableStateOf<ImageBitmap?>(null)
    var inputName by mutableStateOf("")
    var presetId by mutableStateOf<String?>(null)
    var custom by mutableStateOf("")
    var promptText by mutableStateOf("")
    var promptEdited by mutableStateOf(false)
    var promptOpen by mutableStateOf(false)
    var running by mutableStateOf(false)
    var result by mutableStateOf<ImageBitmap?>(null)
    private var resultBytes: ByteArray? = null
    var error by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)

    /** The image models of the fleet catalogue (the Visual Media section): what Configs > AI offers per task. */
    var imageModels by mutableStateOf<List<ImageModel>>(emptyList())
        private set

    suspend fun loadModels() { imageModels = ImageModels.parse(host.catalogue()) }

    fun modelFor(task: Task): ImageModel? =
        imageModels.firstOrNull { it.id == host.choices.model(task) } ?: imageModels.firstOrNull()

    fun useDrawing() { input = draw.flattenBitmap(); inputName = "the current drawing"; reset() }

    fun load(bmp: ImageBitmap?) {
        if (bmp == null) { error = "That file could not be opened as a picture."; return }
        input = bmp; inputName = "the uploaded picture"; reset()
    }

    private fun reset() { result = null; resultBytes = null; error = null; note = null }

    /** Re-expands the prompt from the preset and Configs unless the user edited it for this run. */
    fun refreshPrompt(lib: PresetLibrary?) {
        if (promptEdited) return
        val q = lib?.quality(host.choices.quality)
        val s = lib?.size(host.choices.size)
        promptText = PromptExpander.expand(lib?.preset(presetId), custom, q, s)
    }

    fun pick(lib: PresetLibrary?, id: String?) { presetId = id; promptEdited = false; refreshPrompt(lib) }

    fun task(lib: PresetLibrary?): Task = lib?.preset(presetId)?.task ?: Task.DrawEnhance

    fun estimate(lib: PresetLibrary?): Double? {
        val row = modelFor(task(lib)) ?: return null
        val px = lib?.size(host.choices.size)?.maxPx ?: 1024
        return EnhanceRequest.estimateUsd(row.priceUnit, row.outputPrice, px)
    }

    /** Runs the enhancement on a worker thread; progress, errors and the result land in the state above. */
    fun run(lib: PresetLibrary?) {
        val src = input ?: return
        if (running) return
        val row = modelFor(task(lib))
        if (row == null) { error = "No image model is available. Open Configs > AI."; return }
        val cap = host.choices.costCap(lib?.defaultCostCapUsd ?: 0.25)
        val est = estimate(lib)
        if (EnhanceRequest.overCap(est, cap)) { error = "The estimated cost (about " + usd(est ?: 0.0, 3) + ") is over your cap of " + usd(cap, 2) + ". Raise it in Configs > AI."; return }
        val maxPx = (lib?.size(host.choices.size)?.maxPx ?: 1024).coerceAtMost(lib?.maxInputPx ?: 2048)
        val prompt = promptText
        running = true; error = null; note = null
        scope.launch {
            try {
                val bytes = host.prepare(src, maxPx, lib?.maxInputBytes ?: 6_000_000)
                when (val r = host.run(row.id, prompt, bytes)) {
                    is EnhanceRequest.Result.Image -> {
                        val bmp = host.decode(r.bytes)
                        if (bmp == null) error = "The returned image could not be read." else { result = bmp; resultBytes = r.bytes }
                    }
                    is EnhanceRequest.Result.Failure -> error = r.message
                }
            } finally {
                running = false
            }
        }
    }

    fun saveTo(write: (String, ByteArray) -> Boolean) {
        val b = resultBytes ?: return
        val png = result?.let { bmp ->
            val px = IntArray(bmp.width * bmp.height)
            bmp.readPixels(px)
            encodePng(bmp.width, bmp.height, px)
        } ?: b
        val name = ExportNames.png(FleetClock.nowMs() / 1000).replace("cloud-canvas-", "cloud-canvas-enhanced-")
        note = if (write(name, png)) "Saved $name" else "The folder could not be written. Pick it again."
    }

    fun sendToDraw() {
        val r = result ?: return
        draw.addImageLayer("Enhanced", r)
        note = "Sent to Draw as a new layer."
    }
}
