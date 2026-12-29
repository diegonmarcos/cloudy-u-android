package com.diegonmarcos.superapp.bottomnav

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.browser.window

/**
 * #2216 the browser side of the Profile twin: the credential Profile is what Cloud Account shares with the INSTALLED app over its provider on the
 * phone, and a browser page holds no such credential. The page shows the Profile in the state the APK shows when Cloud Account cannot be read
 * (Not connected, with the reason), with the same Cloud Account action and test tags; #2326 a page of the app, the dialog form keeping Close.
 */
@Composable
internal actual fun platformAppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) { NotConnected(onClose, onOpenAccount) }
}

@Composable
internal actual fun platformAppProfilePage(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    NotConnected(null, onOpenAccount)
}

/** Cloud Account is an installed app: a page cannot open it. */
internal actual fun platformOpenAccount(ctx: NavContext): Boolean = false

@Composable
internal actual fun platformAccountMissing(): String = "Cloud Account is not installed"

internal actual fun platformNavToast(ctx: NavContext, text: String) { window.alert(text) }

/** A browser page has no launcher icon. */
@Composable
public actual fun ProfileAppIcon(modifier: Modifier) {}

@Composable
private fun NotConnected(onClose: (() -> Unit)?, onOpenAccount: () -> Unit) {
    Surface(Modifier.fillMaxSize().testTag(AppProfileTags.ROOT), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Profile", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Not connected: Cloud Account shares credentials with the app installed on the phone; a browser page holds none.",
                Modifier.testTag(AppProfileTags.STATE), color = MaterialTheme.colorScheme.error,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onOpenAccount, Modifier.testTag(AppProfileTags.OPEN_ACCOUNT)) { Text("Cloud Account") }
                if (onClose != null) OutlinedButton(onClose, Modifier.testTag(AppProfileTags.CLOSE)) { Text("Close") }
            }
        }
    }
}
