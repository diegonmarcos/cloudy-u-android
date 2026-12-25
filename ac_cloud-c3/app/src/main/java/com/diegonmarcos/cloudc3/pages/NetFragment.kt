package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.launch

/** The declared pages of Network that read data/net_decl.json: `tls`, `dns_public`, `dns_private` and the five `sso_*` sections. */
class NetFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val page = remember { arguments?.getString(ARG_PAGE).orEmpty() }
        val ctx = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        NetDeclPage(page, ApiFleetLive(ctx)) { decl ->
            val pub = remember { RoutingReport.publicRows() }
            val priv = remember { RoutingReport.privateRows() }
            val ps = RoutingProbeStore.publicStore
            val vs = RoutingProbeStore.privateStore
            NetTlsScreen(decl, pub, priv, ps.results, vs.results, ps.running.value || vs.running.value, onRun = {
                scope.launch { ps.run(pub, SystemRoutingIo); vs.run(priv, SystemRoutingIo) }
            })
        }
    }

    companion object {
        private const val ARG_PAGE = "net_page"
        fun newInstance(page: String) = NetFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page) } }
    }
}
