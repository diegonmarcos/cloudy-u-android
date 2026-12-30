package com.diegonmarcos.cloudstore

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.PlatformTarget
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.appstore.FleetManifest
import com.diegonmarcos.superapp.appstore.StoreCataloguePage
import com.diegonmarcos.superapp.appstore.StoreDoc
import com.diegonmarcos.superapp.appstore.StoreDocuments
import com.diegonmarcos.superapp.appstore.StoreFacts
import com.diegonmarcos.superapp.appstore.StoreFactsPage
import com.diegonmarcos.superapp.appstore.StoreFleetSearchPage
import com.diegonmarcos.superapp.appstore.StoreLoaded
import com.diegonmarcos.superapp.appstore.StoreReleasesPage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The page [page] of [section]. A page is drawn from a published document or from the app's own declaration; only what a browser cannot do at
 * all (the phone's installer, packages, storage, torrent engine and loopback MCP) says so, each with its own reason.
 */
@Composable
internal fun StorePageContent(section: String, page: String?, docs: StoreDocuments, platform: AppPlatform) {
    val open: (String) -> Unit = { platform.actions.openUrl(it) }
    // #2484 Settings > Source: in a browser the selected kind is the web build (no APK can be chosen there)
    val preferWeb = platform.target == PlatformTarget.BROWSER
    @Composable
    fun facts(doc: StoreDoc, summary: String, rows: (String) -> List<StoreFacts.Fact>) =
        StoreLoaded(docs, doc, { rows(it) }) { StoreFactsPage(it, summary, open) }
    @Composable
    fun declared(name: String, summary: String) {
        val rows = remember(name) { declarationFacts(platform.docs.require(name)) }
        StoreFactsPage(rows, summary, open)
    }
    when (if (section == "settings") "settings/$page" else page ?: section) {
        "releases" -> StoreReleasesPage(docs, preferWeb, open)
        "queue" -> KitUnavailable("Queue", "Downloads and installs run in the phone's package installer.")
        "workflow", "apps" -> facts(StoreDoc.RUNS, "App Ship runs") { text -> StoreFacts.runs(text).filter { it.title.startsWith("Ship") } }
        "running" -> facts(StoreDoc.RUNS, "Runs queued or in progress") { text -> StoreFacts.runs(text).filter { it.subtitle.startsWith("queued") || it.subtitle.startsWith("in_progress") || it.subtitle.startsWith("pending") } }
        "builds" -> facts(StoreDoc.RUNS, "Finished runs") { text -> StoreFacts.runs(text).filter { it.subtitle.startsWith("success") || it.subtitle.startsWith("failure") || it.subtitle.startsWith("cancelled") } }
        "commit" -> facts(StoreDoc.COMMITS, "Commits on main", StoreFacts::commits)
        "repos" -> facts(StoreDoc.FLEET, "Source of each app") { text ->
            FleetManifest.parse(text)?.storeApps.orEmpty().filter { it.repoUrl.isNotEmpty() }.map { StoreFacts.Fact(it.displayName, it.repoUrl, it.repoUrl) }
        }
        "drive", "overview", "processes" -> KitUnavailable("Drive", "This page measures the storage and processes of the phone it runs on.")
        "installed" -> KitUnavailable("Installed", "Only a phone can list the apps installed on it.")
        "declared" -> facts(StoreDoc.DECLARED_APPS, "Apps the SuperApp declares", StoreFacts::declaredApps)
        "search-cloudy" -> StoreFleetSearchPage(docs, preferWeb, open)
        "search-android" -> StoreCataloguePage(docs, emptyMap(), open)
        "search-games" -> StoreCataloguePage(docs, mapOf("category" to "games"), open)
        "search-torrent" -> KitUnavailable("Torrent search", "Torrent indexers are searched by the engine on the phone.")
        "torrent" -> KitUnavailable("Torrent", "Downloading and seeding run the BitTorrent engine on the phone.")
        "mesh" -> facts(StoreDoc.IPC, "Apps of the mesh", StoreFacts::members)
        "mcp" -> KitUnavailable("MCP (device)", "The device MCP answers on the phone's own loopback.")
        "apis" -> facts(StoreDoc.IPC, "Operations the apps offer") { StoreFacts.endpoints(it, setOf("op")) }
        "ipc" -> facts(StoreDoc.IPC, "IPC door, shared and component endpoints") { StoreFacts.door(it) + StoreFacts.endpoints(it, StoreFacts.kinds(it).toSet() - "op") }
        "identity" -> facts(StoreDoc.IDENTITY, "Linux identity groups", StoreFacts::identities)
        "android" -> declared("perms", "Grants Cloud Store asks on the phone")
        "settings/data" -> declared("downloads", "Download engine")
        "settings/phone" -> declared("auto_update", "Automatic updates")
        "settings/torrent" -> StoreFactsPage(listOf(StoreFacts.Fact("Network rule", fleetString("torrent_rule_line"))), "Torrent", open)
        "settings/about" -> declared("about", "Cloud Store")
        else -> KitUnavailable(page ?: section, "No page of this name is declared.")
    }
}

/** A declaration's entries as rows: its keys, each with what it holds. */
internal fun declarationFacts(text: String): List<StoreFacts.Fact> {
    fun words(e: JsonElement): String = when (e) {
        is JsonPrimitive -> e.content
        is JsonArray -> e.joinToString("\n") { words(it) }
        is JsonObject -> e.entries.filter { !it.key.startsWith("_") }.joinToString(" · ") { "${it.key}: ${words(it.value)}" }
    }
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
    return root.entries.filter { !it.key.startsWith("_") }.map { StoreFacts.Fact(it.key, words(it.value)) }
}
