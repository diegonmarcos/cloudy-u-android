package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/** #1955 A The map page body (the fragment's, lifted so the Network viewer's Table mode is the same composable with the same inputs). */
@Composable
fun OpsMapBody(id: String, focusRow: String? = null) {
    val ctx = LocalContext.current.applicationContext
    OpsMapPage(id, remember { ApiFleetLive(ctx) }, focusRow)
}

/** The Ops maps as a page: the map id names a map of data/ops_maps.json; the live catalog is the API copy when it answered. */
class OpsMapFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val id = remember { arguments?.getString(ARG_MAP).orEmpty() }
        OpsMapBody(id)
    }

    companion object {
        private const val ARG_MAP = "ops_map"
        fun newInstance(id: String) = OpsMapFragment().apply { arguments = Bundle().apply { putString(ARG_MAP, id) } }
    }
}

/** The logs catcher as a page ([OpsLogsPage]). */
class OpsLogsFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current.applicationContext
        OpsLogsPage(remember { ApiFleetLive(ctx) })
    }
}
