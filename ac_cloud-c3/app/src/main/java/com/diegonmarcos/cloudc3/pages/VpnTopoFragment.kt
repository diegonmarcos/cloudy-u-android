package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/** VPN > Topo > Hub: the hub, the VMs and the devices drawn over the two meshes, coloured by the last hub read (Health reads it). */
class VpnTopoFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val decl = androidx.compose.runtime.remember { VpnFramework.parse(Declarations.vpnFramework) }
        val st = VpnLiveState.shared
        val peers = VpnFramework.peers(decl, Declarations.meshJson, st.readings())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("vpn_topo_hub")) {
            RHead("VPN topology: devices, the meshes, the hub, the VMs (${peers.size} peers over ${decl.meshes.size} meshes)")
            RCap(if (st.wg == null) "colours: the hub is not read (${st.wgWhy}); open Health to read it" else "colours: the last hub read, ${VpnFramework.age(st.wgAtMs, st.nowMs)}")
            TopoDiagram(RoutingTopo.vpnTopology(decl, peers), "vpn_topo_diagram")
        }
    }

    companion object {
        fun newInstance() = VpnTopoFragment().apply { arguments = Bundle() }
    }
}
