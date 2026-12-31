package com.diegonmarcos.superapp.vcard

import androidx.compose.runtime.Composable

/** What the card asks of the device; [rememberVCardActions] is each target's. Each answers the line to show, or null. */
interface VCardActions {
    fun open(url: String): String?
    fun copy(label: String, text: String): String?
    fun save(name: String, mime: String, bytes: ByteArray): String?
    fun share(name: String, mime: String, text: String): String?

    /** Full screen brightness while composed; called inside the full-screen code's window. */
    @Composable
    fun FullBrightness() {}
}

@Composable
expect fun rememberVCardActions(): VCardActions
