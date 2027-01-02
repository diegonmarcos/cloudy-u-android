package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * #2333 AGI > Context: Plugins | Agents | Skills | Rules | MCPs | Hooks, drawn from the generated catalog
 * (data/fleet/agi-context.json, #2332, the served dataset agi-context). Schema: the c3-infra plugin's rules/plugin-profiles.md.
 */

private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.toString() != "null" }?.contentOrNull.orEmpty()
private fun JsonObject.o(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
private fun JsonObject.w(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

object AgiCatalog {
    const val DATASET = "agi-context"
    val PROFILE_TABS = listOf("orchestration" to "Orchestration", "agent" to "Agent", "shared" to "Shared", "packs" to "Packs", "all" to "All")
    val PAGES = setOf("agi_ctx_plugins", "agi_ctx_agents", "agi_ctx_skills", "agi_ctx_rules", "agi_ctx_mcps", "agi_ctx_hooks")
    const val UNCATEGORISED = "Uncategorised"

    fun parse(text: String?): JsonObject? = text?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    fun items(catalog: JsonObject?, kind: String) = catalog?.o("items").orEmpty().filter { it.s("kind") == kind }

    /** The profile filter: "all" keeps everything; a row naming several profiles (a fleet agent) is under each of them. */
    fun inProfile(profile: String, tab: String) = tab == "all" || Regex("\\b$tab\\b").containsMatchIn(profile)

    fun matches(row: JsonObject, query: String) = query.isBlank() || row.values.joinToString(" ") { it.toString() }.contains(query.trim(), ignoreCase = true)

    fun filter(rows: List<JsonObject>, tab: String, query: String) = rows.filter { inProfile(it.s("profile"), tab) && matches(it, query) }

    fun counts(rows: List<JsonObject>, query: String) = PROFILE_TABS.associate { (id, _) -> id to filter(rows, id, query).size }

    /** Hooks by declared category, in the catalog's order; a hook without a known category is listed last, never dropped. */
    fun hookGroups(catalog: JsonObject?, rows: List<JsonObject>): List<Pair<Pair<String, String>, List<JsonObject>>> {
        val cats = catalog?.o("categories").orEmpty().map { it.s("id") to it.s("purpose") }
        val known = cats.map { it.first }.toSet()
        val groups = cats.map { c -> c to rows.filter { it.s("category") == c.first } }
        return (groups + ((UNCATEGORISED to "no category declared in profiles.json") to rows.filter { it.s("category") !in known })).filter { it.second.isNotEmpty() }
    }

    fun syncLine(catalog: JsonObject?): String {
        val s = catalog?.get("mirror_sync") as? JsonObject ?: return "repos in sync: no check has run"
        val skipped = (s.s("total").toIntOrNull() ?: 0) - (s.s("checked").toIntOrNull() ?: 0)
        return "repos in sync ${s.s("in_sync")}/${s.s("checked")}" + (if (skipped > 0) " ($skipped not reachable)" else "") +
            (if (s.w("drifted").isNotEmpty()) " \u00B7 drifted: ${s.w("drifted").joinToString(", ")}" else "") + " \u00B7 checked ${s.s("checked_at")}"
    }

    /** Live counts of one agent name, from the sessions Stores > Agents reads; null sessions = not read, said so rather than shown as zero. */
    fun liveLine(sessions: List<StoresAgents.Session>?, key: String, nowS: Long): String {
        if (sessions == null) return "live: not read yet"
        val mine = sessions.filter { it.agent == key }
        if (mine.isEmpty()) return "live: the tracker reports no $key session"
        val states = mine.map { it.state } + mine.flatMap { s -> s.subagents.map { it.state } }
        val last = mine.maxOf { it.lastActivity }
        return "live ($key): ${states.count { it == "active" }} active \u00B7 ${states.count { it == "idle" }} idle \u00B7 last activity ${StoresBoard.agoS(nowS, last)}"
    }
}

object AgiContextTags {
    fun tab(id: String) = "agi_tab_$id"
    fun row(id: String) = "agi_ctx_$id"
    fun group(id: String) = "agi_group_$id"
    const val SEARCH = "agi_search"
    const val SYNC = "agi_sync"
    const val ARCHIVED = "agi_archived"
}

@Composable
private fun Card(key: String, title: String, badge: String, lines: List<String>, mono: String = "", alarm: Boolean = false, onClick: (() -> Unit)? = null) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).background(p.surface, shape)
        .border(1.dp, if (alarm) Color.Red else p.hairline, shape).then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
        .padding(KitStoreRow.gap).testTag(AgiContextTags.row(key))) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = if (alarm) Color.Red else p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (badge.isNotBlank()) Text(badge, color = p.accent, fontSize = KitStoreRow.caption, fontWeight = FontWeight.Bold)
        }
        lines.filter { it.isNotBlank() }.forEach { Text(it, color = p.textSecondary, fontSize = KitStoreRow.caption) }
        if (mono.isNotBlank()) Text(mono, color = p.textSecondary, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace)
    }
}

private fun LazyListScope.empty(what: String) = item { HrNote("No data: $what", AgiTags.NO_DATA) }

@Composable
private fun ItemCard(i: JsonObject, open: Set<String>, toggle: (String) -> Unit) {
    val id = i.s("id")
    val shown = id in open
    val more = mutableListOf<String>()
    var mono = ""
    val lines = when (i.s("kind")) {
        "skill" -> {
            if (shown) more += "Sections: " + i.w("headings").joinToString(" \u00B7 ")
            listOf("plugin ${i.s("plugin")}" + i.s("pack").let { if (it.isBlank()) "" else " \u00B7 pack $it" }, "When: " + i.s("description"))
        }
        "rule" -> listOf(i.s("why").let { if (it.isBlank()) "" else "Why: $it" }, i.s("guard").let { if (it.isBlank()) "" else "Guard: $it" }, i.s("source"))
        "agent" -> listOf(i.s("description"), "model ${i.s("model")} \u00B7 start budget ${i.s("start_tokens")} tokens", "tools " + i.w("tools").joinToString(", "))
        "hook" -> {
            if (shown) mono = i.s("header").ifBlank { "no header comment in the script" }
            listOf(i.s("description"), i.w("events").joinToString(", ") + i.s("matcher").let { if (it.isBlank()) "" else " [$it]" },
                i.s("script") + " \u00B7 timeout " + i.s("timeout").let { if (it.isBlank()) "default" else "${it}s" }, i.s("blocks_or_posts"),
                "wired in " + i.w("wired_in").joinToString(", ").ifBlank { "nothing" })
        }
        "tool" -> listOf(i.s("description"), i.s("source"), "last deploy " + i.s("last_deploy").ifBlank { "unknown" })
        else -> listOf(i.s("description"), i.s("source"))
    }
    val badge = i.s("profile") + if (i.s("hard") == "true") " \u00B7 HARD" else ""
    val title = if (i.s("kind") == "rule" && i.s("hard") == "true") "${i.s("description")}: ${i.s("name")}" else i.s("name")
    Card(id, title, badge, lines + more, mono) { toggle(id) }
}

/** One Context page: profile tabs with counts, a search field, then the rows of its kind. */
@Composable
fun AgiContextScreen(id: String, page: JsonObject, catalog: JsonObject?, mcp: List<C3Mcp.Server>, sessions: List<StoresAgents.Session>?, nowS: Long, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    var tab by rememberSaveable(id) { mutableStateOf("all") }
    var query by rememberSaveable(id) { mutableStateOf("") }
    var opened by rememberSaveable(id) { mutableStateOf("") }   // newline-joined ids of opened rows and closed groups
    val open = opened.split('\n').filter { it.isNotBlank() }.toSet()
    fun toggle(key: String) { opened = (if (key in open) open - key else open + key).joinToString("\n") }
    val kind = page.s("kind")
    val rows = when (kind) {
        "agi_ctx_plugins" -> catalog?.o("plugins").orEmpty()
        "agi_ctx_agents" -> catalog?.o("fleet_agents").orEmpty() + AgiCatalog.items(catalog, "agent")
        "agi_ctx_skills" -> AgiCatalog.items(catalog, "skill")
        "agi_ctx_rules" -> AgiCatalog.items(catalog, "rule")
        "agi_ctx_mcps" -> AgiCatalog.items(catalog, "mcp")
        else -> AgiCatalog.items(catalog, "hook")
    }
    val counts = AgiCatalog.counts(rows, query)
    val shown = AgiCatalog.filter(rows, tab, query)

    LazyColumn(Modifier.fillMaxSize().testTag(AgiTags.page(id))) {
        item { HrTitle(page.s("label")) }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH)) {
                AgiCatalog.PROFILE_TABS.forEach { (t, label) ->
                    Text("$label ${counts[t]}", color = if (t == tab) p.accent else p.textSecondary, fontSize = KitStoreRow.body,
                        fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clickable { tab = t }.padding(KitStoreRow.gap).testTag(AgiContextTags.tab(t)))
                }
            }
        }
        item {
            val shape = RoundedCornerShape(KitStoreRow.gap)
            Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).border(1.dp, p.hairline, shape).padding(KitStoreRow.gap)) {
                if (query.isEmpty()) Text("Search", color = p.textSecondary, fontSize = KitStoreRow.caption)
                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitStoreRow.body),
                    cursorBrush = SolidColor(p.accent), modifier = Modifier.fillMaxWidth().testTag(AgiContextTags.SEARCH))
            }
        }
        if (catalog == null) empty("the agi-context dataset is not synced yet (served by Cloud Store)")
        when (kind) {
            "agi_ctx_plugins" -> {
                item { Card(AgiContextTags.SYNC, AgiCatalog.syncLine(catalog), "", emptyList()) }
                val tools = AgiCatalog.filter(AgiCatalog.items(catalog, "tool"), tab, query)
                if (tools.isNotEmpty()) {
                    item { HrTitle("Tools", "${tools.size}") }
                    tools.forEach { i -> item { ItemCard(i, open, ::toggle) } }
                    item { HrTitle("Plugins", "${shown.size}") }
                }
                shown.forEach { pl ->
                    val key = "${pl.s("name")}_${pl.s("profile")}"
                    val c = pl["counts"] as? JsonObject
                    item {
                        Card(key, pl.s("name") + " " + pl.s("version"), pl.s("profile"), listOf(pl.s("description"),
                            listOf("agents", "skills", "rules", "hooks", "mcps").joinToString(" \u00B7 ") { "$it ${c?.s(it) ?: "0"}" },
                            pl.s("source"), "last deploy " + pl.s("last_deploy").ifBlank { "unknown" })) { toggle(key) }
                    }
                    if (key in open) listOf("agent", "skill", "rule", "hook", "mcp").forEach { k ->
                        val mine = AgiCatalog.items(catalog, k).filter { it.s("plugin") == pl.s("name") && it.s("profile") == pl.s("profile") && AgiCatalog.matches(it, query) }
                        if (mine.isNotEmpty()) {
                            item { HrTitle("${k}s", "${mine.size}") }
                            mine.forEach { i -> item { ItemCard(i, open, ::toggle) } }
                        }
                    }
                }
                val archived = catalog?.o("archived").orEmpty()
                item { Card(AgiContextTags.ARCHIVED, "Archived (${archived.size})", "", listOf("folded into the profiles; tap to see where each went")) { toggle("archived") } }
                if ("archived" in open) archived.forEach { a ->
                    item { Card("archived_${a.s("name")}", a.s("name") + " " + a.s("version"), "archived", listOf(a.s("description"), "Mapped to: " + a.s("mapped_to"))) }
                }
            }
            "agi_ctx_agents" -> {
                val fleet = shown.filter { it.s("kind") != "agent" }
                val types = shown.filter { it.s("kind") == "agent" }
                item { HrTitle("Agents", "${fleet.size} harnesses, from the fleet declarations") }
                if (fleet.isEmpty()) empty("no agent matches")
                fleet.forEach { a ->
                    val key = a.s("id")
                    val t = a["tracker"] as? JsonObject
                    val agent = a.s("agent_key")
                    item {
                        Card(key, a.s("name"), a.s("profile"), listOf("harness ${a.s("harness")} \u00B7 provider ${a.s("provider")} \u00B7 model ${a.s("model")}",
                            "runs on ${a.s("location")}" + a.s("container").let { if (it.isBlank()) "" else " \u00B7 container $it" },
                            "plugin wiring: ${a.s("plugin_wiring")}",
                            "tracker: " + (if (t?.s("covered") == "true") "covered" else "NOT covered") + " (${t?.s("evidence")})",
                            AgiCatalog.liveLine(sessions, agent, nowS))) { toggle(key) }
                    }
                    if (key in open) {
                        val mine = sessions.orEmpty().filter { it.agent == agent }.sortedByDescending { it.lastActivity }
                        item { Card("detail_$key", "Detail", "", listOf(a.s("description"))) }
                        mine.forEach { s ->
                            val r = StoresAgents.row(s, nowS)
                            item { Card("live_${key}_${s.id}", r.title, s.state, listOf(r.reason)) }
                        }
                        item { LinkRow("Stores > Agents: live list", "page:agi/agi_agents_active", onOpen) }
                    }
                }
                item { HrTitle("Agent types", "the definitions the plugin ships") }
                if (types.isEmpty()) empty("no agent type matches")
                types.forEach { i -> item { ItemCard(i, open, ::toggle) } }
            }
            "agi_ctx_mcps" -> {
                item { HrTitle("Servers", "${mcp.size}") }
                if (mcp.isEmpty()) empty("no MCP server is declared")
                mcp.filter { query.isBlank() || "${it.name} ${it.endpoint}".contains(query, true) }.forEach { s ->
                    item { Card("mcp_${s.name}", s.name, "", listOf(s.endpoint, "auth ${s.auth}", "${s.toolsCount} tools \u00B7 api ${s.api}")) }
                }
                item { HrTitle("Loading", "which profile loads what, with the declared tool counts and token cost") }
                shown.forEach { i ->
                    item {
                        Card(i.s("id"), i.s("name"), i.s("profile"), listOf(i.s("description"), "loaded by " + i.w("loaded_by").joinToString(", "),
                            if (i.s("tools_count").isBlank()) "" else "${i.s("tools_count")} tools \u00B7 ${i.s("token_cost")} tokens"))
                    }
                }
            }
            "agi_ctx_hooks" -> {
                val groups = AgiCatalog.hookGroups(catalog, shown)
                if (groups.isEmpty()) empty("no hook matches")
                groups.forEach { (cat, hooks) ->
                    val key = "group_${cat.first}"
                    val closed = key in open
                    val bad = cat.first == AgiCatalog.UNCATEGORISED
                    item {
                        Card(AgiContextTags.group(cat.first), (if (closed) "\u25B8 " else "\u25BE ") + cat.first.replaceFirstChar { it.uppercase() } + " ${hooks.size}",
                            "", listOf(cat.second), alarm = bad) { toggle(key) }
                    }
                    if (!closed) hooks.sortedBy { it.w("events").firstOrNull().orEmpty() }.forEach { i -> item { ItemCard(i, open, ::toggle) } }
                }
            }
            else -> {
                if (shown.isEmpty()) empty("nothing matches")
                shown.forEach { i -> item { ItemCard(i, open, ::toggle) } }
            }
        }
        page.o("links").forEach { l -> item { LinkRow(l.s("label"), l.s("target"), onOpen) } }
    }
}

@Composable
private fun LinkRow(label: String, target: String, onOpen: (String) -> Unit) {
    Text("$label  \u203A", color = LocalKitPalette.current.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().clickable { onOpen(target) }.padding(KitStoreRow.padH).testTag(AgiTags.link(target)))
}
