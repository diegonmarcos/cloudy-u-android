package com.diegonmarcos.cloudc3.pages

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile

actual fun platformAssetImage(bytes: ByteArray): ImageBitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

actual val platformDrawsHtml: Boolean = true

/** A mock is drawn by the fleet web view for foreign markup: no script, no storage, no remote image. */
@Composable
actual fun platformHtmlMock(html: String, modifier: Modifier) {
    AndroidView(
        factory = { c -> CloudWeb.create(c, WebProfile.UNTRUSTED_HTML) },
        update = { it.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) },
        modifier = modifier,
    )
}
