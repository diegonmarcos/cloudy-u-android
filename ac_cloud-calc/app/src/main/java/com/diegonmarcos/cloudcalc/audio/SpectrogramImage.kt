package com.diegonmarcos.cloudcalc.audio

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream

/** The waterfall as a bitmap, newest row on top. */
fun Spectrogram.bitmap(quiet: Int, mid: Int, loud: Int, floorDb: Double): Bitmap =
    Bitmap.createBitmap(pixels(quiet, mid, loud, floorDb), bands, rows, Bitmap.Config.ARGB_8888)

/** A bitmap as a `data:image/png;base64,` URL. */
fun Spectrogram.Companion.dataUrl(bmp: Bitmap): String {
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
    return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}
