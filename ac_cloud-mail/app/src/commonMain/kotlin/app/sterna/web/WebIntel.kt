package app.sterna.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.sterna.intel.BudgetRow
import app.sterna.intel.IntelJson
import app.sterna.intel.IntelModule
import app.sterna.intel.IntelStatus
import app.sterna.intel.SearchModes
import app.sterna.intel.Usage
import app.sterna.ui.intel.IntelPages
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.fleetResources
import com.diegonmarcos.fleet.platform.fleetString
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.serialization.json.JsonObject

/** One line of an Intelligence page: a heading, a note, or a label with its value, [depth] levels indented. */
internal data class IntelLine(val label: String, val value: String? = null, val heading: Boolean = false, val depth: Int = 0)

/**
 * #2490 the Intelligence pages on the web: the same service and gateway answers the phone reads, parsed by the same IntelJson. Read
 * only: a cap write needs the fleet bearer, which the phone holds and a public page never does.
 */
@Composable
internal fun WebIntelPage(platform: AppPlatform, page: String) {
    var lines by remember(page) { mutableStateOf<List<IntelLine>?>(null) }
    var failure by remember(page) { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    // the app's strings are resolved here: fleetString is a composable, the page's lines are built off the composition
    val resources = fleetResources()

    LaunchedEffect(page, reload) {
        try {
            failure = null
            lines = intelLines(page, { requireNotNull(resources.string(it)) { "res: no string $it" } }) { service, path ->
                val base = platform.docs.require(if (service) "intel_url" else "gateway_url")
                // no credential of its own: the browser sends the fleet session cookie
                val headers = if (path == "v1/key") mapOf("X-C3-Service" to IntelJson.SMART_FOLDERS) else emptyMap()
                val reply = platform.http.send(FleetRequest("$base/$path", accept = "application/json", headers = headers))
                check(reply.ok) {
                    "$path answered " + if (reply.code < 0) "nothing (${reply.body})" else "HTTP ${reply.code} ${IntelJson.errorType(reply.body).orEmpty()}"
                }
                IntelJson.parse(reply.body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "the service could not be read"
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = MailMetrics.s16)) {
        TextButton(onClick = { reload++ }) { Text("Refresh") }
        failure?.let {
            Column(verticalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
                Text(fleetString("intel_unreachable").replace("%1\$s", it), color = MaterialTheme.colorScheme.error)
                // #1693 only Cloud Me starts a sign-in
                Button(onClick = { platform.actions.openFleetApp("cloud-me") }) { Text("Open Cloud Me to sign in") }
            }
        }
        if (lines == null && failure == null) Text(fleetString("intel_loading"))
        lines.orEmpty().forEach { line ->
            val start = Modifier.fillMaxWidth().padding(start = MailMetrics.s16 * line.depth, top = MailMetrics.s4, bottom = MailMetrics.s4)
            if (line.value == null) {
                Text(line.label, start, style = if (line.heading) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall)
            } else {
                Row(start, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(line.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(line.value, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** What [page] draws, the fields IntelPageContent draws on the phone; [read] is one GET of the service (true) or the gateway. */
internal suspend fun intelLines(page: String, str: (String) -> String, read: suspend (Boolean, String) -> JsonObject): List<IntelLine> {
    val out = mutableListOf<IntelLine>()
    fun head(id: String) { out += IntelLine(str(id), heading = true) }
    fun note(text: String) { out += IntelLine(text) }
    fun row(label: String, value: String, depth: Int = 0) { out += IntelLine(label, value, depth = depth) }
    suspend fun status(): IntelStatus = IntelJson.status(read(true, "v1/intel/status"))

    fun modules(s: IntelStatus, ids: List<String>) {
        head("intel_section_modules")
        ids.forEach { id ->
            val m: IntelModule? = s.module(id)
            row(id, m?.let { if (it.switchOn) "on" else "off" } ?: str("intel_not_reported"))
            m?.let { note("${it.health} · backlog ${it.backlog ?: "-"}" + (it.lastError?.let { e -> " · $e" } ?: "")) }
            note(str("intel_switch_note"))
        }
        row("spend", "${fixed(s.spendUsd, 2)} USD")
    }

    fun usage(u: Usage, services: Set<String>?) {
        out += IntelLine("${str("intel_section_costs")} (${u.group}, ${u.from ?: "-"} – ${u.to ?: "-"})", heading = true)
        val rows = if (services == null) u.rows else IntelJson.mailRows(u, services)
        if (rows.isEmpty()) note(str("intel_no_calls"))
        rows.forEach { r -> row(r.key, "${fixed(r.costUsd, 4)} USD · ${r.calls} calls · ${r.localCalls} local · ${r.promptTokens}/${r.completionTokens} tokens") }
        if (services == null) row("total", "${fixed(u.totalUsd, 4)} USD · ${u.calls} calls")
    }

    fun cap(b: BudgetRow) {
        note(b.scope)
        row(str("intel_cap_daily"), b.cap.dailyUsd?.toString() ?: "-", 1)
        row(str("intel_cap_monthly"), b.cap.monthlyUsd?.toString() ?: "-", 1)
        note((if (b.cap.off) str("intel_cap_off") + " · " else "") + "${fixed(b.spentTodayUsd, 4)} USD today · ${fixed(b.spentMonthUsd, 4)} USD this month")
    }

    when (page) {
        IntelPages.FOLDER_DESIGN -> {
            modules(status(), listOf("folders_tier1", "folders_tier2"))
            head("intel_section_tree")
            IntelJson.taxonomy(read(true, "v1/intel/taxonomy")).forEach { f ->
                row(f.name.ifBlank { f.code }, "tier ${f.tier}" + (f.keyword?.let { " · $it" } ?: ""), if (f.parent == null) 0 else 1)
            }
        }
        IntelPages.MODELS -> {
            val t = status().tier1
            head("intel_section_tier1")
            if (t == null) {
                note(str("intel_not_reported"))
            } else {
                row("mode", t.mode)
                row("model", "${t.model ?: "-"} v${t.servedVersion ?: "-"}")
                row("held-out precision", t.heldOutPrecision?.let { fixed(it, 3) } ?: "-")
                row("target / threshold", "${t.targetPrecision ?: "-"} / ${t.threshold?.let { fixed(it, 3) } ?: "-"}")
                t.halted?.let { row("halted", it) }
                row("last training", t.lastTrainOutcome ?: "-")
                t.outcomes.forEach { (k, n) -> row(k, n.toString()) }
            }
            head("intel_section_labels")
            t?.labels?.forEach { l ->
                row(
                    l.label,
                    "P ${l.precision?.let { fixed(it, 2) } ?: "-"} · R ${l.recall?.let { fixed(it, 2) } ?: "-"} · trained ${l.trained ?: "-"} · held-out ${l.heldOutN ?: "-"} · " +
                        "tier 0 ${l.agree ?: 0}/${l.decided ?: 0}" + (l.written?.let { " · written $it" } ?: ""),
                )
            }
        }
        IntelPages.FOLDER_COSTS, IntelPages.SEARCH_COSTS -> usage(IntelJson.usage(read(false, "v1/usage?group=service_model")), IntelPages.costServices(page))
        IntelPages.SEMANTIC -> {
            val s = status()
            modules(s, listOf("search_semantic"))
            head("intel_section_index")
            SearchModes.availability(s).forEach { row(it.mode.name.lowercase(), it.reason ?: "available") }
            s.module("search_semantic")?.counters?.forEach { (k, n) -> row(k, n.toString()) }
        }
        IntelPages.GRAPH -> {
            modules(status(), listOf("search_graph"))
            val g = IntelJson.graph(read(true, "v1/intel/graph/stats"))
            head("intel_section_graph")
            row("nodes", g.nodes.toString())
            row("edges", g.edges.toString())
            row("messages", g.messages.toString())
            g.nodesByKind.forEach { (k, n) -> row("node: $k", n.toString()) }
            g.edgesByKind.forEach { (k, n) -> row("edge: $k", n.toString()) }
            g.backfill?.let { row("backfill", it) }
            head("intel_section_tools")
            INTEL_MCP_TOOLS.forEach { row(it, "mail MCP") }
        }
        IntelPages.OR_TOKEN -> {
            val key = IntelJson.gatewayKey(read(false, "v1/key"))
            head("intel_section_key")
            row(str("intel_key_gateway"), when {
                key?.held == true -> str("intel_key_held").replace("%1\$s", key.last4 ?: "····")
                else -> str("intel_key_missing")
            })
            note("The phone's own token is held by its Decisions Engine and is entered there; a web page cannot read or change it.")
        }
        IntelPages.OR_BUDGETS -> {
            val b = IntelJson.budgets(read(false, "v1/admin/budgets"))
            head("intel_section_budgets")
            (listOfNotNull(b.global) + b.services.filter { it.scope.startsWith(IntelJson.MAIL_PREFIX) } + b.models).forEach(::cap)
            note("Caps are changed on the phone: the write needs the fleet bearer, which a public web page does not hold.")
        }
        IntelPages.OR_SPEND -> {
            usage(IntelJson.usage(read(false, "v1/usage?group=service")), null)
            usage(IntelJson.usage(read(false, "v1/usage?group=model")), null)
        }
    }
    return out
}

/** The mail MCP's intelligence tools (cloudy-apps-communication-mcp, #2214 M7), the names the phone's graph page lists. */
private val INTEL_MCP_TOOLS = listOf("mail_semantic_search", "mail_graph_neighbors", "mail_graph_path", "mail_graph_threads", "mail_thread")

/** [value] with [digits] decimals (String.format is the JVM's). */
internal fun fixed(value: Double, digits: Int): String {
    var scale = 1L
    repeat(digits) { scale *= 10 }
    val n = (abs(value) * scale).roundToLong()
    return (if (value < 0 && n != 0L) "-" else "") + "${n / scale}." + (n % scale).toString().padStart(digits, '0')
}
