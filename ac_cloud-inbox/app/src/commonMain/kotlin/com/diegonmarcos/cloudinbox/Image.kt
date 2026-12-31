package com.diegonmarcos.cloudinbox

import androidx.compose.ui.graphics.ImageBitmap

/** An authenticated image (a photo, a bridge's login QR code); null when it cannot be fetched or decoded. */
internal expect suspend fun loadImage(url: String, token: String?): ImageBitmap?

/** A picture already in memory: an attachment that had to be decrypted first. Null when it is not one. */
internal expect fun decodeImage(bytes: ByteArray): ImageBitmap?
