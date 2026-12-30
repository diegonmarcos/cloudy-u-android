package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudwebserver.A11yBridge
import com.diegonmarcos.cloudwebserver.C3AccessibilityService
import com.diegonmarcos.superapp.perms.Perms
import com.diegonmarcos.superapp.perms.PermsSettings

/** #2277 Configs > Server > Agent access: the accessibility service's real state, the app's own switch and the way to Android's page. */
@Composable
fun PhoneAgentAccessCard() {
    val ctx = LocalContext.current
    val (tick, bump) = rememberTick()
    // read again when the window gets the focus back (from Android's Accessibility page)
    val focused = LocalWindowInfo.current.isWindowFocused
    val enabled = remember(tick, focused) { C3AccessibilityService.instance != null }
    var allowed by remember(tick, focused) { mutableStateOf(A11yBridge.allowed(ctx)) }
    val last = remember(tick, focused) { A11yBridge.lastCapture(ctx) }
    Card("Agent access (accessibility)", "c3_cfg_agent_access", trailing = {
        Switch(allowed, { allowed = it; A11yBridge.setAllowed(ctx, it) }, Modifier.testTag("c3_agent_access_switch"))
    }) {
        Kv("Service", if (enabled) "ENABLED in Android" else "DISABLED (not enabled in Android, or not running)", up = enabled)
        Kv("Agent access", if (!allowed) "OFF in this app: capture and input are refused" else if (enabled) "ON: mesh agents can capture and control the screen" else "waits for the service")
        Kv("Last capture", if (last == 0L) "never" else java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(last)))
        Kv("Enable at", "Android Settings > Accessibility > Installed apps > Cloud C3 Webserver")
        Acts {
            Act("Accessibility settings", "c3_agent_access_settings") {
                val row = Perms.catalogue(ctx).byId("accessibility")
                if (row == null || !PermsSettings.open(ctx, row)) toast(ctx, "Open Android Settings > Accessibility")
            }
            Act("Refresh", "c3_agent_access_refresh") { bump() }
        }
    }
}
