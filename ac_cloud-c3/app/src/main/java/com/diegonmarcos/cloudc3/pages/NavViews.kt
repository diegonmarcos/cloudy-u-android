package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.os.Bundle
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.cloudc3.cloud.Services
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2012 What the pages of the Network and Services tabs and the in-page sections of the merged Ops Network pages show, as pure
 * functions of data/ops_maps.json `nav_views` (the JVM suite runs the exact code the phone runs). Nothing here names a service:
 * every list is the declaration's.
 */
object NavViews {

    /** One in-page section: [kind] `net` is a NetViewerFragment page id, `vpn` a VpnFragment view. */
    data class Tab(val id: String, val label: String, val kind: String, val icon: String)

    private fun spec(opsMaps: JsonObject, id: String): JsonObject? = (opsMaps["nav_views"] as? JsonObject)?.get(id) as? JsonObject
    private fun strings(o: JsonObject?, k: String): List<String> = (o?.get(k) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    /** The in-page sections declared for page [id] (empty = the page has none). */
    fun tabs(opsMaps: JsonObject, id: String): List<Tab> = (spec(opsMaps, id)?.get("tabs") as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        Tab(s("id"), s("label").ifBlank { s("id") }, s("kind"), s("icon").ifBlank { "ic_wg" })
    }

    /** The Infra page id a page shows (nav_views.<id>.infra_page), or blank. */
    fun infraPage(opsMaps: JsonObject, id: String): String = (spec(opsMaps, id)?.get("infra_page") as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** The `page:<section>/<page>` target of a link page, or blank. */
    fun link(opsMaps: JsonObject, id: String): String = (spec(opsMaps, id)?.get("link") as? JsonPrimitive)?.contentOrNull.orEmpty()

    /**
     * The container names page [id] shows: public services by auth tier ([pub] = name to auth), explicit names, a name prefix over
     * [all] (every container name), or `public_rest_of` = the public services no listed page claims. Empty = the page declares no rows.
     */
    fun names(opsMaps: JsonObject, id: String, pub: List<Pair<String, String>>, all: List<String>): Set<String> {
        val o = spec(opsMaps, id) ?: return emptySet()
        val out = linkedSetOf<String>()
        val auth = strings(o, "auth")
        if (auth.isNotEmpty()) pub.filter { it.second in auth }.forEach { out += it.first }
        out += strings(o, "names")
        strings(o, "name_prefix").forEach { p -> all.filter { it.startsWith(p) }.forEach { out += it } }
        val rest = strings(o, "public_rest_of")
        if (rest.isNotEmpty()) {
            val claimed = rest.flatMap { names(opsMaps, it, pub, all) }.toSet()
            pub.map { it.first }.filter { it !in claimed }.forEach { out += it }
        }
        return out
    }
}

/** The in-page sections of one merged page (Ops Network: Mesh WG WS CF1 and Security): a strip over real pages, each hosted as a child. */
class SubTabsFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val page = remember { arguments?.getString(ARG_PAGE).orEmpty() }
        val tabs = remember(page) { NavViews.tabs(Declarations.opsMaps, page) }
        var sel by rememberSaveable(page) { mutableStateOf(tabs.firstOrNull()?.id.orEmpty()) }
        Column(Modifier.fillMaxSize()) {
            if (tabs.size > 1) NavBarTopSecondRow(
                pages = tabs.map { NavPage(it.id, it.label, it.icon) },
                selectedId = sel,
                onSelect = { sel = it.id },
                underTopChrome = false,
            )
            val cur = tabs.firstOrNull { it.id == sel }
            if (cur != null) C3FragmentHost(fm = childFragmentManager, containerId = R.id.page_container, key = cur.id, modifier = Modifier.weight(1f)) {
                (when (cur.kind) {
                    "net" -> NetViewerFragment.newInstance(cur.id)
                    "vpn" -> VpnFragment.newInstance(cur.id)
                    else -> null
                }) ?: UndeclaredPageFragment.newInstance(cur.id)
            }
        }
    }

    companion object {
        private const val ARG_PAGE = "subtabs_page"
        fun newInstance(page: String) = SubTabsFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page) } }
    }
}

/** A link page: one tappable row that opens another tab through the host's `page:<section>/<page>` seam. */
class LinkPageFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val target = remember { arguments?.getString(ARG_TARGET).orEmpty() }
        val p = LocalKitPalette.current
        Text(
            "Open ${target.removePrefix("page:").replace('/', ' ')}  >",
            color = p.accent,
            modifier = Modifier.fillMaxWidth()
                .clickable(enabled = target.isNotBlank()) { (activity as? C3StackFragment.TargetListener)?.onTargetClicked(target) }
                .padding(16.dp),
        )
    }

    companion object {
        private const val ARG_TARGET = "link_target"
        fun newInstance(target: String) = LinkPageFragment().apply { arguments = Bundle().apply { putString(ARG_TARGET, target) } }
    }
}

/** The Containers Table over the rows the declaration names for page [id] (Public Auth / Public Open / a service page). */
internal fun navViewTable(id: String): Fragment {
    val pub = Services.publicServices().map { it.name to it.auth }
    val names = NavViews.names(Declarations.opsMaps, id, pub, Declarations.routes.map { it.container })
    return RoutesTableFragment.newInstance(only = names)
}
