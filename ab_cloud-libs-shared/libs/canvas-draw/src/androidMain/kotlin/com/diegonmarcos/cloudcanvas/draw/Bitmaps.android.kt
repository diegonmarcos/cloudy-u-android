package com.diegonmarcos.cloudcanvas.draw

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun imageFromArgb(argb: IntArray, width: Int, height: Int): ImageBitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

actual fun ImageBitmap.release() = asAndroidBitmap().recycle()

actual fun encodePng(width: Int, height: Int, argb: IntArray): ByteArray = PngEncoder.encode(width, height, argb)
