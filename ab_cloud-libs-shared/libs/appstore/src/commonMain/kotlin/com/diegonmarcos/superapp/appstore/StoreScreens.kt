package com.diegonmarcos.superapp.appstore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitEmptyState
import com.diegonmarcos.superapp.uikit.KitSearchBar
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSegmented
import com.diegonmarcos.superapp.uikit.KitTonalButton
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The test tags of the Store's shared pages. */
object StoreScreenTags {
    const val LIST = "store-web:list"
    fun row(id: String) = "store-web:row:$id"
}

/** #2490 the document [doc] as read so far: null while it is being read. */
@Composable
fun rememberStoreDoc(docs: StoreDocuments, doc: StoreDoc): StoreRead? =
    produceState<StoreRead?>(null, docs, doc) { value = docs.read(doc) }.value

/** Draws [content] once [doc] is read and [parse] understands it; else says it is being read, or why it could not be. */
@Composable
fun <T : Any> StoreLoaded(docs: StoreDocuments, doc: StoreDoc, parse: (String) -> T?, content: @Composable (T) -> Unit) {
    val read = rememberStoreDoc(docs, doc)
    val value = remember(read) { read?.text?.let(parse) }
    when {
        read == null -> KitEmptyState("Reading", doc.id)
        value == null -> KitEmptyState("Could not read " + doc.id, read.why.ifEmpty { "the answer is not the expected document" })
        else -> content(value)
    }
}

@Composable
private fun StorePageList(content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize().testTag(StoreScreenTags.LIST).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/** One row: title and line; a tap opens its fields and [actions]. */
@Composable
private fun StoreFactRow(id: String, title: String, line: String, fields: List<Pair<String, String>>, actions: @Composable () -> Unit = {}) {
    var open by remember(id) { mutableStateOf(false) }
    val p = LocalKitPalette.current
    KitCard(Modifier.testTag(StoreScreenTags.row(id)).clickable { open = !open }) {
        Text(title, color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (line.isNotEmpty()) Text(line, color = p.textSecondary, fontSize = 12.sp)
        if (open) {
            for ((k, v) in fields) if (v.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                Text(k, color = p.textSecondary, fontSize = 11.sp)
                Text(v, color = p.textPrimary, fontSize = 12.sp)
            }
            actions()
        }
    }
}

@Composable
private fun StoreLink(label: String, url: String, open: (String) -> Unit) {
    if (url.isNotEmpty()) KitTonalButton({ open(url) }) { Text(label) }
}

/** A list of [StoreFacts] rows under [summary]. */
@Composable
fun StoreFactsPage(facts: List<StoreFacts.Fact>, summary: String, open: (String) -> Unit) {
    StorePageList {
        item { KitSectionHeader(summary, "${facts.size} rows") }
        items(facts.size) { i ->
            val f = facts[i]
            StoreFactRow("$i:${f.title}", f.title, f.subtitle, f.fields) { StoreLink("Open", f.url, open) }
        }
    }
}

/**
 * The install verbs of a row where no APK can be installed from here, the platform's first: in a browser ([preferWeb]) "Open web build"
 * at the declared address, elsewhere the APK of each ABI; every other download stays listed.
 */
@Composable
private fun StoreAppActions(app: FleetManifest.App, release: List<ReleaseAsset>, web: String, preferWeb: Boolean, open: (String) -> Unit) {
    if (preferWeb) StoreLink("Open web build", web, open)
    if (app.blocked || app.releaseUrl.isEmpty()) return
    val base = app.releaseUrl.removeSuffix(app.asset)
    for (name in (app.assets.values + app.asset).filter { it.isNotEmpty() }.distinct()) StoreLink("Download APK $name", base + name, open)
    if (!preferWeb) StoreLink("Open web build", web, open)
    for ((kind, name) in app.webAssets) StoreLink("Download web build ($kind)", base + name, open)
    for (a in StoreFacts.assetsOf(app, release)) {
        Text("${a.name} · ${a.size} bytes · ${a.updated}", color = LocalKitPalette.current.textSecondary, fontSize = 11.sp)
    }
}

/** The declared web addresses, once read; none until then or when they cannot be. */
@Composable
private fun rememberWebUrls(docs: StoreDocuments): Map<String, String> {
    val read = rememberStoreDoc(docs, StoreDoc.WEB_APPS)
    return remember(read) { read?.text?.let(StoreFacts::webUrls).orEmpty() }
}

private fun appLine(app: FleetManifest.App, published: ReleaseAsset?): String = listOfNotNull(
    app.versionName, app.kind, published?.let { "published ${it.updated}" }, if (app.blocked) "not published" else null,
    app.webAssets.keys.takeIf { it.isNotEmpty() }?.let { "web: " + it.joinToString(", ") },
).joinToString(" · ")

private fun LazyListScope.appRows(apps: List<FleetManifest.App>, release: List<ReleaseAsset>, web: Map<String, String>, preferWeb: Boolean, open: (String) -> Unit) {
    items(apps.size) { i ->
        val app = apps[i]
        StoreFactRow(app.id, app.displayName, appLine(app, release.firstOrNull { it.name == app.asset }), StoreFacts.detail(app)) {
            StoreAppActions(app, release, StoreFacts.webUrlOf(app, web), preferWeb, open)
        }
    }
}

/** The rows of a group in the order of its shelves; a row no shelf files is under "Other". */
fun shelved(manifest: FleetManifest, group: FleetManifest.Group): List<Pair<String, List<FleetManifest.App>>> {
    val rows = group.members.mapNotNull { manifest.app(it) }
    val shelves = manifest.libShelves + manifest.appShelves
    val out = shelves.map { shelf -> shelf.label to shelf.members.mapNotNull { id -> rows.firstOrNull { it.id == id } } }
    val filed = shelves.flatMapTo(HashSet()) { it.members }
    return (out + ("Other" to rows.filter { it.id !in filed })).filter { it.second.isNotEmpty() }
}

/** Cloud > Releases: the fleet by declared group and shelf, each app's fields, published files and downloads. */
@Composable
fun StoreReleasesPage(docs: StoreDocuments, preferWeb: Boolean, open: (String) -> Unit) {
    val web = rememberWebUrls(docs)
    val release = rememberStoreDoc(docs, StoreDoc.RELEASE)
    val assets = remember(release) { release?.text?.let(StoreFacts::releaseAssets).orEmpty() }
    StoreLoaded(docs, StoreDoc.FLEET, FleetManifest::parse) { manifest ->
        var tab by remember { mutableStateOf<String?>(null) }
        val groups = manifest.storeGroups
        val group = groups.firstOrNull { it.id == tab } ?: groups.firstOrNull()
        Column(Modifier.fillMaxSize()) {
            KitSegmented(groups.map { it.id to it.label }, group?.id, { tab = it }, tag = "store-web:group")
            if (group != null) StorePageList {
                item { KitSectionHeader(group.blurb.ifEmpty { group.label }, "${group.members.size} rows") }
                for ((heading, apps) in shelved(manifest, group)) {
                    item { KitSectionHeader(heading, "${apps.size}", eyebrow = true) }
                    appRows(apps, assets, web, preferWeb, open)
                }
                val refs = manifest.references.filter { it.group == group.id }
                items(refs.size) { i ->
                    val r = refs[i]
                    StoreFactRow(r.id, r.label, "reference" + if (r.version.isNotEmpty()) " · ${r.version}" else "", listOf("Id" to r.id, "What" to r.description))
                }
                if (group.buildTimeLibs.isNotEmpty()) item { StoreBuildTimeLibs(docs, group.buildTimeLibs == "ml") }
            }
        }
    }
}

@Composable
private fun StoreBuildTimeLibs(docs: StoreDocuments, ml: Boolean) {
    StoreLoaded(docs, StoreDoc.LIB_CONSUMERS, ::jsonDocument) { root ->
        val rows = remember(root) { LibsTable.parse(root, ml) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            KitSectionHeader("Build-time libs, compiled in", LibsTable.summary(rows))
            for (g in LibsTable.groups(root, rows, 0)) {
                KitSectionHeader(g.label, "${g.rows.size}", eyebrow = true)
                for (r in g.rows) StoreFactRow(r.id, r.id, r.meta, listOf("About" to LibsTable.detail(r).joinToString("\n")))
            }
        }
    }
}

/** Search > Cloudy: the fleet apps matching a query. */
@Composable
fun StoreFleetSearchPage(docs: StoreDocuments, preferWeb: Boolean, open: (String) -> Unit) {
    val web = rememberWebUrls(docs)
    StoreLoaded(docs, StoreDoc.FLEET, FleetManifest::parse) { manifest ->
        var query by remember { mutableStateOf("") }
        val q = query.trim().lowercase()
        val hits = manifest.storeApps.filter { q.isEmpty() || q in it.displayName.lowercase() || q in it.label.lowercase() || q in it.pkg.lowercase() }
        Column(Modifier.fillMaxSize()) {
            KitSearchBar(query, { query = it }, {}, Modifier.padding(8.dp), placeholder = "Search the fleet")
            StorePageList {
                item { KitSectionHeader("Fleet releases", "${hits.size} of ${manifest.storeApps.size}") }
                appRows(hits, emptyList(), web, preferWeb, open)
            }
        }
    }
}

/** Search > Phone and Games: the one catalogue, filtered by its own declared rows, from the [preset] picks. */
@Composable
fun StoreCataloguePage(docs: StoreDocuments, preset: Map<String, String>, open: (String) -> Unit) {
    StoreLoaded(docs, StoreDoc.CATALOGUE, { StoreCatalogue.parse(it).takeIf { c -> c.entries.isNotEmpty() } }) { cat ->
        var query by remember { mutableStateOf("") }
        var state by remember { mutableStateOf(StorePhoneFilter.State(preset)) }
        val filtered = StorePhoneFilter.apply(cat, state)
        val hits = if (query.isBlank()) filtered else StorePhoneFilter.matchQuery(filtered, query)
        Column(Modifier.fillMaxSize()) {
            KitSearchBar(query, { query = it }, {}, Modifier.padding(8.dp), placeholder = "Search the catalogue")
            StorePageList {
                for (row in cat.rows) item(key = "filter:${row.id}") {
                    Column {
                        Text(row.label, color = LocalKitPalette.current.textSecondary, fontSize = 11.sp)
                        KitSegmented(listOf(StorePhoneFilter.ALL to cat.allLabel) + row.values.map { it.id to it.label },
                            state.of(row.id), { state = state.with(row.id, it) }, tag = StorePhoneFilter.tag(row.id, "row"))
                    }
                }
                item { KitSectionHeader("Catalogue", "${hits.size} of ${cat.entries.size}") }
                items(hits, key = { it.pkg }) { e ->
                    StoreFactRow(e.pkg, e.name, listOf(e.developer, e.get("licence_spdx"), e.get("source")).filter { it.isNotEmpty() }.joinToString(" · "),
                        listOf("Package" to e.pkg, "Play Integrity" to StorePhoneFilter.tierLine(cat, e)) + e.attrs.entries.map { it.key to it.value }) {
                        StoreLink("Store page", e.storeUrl, open)
                        StoreLink("Download APK", e.apk, open)
                    }
                }
            }
        }
    }
}
