package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

actual fun platformAssetImage(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

/** The page draws to a canvas: foreign markup is never injected into it. */
actual val platformDrawsHtml: Boolean = false

@Composable
actual fun platformHtmlMock(html: String, modifier: Modifier) = Unit
