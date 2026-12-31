@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class, kotlin.io.encoding.ExperimentalEncodingApi::class)

package com.diegonmarcos.superapp.vcard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.io.encoding.Base64

@JsFun("(url) => { window.open(url, '_blank', 'noopener') }")
private external fun jsOpen(url: String)

@JsFun("(text) => { navigator.clipboard.writeText(text) }")
private external fun jsCopy(text: String)

@JsFun("(name, mime, b64) => { const a = document.createElement('a'); a.href = 'data:' + mime + ';base64,' + b64; a.download = name; a.click() }")
private external fun jsSave(name: String, mime: String, b64: String)

@JsFun("(name, text) => { if (!navigator.share) return false; navigator.share({ title: name, text: text }).catch(() => {}); return true }")
private external fun jsShare(name: String, text: String): Boolean

@Composable
actual fun rememberVCardActions(): VCardActions = remember { WebVCardActions }

private object WebVCardActions : VCardActions {
    override fun open(url: String): String? { jsOpen(url); return null }
    override fun copy(label: String, text: String): String { jsCopy(text); return "Copied $label" }
    override fun save(name: String, mime: String, bytes: ByteArray): String { jsSave(name, mime, Base64.encode(bytes)); return "Downloaded $name" }
    override fun share(name: String, mime: String, text: String): String? =
        if (jsShare(name, text)) null else save(name, mime, text.encodeToByteArray())
}
