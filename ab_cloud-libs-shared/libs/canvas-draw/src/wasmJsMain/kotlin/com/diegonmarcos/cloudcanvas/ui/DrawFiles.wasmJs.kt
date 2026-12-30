package com.diegonmarcos.cloudcanvas.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.diegonmarcos.cloudcanvas.draw.ExportNames
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.PickedFile
import kotlin.time.Clock
import kotlinx.coroutines.launch
import org.jetbrains.skia.Image

/** The picture in [bytes], scaled down to at most 2048 pixels a side as the Android host does; null when it is not a picture. */
private fun decode(bytes: ByteArray): ImageBitmap? = runCatching {
    val full = Image.makeFromEncoded(bytes).toComposeImageBitmap()
    var sample = 1
    while (maxOf(full.width, full.height) / sample > 2048) sample *= 2
    if (sample == 1) return full
    val out = ImageBitmap(full.width / sample, full.height / sample)
    val c = Canvas(out)
    c.scale(1f / sample, 1f / sample)
    c.drawImage(full, Offset.Zero, Paint().apply { filterQuality = FilterQuality.Low })
    out
}.getOrNull()

/** The browser: the file picker for Open and a download for Export and Share. */
@Composable
actual fun rememberDrawFiles(ctl: DrawController): DrawFiles {
    val files = LocalAppPlatform.current.files
    val scope = rememberCoroutineScope()
    fun save(png: ByteArray) {
        scope.launch {
            val name = ExportNames.png(Clock.System.now().epochSeconds)
            ctl.message = if (files.export(PickedFile(name, "image/png", png))) "Saved $name" else "The browser refused the download."
        }
    }
    return DrawFiles(
        open = { scope.launch { files.pick(listOf("image/*"))?.let { picked -> ctl.openImage { decode(picked.bytes) } } } },
        export = { save(ctl.png()) },
        folder = { ctl.message = "The browser saves exports to its download folder." },
        share = { ctl.shareIntent(::save) },
    )
}
