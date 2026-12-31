package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.cloud.C3Bearer
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/** The phone's host of [AnalyticsPage]: the fleet bearer this device holds. */
class AnalyticsFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val bearer = remember { C3Bearer.token(ctx) }
        AnalyticsPage(arguments?.getString(ARG_SOURCE).orEmpty(), bearer)
    }

    companion object {
        private const val ARG_SOURCE = "analytics_source"
        /** [source] = the source option to open on (blank = the declared default); the #2047 deep links open their source. */
        fun newInstance(source: String = "") = AnalyticsFragment().apply { arguments = Bundle().apply { putString(ARG_SOURCE, source) } }
    }
}
