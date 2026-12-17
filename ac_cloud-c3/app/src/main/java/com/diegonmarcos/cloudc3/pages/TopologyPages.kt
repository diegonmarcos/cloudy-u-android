package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * TOPOLOGY (#2171) - every topology or map view of Cloud C3 gathered as subs, ONE ROW PER CATEGORY (build.json ui.sections[topology] nav_mode +
 * groups, drawn by the shared NavBarTopSecondRows by [PagedFragment]): Network | Routing | Infra | Apps by Proj | Apps by Host | Services. Each
 * row starts with All ([TopologyOverviewFragment]) then one page per map. A map page renders the EXISTING component through [TopologyPages];
 * nothing is redrawn here, and every map stays where it was (Network > VPN > Topo, the Routing pages, Stores, Projects).
 */
class TopologyFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.topologyPages
    override fun section(): NavSection? = Declarations.nav.section("topology")
    override fun pageFragment(pageId: String): Fragment? = TopologyPages.fragment(pageId)
}

/** Which component each Topology page draws (the table test/test-c3-topology-2171.sh reads: every map component of the app must be named here or in the guard's hosted list). */
object TopologyPages {
    fun fragment(id: String): Fragment? {
        if (id.endsWith("_all")) return TopologyOverviewFragment.newInstance(id)
        val decl = Declarations.containerProjects
        return when (id) {
            // Network > VPN > Topo
            "topo_net_hub" -> networkTopoLeaf("hub")
            "topo_net_wgmesh" -> networkTopoLeaf("wgmesh")
            "topo_net_routes" -> networkTopoLeaf("network")
            "topo_net_security" -> networkTopoLeaf("security")
            // Network > Routing: the topology section of each page
            "topo_rt_public" -> RoutingFragment.topology(RoutingModel.Kind.PUBLIC)
            "topo_rt_private" -> RoutingFragment.topology(RoutingModel.Kind.PRIVATE)
            "topo_rt_dns" -> RoutingFragment.topology(RoutingModel.Kind.DNS)
            "topo_rt_caddy" -> RoutingFragment.topology(RoutingModel.Kind.CADDY)
            // the fleet topology views (ui.topology) and the CI/CD flow map
            "topo_infra_service" -> TopologyViewFragment.newInstance(TopologyModel.SERVICE)
            "topo_infra_infrastructure" -> TopologyViewFragment.newInstance(TopologyModel.INFRASTRUCTURE)
            "topo_infra_orchestration" -> TopologyViewFragment.newInstance(TopologyModel.ORCHESTRATION)
            "topo_infra_release" -> ReleaseTopologyFragment.newInstance()
            "topo_infra_flow" -> OpsMapFragment.newInstance("flow")
            // the container graphs: every container, a category, a host
            "topo_proj_containers" -> C3StackFragment.newInstance(C3StackFragment.STACK_TOPOLOGY, Declarations.appsAllId)
            // the Cloudy service graphs and the mail maps
            "topo_svc_mail_in" -> MailStackFragment.newInstance("inbound")
            "topo_svc_mail_out" -> MailStackFragment.newInstance("outbound")
            "topo_svc_mail_map" -> OpsMapFragment.newInstance("mail")
            else -> when {
                id.startsWith("topo_proj_") -> Declarations.appsCategoryLabels["cat-" + id.removePrefix("topo_proj_")]
                    ?.let { C3StackFragment.newInstance(C3StackFragment.STACK_TOPOLOGY, ContainerProjects.CAT + it) }
                id.startsWith("topo_host_") -> C3StackFragment.newInstance(C3StackFragment.STACK_TOPOLOGY, decl.vm.prefix + id.removePrefix("topo_host_"))
                id.startsWith("topo_psvc_") -> projectsBody(id.removePrefix("topo_psvc_"))
                id.startsWith("topo_svc_") -> projectsBody("svc_" + id.removePrefix("topo_svc_") + "_containers_graphic")
                else -> null
            }
        }
    }

    /** The pages of the row that holds the overview page [allId] (the row's maps, All excluded). */
    fun rowOf(allId: String): List<NavPage> =
        Declarations.nav.section("topology")?.groups?.firstOrNull { g -> g.pages.any { it.id == allId } }?.pages.orEmpty().filterNot { it.id == allId }
}

/** The All page of a Topology row: the row's maps as tappable entries (label and what it is); a tap opens that map's page. */
class TopologyOverviewFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val p = LocalKitPalette.current
        val all = remember { arguments?.getString(ARG_ALL).orEmpty() }
        val maps = remember(all) { TopologyPages.rowOf(all) }
        val doc = remember(all) { Declarations.topologyDocs }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("c3:topology:overview:$all")) {
            maps.forEach { m ->
                Column(Modifier.fillMaxWidth().clickable { (parentFragment as? PagedFragment)?.openPage(m.id) }.padding(horizontal = KitStoreRow.padH, vertical = 8.dp).testTag("c3:topology:map:${m.id}")) {
                    Text(m.label, color = p.accent, fontSize = KitStoreRow.title)
                    doc[m.id]?.let { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption) }
                }
            }
        }
    }

    companion object {
        private const val ARG_ALL = "topology_all"
        fun newInstance(allId: String) = TopologyOverviewFragment().apply { arguments = Bundle().apply { putString(ARG_ALL, allId) } }
    }
}
