package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.launch

// ── the tab fragment ────────────────────────────────────────────────────────

/** One Infra page as a tab fragment: the baked slice, refreshed live from c3-infra-api when the page opens. */
class InfraSectionFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val section = remember { arguments?.getString(ARG_SECTION).orEmpty() }
        val ctx = LocalContext.current
        val live = remember { FleetLiveState() }
        val slice = remember { Declarations.fleet }
        val identities = remember { PrivateIdentitiesState() }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val source = remember { Declarations.privateSources[PRIVATE_IDENTITIES] }
        if (section == InfraSections.DOMAINS_PUBLIC) LaunchedEffect(section) { identities.refreshFromPrivate(ctx.applicationContext, source) }
        LaunchedEffect(section) {
            try {
                live.refresh(slice, ApiFleetLive(ctx.applicationContext))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                live.notes = live.notes + ("dns" to "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            }
        }
        var down by remember { mutableStateOf<com.diegonmarcos.cloudc3.cloud.FleetDown.Report?>(null) }
        if (section == InfraSections.PROJECTS) LaunchedEffect(section) {
            val bearer = com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx)
            down = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.diegonmarcos.cloudc3.cloud.FleetDownLoad.load(bearer) }
        }
        InfraSectionScreen(section, slice, live, identities = identities, down = down, measured = remember { com.diegonmarcos.cloudc3.cloud.FleetDownLoad.declared().map { it.name }.toSet() },
            onOpen = { t -> (activity as? com.diegonmarcos.cloudc3.cloud.C3StackFragment.TargetListener)?.onTargetClicked(t) }, onToken = { t ->
            PrivateDataLoad.saveToken(ctx, t)
            scope.launch { identities.refreshFromPrivate(ctx.applicationContext, source) }
        })
    }

    companion object {
        /** The key of the owner's email identities in build.json ui.private_sources. */
        private const val PRIVATE_IDENTITIES = "identities"
        private const val ARG_SECTION = "infra_section"
        fun newInstance(section: String) = InfraSectionFragment().apply {
            arguments = Bundle().apply { putString(ARG_SECTION, section) }
        }
    }
}
