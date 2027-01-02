@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.cloudsuperintel.McpListing
import com.diegonmarcos.cloudsuperintel.McpMarket
import kotlinx.coroutines.delay
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import com.diegonmarcos.cloudsuperintel.res.mcp_answered
import com.diegonmarcos.cloudsuperintel.res.mcp_live_counts
import com.diegonmarcos.cloudsuperintel.res.mcp_check_again
import com.diegonmarcos.cloudsuperintel.res.mcp_tab_connected
import com.diegonmarcos.cloudsuperintel.res.mcp_tab_market
import com.diegonmarcos.cloudsuperintel.res.mcp_tab_routes
import com.diegonmarcos.cloudsuperintel.res.mcp_connected_head
import com.diegonmarcos.cloudsuperintel.res.mcp_tool_count
import com.diegonmarcos.cloudsuperintel.res.mcp_addresses_down
import com.diegonmarcos.cloudsuperintel.res.mcp_denied_line
import com.diegonmarcos.cloudsuperintel.res.mcp_market_head
import com.diegonmarcos.cloudsuperintel.res.mcp_filter_market
import com.diegonmarcos.cloudsuperintel.res.mcp_chip_all
import com.diegonmarcos.cloudsuperintel.res.mcp_chip_needs_login
import com.diegonmarcos.cloudsuperintel.res.mcp_chip_no_endpoint
import com.diegonmarcos.cloudsuperintel.res.mcp_chip_down
import com.diegonmarcos.cloudsuperintel.res.mcp_status_line
import com.diegonmarcos.cloudsuperintel.res.mcp_pill_needs_login
import com.diegonmarcos.cloudsuperintel.res.mcp_pill_no_endpoint
import com.diegonmarcos.cloudsuperintel.res.mcp_pill_down
import com.diegonmarcos.cloudsuperintel.res.mcp_source
import com.diegonmarcos.cloudsuperintel.res.mcp_connect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import com.diegonmarcos.cloudsuperintel.AiData
import com.diegonmarcos.cloudsuperintel.AiGroup
import com.diegonmarcos.cloudsuperintel.AiPageSpec
import com.diegonmarcos.cloudsuperintel.AiSources
import com.diegonmarcos.cloudsuperintel.Decl
import com.diegonmarcos.cloudsuperintel.LinkState
import com.diegonmarcos.cloudsuperintel.McpDirectory
import com.diegonmarcos.cloudsuperintel.McpEntry
import com.diegonmarcos.cloudsuperintel.ioDispatcher
import com.diegonmarcos.cloudsuperintel.kgGroups
import kotlinx.coroutines.withContext
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreName
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.KitStoreRowLine
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.ai_not_served
import com.diegonmarcos.cloudsuperintel.res.mcp_auth
import com.diegonmarcos.cloudsuperintel.res.mcp_category_count
import com.diegonmarcos.cloudsuperintel.res.mcp_checking
import com.diegonmarcos.cloudsuperintel.res.mcp_connected
import com.diegonmarcos.cloudsuperintel.res.mcp_denied
import com.diegonmarcos.cloudsuperintel.res.mcp_filter
import com.diegonmarcos.cloudsuperintel.res.mcp_kg_homes
import com.diegonmarcos.cloudsuperintel.res.mcp_locked
import com.diegonmarcos.cloudsuperintel.res.mcp_needs_login
import com.diegonmarcos.cloudsuperintel.res.mcp_no_endpoint
import com.diegonmarcos.cloudsuperintel.res.mcp_no_answer
import com.diegonmarcos.cloudsuperintel.res.mcp_no_match
import com.diegonmarcos.cloudsuperintel.res.mcp_not_connected
import com.diegonmarcos.cloudsuperintel.res.mcp_routes_to
import com.diegonmarcos.cloudsuperintel.res.mcp_services
import com.diegonmarcos.cloudsuperintel.res.mcp_status
import com.diegonmarcos.cloudsuperintel.res.mcp_upstreams
import com.diegonmarcos.cloudsuperintel.res.router_refresh

/** The test tags of the Context > MCPs pages. */
object McpTags {
    const val PAGE = "mcp_page"
    const val ENTRY = "mcp_entry_"
    const val AREA = "mcp_area_"
    const val DOMAIN = "mcp_domain_"
    const val FILTER = "mcp_filter"
    const val LOCKED = "mcp_locked"
    const val LIVE = "mcp_live"
    const val TAB = "mcp_tab_"
    const val SERVER = "mcp_server_"
    const val CHIP = "mcp_chip_"
}

/** The page kinds of assets/ai/pages.json these screens draw (`rows` and `kg` too, when they name the directory). */
const val KIND_ROUTER = "router_mcp"
const val KIND_PUBLIC_TOOLS = "public_tools"
const val KIND_PUBLIC_KGS = "public_kgs"
const val KIND_MINE = "mine"

/** What the router's last probe said: [up] null and [asking] false = no answer. */
private data class Probe(
    val up: Set<String>?, val asking: Boolean, val why: Map<String, String> = emptyMap(), val failure: String = "",
    val listing: McpListing? = null, val at: TimeMark? = null,
)

/** #2523 One Context > MCPs page. [onOpen] opens another Context page (an area of the router, a CGC domain). */
@Composable
internal fun McpPage(spec: AiPageSpec, src: AiSources, served: Int, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    val dir = remember(spec.asset, served) { McpDirectory.parse(src.asset(spec.asset)) }
    if (dir == null) {
        KitStoreCaption(stringResource(Res.string.ai_not_served), Modifier.fillMaxWidth().padding(KitStoreRow.padH), color = p.textSecondary)
        return
    }
    val unlocked by produceState(false, src, served) { value = spec.kind == KIND_MINE && withContext(ioDispatcher) { src.unlocked() } }
    if (spec.kind == KIND_MINE && !unlocked) {
        Text(stringResource(Res.string.mcp_locked), Modifier.padding(16.dp).testTag(McpTags.LOCKED), color = p.textSecondary)
        return
    }
    var round by remember { mutableIntStateOf(0) }
    val probe by produceState(Probe(null, true), dir, round) {
        value = value.copy(asking = true)
        val body = src.routerProbe()
        value = Probe(
            McpDirectory.probed(body, dir.router.name), false, McpDirectory.vias(body), McpDirectory.failure(body),
            McpDirectory.listing(body), TimeSource.Monotonic.markNow(),
        )
    }
    val up = probe.up
    val why = probe.why
    val cgcs = Decl.cgcs
    val domains = cgcs?.pages?.map { it.id }.orEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    val rows: List<AiGroup> = remember(spec, served) { spec.sources.flatMap { s -> AiData.groups(src.asset(s.asset), s.groups) } }
    val kgHomes: List<AiGroup> = remember(spec.kind) { if (spec.kind == AiData.KIND_KG) src.design().let { AiData.kgGroups(it.mcpBuckets, it.kgStoreTabs) } else emptyList() }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var opened by rememberSaveable { mutableStateOf(listOf<String>()) }
    var chip by rememberSaveable { mutableStateOf("") }
    val toggle = { key: String -> opened = if (key in opened) opened - key else opened + key }
    val age by produceState(0L, probe.at) { while (true) { value = probe.at?.elapsedNow()?.inWholeSeconds ?: 0L; delay(1000) } }

    LazyColumn(Modifier.fillMaxSize().testTag(McpTags.PAGE)) {
        if (spec.kind != KIND_ROUTER) item {
            KitStoreRowLine {
                val word = if (probe.asking) Res.string.mcp_checking else if (up == null) Res.string.mcp_no_answer else null
                val cause = if (!probe.asking && probe.failure.isNotEmpty()) " (" + probe.failure + ")" else ""
                KitStoreCaption((word?.let { stringResource(it) } ?: counts(dir, dir.entries(areaOf(spec.kind), domains), up, why)) + cause, Modifier.weight(1f), color = p.textSecondary)
                TextButton(onClick = { round++ }) { Text(stringResource(Res.string.router_refresh)) }
            }
        }
        when (spec.kind) {
            KIND_ROUTER -> {
                val list = probe.listing
                val all = dir.areas.flatMap { dir.entries(it.page, domains) }
                item {
                    KitStoreRowLine(Modifier.testTag(McpTags.LIVE)) {
                        val answered = !probe.asking && up != null
                        Text("●", Modifier.padding(end = KitStoreRow.gap), color = if (answered) KitStoreRow.UP else if (probe.asking) p.textSecondary else KitStoreRow.BAD)
                        val line = when {
                            probe.asking -> stringResource(Res.string.mcp_checking)
                            up == null -> stringResource(Res.string.mcp_no_answer) + if (probe.failure.isEmpty()) "" else " (" + probe.failure + ")"
                            else -> stringResource(Res.string.mcp_answered, age.toInt()) +
                                if (list == null) "" else " · " + stringResource(Res.string.mcp_live_counts, list.servers.size, list.tools)
                        }
                        Wrapped(line, Modifier.weight(1f), color = p.textSecondary)
                        TextButton(onClick = { round++ }) { Text(stringResource(Res.string.mcp_check_again)) }
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = KitStoreRow.padH)) {
                        Text(dir.router.note, color = p.textPrimary)
                        KitStoreCaption(dir.router.name + " · " + dir.router.tools.joinToString(" · "), color = p.textSecondary, mono = true)
                    }
                }
                item {
                    val labels = listOf(
                        stringResource(Res.string.mcp_tab_connected, list?.servers?.size ?: 0),
                        stringResource(Res.string.mcp_tab_market, list?.offered?.size ?: 0),
                        stringResource(Res.string.mcp_tab_routes, all.size),
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.gap)) {
                        labels.forEachIndexed { i, label ->
                            TextButton(onClick = { tab = i }, modifier = Modifier.weight(1f).testTag(McpTags.TAB + i).background(if (tab == i) p.accent else Color.Transparent, RoundedCornerShape(8.dp))) {
                                Text(label, color = if (tab == i) Color.White else p.textPrimary, fontSize = KitStoreRow.meta)
                            }
                        }
                    }
                }
                when (tab) {
                    0 -> {
                        item { Section(stringResource(Res.string.mcp_connected_head)) }
                        items(list?.servers.orEmpty(), key = { "s/" + it.name }) { s ->
                            Column(Modifier.testTag(McpTags.SERVER + s.name).clickable { toggle("s/" + s.name) }) {
                                KitStoreRowLine {
                                    Text("●", Modifier.padding(end = KitStoreRow.gap), color = if (s.down > 0) KitStoreRow.UPDATE else KitStoreRow.UP)
                                    Column(Modifier.weight(1f)) {
                                        KitStoreName(s.name, color = p.textPrimary)
                                        if (s.aliases.isNotEmpty()) KitStoreCaption(s.aliases.joinToString(" · "), color = p.textSecondary)
                                    }
                                    KitStoreCaption(stringResource(Res.string.mcp_tool_count, s.tools), color = p.accent, mono = true)
                                }
                                if ("s/" + s.name in opened) Column(Modifier.padding(horizontal = KitStoreRow.padH)) {
                                    Wrapped(s.description, color = p.textPrimary)
                                    if (s.down > 0) KitStoreCaption(stringResource(Res.string.mcp_addresses_down, s.down, s.addresses), color = KitStoreRow.UPDATE)
                                    Wrapped(stringResource(Res.string.mcp_auth, dir.router.auth), color = p.textSecondary)
                                }
                            }
                        }
                        dir.denied.forEach { (name, why) -> item { Wrapped(stringResource(Res.string.mcp_denied_line, name, why), Modifier.padding(horizontal = KitStoreRow.padH), color = KitStoreRow.BAD) } }
                    }
                    1 -> {
                        item { Section(stringResource(Res.string.mcp_market_head)) }
                        item {
                            OutlinedTextField(
                                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag(McpTags.FILTER),
                                singleLine = true, label = { Text(stringResource(Res.string.mcp_filter_market)) },
                            )
                        }
                        item {
                            val offered = list?.offered.orEmpty()
                            fun n(state: String) = offered.count { it.state == state }
                            FlowRow(Modifier.padding(horizontal = KitStoreRow.padH)) {
                                listOf(
                                    "" to stringResource(Res.string.mcp_chip_all, offered.size),
                                    "needs_login" to stringResource(Res.string.mcp_chip_needs_login, n("needs_login")),
                                    "no_endpoint" to stringResource(Res.string.mcp_chip_no_endpoint, n("no_endpoint")),
                                    "down" to stringResource(Res.string.mcp_chip_down, n("down")),
                                ).forEach { (state, label) -> Chip(if (chip == state) "✓ $label" else label, Modifier.testTag(McpTags.CHIP + state), onClick = { chip = state }) }
                            }
                        }
                        val shelves = list?.let { dir.shelves(it, query, chip) }.orEmpty()
                        if (shelves.isEmpty()) item { Section(stringResource(Res.string.mcp_no_match)) }
                        shelves.forEach { shelf ->
                            item(key = "c/" + shelf.name) { Section((shelf.icon + " " + shelf.name).trim() + "  " + shelf.entries.size) }
                            items(shelf.entries, key = { "m/" + it.first.via }) { (m, icon) ->
                                MarketRow(m, icon, "m/" + m.via in opened, src.openVault) { toggle("m/" + m.via) }
                            }
                        }
                    }
                    else -> {
                        item { Section(stringResource(Res.string.mcp_routes_to)) }
                        items(dir.areas, key = { it.page }) { a ->
                            val t = dir.totals(dir.entries(a.page, domains), up, why)
                            KitStoreRowLine(Modifier.testTag(McpTags.AREA + a.page), onClick = { onOpen(a.page) }) {
                                KitStoreName(a.icon + " " + a.label, Modifier.weight(1f), color = p.textPrimary)
                                LinearProgressIndicator({ if (t.total == 0) 0f else t.connected.toFloat() / t.total }, Modifier.width(64.dp).padding(end = KitStoreRow.gap), color = KitStoreRow.UP)
                                KitStoreCaption("${t.connected} / ${t.total}", color = p.textPrimary, mono = true)
                            }
                        }
                        item { Section(stringResource(Res.string.mcp_status)) }
                        item {
                            Column(Modifier.padding(horizontal = KitStoreRow.padH)) {
                                Text(stringResource(Res.string.mcp_status_line, dir.totals(all, up, why).connected, list?.offered?.size ?: 0, dir.denied.size), color = p.textPrimary)
                                KitStoreCaption(counts(dir, all, up, why), color = p.textSecondary)
                                dir.denied.forEach { (name, why) -> KitStoreCaption("$name: $why", color = KitStoreRow.BAD) }
                                KitStoreCaption(stringResource(Res.string.mcp_auth, dir.router.auth), color = p.textSecondary)
                            }
                        }
                    }
                }
            }
            KIND_PUBLIC_TOOLS -> {
                item {
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).testTag(McpTags.FILTER),
                        singleLine = true, label = { Text(stringResource(Res.string.mcp_filter)) },
                    )
                }
                val shown = dir.filter(query)
                if (shown.isEmpty()) item { Section(stringResource(Res.string.mcp_no_match)) }
                shown.forEach { c ->
                    val t = dir.totals(c.companies, up, why)
                    item(key = c.name) { Section(c.icon + " " + c.name + "  " + stringResource(Res.string.mcp_category_count, t.connected, t.total, c.services.size)) }
                    item { KitStoreCaption(stringResource(Res.string.mcp_upstreams), Modifier.padding(horizontal = KitStoreRow.padH), color = p.textSecondary) }
                    items(c.companies, key = { c.name + "/" + it.name }) { EntryRow(it, dir.state(it, up, why)) }
                    item {
                        Column(Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.gap)) {
                            KitStoreCaption(stringResource(Res.string.mcp_services), color = p.textSecondary)
                            FlowRow { c.services.forEach { Chip(it) } }
                        }
                    }
                }
            }
            KIND_PUBLIC_KGS -> cgcs?.rowGroups()?.forEach { g ->
                item { Section(g.label) }
                g.pages.forEach { domain ->
                    item { KitStoreCaption(domain.label, Modifier.padding(horizontal = KitStoreRow.padH), color = p.textSecondary) }
                    items(dir.publicKgs[domain.id].orEmpty(), key = { domain.id + "/" + it.name }) { EntryRow(it, dir.state(it, up, why)) }
                }
            }
            AiData.KIND_ROWS -> items(dir.cloudyTools, key = { it.name }) { EntryRow(it, dir.state(it, up, why)) }
            AiData.KIND_KG -> {
                items(dir.cloudyKgs, key = { it.name }) { EntryRow(it, dir.state(it, up, why)) }
                cgcs?.rowGroups()?.forEach { g ->
                    item { Section(g.label) }
                    item {
                        FlowRow(Modifier.padding(horizontal = KitStoreRow.padH)) {
                            g.pages.forEach { d -> Chip(d.label, Modifier.testTag(McpTags.DOMAIN + d.id), onClick = { onOpen(d.id) }) }
                        }
                    }
                }
                item { Section(stringResource(Res.string.mcp_kg_homes)) }
            }
            KIND_MINE -> items(dir.me, key = { it.name }) { EntryRow(it, dir.state(it, up, why)) }
        }
        // the former MCP-Tools list (rows) and MCP-KG list (kg homes): every group and row still here
        (rows + kgHomes).forEach { g ->
            item { Section(g.title) }
            items(g.rows) { r ->
                KitStoreRowLine {
                    Column(Modifier.weight(1f)) {
                        KitStoreName(r.title, color = p.textPrimary)
                        if (r.caption.isNotEmpty()) KitStoreCaption(r.caption, color = p.textSecondary)
                    }
                    if (r.end.isNotEmpty()) KitStoreCaption(r.end, Modifier.padding(start = KitStoreRow.gap), color = p.textPrimary, mono = true)
                }
            }
        }
    }
}

private fun areaOf(kind: String): String = when (kind) {
    KIND_PUBLIC_TOOLS -> McpDirectory.AREA_PUBLIC_TOOLS
    KIND_PUBLIC_KGS -> McpDirectory.AREA_PUBLIC_KGS
    AiData.KIND_ROWS -> McpDirectory.AREA_CLOUDY_TOOLS
    AiData.KIND_KG -> McpDirectory.AREA_CLOUDY_KGS
    KIND_MINE -> McpDirectory.AREA_ME
    else -> ""
}

/** "N connected · N not connected · N denied" of [entries]; the router page counts all its areas. */
@Composable
private fun counts(dir: McpDirectory, entries: List<McpEntry>, up: Set<String>?, why: Map<String, String>): String {
    val t = dir.totals(entries.ifEmpty { dir.areas.flatMap { dir.entries(it.page, Decl.cgcs?.pages?.map { p -> p.id }.orEmpty()) } }, up, why)
    return stringResource(Res.string.mcp_connected, t.connected) + " · " + stringResource(Res.string.mcp_not_connected, t.notConnected) +
        " · " + stringResource(Res.string.mcp_needs_login, t.needsLogin) + " · " + stringResource(Res.string.mcp_no_endpoint, t.noEndpoint) +
        " · " + stringResource(Res.string.mcp_denied, t.denied)
}

@Composable
private fun Section(text: String) {
    val p = LocalKitPalette.current
    KitStoreName(text, Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.gap), color = p.accent)
}

@Composable
private fun EntryRow(e: McpEntry, state: LinkState) {
    val p = LocalKitPalette.current
    val (dot, color) = when (state) {
        LinkState.CONNECTED -> "●" to KitStoreRow.UP
        LinkState.NOT_CONNECTED -> "○" to p.textSecondary
        LinkState.DENIED -> "⊘" to KitStoreRow.BAD
        LinkState.UNKNOWN -> "◌" to p.textSecondary
        LinkState.NEEDS_LOGIN -> "◐" to p.accent
        LinkState.NO_ENDPOINT -> "–" to p.textSecondary
    }
    KitStoreRowLine(Modifier.testTag(McpTags.ENTRY + e.name)) {
        Text(dot, Modifier.padding(end = KitStoreRow.gap), color = color)
        Column(Modifier.weight(1f)) {
            KitStoreName((e.icon + " " + e.name).trim(), color = p.textPrimary)
            if (e.desc.isNotEmpty()) Text(e.desc, color = p.textSecondary, fontSize = KitStoreRow.caption)
        }
    }
}

/** One marketplace entry: its state pill and, opened, how to connect it, where its endpoint is published and Connect. */
@Composable
private fun MarketRow(m: McpMarket, icon: String, open: Boolean, openVault: (() -> Unit)?, onToggle: () -> Unit) {
    val p = LocalKitPalette.current
    val (pill, color) = when (m.state) {
        "needs_login" -> stringResource(Res.string.mcp_pill_needs_login) to KitStoreRow.UPDATE
        "no_endpoint" -> stringResource(Res.string.mcp_pill_no_endpoint) to p.textSecondary
        else -> stringResource(Res.string.mcp_pill_down) to KitStoreRow.BAD
    }
    Column(Modifier.testTag(McpTags.ENTRY + m.name).clickable(onClick = onToggle)) {
        KitStoreRowLine {
            Column(Modifier.weight(1f)) {
                KitStoreName((icon + " " + m.name).trim(), color = p.textPrimary)
                if (m.description.isNotEmpty()) Text(m.description, color = p.textSecondary, fontSize = KitStoreRow.caption)
            }
            Text(pill, Modifier.border(1.dp, color, RoundedCornerShape(50)).padding(horizontal = KitStoreRow.gap), color = color, fontSize = KitStoreRow.caption)
        }
        if (open) Column(Modifier.padding(horizontal = KitStoreRow.padH)) {
            Wrapped(m.connect, color = p.textPrimary)
            if (m.source.isNotEmpty()) Wrapped(stringResource(Res.string.mcp_source, m.source), color = p.textSecondary)
            if (openVault != null && m.state == "needs_login") TextButton(onClick = openVault) { Text(stringResource(Res.string.mcp_connect)) }
        }
    }
}

/** A caption that wraps (KitStoreCaption is one line). */
@Composable
private fun Wrapped(text: String, modifier: Modifier = Modifier, color: Color) = Text(text, modifier, color = color, fontSize = KitStoreRow.caption)

@Composable
private fun Chip(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val p = LocalKitPalette.current
    val box = Modifier.padding(KitStoreRow.tight).border(1.dp, KitStoreRow.RULE, RoundedCornerShape(8.dp))
    if (onClick != null) TextButton(onClick = onClick, modifier = modifier.then(box)) { Text(text, color = p.textPrimary, fontSize = KitStoreRow.caption) }
    else Text(text, modifier.then(box).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight), color = p.textPrimary, fontSize = KitStoreRow.caption)
}
