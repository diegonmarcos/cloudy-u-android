package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsuperintel.Activity
import com.diegonmarcos.cloudsuperintel.LlmTable
import com.diegonmarcos.cloudsuperintel.ModelHealth
import com.diegonmarcos.cloudsuperintel.ModelScores
import com.diegonmarcos.cloudsuperintel.ModelsDecl
import com.diegonmarcos.cloudsuperintel.OrSnapshot
import com.diegonmarcos.cloudsuperintel.UsageRow
import com.diegonmarcos.cloudsuperintel.bakedSectionsB64
import com.diegonmarcos.cloudsuperintel.nowMs
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiModelTabs
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.chat.json.*
import com.diegonmarcos.superapp.notificationcenter.AiUsageModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Instant

/** The test tags of the #2524 Models pages. */
object HubTags {
    const val LLM = "llm_page_"
    const val LLM_ROW = "llm_row_"
    const val LLM_STAMP = "llm_stamp"
    const val ROUTER = "hub_router"
    const val TAB = "hub_tab_"
    const val OPEN = "hub_open_"
    const val FILTER = "hub_filter_"
}

@OptIn(ExperimentalEncodingApi::class)
internal fun modelsDecl(): ModelsDecl = ModelsDecl.fromSections(Base64.Default.decode(bakedSectionsB64).decodeToString())

@Composable
internal fun HubHead(text: String, theme: AiTheme) =
    Text(text, Modifier.padding(top = theme.metrics.gap), color = theme.colors.text, style = theme.type.style(theme.type.chatInput, FontWeight.Bold))

@Composable
internal fun HubLine(text: String, theme: AiTheme, modifier: Modifier = Modifier) =
    Text(text, modifier, color = theme.colors.text2, style = theme.type.style(theme.type.small))

@Composable
internal fun HubChips(items: List<Pair<String, String>>, on: String, tag: String, theme: AiTheme, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        items.forEach { (id, label) ->
            TextButton(onClick = { onPick(id) }, modifier = Modifier.testTag(tag + id)) {
                Text(label, color = if (id == on) theme.colors.accent else theme.colors.text2, style = theme.type.style(theme.type.small, if (id == on) FontWeight.Bold else FontWeight.Normal))
            }
        }
    }
}

/** A plain dense table of text rows (every head and cell given), over the Models tables' one layout. */
@Composable
internal fun TextTable(
    heads: List<String>, rows: List<List<String>>, theme: AiTheme, tag: String, wide: Set<Int> = emptySet(),
    dot: (Int, String) -> androidx.compose.ui.graphics.Color? = { _, _ -> null },
) {
    val cols = heads.indices.map { it.toString() }
    DenseTable(
        cols = cols, head = { heads[it.toInt()] }, width = { if (it.toInt() in wide) 260.dp else if (it == "0") 180.dp else 100.dp },
        ids = rows.indices.map { "$it:${rows[it].first()}" }, cell = { i, col -> rows[i][col.toInt()] },
        mono = { false }, strong = { it == "0" }, bold = { it == "0" }, clamp2 = { it.toInt() in wide },
        theme = theme, headTag = tag + "_head", rowTag = tag + "_row_", dot = dot,
    )
}

/**
 * One LLM row (or Small): the tab's entries of libs:ai, their columns LIVE from OpenRouter (on open and every search ttl),
 * the baked copy when it cannot be read; health per model from its endpoints; scores from the router.
 */
@Composable
fun LlmPage(tab: String, theme: AiTheme, modifier: Modifier = Modifier) {
    val ctx = siContext()
    val tabs = remember { AiModelTabs.load(ctx) }
    val entries = tabs.entries(tab)
    val store = rememberOrList()
    var snap by remember { mutableStateOf<OrSnapshot?>(null) }
    var live by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        snap = store.cached()
        while (true) {
            val fresh = store.refresh()
            if (fresh != null) snap = fresh
            live = fresh != null
            delay(tabs.search.ttlMs)
        }
    }
    val scores by produceState(ModelScores.NONE) { siGateway(ctx, "/v1/scores")?.let { ModelScores.parse(it) }?.let { value = it } }
    var health by remember(tab) { mutableStateOf<Map<String, ModelHealth>>(emptyMap()) }
    val byId = remember(snap) { snap?.models.orEmpty().associateBy { it.id } }
    LaunchedEffect(tab) {
        entries.map { it.id }.chunked(6).forEach { batch ->
            health = health + coroutineScope { batch.map { id -> async { siPublicGet(ctx, "${tabs.search.url}/$id/endpoints")?.let { ModelHealth.parse(it) }?.let { id to it } } }.awaitAll() }.filterNotNull()
        }
    }
    val clip = LocalClipboardManager.current
    Column(modifier.verticalScroll(rememberScrollState()).padding(theme.metrics.gap).testTag(HubTags.LLM + tab), verticalArrangement = Arrangement.spacedBy(theme.metrics.gap)) {
        HubHead("${tabs.labels[tab] ?: tab} · ${entries.size} models · ${entries.count { it.id in byId }} on OpenRouter", theme)
        Row(Modifier.testTag(HubTags.LLM_STAMP), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HubBadge(if (live) "LIVE" else "BAKED", if (live) HubColors.badgeOk else HubColors.badgeOff, theme)
            HubLine((if (live) "from OpenRouter · " else "baked copy · ") + (snap?.let { siStamp(it.at) } ?: tabs.generated), theme)
        }
        HubLine("copy takes the API model id for calls. Dot: green listed on OpenRouter now, red not listed, grey not checked.", theme)
        HubLine("Intelligence and Coding: Artificial Analysis indices, from OpenRouter's model list. Math and Arena Elo: ${ModelScores.NEEDS_SOURCE} until a keyed source answers.", theme)
        DenseTable(
            cols = LlmTable.COLUMNS.flatMap { if (it == "api_id") listOf(it, "action") else listOf(it) },
            head = { LlmTable.HEADS[it].orEmpty() },
            width = { when (it) { "name" -> 200.dp; "api_id", "slug" -> 240.dp; "modalities" -> 170.dp; "provider" -> 100.dp; "action" -> 64.dp; else -> 86.dp } },
            ids = entries.map { it.id },
            cell = { i, col -> entries[i].let { LlmTable.cell(it, byId[it.id], scores, health[it.id], col) } },
            dot = { i, col -> if (col != "name") null else if (!live) HubColors.unknown else if (entries[i].id in byId) HubColors.listed else HubColors.absent },
            tint = { when (it) { "api_id" -> HubColors.apiId; "intelligence", "coding", "math", "arena" -> HubColors.score; "uptime", "latency", "tps", "hosts" -> HubColors.health; else -> null } },
            mono = { it == "api_id" || it == "slug" }, strong = { it == "name" || it == "api_id" }, bold = { it == "name" }, clamp2 = { false },
            theme = theme, headTag = HubTags.LLM_ROW + "head", rowTag = HubTags.LLM_ROW,
            action = { i, cell -> TextButton(onClick = { clip.setText(AnnotatedString(entries[i].id)) }, modifier = cell.testTag(HubTags.OPEN + "copy_" + entries[i].id)) { Text("copy", color = theme.colors.accent, style = theme.type.style(theme.type.small)) } },
        )
    }
}

/**
 * Models > Cloudy AI Router: Overview (what it does, where it routes, the rules, the agents and the model catalogue, the live
 * endpoint) | Costs | Activity, the last two from the router's own usage records.
 */
@Composable
fun RouterHubPage(chat: AiChatState, theme: AiTheme, start: String?, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableStateOf("overview") }
    var view by rememberSaveable { mutableStateOf(start) }
    Column(modifier.testTag(HubTags.ROUTER)) {
        if (view != null) {
            TextButton(onClick = { view = null }, modifier = Modifier.testTag(HubTags.OPEN + "back")) { Text("‹ Cloudy AI Router", color = theme.colors.accent) }
            if (view == VIEW_AGENTS) AgentsPage(chat, theme, Modifier.fillMaxSize()) else ModelsPage(chat, theme, onClose = onClose, modifier = Modifier.fillMaxSize())
            return@Column
        }
        HubChips(listOf("overview" to "Overview", "costs" to "Costs", "activity" to "Activity"), tab, HubTags.TAB, theme) { tab = it }
        when (tab) {
            "costs" -> CostsTab(theme)
            "activity" -> ActivityTab(theme)
            else -> Column(Modifier.fillMaxWidth()) {
                val open: @Composable (String, String, String) -> Unit = { id, title, what ->
                    Column(Modifier.fillMaxWidth().clickable { view = id }.padding(horizontal = 16.dp, vertical = 6.dp).testTag(HubTags.OPEN + id)) {
                        Text("$title ›", color = theme.colors.text, style = theme.type.style(theme.type.small, FontWeight.Bold))
                        HubLine(what, theme)
                    }
                }
                RouterOverview(theme) {
                    open(VIEW_AGENTS, "Agents", "each agent's model and route (was Models > Agents)")
                    open(VIEW_CATALOGUE, "Model catalogue", "the pickers with every core, Specialist · Tasks · Medium included, and all OpenRouter fields (was Models > Models)")
                }
            }
        }
    }
}

const val VIEW_AGENTS = "agents"
const val VIEW_CATALOGUE = "catalogue"

@Composable
private fun RouterOverview(theme: AiTheme, pages: @Composable () -> Unit) {
    val rules = remember { modelsDecl().rules }
    val hosted = gateway("/v1/models") { com.diegonmarcos.cloudsuperintel.OpenRouterModels.parse(it).size.takeIf { n -> n > 0 } }
    val today = gateway("/v1/activity?limit=500") { Activity.parse(it) }.second?.last24h(nowMs())
    RouterPage(Modifier.fillMaxSize()) {
        pages()
        HubLine("Every app and agent asks this router. It picks the model per task and rule, falls back when one fails or hits a limit, counts tokens and cost, and keeps every key server-side.", theme)
        HubLine("App / Agent → Cloudy AI Router → rule → LLM or Not-LLM ↺ fallback", theme)
        HubHead("Routes to", theme)
        HubCard(
            "🔀", "OpenRouter API", hosted.second?.let { "$it hosted models" } ?: "hosted models",
            if (hosted.second != null) "LIVE" else if (hosted.first) "NO ANSWER" else "ASKING", if (hosted.second != null) HubColors.badgeOk else HubColors.badgeOff, theme, "openrouter",
        )
        HubCard("🧠", "LLM rows", "Frontier · Text · Search · Audio & Speech · Image · Video", "6 ROWS", HubColors.badgeInfo, theme, "llm")
        HubCard("📱", "Not-LLM rows", "Small · Lite · Tiny on fleet and device", "3 TIERS", HubColors.badgeInfo, theme, "not_llm")
        HubHead("Routing rules (was Router)", theme)
        rules.forEach { HubCard("⚖", it.id, "${it.text} · ${it.state}", it.badge, if (it.badge == "DEFAULT") HubColors.badgeOk else HubColors.badgeInfo, theme, "rule_" + it.id) }
        today?.let { calls ->
            HubHead("Last 24 h", theme)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HubDot(if (calls.isEmpty()) HubColors.unknown else if (calls.all { it.ok }) HubColors.listed else HubColors.warn)
                HubLine("${calls.size} calls · ${AiUsageModel.usd(calls.sumOf { it.costUsd })} · ${calls.count { it.fallback }} fallbacks · ${calls.count { !it.ok }} errors", theme)
            }
        }
        HubHead("Endpoint", theme)
    }
}

/** One gateway read as state: null while asking, and [parse]'s null when no door answered. */
@Composable
private fun <T> gateway(path: String, parse: (String) -> T?): Pair<Boolean, T?> {
    val ctx = siContext()
    val v by produceState<Pair<Boolean, T?>>(false to null, path) { value = true to siGateway(ctx, path)?.let(parse) }
    return v
}

private const val NO_ANSWER = "The router did not answer (mesh off, or no fleet bearer on this device)."

private fun day(msAgo: Long): String = Instant.fromEpochMilliseconds(nowMs() - msAgo).toString().take(10)

@Composable
private fun CostsTab(theme: AiTheme) {
    val month = day(0).take(8) + "01"
    val week = day(6 * 86_400_000L)
    val days = gateway("/v1/usage?group=day&from=${minOf(month, week)}") { UsageRow.parse(it) }
    val models = gateway("/v1/usage?group=model") { UsageRow.parse(it) }
    val apps = gateway("/v1/usage?group=service") { UsageRow.parse(it) }
    val rules = gateway("/v1/usage?group=rule") { UsageRow.parse(it) }
    val activity = gateway("/v1/activity?limit=1") { Activity.parse(it) }.second
    val cap = activity?.monthlyCapUsd
    Column(Modifier.verticalScroll(rememberScrollState()).padding(theme.metrics.gap), verticalArrangement = Arrangement.spacedBy(theme.metrics.gap)) {
        val d = days.second
        if (d == null) { HubLine(if (days.first) NO_ANSWER else "Reading…", theme); return@Column }
        fun spent(from: String) = d.filter { it.key >= from }.sumOf { it.costUsd }
        val thisMonth = spent(month)
        val share = cap?.takeIf { it > 0 }?.let { thisMonth / it }
        HubKpis(
            listOf(
                AiUsageModel.usd(spent(day(0))) to "today", AiUsageModel.usd(spent(week)) to "this week", AiUsageModel.usd(thisMonth) to "this month",
                (cap?.let { AiUsageModel.usd(it) } ?: "—") to "month cap" + (share?.let { " · " + AiUsageModel.pct(100 * it) } ?: ""),
            ),
            theme,
        )
        if (share != null) HubCapBar(share.toFloat(), theme)
        else if (cap != null) HubLine("Cap 0: paid calls are refused.", theme)
        HubHead("By model (this month)", theme)
        val total = models.second.orEmpty().sumOf { it.costUsd }
        TextTable(listOf("Model", "Calls", "Tokens in / out", "Cost", "Share"), models.second.orEmpty().sortedByDescending { it.costUsd }.map {
            listOf(it.key, it.calls.toString(), "${AiUsageModel.count(it.tokensIn)} / ${AiUsageModel.count(it.tokensOut)}", AiUsageModel.usd(it.costUsd), if (total > 0) AiUsageModel.pct(100 * it.costUsd / total) else "—")
        }, theme, "costs_model")
        listOf("By app" to apps, "By rule" to rules).forEach { (title, rows) ->
            HubHead(title, theme)
            HubLine(rows.second.orEmpty().sortedByDescending { it.costUsd }.joinToString(" · ") { "${it.key} ${AiUsageModel.usd(it.costUsd)}" }.ifEmpty { "—" }, theme)
        }
        HubHead("Budgets", theme)
        HubLine("Monthly cap · a paid call over the cap tries the rule's cheaper models, else is refused; fleet and on-device experts keep answering (set it on the OpenRouter API page's budgets)", theme)
        HubLine(alertWords(activity?.alert), theme)
    }
}

@Composable
private fun ActivityTab(theme: AiTheme) {
    val (asked, activity) = gateway("/v1/activity?limit=500") { Activity.parse(it) }
    var filter by rememberSaveable { mutableStateOf("all") }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(theme.metrics.gap), verticalArrangement = Arrangement.spacedBy(theme.metrics.gap)) {
        if (activity == null) { HubLine(if (asked) NO_ANSWER else "Reading…", theme); return@Column }
        val apps = activity.calls.map { it.service }.distinct().sorted()
        HubChips(listOf("all" to "All", "errors" to "Errors", "fallbacks" to "Fallbacks") + apps.map { it to it } + ("private" to "Private"), filter, HubTags.FILTER, theme) { filter = it }
        val day = activity.last24h(nowMs())
        val latencies = day.map { it.latencyMs }
        HubLine("Last 24 h · ${day.size} calls · p50 ${Activity.percentile(latencies, 50) ?: "—"} ms · p95 ${Activity.percentile(latencies, 95) ?: "—"} ms · ${day.count { !it.ok }} errors · ${day.count { it.fallback }} fallbacks", theme)
        val shown = activity.calls.filter {
            when (filter) { "all" -> true; "errors" -> !it.ok; "fallbacks" -> it.fallback; "private" -> it.private; else -> it.service == filter }
        }
        TextTable(listOf("Time (UTC)", "App · agent", "Rule", "Model", "Tokens in/out", "Latency", "Cost", "Result"), shown.map {
            listOf(Instant.fromEpochSeconds(it.ts).toString().substring(5, 19).replace('T', ' '), "${it.service} · ${it.purpose}", it.rule.ifEmpty { "—" }, it.modelPath,
                "${it.tokensIn} / ${it.tokensOut}", "${it.latencyMs} ms", "$" + it.costUsd, it.result)
        }, theme, "activity", dot = { i, col -> if (col != "7") null else shown[i].let { if (!it.ok) HubColors.absent else if (it.fallback) HubColors.warn else HubColors.listed } })
    }
}

private fun alertWords(a: com.diegonmarcos.cloudsuperintel.CapAlert?): String = when {
    a == null -> "Alert to the fleet bot · the router does not report it"
    !a.configured -> "Alert at ${a.atPct.toInt()}% to the fleet bot · not configured on the router"
    a.sentAt != null -> "Alert at ${a.atPct.toInt()}% to the fleet bot · sent ${Instant.fromEpochSeconds(a.sentAt).toString().take(10)}"
    else -> "Alert at ${a.atPct.toInt()}% to the fleet bot · on, not sent this month"
}

/** Models > OpenRouter API, above the declared accounts page: credits and spend, models listed, limits; read through the router. */
@Composable
fun OpenRouterApiHead(theme: AiTheme) {
    val key = gateway("/v1/key") { it }
    val models = gateway("/v1/models") { com.diegonmarcos.cloudsuperintel.OpenRouterModels.parse(it).size.takeIf { n -> n > 0 } }
    Column(Modifier.fillMaxWidth().padding(horizontal = theme.metrics.gap)) {
        HubHead("OpenRouter API · upstream aggregator", theme)
        HubLine("API key · vault, server-side only (was API)", theme)
        HubLine("Credits and spend (the router's key) · " + (keyWords(key.second) ?: if (key.first) "no answer" else "reading…"), theme)
        HubLine("Models available · " + (models.second?.toString() ?: if (models.first) "no answer" else "reading…"), theme)
    }
}

private fun keyWords(body: String?): String? = body?.let { b ->
    runCatching {
        val d = JSONObject(b).getJSONObject("data")
        val usage = (d.opt("usage") as? Number)?.toDouble()
        val limit = (d.opt("limit") as? Number)?.toDouble()
        "spent ${usage?.let { AiUsageModel.usd(it) } ?: "—"} · limit ${limit?.let { AiUsageModel.usd(it) } ?: "none"}"
    }.getOrNull()
}
