package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/* #2270 #2490 the AGI pages, shared by the APK (AgiPageFragment) and the web build. */

/** One row of the fleet's ML catalogue as the pages print it (AgiMlAdapter.kt makes it from libs:fleet-data-client's model on each target). */
data class AgiMlRow(
    val id: String, val label: String, val kindLabel: String, val state: String, val task: String, val role: String, val runtime: String,
    val runsOn: String, val sizeBytes: Long?, val apps: List<String>, val description: String, val licence: String,
)

/** The catalogue's groups per tier, in its own order. */
data class AgiMl(val tiers: Map<String, List<Pair<String, List<AgiMlRow>>>>)

/** The `ml-catalog` dataset text as [AgiMl]; null when it is not that dataset. */
expect fun platformAgiMl(text: String): AgiMl?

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
    val mcp: List<C3Mcp.Server>, val data: JsonObject?,
    /** #2336 the fleet dataset ml-catalog, the SAME file Cloud SI's Specialists draw; null = not served yet. */
    val catalog: AgiMl? = null,
    /** #2333 the fleet dataset agi-context (AGI > Context); null = not served yet. */
    val context: JsonObject? = null, val sessions: List<StoresAgents.Session>? = null,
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

/** #2336 every catalogue row of [tier], read-only, in the groups Cloud SI shows: by category, build-time libs under their own. */
private fun LazyListScope.mlRows(catalog: AgiMl, tier: String) {
    val groups = catalog.tiers[tier].orEmpty()
    val count = groups.sumOf { it.second.size }
    item { HrTitle("ML catalogue, $tier tier", "$count models, the same list as Cloud SI > Models") }
    if (count == 0) missing("no $tier model is declared")
    groups.forEach { (group, members) ->
        item { HrTitle(group, "${members.size}") }
        members.forEach { r ->
            item {
                AgiCard("model_${r.id}", r.label, listOf(
                    "${r.id} \u00B7 ${r.kindLabel} \u00B7 ${r.state}",
                    "task ${r.task.ifEmpty { r.role }} \u00B7 runtime ${r.runtime} \u00B7 runs on ${r.runsOn}",
                    r.sizeBytes?.let { "$it bytes" }.orEmpty(),
                    r.apps.takeIf { it.isNotEmpty() }?.let { "apps: ${it.joinToString(", ")}" }.orEmpty(),
                    r.description.takeIf { it != r.task }.orEmpty(),
                    r.licence,
                ))
            }
        }
    }
}

/** One AGI page: the declared [page] (kind, containers, providers, endpoints, tier, links) over [sources]. */
@Composable
fun AgiScreen(id: String, page: JsonObject, sources: AgiSources, onOpen: (String) -> Unit) {
    if (page.str("kind") in AgiCatalog.PAGES) {
        val nowS = remember(sources.sessions) { com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() / 1000 }
        AgiContextScreen(id, page, sources.context, sources.mcp, sources.sessions, nowS, onOpen)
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
                    val catalog = sources.catalog
                    if (catalog != null) mlRows(catalog, tier) else {
                        // No catalogue yet: the experts baked into this build, said as such.
                        val models = data?.objs("models").orEmpty().filter { it.str("tier") == tier }
                        item { HrTitle("Experts of the $tier tier", "declared by the AI gateway") }
                        item { HrNote("The ML catalogue is not served yet: only the gateway experts are listed.", AgiTags.NO_DATA) }
                        if (models.isEmpty()) missing("no $tier expert is declared")
                        models.forEach { m -> item { AgiCard("model_${m.str("id")}", m.str("label"), listOf(m.str("id"), "task ${m.str("task")} \u00B7 runtime ${m.str("runtime")}", "${m.str("bytes")} bytes")) } }
                    }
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

/** The generated `agi_data` of the agi section. */
internal fun agiData(): JsonObject? = (Declarations.uiSectionsJson as? JsonArray)?.mapNotNull { it as? JsonObject }
    ?.firstOrNull { it.str("id") == "agi" }?.get("agi_data") as? JsonObject

/** The declared kind of an AGI page. */
internal fun agiKind(page: JsonObject): String = page.str("kind")
