package com.diegonmarcos.fleet.platform

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/*
 * #2216 the Android twins of the functions libs/platform/src/commonMain names (same name, package and signature in src/wasmJsMain; guard G7):
 *   internal fun platformIoDispatcher(): CoroutineDispatcher
 *   @Composable internal fun platformWebPane(url: String, modifier: Modifier)
 */

internal fun platformIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun platformWebPane(url: String, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = WebViewClient()
                loadUrl(url)
            }
        },
        update = { v -> if (v.url != url) v.loadUrl(url) },
    )
}
