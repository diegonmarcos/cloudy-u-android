package com.diegonmarcos.cloudmediacenter.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudmediacenter.DataRepo
import com.diegonmarcos.cloudmediacenter.store.AppStore
import com.diegonmarcos.cloudmediacenter.store.CARD_SIZES
import com.diegonmarcos.cloudmediacenter.store.CONFIG_TABS
import com.diegonmarcos.cloudmediacenter.store.TabCfg
import com.diegonmarcos.cloudmediacenter.sync.CF_ACCOUNT
import com.diegonmarcos.cloudmediacenter.sync.CF_REST_TOKEN
import com.diegonmarcos.cloudmediacenter.sync.Effective
import com.diegonmarcos.cloudmediacenter.sync.ParsedSources
import com.diegonmarcos.cloudmediacenter.sync.SCHEDULES
import com.diegonmarcos.cloudmediacenter.sync.SourceChoice
import com.diegonmarcos.cloudmediacenter.sync.SyncLibrary
import com.diegonmarcos.cloudmediacenter.sync.SyncSchedule
import com.diegonmarcos.cloudmediacenter.sync.effective
import com.diegonmarcos.cloudmediacenter.sync.found
import com.diegonmarcos.cloudmediacenter.sync.parseSources
import com.diegonmarcos.cloudmediacenter.sync.rowSub
import com.diegonmarcos.cloudmediacenter.sync.syncNow
import com.diegonmarcos.cloudmediacenter.sync.validToken
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import kotlinx.coroutines.launch

private val EXTRA = listOf("library" to "Library", "apify" to "Apify", "general" to "General", "perms" to "Perms", "about" to "About")

private const val ROWS = 200

/** The app's Configs: the media tabs, then Library, Apify, General, Perms and About. Every change is saved at once. */
@Composable
fun Settings(platform: AppPlatform, repo: DataRepo, close: () -> Unit) {
    var tab by remember { mutableStateOf("music") }
    var sources by remember { mutableStateOf<ParsedSources?>(null) }
    LaunchedEffect(Unit) { repo.load("media-sources") { sources = parseSources(it) } }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = close) { Text("‹ Back") }
            Text("Configs", style = MaterialTheme.typography.titleMedium)
        }
        Strip { (CONFIG_TABS + EXTRA).forEach { (id, label) -> FilterChip(id == tab, { tab = id }, { Text(label) }) } }
        Text("Saved on this phone as you change it. Nothing is sent anywhere except the servers you enter.", color = dim())
        val parsed = sources
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                CONFIG_TABS.any { it.first == tab } -> {
                    TabFields(platform, tab)
                    val area = parsed?.decl?.areas?.firstOrNull { it.tab == tab }
                    if (parsed != null && area != null) SourceRows(platform, parsed, area.id)
                }
                parsed == null -> Text("Connect once to load the sources.", color = dim())
                tab == "library" -> LibraryPage(platform, repo, parsed)
                tab == "apify" -> ApifyPage(platform, parsed)
                tab == "general" -> GeneralPage(platform)
                tab == "perms" -> parsed.decl.appPages.perms.forEach {
                    Text(it.name, style = MaterialTheme.typography.titleSmall)
                    Text(it.why, color = dim())
                }
                else -> parsed.decl.appPages.about.forEach { Text(it) }
            }
        }
    }
}

@Composable
private fun Line(value: String, label: String, save: (String) -> Unit) {
    var typed by remember(label, value) { mutableStateOf(value) }
    OutlinedTextField(
        typed,
        {
            typed = it
            save(it)
        },
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
    )
}

@Composable
private fun Toggle(on: Boolean, label: String, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Switch(on, set)
        Text(label)
    }
}

@Composable
private fun Choices(label: String, options: List<Pair<String, String>>, chosen: String, choose: (String) -> Unit) {
    Text(label, color = dim())
    Strip { options.forEach { (id, text) -> FilterChip(id == chosen, { choose(id) }, { Text(text) }) } }
}

@Composable
private fun TabFields(platform: AppPlatform, tab: String) {
    val store = remember { AppStore(platform) }
    val scope = rememberCoroutineScope()
    var cfg by remember(tab) { mutableStateOf<TabCfg?>(null) }
    LaunchedEffect(tab) { cfg = store.cfg(tab) }
    val c = cfg ?: return
    // the typed text is kept as typed; it is made valid where it is stored and read
    fun save(next: TabCfg) {
        cfg = next
        scope.launch { store.saveCfg(tab, next) }
    }
    if (tab == "music") Line(c.search, "Track search URL (TIDAL; the track is appended)") { save(c.copy(search = it)) }
    if (tab == "videos") Toggle(c.durations, "Show video durations") { save(c.copy(durations = it)) }
    if (tab == "gallery") Line(c.profileUrl, "Pinterest profile URL (empty = the synced one)") { save(c.copy(profileUrl = it)) }
    if (tab == "books") Toggle(c.covers, "Load covers from Open Library") { save(c.copy(covers = it)) }
    if (tab == "feed") Toggle(c.expand, "Open articles expanded") { save(c.copy(expand = it)) }
    if (tab == "music" || tab == "videos" || tab == "feed") Line(c.start, "Open on filter (chip name, empty = All)") { save(c.copy(start = it)) }
    if (tab != "feed") Choices("Card size", CARD_SIZES, c.size) { save(c.copy(size = it)) }
}

/** A token field: what is typed is kept encrypted and never shown again. */
@Composable
private fun Secret(store: AppStore, name: String, label: String, changed: () -> Unit) {
    var typed by remember(name) { mutableStateOf("") }
    var saved by remember(name) { mutableStateOf(store.secret(name).isNotEmpty()) }
    OutlinedTextField(
        typed,
        { typed = it },
        Modifier.fillMaxWidth(),
        label = { Text("$label (${if (saved) "saved, encrypted" else "not set"})") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
    )
    Row {
        TextButton(enabled = validToken(typed).isNotEmpty(), onClick = {
            store.saveSecret(name, validToken(typed))
            typed = ""
            saved = true
            changed()
        }) { Text("Save") }
        if (saved) {
            TextButton(onClick = {
                store.forgetSecret(name)
                saved = false
                changed()
            }) { Text("Remove token") }
        }
    }
}

@Composable
private fun SourceRows(platform: AppPlatform, parsed: ParsedSources, area: String) {
    val store = remember { AppStore(platform) }
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf<Map<String, SourceChoice>?>(null) }
    LaunchedEffect(Unit) { choices = store.choices() }
    val all = choices ?: return
    parsed.decl.sources.filter { it.area == area }.forEach { source ->
        val e: Effective = effective(source, all)
        fun save(change: (SourceChoice) -> SourceChoice) {
            val next = all + (source.id to change(all[source.id] ?: SourceChoice()))
            choices = next
            scope.launch { store.saveChoices(next) }
        }
        Toggle(e.enabled, source.label) { on -> save { it.copy(enabled = on) } }
        if (source.methods.size > 1) {
            Choices("Method", source.methods.map { it to if (it == "apify") "Apify" else "Direct (official API)" }, e.method) { m ->
                save { it.copy(method = m) }
            }
        }
        if (e.method == "apify") Line(e.actor, "${source.label}: actor id") { v -> save { it.copy(actor = v) } }
        Line(e.ref, "${source.label}: ${source.refLabel.ifEmpty { "URL" }}") { v -> save { it.copy(ref = v) } }
        if (e.method == "direct" && source.tokenKey.isNotEmpty()) {
            Secret(store, source.tokenKey, "Token") {}
            Text(source.tokenHelp, color = dim(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ApifyPage(platform: AppPlatform, parsed: ParsedSources) {
    val store = remember { AppStore(platform) }
    val scope = rememberCoroutineScope()
    var values by remember { mutableStateOf<Map<String, String>?>(null) }
    LaunchedEffect(Unit) {
        values = listOf("cmc_apify.backend", "cmc_apify.self.url", "cmc_cloudflare.mode", "cmc_cloudflare.worker_url")
            .associateWith { store.text(it) }
    }
    val v = values ?: return
    fun save(key: String, value: String) {
        values = v + (key to value)
        scope.launch { store.setText(key, value) }
    }
    val backend = parsed.backend(v.getValue("cmc_apify.backend")) ?: return
    val rest = backend.cloudflare && v["cmc_cloudflare.mode"] == "rest"
    Text("Actors run in Apify's cloud and bill your Apify account, on your self-hosted Cloudy Crawlee, or on Cloudflare Browser Run.")
    Choices("Backend", parsed.decl.apify.backends.map { it.id to it.label }, backend.id) { save("cmc_apify.backend", it) }
    if (backend.api.isEmpty()) {
        Line(v.getValue("cmc_apify.self.url"), "Runner URL (https, empty = ${backend.defaultUrl})") { save("cmc_apify.self.url", it) }
    }
    if (backend.cloudflare) {
        Choices("Mode", listOf("worker" to "Worker URL (default)", "rest" to "REST API"), if (rest) "rest" else "worker") {
            save("cmc_cloudflare.mode", it)
        }
        if (!rest) {
            Line(v.getValue("cmc_cloudflare.worker_url"), "Worker URL (https, your edge-md-scraper)") { save("cmc_cloudflare.worker_url", it) }
        } else {
            Secret(store, CF_ACCOUNT, "Account id (32 hex characters)") {}
        }
    }
    Secret(store, if (rest) CF_REST_TOKEN else backend.tokenKey, "${backend.label} token") {}
}

@Composable
private fun GeneralPage(platform: AppPlatform) {
    val store = remember { AppStore(platform) }
    val scope = rememberCoroutineScope()
    var schedule by remember { mutableStateOf<SyncSchedule?>(null) }
    LaunchedEffect(Unit) { schedule = store.schedule() }
    val s = schedule ?: return
    Text("Sync is on demand (Library, Sync now). A schedule also syncs when the app is opened and the last sync is older than the interval.")
    Choices("Schedule", SCHEDULES, s.schedule) {
        val next = s.copy(schedule = it)
        schedule = next
        scope.launch { store.saveSchedule(next) }
    }
}

@Composable
private fun LibraryPage(platform: AppPlatform, repo: DataRepo, parsed: ParsedSources) {
    val store = remember { AppStore(platform) }
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf(SyncLibrary()) }
    var schedule by remember { mutableStateOf(SyncSchedule()) }
    var area by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    var open by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        library = store.library()
        schedule = store.schedule()
    }
    Text("Your synced playlists, boards and video lists. Turn a source on in its tab, then Sync now; a schedule is in General.")
    Button(enabled = !running, onClick = {
        running = true
        failed = ""
        scope.launch {
            runCatching { syncNow(platform, repo, parsed) }.onSuccess { library = it }.onFailure { failed = it.message.orEmpty() }
            running = false
        }
    }) { Text("Sync now") }
    val synced = if (library.updated == 0L) "Not synced yet" else "Synced " + FleetClock.ymdHms(library.updated)
    val bad = library.report.filter { !it.ok }.joinToString(" · ") { "${it.id}: ${it.error}" }
    val status = when {
        running -> "Syncing…"
        failed.isNotEmpty() -> "Sync failed: $failed"
        else -> bad.ifEmpty { synced }
    }
    Text("$status · schedule: ${schedule.schedule}", color = dim())
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search the library") }, singleLine = true)
    Strip {
        FilterChip(area.isEmpty(), { area = "" }, { Text("All") })
        parsed.decl.areas.forEach { a -> FilterChip(area == a.id, { area = a.id }, { Text("${a.icon} ${a.label}") }) }
    }
    val rows = found(library, area, q)
    if (rows.isEmpty()) {
        Text(if (library.playlists.isEmpty()) "Nothing synced yet. Turn a source on in Configs, then tap Sync now." else "No match.")
    }
    rows.forEach { p ->
        Row(Modifier.fillMaxWidth().clickable { open = if (open == p.id) "" else p.id }.padding(vertical = 6.dp)) {
            Column(Modifier.weight(1f)) {
                Text(p.title)
                Text(rowSub(p), color = dim(), style = MaterialTheme.typography.bodySmall)
            }
            if (p.url.isNotEmpty()) TextButton(onClick = { platform.actions.openUrl(p.url) }) { Text("↗") }
        }
        if (open == p.id) {
            p.items.take(ROWS).forEach { t ->
                Column(Modifier.fillMaxWidth().clickable { platform.actions.openUrl(t.url) }.padding(start = 16.dp, top = 4.dp)) {
                    Text(t.title)
                    val match = if (t.match.isEmpty() || t.match == "none") "" else " · ${t.match}"
                    Text(t.artist + match, color = dim(), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
