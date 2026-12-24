package com.diegonmarcos.superapp.devcontrol

import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.fleetconfigs.FleetRemotePage
import com.diegonmarcos.superapp.ui.LauncherPalette
import com.diegonmarcos.superapp.uikit.KitComposeFragment

/** #2301 Configs > Remote Control (page:config/remote-control): libs:ui-nav-bars' [FleetRemotePage]; this hub keeps its own Configs. */
class RemoteControlFragment : KitComposeFragment() {

    override fun palette() = LauncherPalette.kit(requireContext())

    @Composable
    override fun Content() { FleetRemotePage(dark = true) }

    companion object {
        fun newInstance() = RemoteControlFragment()
    }
}
