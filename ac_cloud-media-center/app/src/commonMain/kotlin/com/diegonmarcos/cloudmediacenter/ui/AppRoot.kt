package com.diegonmarcos.cloudmediacenter.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.diegonmarcos.cloudmediacenter.AppConfig
import com.diegonmarcos.cloudmediacenter.Catalog
import com.diegonmarcos.cloudmediacenter.DataRepo
import com.diegonmarcos.cloudmediacenter.Group
import com.diegonmarcos.cloudmediacenter.MediaState
import com.diegonmarcos.cloudmediacenter.pages.ArtistMeta
import com.diegonmarcos.cloudmediacenter.pages.DATA_FILES
import com.diegonmarcos.cloudmediacenter.pages.GenreStream
import com.diegonmarcos.cloudmediacenter.pages.MusicData
import com.diegonmarcos.cloudmediacenter.pages.MusicStore
import com.diegonmarcos.cloudmediacenter.pages.PageJson
import com.diegonmarcos.cloudmediacenter.pages.Query
import com.diegonmarcos.cloudmediacenter.pages.Section
import com.diegonmarcos.cloudmediacenter.pages.library
import com.diegonmarcos.cloudmediacenter.pages.places
import com.diegonmarcos.cloudmediacenter.pages.section
import com.diegonmarcos.cloudmediacenter.store.AppStore
import com.diegonmarcos.cloudmediacenter.store.TabCfg
import com.diegonmarcos.cloudmediacenter.sync.ParsedSources
import com.diegonmarcos.cloudmediacenter.sync.SyncLibrary
import com.diegonmarcos.cloudmediacenter.sync.dueForSync
import com.diegonmarcos.cloudmediacenter.sync.parseSources
import com.diegonmarcos.cloudmediacenter.sync.syncNow
import com.diegonmarcos.cloudmediacenter.unavailable
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.PlatformTarget
import kotlinx.coroutines.launch

private const val STORE_FILE = "music-library.json"

/**
 * The app: the address, the favourites pill and page buttons, the page, the seven tabs. The favourites page of every tab is
 * the page the web app drew (Music with Cards | Folders | Chart); Search and Player list their declared sources.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val catalog = remember { Catalog.parse(AppConfig.MEDIA) }
    val dataUrl = AppConfig.DATA_URL
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context).components { add(KtorNetworkFetcherFactory()) }.build()
    }
    var state by remember {
        val first = MediaState.start(catalog)
        mutableStateOf(if (start != null && catalog.tabs.any { it.id == start }) first.open(start) else first)
    }
    var settings by remember { mutableStateOf(false) }
    val tab = catalog.tab(state.tab)
    // #1469 the scheduled sync runs when the app is opened and the last one is older than the interval
    LaunchedEffect(Unit) {
        val store = AppStore(platform)
        val due = store.schedule()
        if (!dueForSync(due.schedule, due.last, FleetClock.nowMs())) return@LaunchedEffect
        val repo = DataRepo(platform, dataUrl)
        var parsed: ParsedSources? = null
        repo.load("media-sources") { parsed = parseSources(it) }
        parsed?.let { runCatching { syncNow(platform, repo, it) } }
    }
    val page = tab.pages.firstOrNull { it.id == state.page() }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceBetween) {
                    Text(state.address(catalog), Modifier.padding(top = 12.dp))
                    TextButton(onClick = { settings = true }) { Text("Settings") }
                }
                if (settings) {
                    Settings(platform, DataRepo(platform, dataUrl)) { settings = false }
                    return@Column
                }
                Strip {
                    FilterChip(page == null, { state = state.openPage(MediaState.FAVOURITES) }, { Text(tab.favourites.label) })
                    tab.pages.forEach { p -> FilterChip(p.id == page?.id, { state = state.openPage(p.id) }, { Text(p.label) }) }
                }
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    if (page == null) {
                        Favourites(platform, dataUrl, tab.id)
                    } else {
                        Column(Modifier.padding(horizontal = 12.dp)) {
                            if (page.groups.isNotEmpty()) {
                                Strip {
                                    catalog.engines.forEach { e ->
                                        FilterChip(e.id == state.engine(), { state = state.useEngine(e.id) }, { Text(e.label) })
                                    }
                                }
                            }
                            val engine = catalog.engines.firstOrNull { it.id == state.engine() }
                            val own = page.groups.isEmpty() || engine == null || engine.id == MediaState.WEB
                            val groups = if (own) page.groups else engine?.groups.orEmpty()
                            Sources(groups + Group("", page.engines), platform)
                        }
                    }
                }
                Strip { catalog.tabs.forEach { t -> FilterChip(t.id == tab.id, { state = state.open(t.id) }, { Text(t.label) }) } }
            }
        }
    }
}

@Composable
internal fun Strip(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun Sources(groups: List<Group>, platform: AppPlatform) {
    val web = platform.target == PlatformTarget.BROWSER
    LazyColumn {
        groups.forEach { group ->
            if (group.label.isNotEmpty()) item { SectionTitle(group.label) }
            group.sources.forEach { source ->
                item {
                    val why = unavailable(source, web)
                    TextButton(enabled = why == null && source.url.isNotEmpty(), onClick = { platform.actions.openUrl(source.url) }) {
                        Text(if (why == null) source.name else "${source.name} ($why)")
                    }
                }
            }
        }
    }
}

/** One tab's own page over its data file. */
@Composable
private fun Favourites(platform: AppPlatform, dataUrl: String, tab: String) {
    val repo = remember { DataRepo(platform, dataUrl) }
    val scope = rememberCoroutineScope()
    val file = DATA_FILES.getValue(tab)
    var content by remember(tab) { mutableStateOf<Section?>(null) }
    var music by remember(tab) { mutableStateOf<MusicData?>(null) }
    var failed by remember(tab) { mutableStateOf("") }
    var offline by remember(tab) { mutableStateOf(false) }
    var attempt by remember(tab) { mutableStateOf(0) }
    var query by remember(tab) { mutableStateOf(Query()) }
    var movie by remember(tab) { mutableStateOf("") }
    var store by remember { mutableStateOf(MusicStore()) }
    var cfg by remember(tab) { mutableStateOf(TabCfg()) }
    var synced by remember { mutableStateOf(SyncLibrary()) }
    var folder by remember(tab) { mutableStateOf("") }
    var opened by remember(tab) { mutableStateOf<Opened?>(null) }
    var ask by remember(tab) { mutableStateOf<Ask?>(null) }
    var meta by remember { mutableStateOf<ArtistMeta?>(null) }
    var stream by remember { mutableStateOf<GenreStream?>(null) }

    LaunchedEffect(tab, attempt) {
        offline = false
        val kept = AppStore(platform)
        cfg = kept.cfg(tab)
        if (tab == "music") {
            store = MusicStore.parse(platform.files.readText(STORE_FILE))
            synced = kept.library()
        }
        val known = repo.load(file) { text ->
            runCatching {
                val page = section(tab, text, cfg)
                content = page
                query = query.copy(section = page.chips.firstOrNull { it.label == cfg.start || it.id == cfg.start }?.id.orEmpty())
                if (tab == "music") {
                    val data = PageJson.decodeFromString(MusicData.serializer(), text)
                    music = if (cfg.search.isEmpty()) data else data.copy(search = cfg.search)
                }
            }.onFailure { failed = it.message.orEmpty() }
        }
        offline = !known
    }
    LaunchedEffect(tab, store.view) {
        if (tab == "music" && store.view == "chart") {
            repo.load("genre-stream") { stream = PageJson.decodeFromString(GenreStream.serializer(), it) }
            repo.load("artist-meta") { meta = PageJson.decodeFromString(ArtistMeta.serializer(), it) }
        }
    }

    val shown = content
    if (shown == null) {
        Column(Modifier.padding(24.dp)) {
            val text = when {
                failed.isNotEmpty() -> "Could not read $file: $failed"
                offline -> "Connect once to load this page. After that it opens without a connection."
                else -> "Loading…"
            }
            Text(text, color = dim())
            if (offline) TextButton(onClick = { attempt++ }) { Text("Try again") }
        }
        return
    }
    val lib = remember(music, synced) { music?.let { library(it, synced) } }
    val model = music?.let { data -> lib?.let { l -> MusicModel(data, l, store) { next ->
        store = next
        scope.launch { platform.files.writeText(STORE_FILE, next.text()) }
    } } }
    val taps = Taps(
        open = { platform.actions.openUrl(it) },
        playlist = { query = query.copy(playlist = it, q = "") },
        movie = { movie = it },
        back = {
            opened = null
            query = query.copy(playlist = "")
        },
    )

    Column(Modifier.fillMaxSize()) {
        Text(shown.sub, Modifier.padding(horizontal = 12.dp), color = dim())
        OutlinedTextField(
            query.q,
            { query = query.copy(q = it) },
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            placeholder = { Text(shown.hint) },
            singleLine = true,
        )
        if (model != null) {
            MusicViews(model.store.view) { view ->
                opened = null
                query = query.copy(playlist = "")
                model.save(model.store.copy(view = view))
            }
        }
        val cards = model == null || model.store.view == "cards"
        if (shown.chips.isNotEmpty() && cards && opened == null) {
            Strip {
                FilterChip(query.section.isEmpty(), { query = query.copy(section = "", playlist = "") }, { Text("All") })
                shown.chips.forEach { c ->
                    FilterChip(query.section == c.id, { query = query.copy(section = c.id, playlist = "") }, { Text(c.label) })
                }
            }
        }
        val open = opened
        when {
            model != null && open != null -> {
                if (open.type == "artist") Text(artistLine(meta, stream, open.ref), Modifier.padding(horizontal = 12.dp), color = dim())
                TextButton(onClick = { ask = Ask.Menu(open.type, open.ref) }) { Text("⋯ Folders") }
                Page(openedBlocks(model, open), taps, cfg)
            }
            model != null && model.store.view == "folders" && query.playlist.isEmpty() -> FoldersView(
                model, folder, query.q,
                enter = {
                    folder = it
                    query = query.copy(q = "")
                },
                open = { type, ref ->
                    when (type) {
                        "folder" -> folder = ref
                        "playlist" -> query = query.copy(playlist = ref, q = "")
                        else -> opened = Opened(type, ref)
                    }
                },
                ask = { ask = it },
            )
            model != null && model.store.view == "chart" -> {
                val s = stream
                val m = meta
                if (s == null || m == null) {
                    Text("Loading…", Modifier.padding(24.dp), color = dim())
                } else {
                    val placed = remember(model.library, m, s) { places(model.library, m, s) }
                    ChartView(s, placed, query.q) { opened = Opened("artist", it) }
                }
            }
            else -> Page(shown.blocks(query), taps, cfg)
        }
    }
    val dialog = ask
    if (model != null && dialog != null) FolderDialog(model, dialog, folder, { ask = it }, { folder = "" })
    val detail = if (movie.isEmpty()) null else shown.movie(movie)
    if (detail != null) MovieSheet(detail, taps.open) { movie = "" }
}

@Composable
private fun Page(blocks: List<com.diegonmarcos.cloudmediacenter.pages.Block>, taps: Taps, cfg: TabCfg) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) { blockItems(blocks, taps, cfg) }
}
