package com.diegonmarcos.superapp.wifi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * #2074 Network > Link, always-open block at the very bottom: a QR another phone scans to join the CURRENT network and the
 * password as text. The SSID-only QR needs nothing but the link snapshot; the password comes from [WifiShare.pskReader] (read
 * off the main thread). The password is shown at runtime only: it is never logged, stored here or put in a test.
 */
@Composable
internal fun WifiShareCard(l: LinkSnapshot) {
    WCard(Modifier.testTag("wifi:link:share")) {
        WTitle(t(R.string.wifi_share_title), "key")
        if (!l.connected) { WMuted(t(R.string.wifi_share_not_connected)); return@WCard }
        if (l.ssid.isEmpty()) { WMuted(t(R.string.wifi_share_no_ssid)); return@WCard }
        val reader = WifiShare.pskReader
        val psk by produceState<WifiShare.Psk?>(null, l.ssid, reader) {
            value = if (reader == null) WifiShare.Psk.none("no_host")
            else withContext(Dispatchers.IO) { runCatching { reader(l.ssid) }.getOrElse { WifiShare.Psk.none("the reader failed (${it.javaClass.simpleName})") } }
        }
        val p = psk
        val uri = WifiShare.uri(l.ssid, l.securityType, p?.value.orEmpty(), l.hiddenSsid)
        WifiQr(uri)
        WMuted(t(R.string.wifi_share_qr_note))
        val none = t(R.string.wifi_share_na, if (p?.reason == "no_host") t(R.string.wifi_share_no_host) else p?.reason.orEmpty())
        when {
            p == null -> WKv(t(R.string.wifi_share_pwd), t(R.string.wifi_share_reading))
            p.present -> { WKv(t(R.string.wifi_share_pwd), p.value); WMuted(t(R.string.wifi_share_source, p.source)) }
            else -> { WKv(t(R.string.wifi_share_pwd), none); if (p.fileAs.isNotEmpty()) WMuted(t(R.string.wifi_share_file, p.fileAs)) }
        }
    }
}

/** [text] as a QR drawn straight to the canvas, black on white so any scanner reads it (the SuperApp's Mesh QR approach). */
@Composable
private fun WifiQr(text: String) {
    val matrix = remember(text) {
        runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
        }.getOrNull()
    } ?: return
    Canvas(Modifier.padding(top = 4.dp).size(200.dp).background(Color.White).testTag("wifi:link:share:qr")) {
        val cell = size.width / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell, cell))
        }
    }
}
