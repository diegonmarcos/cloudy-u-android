package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Test tags of the #2270 AGI pages. */
object AgiTags {
    fun page(id: String) = "agi_page_$id"
    fun row(key: String) = "agi_row_$key"
    fun link(target: String) = "agi_link_$target"
    const val NO_DATA = "agi_no_data"
}

/** What an AGI page draws, gathered from the declarations; nothing is typed here. */
data class AgiSources(
    val containers: List<ContainersModel.Entry>, val providers: List<ApiProviders.Provider>, val endpoints: List<FleetEndpoints.Service>,
    val mcp: List<C3Mcp.Server>, val data: JsonObject?, val catalog: JsonObject? = null, val sessions: List<StoresAgents.Session>? = null,
)

private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.objs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
private fun JsonObject.strs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

@Composable
private fun AgiCard(key: String, title: String, lines: List<String>) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).background(p.surface, shape)
        .border(1.dp, p.hairline, shape).padding(KitStoreRow.gap).testTag(AgiTags.row(key))) {
        Text(title, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold)
        lines.filter { it.isNotBlank() }.forEach { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption) }
    }
}


private fun LazyListScope.missing(what: String) = item { HrNote("No data: $what", AgiTags.NO_DATA) }

/** One AGI page: the declared [page] (kind, containers, providers, endpoints, tier, links) over [sources]. */
@Composable
fun AgiScreen(id: String, page: JsonObject, sources: AgiSources, onOpen: (String) -> Unit) {
    if (page.str("kind") in AgiCatalog.PAGES) {
        val nowS = remember(sources.sessions) { com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() / 1000 }
        AgiContextScreen(id, page, sources.catalog, sources.mcp, sources.sessions, nowS, onOpen)
        return
    }
    val p = LocalKitPalette.current
    val data = sources.data
    LazyColumn(Modifier.fillMaxSize().testTag(AgiTags.page(id))) {
        item { HrTitle(page.str("label")) }
        when (page.str("kind")) {
            "agi_model" -> {
                page.strs("endpoints").forEach { eid ->
                    val e = sources.endpoints.firstOrNull { it.id == eid }
                    if (e == null) missing("endpoint $eid is not declared")
                    else item { AgiCard("endpoint_$eid", "Endpoint $eid", listOf("mesh ${e.meshUrl.orEmpty()}", e.publicUrl?.let { "public $it" }.orEmpty(), "policy ${e.policy}", "health ${e.health}")) }
                }
                page.strs("containers").forEach { n ->
                    val e = sources.containers.firstOrNull { it.name == n }
                    if (e == null) missing("container $n is not declared")
                    else item { AgiCard("container_$n", "Container $n", e.fields().filter { it.second.isNotBlank() }.map { "${it.first}: ${it.second}" }) }
                }
                page.strs("providers").forEach { pid ->
                    val pr = sources.providers.firstOrNull { it.id == pid }
                    if (pr == null) missing("no $pid provider is declared in the fleet")
                    else item { AgiCard("provider_$pid", "Provider ${pr.label}", listOf(pr.category, pr.auth)) }
                }
                val tier = page.str("tier")
                if (tier.isNotBlank()) {
                    val models = data?.objs("models").orEmpty().filter { it.str("tier") == tier }
                    item { HrTitle("Experts of the $tier tier", "declared by the AI gateway") }
                    if (models.isEmpty()) missing("no $tier expert is declared")
                    models.forEach { m -> item { AgiCard("model_${m.str("id")}", m.str("label"), listOf(m.str("id"), "task ${m.str("task")} \u00B7 runtime ${m.str("runtime")}", "${m.str("bytes")} bytes")) } }
                }
            }
        }
        page.objs("links").forEach { l ->
            item {
                Text("${l.str("label")}  \u203A", color = p.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().clickable { onOpen(l.str("target")) }.padding(KitStoreRow.padH).testTag(AgiTags.link(l.str("target"))))
            }
        }
    }
}

/** An AGI page on the phone: the sources are the baked declarations. */
class AgiPageFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val id = remember { arguments?.getString(ARG_ID).orEmpty() }
        val page = remember(id) { ProjectsNav.attrs(id) ?: JsonObject(emptyMap()) }
        val ctx = LocalContext.current.applicationContext
        // the catalog is a served dataset (data/fleet/agi-context.json), never baked: it changes without an APK
        val catalog by remember { if (page.str("kind") in AgiCatalog.PAGES) FleetData.observe(ctx, AgiCatalog.DATASET) { AgiCatalog.parse(it) } else emptyFlow() }
            .collectAsState(null)
        // the live counts of Context > Agents: the same read Stores > Agents draws
        val agents = page.str("kind") == "agi_ctx_agents"
        LaunchedEffect(agents) {
            if (!agents) return@LaunchedEffect
            StoresStore.prime(ctx, listOf(StoresAgents.SOURCE))
            StoresStore.refresh(ctx, listOf(StoresAgents.SOURCE), force = false)
        }
        val body = if (agents) StoresStore.reads[StoresAgents.SOURCE]?.body else null
        val sources = remember(catalog, body) {
            AgiSources(ContainersSource.current().entries, Declarations.apiProviders.providers, Declarations.fleetEndpoints.services, Declarations.c3Mcp.servers, agiData(),
                catalog, body?.let { StoresAgents.parse(it) })
        }
        AgiScreen(id, page, sources) { (activity as? C3StackFragment.TargetListener)?.onTargetClicked(it) }
    }

    companion object {
        private const val ARG_ID = "agi_page"
        fun newInstance(id: String) = AgiPageFragment().apply { arguments = Bundle().apply { putString(ARG_ID, id) } }
    }
}

/** The generated `agi_data` of the agi section. */
internal fun agiData(): JsonObject? = (Declarations.uiSectionsJson as? JsonArray)?.mapNotNull { it as? JsonObject }
    ?.firstOrNull { it.str("id") == "agi" }?.get("agi_data") as? JsonObject

/** AGI - four declared rows (Models | Apps | Context | Agents) drawn by libs:ui-nav-bars, the way Network and Stores draw theirs. */
class AgiFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.nav.section("agi")?.pages.orEmpty()
    override fun section() = Declarations.nav.section("agi")
    override fun pageFragment(pageId: String): androidx.fragment.app.Fragment? = when (pageId) {
        "agi_ml_router", "agi_claude", "agi_gemini", "agi_lite", "agi_tiny", "agi_app_router", "agi_plugins", "agi_ctx_agents", "agi_skills", "agi_rules", "agi_mcps", "agi_hooks" -> AgiPageFragment.newInstance(pageId)
        // #2328 the Agents row: the board Stores > Agents draws, on the same data
        "agi_agents_active" -> StoresBoardFragment.newInstance("agents_active")
        "agi_agents_idle" -> StoresBoardFragment.newInstance("agents_idle")
        "agi_agents_history" -> StoresBoardFragment.newInstance("agents_history")
        "agi_self_healing" -> SelfHealingFragment.newInstance()
        else -> null
    }
}
