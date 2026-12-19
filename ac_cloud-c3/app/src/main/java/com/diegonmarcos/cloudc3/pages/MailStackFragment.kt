package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/** Loads GET /mail/stack once and shows the Tables page or one topology of data/mail_stack.json. */
class MailStackFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val view = remember { arguments?.getString(ARG_VIEW).orEmpty() }
        val decl = remember { Declarations.mailStack }
        val ctx = LocalContext.current
        var answer by remember { mutableStateOf<MailStack.Answer?>(null) }
        var banner by remember { mutableStateOf("loading the live mail stack...") }
        LaunchedEffect(Unit) {
            when (val r = ApiFleetLive(ctx.applicationContext).get(decl.apiPath)) {
                is FleetLive.Result.Body -> {
                    answer = MailStack.parseAnswer(r.text)
                    banner = if (answer == null) "unreadable answer from ${decl.apiPath}" else answer!!.let { a ->
                        listOfNotNull("generated ${a.generatedAt}".takeIf { a.generatedAt.isNotBlank() }, a.reportError.takeIf { it.isNotBlank() }, a.liveError.takeIf { it.isNotBlank() }).joinToString("; ")
                    }
                }
                is FleetLive.Result.Failed -> banner = "not served: ${decl.apiPath} unavailable (${r.why}); the API may not be deployed yet"
            }
        }
        val topo = decl.topology(view)
        if (topo != null) MailTopologyScreen(topo, decl, answer, banner)
        else {
            val version = ContainersSource.version
            val maps = remember(version) {
                OpsMaps.Sources(Declarations.opsMaps, Declarations.meshJson, TopologyModel.parseInfra(Declarations.infraSlice),
                    Declarations.infraSlice, ContainersSource.current(), Declarations.fleet.domains)
            }
            MailTablesScreen(decl, answer, banner, Declarations.infraSlice, Declarations.fleet.domains, maps)
        }
    }

    companion object {
        private const val ARG_VIEW = "mail_view"
        fun newInstance(view: String): Fragment = MailStackFragment().apply { arguments = Bundle().apply { putString(ARG_VIEW, view) } }
    }
}
