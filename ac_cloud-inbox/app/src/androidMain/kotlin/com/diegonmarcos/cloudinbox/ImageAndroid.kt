package com.diegonmarcos.cloudinbox

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual fun decodeImage(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

internal actual suspend fun loadImage(url: String, token: String?): ImageBitmap? = withContext(Dispatchers.IO) {
    try {
        val c = URL(url).openConnection() as HttpURLConnection
        token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        c.inputStream.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
    } catch (_: IOException) {
        null
    }
}
