package app.sterna.ui.intel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.sterna.R
import app.sterna.intel.BudgetRow
import app.sterna.intel.Cap
import app.sterna.intel.IntelFolder
import app.sterna.intel.IntelJson
import app.sterna.intel.IntelStatus
import app.sterna.intel.KeyHeld
import app.sterna.intel.SearchModes
import app.sterna.intel.Usage
import app.sterna.ui.settings.SettingSwitch
import app.sterna.ui.settings.SettingsSection
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.superapp.decisions.link.DecisionsLink

/** #2214 M9-M11 the body of one Intelligence page, drawn with the app's settings rows (SettingsSection, SettingSwitch). */
@Composable
internal fun IntelPageContent(page: String, ui: IntelUi, onSetCap: (String, String, Cap) -> Unit, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("intel_page_$page")) {
        when (page) {
            IntelPages.FOLDER_DESIGN -> Loaded(ui.status, onRetry) { s ->
                Modules(s, listOf("folders_tier1", "folders_tier2"))
                Loaded(ui.taxonomy, onRetry) { FolderTree(it) }
            }
            IntelPages.MODELS -> Loaded(ui.status, onRetry) { Tier1(it) }
            IntelPages.FOLDER_COSTS, IntelPages.SEARCH_COSTS ->
                Loaded(ui.usageByServiceModel, onRetry) { UsageRows(it, IntelPages.costServices(page)) }
            IntelPages.SEMANTIC -> Loaded(ui.status, onRetry) { s ->
                Modules(s, listOf("search_semantic"))
                SearchModeRows(s)
            }
            IntelPages.GRAPH -> Loaded(ui.status, onRetry) { s ->
                Modules(s, listOf("search_graph"))
                Loaded(ui.graph, onRetry) { g ->
                    SettingsSection(stringResource(R.string.intel_section_graph)) {
                        ValueRow("nodes", g.nodes.toString())
                        ValueRow("edges", g.edges.toString())
                        ValueRow("messages", g.messages.toString())
                        g.nodesByKind.forEach { (k, n) -> ValueRow("node: $k", n.toString()) }
                        g.edgesByKind.forEach { (k, n) -> ValueRow("edge: $k", n.toString()) }
                        g.backfill?.let { ValueRow("backfill", it) }
                    }
                }
                SettingsSection(stringResource(R.string.intel_section_tools)) {
                    MCP_TOOLS.forEach { ValueRow(it, "mail MCP") }
                }
            }
            IntelPages.OR_TOKEN -> TokenPage(ui)
            IntelPages.OR_BUDGETS -> Loaded(ui.budgets, onRetry) { b ->
                SettingsSection(stringResource(R.string.intel_section_budgets)) {
                    (listOfNotNull(b.global) + b.services.filter { it.scope.startsWith(IntelJson.MAIL_PREFIX) } + b.models).forEach { row ->
                        CapEditor(row, kindOf(row, b.global), onSetCap)
                    }
                }
                ui.budgetNote?.let { Note(it) }
            }
            IntelPages.OR_SPEND -> {
                Loaded(ui.usageByService, onRetry) { UsageRows(it, null) }
                Loaded(ui.usageByModel, onRetry) { UsageRows(it, null) }
            }
        }
    }
}

/** The mail MCP's intelligence tools (cloudy-apps-communication-mcp, #2214 M7). */
private val MCP_TOOLS = listOf("mail_semantic_search", "mail_graph_neighbors", "mail_graph_path", "mail_graph_threads", "mail_thread")

private fun kindOf(row: BudgetRow, global: BudgetRow?): String = when {
    row === global -> "global"
    row.scope.startsWith(IntelJson.MAIL_PREFIX) -> "services"
    else -> "models"
}

@Composable
private fun <T> Loaded(load: Load<T>, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    when (load) {
        Load.Idle, Load.Loading -> Note(stringResource(R.string.intel_loading))
        is Load.Failed -> {
            Note(stringResource(R.string.intel_unreachable, "${load.type}: ${load.message}"))
            TextButton(onClick = onRetry, modifier = Modifier.padding(horizontal = MailMetrics.s8)) { Text(stringResource(R.string.intel_retry)) }
        }
        is Load.Ok -> content(load.value)
    }
}

@Composable
private fun Modules(s: IntelStatus, ids: List<String>) {
    SettingsSection(stringResource(R.string.intel_section_modules)) {
        ids.forEach { id ->
            val m = s.module(id)
            // Read-only: a switch changes only through build.json plus a deploy, never from the app.
            SettingSwitch(
                title = id,
                subtitle = (m?.let { "${it.health} · backlog ${it.backlog ?: "-"}" + (it.lastError?.let { e -> " · $e" } ?: "") } ?: stringResource(R.string.intel_not_reported)) +
                    "\n" + stringResource(R.string.intel_switch_note),
                checked = m?.switchOn == true,
                onCheckedChange = {},
                enabled = false,
            )
        }
        ValueRow("spend", "%.2f USD".format(s.spendUsd))
    }
}

@Composable
private fun FolderTree(folders: List<IntelFolder>) {
    SettingsSection(stringResource(R.string.intel_section_tree)) {
        folders.forEach { f ->
            val depth = if (f.parent == null) 0 else 1
            ValueRow(f.name.ifBlank { f.code }, "tier ${f.tier}" + (f.keyword?.let { " · $it" } ?: ""), depth)
        }
    }
}

@Composable
private fun Tier1(s: IntelStatus) {
    val t = s.tier1
    SettingsSection(stringResource(R.string.intel_section_tier1)) {
        if (t == null) { Note(stringResource(R.string.intel_not_reported)); return@SettingsSection }
        ValueRow("mode", t.mode)
        ValueRow("model", "${t.model ?: "-"} v${t.servedVersion ?: "-"}")
        ValueRow("held-out precision", t.heldOutPrecision?.let { "%.3f".format(it) } ?: "-")
        ValueRow("target / threshold", "${t.targetPrecision ?: "-"} / ${t.threshold?.let { "%.3f".format(it) } ?: "-"}")
        t.halted?.let { ValueRow("halted", it) }
        ValueRow("last training", t.lastTrainOutcome ?: "-")
        t.outcomes.forEach { (k, n) -> ValueRow(k, n.toString()) }
    }
    SettingsSection(stringResource(R.string.intel_section_labels)) {
        t?.labels?.forEach { l ->
            ValueRow(
                l.label,
                "P ${l.precision?.let { "%.2f".format(it) } ?: "-"} · R ${l.recall?.let { "%.2f".format(it) } ?: "-"} · trained ${l.trained ?: "-"} · held-out ${l.heldOutN ?: "-"} · " +
                    "tier 0 ${l.agree ?: 0}/${l.decided ?: 0}" + (l.written?.let { " · written $it" } ?: ""),
            )
        }
    }
}

@Composable
private fun SearchModeRows(s: IntelStatus) {
    SettingsSection(stringResource(R.string.intel_section_index)) {
        SearchModes.availability(s).forEach { a ->
            ValueRow(a.mode.name.lowercase(), a.reason ?: "available")
        }
        s.module("search_semantic")?.counters?.forEach { (k, n) -> ValueRow(k, n.toString()) }
    }
}

@Composable
private fun UsageRows(u: Usage, services: Set<String>?) {
    SettingsSection(stringResource(R.string.intel_section_costs) + " (${u.group}, ${u.from ?: "-"} – ${u.to ?: "-"})") {
        val rows = if (services == null) u.rows else IntelJson.mailRows(u, services)
        if (rows.isEmpty()) Note(stringResource(R.string.intel_no_calls))
        rows.forEach { r ->
            ValueRow(r.key, "%.4f USD · %d calls · %d local · %d/%d tokens".format(r.costUsd, r.calls, r.localCalls, r.promptTokens, r.completionTokens))
        }
        if (services == null) ValueRow("total", "%.4f USD · %d calls".format(u.totalUsd, u.calls))
    }
}

@Composable
private fun TokenPage(ui: IntelUi) {
    val context = LocalContext.current
    SettingsSection(stringResource(R.string.intel_section_key)) {
        ValueRow(stringResource(R.string.intel_key_phone), keyText((ui.engineKey as? Load.Ok<KeyHeld?>)?.value, ui.engineKey))
        ValueRow(stringResource(R.string.intel_key_gateway), keyText((ui.gatewayKey as? Load.Ok<KeyHeld?>)?.value, ui.gatewayKey))
        var noEngine by remember { mutableStateOf(false) }
        // The token is typed into the Decisions Engine's own key screen: this app never draws, logs or copies it.
        TextButton(
            onClick = { noEngine = !DecisionsLink.openKeySettings(context, "openrouter", context.packageName) },
            modifier = Modifier.padding(horizontal = MailMetrics.s8),
        ) { Text(stringResource(R.string.intel_key_open)) }
        if (noEngine) Note(stringResource(R.string.intel_key_no_engine))
    }
}

@Composable
private fun keyText(k: KeyHeld?, load: Load<*>): String = when {
    load is Load.Failed -> stringResource(R.string.intel_unreachable, load.type)
    load !is Load.Ok -> stringResource(R.string.intel_loading)
    k?.held == true -> stringResource(R.string.intel_key_held, k.last4 ?: "····")
    else -> stringResource(R.string.intel_key_missing)
}

@Composable
private fun CapEditor(row: BudgetRow, kind: String, onSetCap: (String, String, Cap) -> Unit) {
    var daily by remember(row) { mutableStateOf(row.cap.dailyUsd?.toString().orEmpty()) }
    var monthly by remember(row) { mutableStateOf(row.cap.monthlyUsd?.toString().orEmpty()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s8)) {
        Text(row.scope, style = MaterialTheme.typography.bodyLarge)
        Text(
            (if (row.cap.off) stringResource(R.string.intel_cap_off) + " · " else "") +
                "%.4f USD today · %.4f USD this month".format(row.spentTodayUsd, row.spentMonthUsd),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(MailMetrics.s8)) {
            OutlinedTextField(daily, { daily = it }, label = { Text(stringResource(R.string.intel_cap_daily)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            OutlinedTextField(monthly, { monthly = it }, label = { Text(stringResource(R.string.intel_cap_monthly)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }
        val cap = Cap(daily.trim().toDoubleOrNull(), monthly.trim().toDoubleOrNull())
        val valid = listOfNotNull(cap.dailyUsd, cap.monthlyUsd).all { it.isFinite() && it >= 0.0 } &&
            (daily.isBlank() || cap.dailyUsd != null) && (monthly.isBlank() || cap.monthlyUsd != null)
        TextButton(onClick = { onSetCap(kind, row.scope, cap) }, enabled = valid && cap != row.cap) { Text(stringResource(R.string.intel_cap_save)) }
    }
}

@Composable
private fun ValueRow(label: String, value: String, depth: Int = 0) {
    Row(
        Modifier.fillMaxWidth().padding(start = MailMetrics.s16 + MailMetrics.s16 * depth, end = MailMetrics.s16, top = MailMetrics.s4, bottom = MailMetrics.s4),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s8))
}
