package com.diegonmarcos.cloudcanvas.draw

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

private fun skiaImage(argb: IntArray, width: Int, height: Int): Image {
    val bytes = ByteArray(argb.size * 4)
    for (i in argb.indices) {
        val c = argb[i]
        bytes[i * 4] = c.toByte(); bytes[i * 4 + 1] = (c shr 8).toByte(); bytes[i * 4 + 2] = (c shr 16).toByte(); bytes[i * 4 + 3] = (c ushr 24).toByte()
    }
    return Image.makeRaster(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), bytes, width * 4)
}

actual fun imageFromArgb(argb: IntArray, width: Int, height: Int): ImageBitmap = skiaImage(argb, width, height).toComposeImageBitmap()

actual fun ImageBitmap.release() = asSkiaBitmap().close()

actual fun encodePng(width: Int, height: Int, argb: IntArray): ByteArray =
    requireNotNull(skiaImage(argb, width, height).encodeToData(EncodedImageFormat.PNG)) { "PNG encoding failed" }.bytes

actual fun decodeImage(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

actual fun ImageBitmap.jpeg(quality: Int): ByteArray =
    requireNotNull(Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, quality)) { "JPEG encoding failed" }.bytes
