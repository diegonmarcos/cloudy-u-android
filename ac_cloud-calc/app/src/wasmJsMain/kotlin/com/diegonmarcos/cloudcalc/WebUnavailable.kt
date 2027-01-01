package com.diegonmarcos.cloudcalc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudcalc.ui.probed
import com.diegonmarcos.fleet.platform.DeviceFeature
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.UnavailableTags
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** Why a page of this kind cannot exist in a browser: what it acts on is the phone's. */
private fun reason(kind: String): String = when (kind) {
    "bluetooth" -> DeviceFeature.BLUETOOTH.reason
    "nfc" -> DeviceFeature.NFC.reason
    "wifi" -> "Scanning and joining Wi-Fi networks is the phone's radio; a browser page cannot reach it"
    "tools_sensors" -> "These pages read the phone's sensor hardware, Bluetooth and USB; a browser page cannot"
    "fleet_perms" -> "These are the Android permissions of the installed app; a browser asks for its own, per use"
    "fleet_notifications" -> "These are the Android notification channels of the installed app"
    "fleet_logcat" -> "Logcat is the phone's system log; a browser page cannot read it"
    "fleet_xray" -> "X-Ray App reads the installed APK; a browser page has none"
    "fleet_remote" -> "Remote control reaches the installed app on the phone"
    else -> error("no browser reason for the kind $kind")
}

/** The fleet's one "this needs the phone" drawing, for a page with nothing a browser can do. */
@Composable
fun WebUnavailable(mode: Declarations.Mode) = Unavailable(mode.label, reason(mode.kind))

@Composable
private fun Unavailable(label: String, why: String) {
    // the kit's drawing reads a kit palette, which this app's theme does not provide: hand it the theme's own colours
    val c = MaterialTheme.colorScheme
    val palette = KitPalette(c.surface, c.surfaceVariant, c.onSurface, c.onSurfaceVariant, c.primary, c.outline, c.onPrimary)
    CompositionLocalProvider(LocalKitPalette provides palette) {
        Box(Modifier.fillMaxSize().probed(UnavailableTags.PANE)) { KitUnavailable(label, why) }
    }
}
