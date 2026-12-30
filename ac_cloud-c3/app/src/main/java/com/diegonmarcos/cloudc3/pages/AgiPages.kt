package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.fleetdata.MlCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An AGI page on the phone: the sources are the baked declarations. */
class AgiPageFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val id = remember { arguments?.getString(ARG_ID).orEmpty() }
        val page = remember(id) { ProjectsNav.attrs(id) ?: JsonObject(emptyMap()) }
        val ctx = LocalContext.current
        val baked = remember {
            AgiSources(ContainersSource.current().entries, Declarations.apiProviders.providers, Declarations.fleetEndpoints.services, Declarations.c3Mcp.servers, agiData())
        }
        val catalog by produceState<MlCatalog?>(null) {
            value = withContext(Dispatchers.IO) { runCatching { FleetData.get(ctx, MlCatalog.DATASET) { MlCatalog.parse(it) } }.getOrNull() }
        }
        // AGI > Context: a served dataset (data/fleet/agi-context.json), never baked, so it changes without an APK
        val context by remember { if (agiKind(page) in AgiCatalog.PAGES) FleetData.observe(ctx, AgiCatalog.DATASET) { AgiCatalog.parse(it) } else emptyFlow() }
            .collectAsState(null)
        // the live counts of Context > Agents: the same read Stores > Agents draws
        val agents = agiKind(page) == "agi_ctx_agents"
        LaunchedEffect(agents) {
            if (!agents) return@LaunchedEffect
            StoresStore.prime(ctx.applicationContext, listOf(StoresAgents.SOURCE))
            StoresStore.refresh(ctx.applicationContext, listOf(StoresAgents.SOURCE), force = false)
        }
        val body = if (agents) StoresStore.reads[StoresAgents.SOURCE]?.body else null
        val sources = baked.copy(catalog = catalog?.let { it.toAgi() }, context = context, sessions = body?.let { StoresAgents.parse(it) })
        AgiScreen(id, page, sources) { (activity as? C3StackFragment.TargetListener)?.onTargetClicked(it) }
    }

    companion object {
        private const val ARG_ID = "agi_page"
        fun newInstance(id: String) = AgiPageFragment().apply { arguments = Bundle().apply { putString(ARG_ID, id) } }
    }
}

/** AGI - four declared rows (Models | Apps | Context | Agents) drawn by libs:ui-nav-bars, the way Network and Stores draw theirs. */
class AgiFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.nav.section("agi")?.pages.orEmpty()
    override fun section() = Declarations.nav.section("agi")
    override fun pageFragment(pageId: String): androidx.fragment.app.Fragment? = when (pageId) {
        "agi_ml_router", "agi_claude", "agi_gemini", "agi_lite", "agi_tiny", "agi_app_router", "agi_plugins", "agi_ctx_agents", "agi_skills", "agi_rules", "agi_mcps", "agi_hooks" -> AgiPageFragment.newInstance(pageId)
        // #2328 the Agents row: the board Stores > Agents draws, on the same data
        "agi_memory" -> StoresBoardFragment.newInstance("memory")   // #2219
        "agi_agents_active" -> StoresBoardFragment.newInstance("agents_active")
        "agi_agents_idle" -> StoresBoardFragment.newInstance("agents_idle")
        "agi_agents_history" -> StoresBoardFragment.newInstance("agents_history")
        "agi_self_healing" -> SelfHealingFragment.newInstance()
        else -> agentFragment(pageId)   // #2495 System | Morpheus (Workflows, Health, Fleet, Boards) | Watchdog | WatchTower
    }
}
