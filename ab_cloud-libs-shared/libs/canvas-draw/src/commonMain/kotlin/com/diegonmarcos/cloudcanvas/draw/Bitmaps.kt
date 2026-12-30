package com.diegonmarcos.cloudcanvas.draw

import androidx.compose.ui.graphics.ImageBitmap

/** The three pixel operations Compose's common graphics has no call for. Android: Bitmap and [PngEncoder]. Browser: Skia. */
expect fun imageFromArgb(argb: IntArray, width: Int, height: Int): ImageBitmap

/** Frees the pixels of a bitmap the renderer drops. */
expect fun ImageBitmap.release()

expect fun encodePng(width: Int, height: Int, argb: IntArray): ByteArray

/** A picture from its file bytes; null when they are not a picture. */
expect fun decodeImage(bytes: ByteArray): ImageBitmap?

/** A JPEG of an opaque picture, [quality] 0..100. */
expect fun ImageBitmap.jpeg(quality: Int): ByteArray
