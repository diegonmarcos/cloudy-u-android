package com.diegonmarcos.cloudsuperintel

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * #2103 P9 the device link's QR code: a new device SHOWS its link code ([bitmap]); an existing device photographs it and [decode] reads the
 * code back (zxing core, the version libs:wifi and libs:account already use). The code carries a device id and a PUBLIC key only.
 */
object TopicsQr {
    fun bitmap(text: String, px: Int = 512): Bitmap? = runCatching {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
        Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888).also { b ->
            val row = IntArray(m.width)
            for (y in 0 until m.height) { for (x in 0 until m.width) row[x] = if (m.get(x, y)) -0x1000000 else -0x1; b.setPixels(row, 0, m.width, 0, y, m.width, 1) }
        }
    }.getOrNull()

    /** The text of the QR code in [b] (null when none is readable). */
    fun decode(b: Bitmap): String? = runCatching {
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))), mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))).text
    }.getOrNull()
}
