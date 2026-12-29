package com.diegonmarcos.fleet.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * #2216 S4 a web page inside a screen (Cloud Me's Lnktree, News, Contacts). Android: a WebView (JavaScript on, no file access, links stay in the pane).
 * Browser: an iframe of the same URL. Twin: platformWebPane(...) in src/androidMain and src/wasmJsMain.
 */
@Composable
fun WebPane(url: String, modifier: Modifier = Modifier) {
    platformWebPane(url, modifier)
}

@Composable
internal expect fun platformWebPane(url: String, modifier: Modifier)
