package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** #2481 the subpages of Stores > Deploys > Containers, and the old names that lead to one of them. */
object DeployContainers {
    enum class Sub(val id: String, val title: String) { OVERVIEW("overview", "Overview"), COMPARE("compare", "Declared vs Deployed"), DECLARED("declared", "Declared"), DEPLOYED("deployed", "Deployed") }

    const val PREF = "containers_sub"

    private val OLD_DECLARED = setOf("declared", "cont-declared")
    private val OLD_DEPLOYED = setOf("deployed", "cont-deployed", "stores_drift", "stores_deployments_drift")

    /** The subpage a deep link's last segment asks for; null = the one last looked at. */
    fun subOf(path: String?): Sub? = when (path?.substringBefore('#')?.trimEnd('/')?.substringAfterLast('/')) {
        in OLD_DECLARED -> Sub.DECLARED
        in OLD_DEPLOYED -> Sub.DEPLOYED
        else -> null
    }

    /** What a deep link asked for, taken by the page when it draws. */
    var requested by mutableStateOf<Sub?>(null)

    fun request(path: String?) { subOf(path)?.let { requested = it } }

    fun tag(s: Sub) = "containers_sub_${s.id}"
    const val OVERVIEW_LIST = "containers_overview"
    fun hostRow(host: String) = "containers_overview_$host"

    val OVERVIEW_COLS = listOf("host" to "Host", "declared" to "Declared", "deployed" to "Deployed", "drift" to "Drift", "absent" to "Not deployed")

    /** One row per host of the container rows: what is declared, what runs, what drifts. */
    fun hosts(items: List<DeploysModel.Item>): List<Map<String, String>> = items.filter { it.kind == DeploysModel.Kind.CONTAINER || it.kind == DeploysModel.Kind.UNDECLARED }
        .groupBy { it.host }.map { (host, of) ->
            mapOf("host" to host, "declared" to of.count { it.kind == DeploysModel.Kind.CONTAINER }.toString(), "deployed" to of.count { "running" in it.flags }.toString(),
                "drift" to of.count { "drift" in it.flags }.toString(), "absent" to of.count { "not_deployed" in it.flags }.toString())
        }.sortedBy { it["host"] }
}

/** Containers: Overview | Declared vs Deployed | Declared | Deployed over one set of reads. */
@Composable
fun DeployContainersHost(
    reads: Map<String, StoresBoard.Read>, busy: Boolean, visible: Boolean, platform: DeploysPlatform,
    refresh: suspend (keys: List<String>, force: Boolean) -> Unit, actions: @Composable (StoresBoard.Row) -> Unit = {},
) {
    var sub by remember { mutableStateOf(DeployContainers.Sub.entries.firstOrNull { it.id == platform.loadPref(DeployContainers.PREF) } ?: DeployContainers.Sub.OVERVIEW) }
    val asked = DeployContainers.requested
    LaunchedEffect(asked) { if (asked != null) { sub = asked; DeployContainers.requested = null } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH)) {
            DeployContainers.Sub.entries.forEach { s -> DeployChip(s.title, sub == s, DeployContainers.tag(s)) { sub = s; platform.savePref(DeployContainers.PREF, s.id) } }
        }
        val page = if (sub == DeployContainers.Sub.DECLARED) DeploysModel.Page.DECLARED else DeploysModel.Page.DEPLOYED
        DeploysHost(page, reads, busy, visible, platform, refresh, actions, compare = sub == DeployContainers.Sub.COMPARE || sub == DeployContainers.Sub.OVERVIEW,
            overview = sub == DeployContainers.Sub.OVERVIEW)
    }
}

/** The Overview: the summary strip, one sortable row per host, then the latest deploys. */
@Composable
fun DeployOverview(ui: DeploysUi, onRefresh: () -> Unit) {
    val p = LocalKitPalette.current
    var sort by remember { mutableStateOf("") }
    val all = DeployContainers.hosts(ui.items)
    val col = sort.removePrefix("-")
    val hosts = if (sort.isEmpty()) all else DeploySort.byText(all, sort.startsWith("-")) { it[col].orEmpty() }
    val events = ui.items.filter { it.kind == DeploysModel.Kind.EVENT }.sortedByDescending { it.history.firstOrNull()?.first ?: 0L }
    val recent = ui.items.filter { it.kind == DeploysModel.Kind.CONTAINER }.flatMap { it.history }
    Column(Modifier.fillMaxSize().nestedScroll(rememberPullRefresh(onRefresh))) {
        Text("Containers overview \u00B7 as of ${ui.asOf}", color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
        if (ui.sources.isNotEmpty()) SourceLines(ui.sources, ui.nowS)
        else if (ui.note.isNotBlank()) Text(ui.note, color = p.warn, fontSize = KitStoreRow.caption, modifier = Modifier.padding(horizontal = KitStoreRow.padH))
        SummaryStrip(ui.summary)
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            DeployContainers.OVERVIEW_COLS.forEach { (id, label) -> SortHead(sort, id, label, DeploysTags.sort(id), Modifier.weight(1f)) { sort = it } }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag(DeployContainers.OVERVIEW_LIST)) {
            items(hosts) { h ->
                Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(DeployContainers.hostRow(h.getValue("host")))) {
                    DeployContainers.OVERVIEW_COLS.forEach { (id, _) ->
                        Text(h[id].orEmpty(), color = if (id == "drift" && h[id] != "0") p.bad else if (id == "absent" && h[id] != "0") p.warn else p.textPrimary,
                            fontSize = KitStoreRow.body, modifier = Modifier.weight(1f))
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = KitStoreRow.padH)) {
                    Text("Recent deploys", color = p.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Sparkline(recent)
                }
            }
            items(events.take(30)) { e ->
                Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
                    StateChip(e.tone, DeployConsole.stateWord(e.tone, e.flags))
                    Text("  ${e.name}", color = p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1, modifier = Modifier.weight(1f))
                    Text("${e.host} \u00B7 ${e.text("deploy")}", color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1)
                }
            }
        }
    }
}
