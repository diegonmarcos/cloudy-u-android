package com.diegonmarcos.cloudinbox

import androidx.compose.ui.graphics.ImageBitmap

/** An authenticated image (a photo, a bridge's login QR code); null when it cannot be fetched or decoded. */
internal expect suspend fun loadImage(url: String, token: String?): ImageBitmap?
