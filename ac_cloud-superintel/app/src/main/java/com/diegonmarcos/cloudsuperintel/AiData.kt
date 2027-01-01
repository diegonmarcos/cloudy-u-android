package com.diegonmarcos.cloudsuperintel

import android.content.Context
import android.net.Uri
import com.diegonmarcos.superapp.ai.AiKgTab
import com.diegonmarcos.superapp.ai.AiMcpBucket
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/* The Android half of [AiData]: where each page's data is read from (Cloud Store, the APK, the SuperApp's account door). */

private val SERVED = mapOf("ai/mcp.json" to "mcp", "ai/plugins.json" to "plugins", Agents.ASSET to Agents.DATASET, ApiAccounts.ASSET to ApiAccounts.DATASET)
/**
 * #1477 (runtime-data guard D1) the agent list and the API accounts (#1939) are served tier-3 datasets too; their cold-start seeds stay
 * at the asset paths they always had (libs:ai AiAgents.load reads agents/agents.json directly), byte copies pinned by ColdStartSeedTest.
 */
private val SEED_AT = mapOf(Agents.DATASET to Agents.ASSET, ApiAccounts.DATASET to ApiAccounts.ASSET)
/** #1566 the APIs and Cost declarations name the private store and the usage endpoints: fleet-private (tier 2) datasets served by the SuperApp's account door (#2159, Cloud Account is retired), never APK assets. */
private val PRIVATE = mapOf("ai/apis.json" to "fleet/superintel-apis", "ai/cost.json" to "fleet/superintel-cost")
/**
 * #1854 The MCP-KG page: the KG MCP servers of the composer's homes (libs:ai ai-design.json mcp.buckets: the servers each picker lists) and
 * the KG-Store sources that are not servers (the tabs' web and source items). Read from the design the composer itself draws, so the page
 * and the chips cannot drift (no baked copy).
 */
fun AiData.kgGroups(buckets: List<AiMcpBucket>, tabs: List<AiKgTab>): List<AiGroup> =
    buckets.map { b -> AiGroup(b.label, b.known.map { AiRow(it, "known server of the " + b.label + " picker", "") }) } +
        AiGroup("KG-Store sources (not servers)", tabs.flatMap { t -> t.items.filter { it.kind != "mcp" }.map { AiRow(it.label, t.label + " · " + it.detail, it.kind) } })

fun AiData.seedPath(dataset: String): String = SEED_AT[dataset] ?: "$SEED_DIR$dataset.json"
fun AiData.seed(ctx: Context, dataset: String): String = runCatching { ctx.assets.open(seedPath(dataset)).bufferedReader().use { it.readText() } }.getOrDefault("")

/** An APK asset (dotfiles), the served dataset of a moved one (the cold-start seed until Cloud Store serves it), or for the two private ones the last-known-good copy of the SuperApp's account door; "" = not served yet (the page says so, never a crash). */
fun AiData.asset(ctx: Context, name: String): String =
    PRIVATE[name]?.let { ds -> runCatching { FleetData.get(ctx, ds) { t -> t } }.getOrNull().orEmpty() } ?: SERVED[name]?.let { ds -> FleetData.get(ctx, ds, own = true) { t -> t } ?: seed(ctx, ds) } ?: ctx.assets.open(name).bufferedReader().use { it.readText() }

/** The served page declaration now (the cold-start seed while not served), and again whenever Cloud Store syncs it. */
fun AiData.readPages(ctx: Context): Map<String, AiPageSpec> = FleetData.get(ctx, PAGES, own = true) { pages(it) } ?: runCatching { pages(seed(ctx, PAGES)) }.getOrDefault(emptyMap())
fun AiData.observePages(ctx: Context): Flow<Map<String, AiPageSpec>?> = FleetData.observe(ctx, PAGES, own = true) { runCatching { pages(it) }.getOrNull() }

/** Fires whenever one of the served row datasets (mcp, plugins) changes, so a rows page redraws. */
fun AiData.observeRows(ctx: Context): Flow<Unit> = merge(*(SERVED.values.map { ds -> FleetData.observe(ctx, ds, own = true) { it }.map { } } + PRIVATE.values.map { ds -> FleetData.observe(ctx, ds) { it }.map { } }).toTypedArray())

/** The SuperApp's accountdata `secret` method as the [PrivateSource]. */
fun PrivateSource.Companion.account(ctx: Context, authority: String, method: String): PrivateSource = PrivateSource { key ->
    runCatching { ctx.contentResolver.call(Uri.parse("content://$authority"), method, key, null) }.getOrNull()
        ?.takeIf { it.getBoolean("ok") }?.getString("value")?.trim()?.takeIf { it.isNotEmpty() }
}
