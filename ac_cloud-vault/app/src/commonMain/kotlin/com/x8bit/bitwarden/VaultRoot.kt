package com.x8bit.bitwarden

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bitwarden.ui.platform.base.util.standardHorizontalMargin
import com.bitwarden.ui.platform.resource.BitwardenString
import com.bitwarden.ui.platform.theme.BitwardenTheme
import com.bitwarden.ui.util.asText
import com.diegonmarcos.fleet.platform.fleetPage
import com.x8bit.bitwarden.ui.platform.feature.settings.Settings
import com.x8bit.bitwarden.ui.platform.feature.settings.SettingsContent

/** Rows of the signed-in settings screen; [Settings.PLAN] needs a premium state only the phone has. */
private val WEB_ROWS = Settings.entries.filter { it != Settings.PLAN }

/**
 * The web build's root (build.json::web.entry). The browser holds no account and no vault key, so
 * every destination behind a row is a declared "needs the phone" state, never a stand-in.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun VaultRoot(platform: Any, page: String) {
    var opened by remember { mutableStateOf<Settings?>(null) }
    BitwardenTheme {
        Box(modifier = Modifier.fillMaxSize().fleetPage("settings")) {
            val row = opened
            if (row == null) {
                SettingsContent(
                    title = BitwardenString.settings.asText()(),
                    navigationIcon = null,
                    rows = WEB_ROWS,
                    notificationCounts = emptyMap(),
                    onRowClick = { opened = it },
                    footer = {
                        Text(
                            text = "Configs (General, About): on the APK only",
                            color = BitwardenTheme.colorScheme.text.secondary,
                            modifier = Modifier.standardHorizontalMargin().testTag("web_configs_apk_only"),
                        )
                    },
                )
            } else {
                NeedsDevice(label = row.text(), onBack = { opened = null })
            }
        }
    }
}

@Composable
private fun NeedsDevice(label: String, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(all = 24.dp)
            .testTag("web_needs_device"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = label, color = BitwardenTheme.colorScheme.text.primary)
        Text(
            text = "Needs the phone: your account, vault keys and device settings stay in the APK.",
            color = BitwardenTheme.colorScheme.text.secondary,
        )
        TextButton(onClick = onBack) { Text(text = "Back") }
    }
}
