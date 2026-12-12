package org.fossify.phone.sim

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File

/** #2102 QR rendering (zxing core) and the Share / Save image actions of the SIM QR card. */
object SimQr {
    const val AUTHORITY_SUFFIX = ".qr"

    /** A black-on-white QR of [text], [size] px square; null when the text does not fit a QR code. */
    fun bitmap(text: String, size: Int = 720): Bitmap? = runCatching {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8"))
        val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) Color.BLACK else Color.WHITE }
        Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    /** Share the QR as a PNG through the share sheet. */
    fun share(ctx: Context, bmp: Bitmap, name: String) {
        runCatching {
            val dir = File(ctx.cacheDir, "qr").apply { mkdirs() }
            val f = File(dir, safe(name) + ".png")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + AUTHORITY_SUFFIX, f)
            val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, "Share QR").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(ctx, "Could not share the QR image", Toast.LENGTH_SHORT).show() }
    }

    /** Save the QR PNG to Pictures/Cloud Dialer (MediaStore, no storage permission on Android 10+). */
    fun save(ctx: Context, bmp: Bitmap, name: String) {
        val ok = runCatching {
            val file = safe(name) + ".png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val v = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Cloud Dialer")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: error("no uri")
                ctx.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } else {
                val dir = File(ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES), "Cloud Dialer").apply { mkdirs() }
                File(dir, file).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }.isSuccess
        Toast.makeText(ctx, if (ok) "QR image saved to Pictures/Cloud Dialer" else "Could not save the QR image", Toast.LENGTH_SHORT).show()
    }

    private fun safe(s: String): String = s.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").take(40).ifEmpty { "sim" } + "_qr"
}
