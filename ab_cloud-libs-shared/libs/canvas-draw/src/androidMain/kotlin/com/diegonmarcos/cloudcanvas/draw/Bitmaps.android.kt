package com.diegonmarcos.cloudcanvas.draw

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun imageFromArgb(argb: IntArray, width: Int, height: Int): ImageBitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

actual fun ImageBitmap.release() = asAndroidBitmap().recycle()

actual fun encodePng(width: Int, height: Int, argb: IntArray): ByteArray = PngEncoder.encode(width, height, argb)

actual fun decodeImage(bytes: ByteArray): ImageBitmap? = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

actual fun ImageBitmap.jpeg(quality: Int): ByteArray =
    java.io.ByteArrayOutputStream().also { asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
