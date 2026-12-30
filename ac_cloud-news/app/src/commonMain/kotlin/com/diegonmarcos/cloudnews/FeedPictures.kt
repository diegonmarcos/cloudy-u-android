package com.diegonmarcos.cloudnews

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text

/** The page's initials of a domain: two letters or digits of its first label. */
fun domainInitials(domain: String): String =
    domain.substringBefore('.').filter { it.isLetterOrDigit() && it.code < 128 }.take(2).ifEmpty { "??" }.uppercase()

/** The offline stand-in for a picture: the domain's initials on its own colour. */
@Composable
fun Initials(domain: String, modifier: Modifier) {
    Box(modifier.background(Color.hsl((domainHash(domain) % 360u).toFloat(), 0.48f, 0.38f)), contentAlignment = Alignment.Center) {
        Text(domainInitials(domain), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

/** A remote picture filling its box; [fallback] is drawn while it loads and when it fails. */
@Composable
fun RemotePicture(url: String, host: NewsHost, minSide: Int, modifier: Modifier, fallback: @Composable () -> Unit) {
    val image by produceState<ImageBitmap?>(null, url) { value = runCatching { host.image(url, minSide) }.getOrNull() }
    val bitmap = image
    Box(modifier) {
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else fallback()
    }
}
