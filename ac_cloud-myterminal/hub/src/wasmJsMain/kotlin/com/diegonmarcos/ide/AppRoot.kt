package com.diegonmarcos.ide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetString

private const val NEEDS_PHONE = "Needs the phone"

/**
 * The web page's root (build.json::web): the two build.json::ui pages. The terminal itself is a shell on the phone (the terminal app's
 * session service, or SSH to 127.0.0.1), so it says so; Configs is the APK's own [ConfigsScreen], keeping the terminal choice and the
 * connection override in the browser and saying which cards act on the phone.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        Ui.Theme {
            var page by remember { mutableStateOf(start ?: "terminal") }
            if (page == "configs") {
                WebConfigs(platform)
            } else {
                Box(Modifier.fillMaxSize()) {
                    KitUnavailable(
                        "Terminal",
                        "The terminal needs the phone: it opens the shell of Cloud Terminal through that app's session service, " +
                            "or SSH to 127.0.0.1 on the phone. A browser has neither.",
                        Modifier.align(Alignment.Center),
                    )
                    Text(
                        "⚙", fontSize = 22.sp, color = fleetColor("ide_lavender"),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp)
                            .background(Color(0x99000000))
                            .clickable { page = "configs" }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WebConfigs(platform: AppPlatform) {
    val prefs = remember { platform.kv("ide_prefs") }
    val targets = remember { terminalBackends(platform.docs.require("terminal-targets")) }
    var backend by remember {
        mutableStateOf(prefs.getString("terminal_backend") ?: platform.docs.require("terminal-backend-default"))
    }
    var editing by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(0) }
    val declared = targets.find { it.key == backend } ?: targets.first()
    val effective = remember(declared, saved) {
        declared.copy(
            host = prefs.getString("terminal_${declared.key}_host") ?: declared.host,
            port = prefs.getInt("terminal_${declared.key}_port", declared.port),
            user = prefs.getString("terminal_${declared.key}_user") ?: declared.user,
        )
    }
    val phone = { what: String -> "$NEEDS_PHONE: $what" }
    ConfigsScreen(
        ConfigsState(
            autoUpdate = "off",
            autoUpdateHours = 0,
            autoUpdateTag = "latest",
            updateRef = phone("it installs the APK"),
            statusSub = phone("the terminal is probed on the device"),
            statusColor = null,
            showSetupSteps = true,
            targets = targets,
            backend = declared,
            effective = effective,
            wakeWanted = false,
            wakeSub = phone("the wake lock is Android's"),
            engineTokenSub = phone("the token is filed in Termux"),
            engineUpdateSub = phone("Termux runs the engine"),
            sshKeySub = phone("the key is generated and kept on the device"),
            generalLabel = "General",
            generalSub = phone("permissions, battery and storage"),
            aboutLabel = "About",
            aboutSub = fleetString("app_name"),
            diagnosticsSub = phone("runtime facts and logs of the APK"),
        ),
        ConfigsActions(
            checkUpdates = {}, selectBackend = { prefs.putString("terminal_backend", it); backend = it },
            editConnection = { editing = true }, toggleWakeLock = {}, engineToken = {}, engineUpdate = {}, copySshKey = {},
            general = {}, about = {}, diagnostics = {},
        ),
    )
    if (editing) {
        ConnDialog(
            effective,
            test = { _, done -> done(phone("a browser opens no SSH connection")) },
            save = { host, port, user ->
                prefs.putString("terminal_${declared.key}_host", host)
                prefs.putInt("terminal_${declared.key}_port", port)
                prefs.putString("terminal_${declared.key}_user", user)
                saved++
                editing = false
            },
            invalid = {},
            onClose = { editing = false },
        )
    }
}
