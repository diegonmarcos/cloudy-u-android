@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.border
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
}

/** The page kinds of assets/ai/pages.json these screens draw (`rows` and `kg` too, when they name the directory). */
const val KIND_ROUTER = "router_mcp"
const val KIND_PUBLIC_TOOLS = "public_tools"
const val KIND_PUBLIC_KGS = "public_kgs"
const val KIND_MINE = "mine"

/** What the router's last probe said: [up] null and [asking] false = no answer. */
private data class Probe(val up: Set<String>?, val asking: Boolean, val why: Map<String, String> = emptyMap(), val failure: String = "")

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
        value = Probe(McpDirectory.probed(body, dir.router.name), false, McpDirectory.vias(body), McpDirectory.failure(body))
    }
    val up = probe.up
    val why = probe.why
    val cgcs = Decl.cgcs
    val domains = cgcs?.pages?.map { it.id }.orEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    val rows: List<AiGroup> = remember(spec, served) { spec.sources.flatMap { s -> AiData.groups(src.asset(s.asset), s.groups) } }
    val kgHomes: List<AiGroup> = remember(spec.kind) { if (spec.kind == AiData.KIND_KG) src.design().let { AiData.kgGroups(it.mcpBuckets, it.kgStoreTabs) } else emptyList() }

    LazyColumn(Modifier.fillMaxSize().testTag(McpTags.PAGE)) {
        item {
            KitStoreRowLine {
                val word = if (probe.asking) Res.string.mcp_checking else if (up == null) Res.string.mcp_no_answer else null
                val cause = if (!probe.asking && probe.failure.isNotEmpty()) " (" + probe.failure + ")" else ""
                KitStoreCaption((word?.let { stringResource(it) } ?: counts(dir, dir.entries(areaOf(spec.kind), domains), up, why)) + cause, Modifier.weight(1f), color = p.textSecondary)
                TextButton(onClick = { round++ }) { Text(stringResource(Res.string.router_refresh)) }
            }
        }
        when (spec.kind) {
            KIND_ROUTER -> {
                item {
                    Column(Modifier.padding(horizontal = KitStoreRow.padH)) {
                        Text(dir.router.note, color = p.textPrimary)
                        KitStoreCaption(dir.router.name + " · " + dir.router.tools.joinToString(" · "), color = p.textSecondary, mono = true)
                    }
                }
                item { Section(stringResource(Res.string.mcp_routes_to)) }
                items(dir.areas, key = { it.page }) { a ->
                    val t = dir.totals(dir.entries(a.page, domains), up, why)
                    KitStoreRowLine(Modifier.testTag(McpTags.AREA + a.page), onClick = { onOpen(a.page) }) {
                        KitStoreName(a.icon + " " + a.label, Modifier.weight(1f), color = p.textPrimary)
                        KitStoreCaption("${t.connected} / ${t.total}", color = p.textPrimary, mono = true)
                    }
                }
                item { Section(stringResource(Res.string.mcp_status)) }
                item {
                    Column(Modifier.padding(horizontal = KitStoreRow.padH)) {
                        Text(counts(dir, dir.areas.flatMap { dir.entries(it.page, domains) }, up, why), color = p.textPrimary)
                        dir.denied.forEach { (name, why) -> KitStoreCaption("$name: $why", color = KitStoreRow.BAD) }
                        KitStoreCaption(stringResource(Res.string.mcp_auth, dir.router.auth), color = p.textSecondary)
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

@Composable
private fun Chip(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val p = LocalKitPalette.current
    val box = Modifier.padding(KitStoreRow.tight).border(1.dp, KitStoreRow.RULE, RoundedCornerShape(8.dp))
    if (onClick != null) TextButton(onClick = onClick, modifier = modifier.then(box)) { Text(text, color = p.textPrimary, fontSize = KitStoreRow.caption) }
    else Text(text, modifier.then(box).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight), color = p.textPrimary, fontSize = KitStoreRow.caption)
}
