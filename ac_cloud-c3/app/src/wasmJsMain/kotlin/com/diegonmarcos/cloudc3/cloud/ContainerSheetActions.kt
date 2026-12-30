package com.diegonmarcos.cloudc3.cloud

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.LocalAppPlatform

/** #2358 the browser Actions tab: open and copy work; what needs the fleet bearer the phone holds is declared as needing the device. */
@Composable
actual fun platformContainerActions(
    name: String, vm: String, service: String,
    pub: Services.PublicService?, priv: Services.PrivateService?, openUrl: String,
    onOpenUrl: (String) -> Unit, onDismiss: () -> Unit,
) {
    val platform = LocalAppPlatform.current
    var copied by remember { mutableStateOf("") }
    ContainerSheet.Block("Container") {
        ContainerSheet.Note("Needs the device: Start, Stop, Restart, Update and Logs of $name use the fleet credential held on the phone.")
    }
    ContainerSheet.Block("App") {
        val url = pub?.publicUrl?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("http")) it else "https://$it" } ?: openUrl
        if (url.isNotBlank()) {
            ContainerSheet.ActionRow("Open", url.removePrefix("https://")) {
                onOpenUrl(url)
                onDismiss()
            }
        }
        (pub?.privateDns ?: priv?.privateDns)?.takeIf { it.isNotBlank() }?.let { dns ->
            ContainerSheet.ActionRow("Copy private DNS", dns) {
                platform.actions.copy(name, dns)
                copied = "Copied $dns"
            }
        }
        if (vm.isNotBlank()) ContainerSheet.Note("Needs the device: Start service and Stop service of $service.")
    }
    if (copied.isNotBlank()) ContainerSheet.Note(copied)
}
