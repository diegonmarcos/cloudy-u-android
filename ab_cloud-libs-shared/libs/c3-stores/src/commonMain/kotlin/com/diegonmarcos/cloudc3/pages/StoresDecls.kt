package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * #2503 the declarations the Stores and Deploys pages read, parsed once from the provider's documents ([C3Data]). Cloud C3's Declarations hands
 * these very values out, so the app and the library never parse a document twice or differently.
 */
object StoresDecls {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun doc(d: C3Doc): String = C3Data.document(d)
    private fun element(text: String): JsonElement? = if (text.isBlank()) null else runCatching { json.parseToJsonElement(text) }.getOrNull()

    /** fleet_slice.json: the VMs and devices. */
    val fleet: FleetModel.Slice by lazy { FleetModel.parse(doc(C3Doc.FLEET_SLICE)) }

    /** data/routes.json: the declared routes. */
    val routes: List<RoutesTableModel.Row> by lazy { RoutesTableModel.parse(element(doc(C3Doc.ROUTES))) }

    /** data/api_providers.json: the fleet endpoints. */
    val fleetEndpoints: FleetEndpoints.Decl by lazy { FleetEndpoints.parse(doc(C3Doc.API_PROVIDERS)) }

    /** The CI action taxonomy of the orchestration declaration. */
    val ciTaxonomy: ActionTaxonomy.Taxonomy by lazy { ActionTaxonomy.parse(runCatching { (element(doc(C3Doc.ORCH_FLOW)) as? JsonObject)?.get("ci_taxonomy")?.toString() }.getOrNull()) }

    val orchFlow: OrchFlow.Decl by lazy { OrchFlow.parse(doc(C3Doc.ORCH_FLOW)) }

    /** data/container_projects.json: which project each container belongs to. */
    val containerProjects: ContainerProjects.Decl by lazy {
        ContainerProjects.parse(doc(C3Doc.CONTAINER_PROJECTS), doc(C3Doc.REPOS_DECLARED)).let { d ->
            d.copy(hostIds = ContainerHosts.derive(fleet, ContainersSource.bundled, d.vm.hostOrder).map { it.id })  // #1971 derived, not typed
        }
    }
}
