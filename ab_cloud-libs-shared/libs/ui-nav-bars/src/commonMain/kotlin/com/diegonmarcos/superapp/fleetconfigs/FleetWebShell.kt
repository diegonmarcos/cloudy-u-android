package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.navContext

public object FleetWebShellTags {
    public const val SCREEN: String = "fleetwebshell_screen"
    public const val BACK: String = "fleetwebshell_configs_back"
    public const val NATIVE: String = "fleetwebshell_native"
}

/**
 * #2484 the app running as its own published web build: a full screen over the native one while Settings > Source keeps a web kind.
 * "Use Bin-Apk" forgets the choice; Back shows the native screens for this run only.
 */
@Composable
public fun FleetWebShell(dark: Boolean) {
    val choice = FleetWebChoice.of(fleetPref(FleetPrefKeys.BUILD)) ?: return
    if (!platformWebShellAvailable()) return
    var dismissed by rememberSaveable(choice.store()) { mutableStateOf(false) }
    if (dismissed) return
    val ctx = navContext()
    FleetFullScreen(choice.kind.label, FleetWebShellTags.SCREEN, FleetWebShellTags.BACK, dark, onDismiss = { dismissed = true }) { c ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Published " + choice.stamp, Modifier.weight(1f), color = c.inkDim, fontSize = 11.sp)
            ActionButton("Use Bin-Apk", c, FleetWebShellTags.NATIVE) { FleetPrefs.set(ctx, FleetPrefKeys.BUILD, null) }
        }
        Box(Modifier.fillMaxSize()) { platformWebShell(choice) }
    }
}
