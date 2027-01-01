package com.diegonmarcos.cloudsocials.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudsocials.Account
import com.diegonmarcos.cloudsocials.Selection
import com.diegonmarcos.cloudsocials.Page
import com.diegonmarcos.cloudsocials.SocialApp
import com.diegonmarcos.cloudsocials.Socials
import com.diegonmarcos.cloudsocials.Stats
import com.diegonmarcos.cloudsocials.accountWebHost
import com.diegonmarcos.cloudsocials.encode
import com.diegonmarcos.cloudsocials.loadImage
import com.diegonmarcos.cloudsocials.record
import com.diegonmarcos.cloudsocials.signedIn
import com.diegonmarcos.cloudsocials.storeName
import com.diegonmarcos.cloudsocials.storesAreSeparate
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.PlatformTarget

private const val STORE = "socials"

@Composable
internal fun SocialsPage(socials: Socials, sel: Selection, opened: String?, onOpen: (String?) -> Unit) {
    val app = sel.app(socials)
    val account = sel.account(socials)
    when {
        opened != null && account != null -> Column(Modifier.fillMaxSize()) {
            Strip { Chip("Close", false) { onOpen(null) } }
            Embedded(app, storeName(app.id, account.id), opened)
        }
        sel.page() == Page.SEARCH -> SearchPage(socials, sel, onOpen)
        sel.page() == Page.PLAYER && account != null -> PlayerPage(socials, app, account)
        sel.page() == Page.COMPOSE -> ComposePage(socials, sel.tab)
        sel.page() == Page.INSIGHTS -> InsightsPage(socials, sel.tab)
        sel.tab == Socials.FEED -> FeedPage(socials, app, account)
        account == null -> Note("No account declared")
        app.edit.isNotEmpty() -> Column(Modifier.fillMaxSize()) {
            val actions = LocalAppPlatform.current.actions
            Strip {
                Chip("Open full page", false) { actions.openUrl(account.url) }
                Chip("Edit cards", false) { actions.openUrl(app.edit) }
            }
            Embedded(app, storeName(app.id, account.id), account.url)
        }
        else -> AccountPage(socials, app, account, onOpen)
    }
}

/** One account's embedded page in its own sign-in store. In a browser a site that refuses to be framed is offered in a new tab. */
@Composable
private fun Embedded(app: SocialApp, store: String, url: String) {
    val platform = LocalAppPlatform.current
    val browser = platform.target == PlatformTarget.BROWSER
    Column(Modifier.fillMaxSize()) {
        if (browser && !app.frameable) {
            Note("${app.label} does not allow being embedded in a web page.")
            Strip { Chip("Open in a new tab", true) { platform.actions.openUrl(url) } }
        } else {
            if (!storesAreSeparate()) Note("This WebView shares one sign-in store between accounts. Update Android System WebView.")
            key(store, url) { HostedWebView(remember { accountWebHost(store, url) }, Modifier.weight(1f).fillMaxWidth().testTag("web")) }
        }
    }
}

/** What the fetch of [account]'s data file answered, recorded under today for Insights. */
@Composable
private fun statsOf(socials: Socials, account: Account): Stats? {
    val platform = LocalAppPlatform.current
    return produceState<Stats?>(null, account.stats) {
        value = if (account.stats.isEmpty()) null else fetchStats(platform, socials, account.stats)
    }.value
}

private suspend fun fetchStats(platform: AppPlatform, socials: Socials, key: String): Stats? {
    val reply = platform.http.send(FleetRequest("${socials.statsBase}data-$key.json.js", anonymous = true))
    val stats = if (reply.ok) Stats.parse(reply.body) else null
    if (stats != null) {
        val kv = platform.kv(STORE)
        val now = FleetClock.nowMs()
        kv.putLong("sync.$key", now)
        kv.putString("history.$key", record(kv.getString("history.$key").orEmpty(), FleetClock.dMonY(now).replace(' ', '-'), stats))
    }
    return stats
}

@Composable
private fun AccountPage(socials: Socials, app: SocialApp, account: Account, onOpen: (String) -> Unit) {
    val platform = LocalAppPlatform.current
    val stats = statsOf(socials, account)
    val session = if (app.sessionCookie.isEmpty()) null else signedIn(storeName(app.id, account.id), account.url, app.sessionCookie)
    val synced = platform.kv(STORE).getLong("sync.${account.stats}", 0)
    Scroll {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Picture(stats?.photo.orEmpty(), Modifier.size(54.dp).clip(CircleShape).background(Color(app.color)))
            Column {
                Text(account.handle, style = MaterialTheme.typography.titleMedium)
                Note(
                    listOfNotNull(
                        app.label,
                        when (session) { true -> "signed in"; false -> "signed out"; null -> "sign-in state unknown" },
                        "own sign-in store".takeIf { platform.target == PlatformTarget.ANDROID && storesAreSeparate() },
                        if (synced > 0) "last sync ${FleetClock.dMonYHm(synced)}" else "not synced",
                        "unconfirmed account".takeIf { !account.confirmed },
                    ).joinToString(" · "),
                )
            }
        }
        Strip {
            Chip("${stats?.followers ?: "—"} followers", false) {}
            Chip("${stats?.following ?: "—"} following", false) {}
            Chip("${stats?.posts ?: "—"} posts", false) {}
        }
        Strip {
            Chip("Open embedded", true) { onOpen(account.url) }
            Chip("Profile", false) { onOpen(account.profile) }
            if (account.notifications.isNotEmpty()) Chip("Notifications", false) { onOpen(account.notifications) }
            if (account.dms.isNotEmpty()) Chip("DMs", false) { onOpen(account.dms) }
            if (app.externalSignIn) Chip("Sign in externally", false) { platform.actions.openUrl(account.url) }
        }
        stats?.latest.orEmpty().chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { url -> Picture(url, Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surface)) }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Picture(url: String, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, url) { value = if (url.isEmpty()) null else loadImage(url) }
    Box(modifier) { image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

/** The feed: the embedded page of the chosen account for the chosen filter; All lists every account that has that page. */
@Composable
private fun FeedPage(socials: Socials, app: SocialApp, account: Account?) {
    var filter by remember { mutableStateOf("All") }
    var chosen by remember { mutableStateOf<Pair<SocialApp, String>?>(null) }
    var chosenStore by remember { mutableStateOf("") }
    fun url(x: Account) = when (filter) { "Notifications" -> x.notifications; "Mentions" -> x.mentions; "DMs" -> x.dms; else -> x.url }
    LaunchedEffect(app.id, filter) { chosen = null }
    Column(Modifier.fillMaxSize()) {
        Strip(Modifier.testTag("filters")) { listOf("All", "Posts", "Notifications", "Mentions", "DMs").forEach { f -> Chip(f, f == filter) { filter = f } } }
        val open = chosen
        when {
            account != null && url(account).isNotEmpty() -> Embedded(app, storeName(app.id, account.id), url(account))
            account != null -> Note("${app.label} has no $filter page")
            open != null -> Embedded(open.first, chosenStore, open.second)
            else -> Scroll {
                socials.accounts(Socials.FEED).filter { url(it.second).isNotEmpty() }.forEach { (a, x) ->
                    Line("${a.label} · ${x.handle}", Color(a.color)) { chosenStore = storeName(a.id, x.id); chosen = a to url(x) }
                }
            }
        }
    }
}

@Composable
private fun SearchPage(socials: Socials, sel: Selection, onOpen: (String?) -> Unit) {
    val app = sel.app(socials)
    val account = sel.account(socials)
    var query by remember { mutableStateOf("") }
    var result by remember(app.id, account?.id) { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Field(query, "Search people, posts, tags") { query = it }
        if (account == null) Note("Pick an app above to search it.")
        else if (app.search.isEmpty()) Note("${app.label} has no search page")
        else {
            Strip { Chip("Search ${app.label}", true) { if (query.isNotBlank()) result = app.search.replace("{q}", encode(query.trim())) } }
            if (result.isNotEmpty()) Embedded(app, storeName(app.id, account.id), result)
        }
    }
}

/** The player engine switch: Web (the platform's own page), a self-hosted instance, or a custom source. */
@Composable
private fun PlayerPage(socials: Socials, app: SocialApp, account: Account) {
    val platform = LocalAppPlatform.current
    val kv = platform.kv(STORE)
    var engine by remember { mutableStateOf(kv.getString("engine.${app.id}") ?: "Web") }
    var source by remember { mutableStateOf("") }
    var address by remember(source) { mutableStateOf(kv.getString("source.$source").orEmpty()) }
    var shown by remember(source, engine) { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Strip(Modifier.testTag("engines")) {
            listOf("Web", "Self-hosted", "Custom").forEach { e -> Chip(e, e == engine) { engine = e; source = ""; kv.putString("engine.${app.id}", e) } }
        }
        if (engine == "Web") {
            Embedded(app, storeName(app.id, account.id), account.url)
            return@Column
        }
        Strip { (if (engine == "Custom") socials.custom else socials.selfHosted).forEach { s -> Chip(s, s == source) { source = s } } }
        if (source.isEmpty()) return@Column
        Field(address, if (engine == "Custom") "$source address" else "Your $source instance address") { address = it }
        Strip { Chip("Open", true) { shown = address.trim(); kv.putString("source.$source", shown) } }
        when {
            !shown.startsWith("https://") && !shown.startsWith("http://") -> if (shown.isNotEmpty()) Note("The address starts with https://")
            source == "RSS" || source == "API" -> {
                val body by produceState("Loading", shown) {
                    val reply = platform.http.send(FleetRequest(shown, anonymous = true))
                    value = when {
                        !reply.ok -> "Not reachable: ${reply.code}"
                        source == "API" -> reply.body.take(4000)
                        else -> Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:]]>)?</title>").findAll(reply.body).joinToString("\n\n") { it.groupValues[1] }
                    }
                }
                Scroll { Text(body) }
            }
            else -> Embedded(app.copy(frameable = true), storeName("engine", source), shown)
        }
    }
}

/** Post once to many: the text against each platform's limit, then each platform's own compose page; Schedule keeps it here until posted. */
@Composable
private fun ComposePage(socials: Socials, tab: String) {
    val platform = LocalAppPlatform.current
    val kv = platform.kv(STORE)
    val targets = remember(tab) { socials.accounts(tab).filter { it.first.compose.isNotEmpty() } }
    var text by remember { mutableStateOf("") }
    var picked by remember(tab) { mutableStateOf(emptySet<String>()) }
    var posting by remember(tab) { mutableStateOf(false) }
    var open by remember(tab) { mutableStateOf<Pair<SocialApp, Account>?>(null) }
    var queue by remember { mutableStateOf(kv.getString("queue").orEmpty().split('\u001E').filter { it.isNotBlank() }) }
    var whenText by remember { mutableStateOf("") }
    fun save(q: List<String>) { queue = q; kv.putString("queue", q.joinToString("\u001E")) }
    val current = open
    if (current != null) {
        val (a, x) = current
        Column(Modifier.fillMaxSize()) {
            Strip { Chip("Back to Compose", false) { open = null } }
            Embedded(a, storeName(a.id, x.id), a.compose.replace("{text}", encode(text)))
        }
        return
    }
    val chosen = targets.filter { storeName(it.first.id, it.second.id) in picked }
    Scroll {
        Field(text, "Write something", lines = 3) { text = it; posting = false }
        Strip(Modifier.testTag("targets")) {
            targets.forEach { (a, x) ->
                val id = storeName(a.id, x.id)
                Chip("${a.label} · ${x.handle}", id in picked) { picked = if (id in picked) picked - id else picked + id; posting = false }
            }
        }
        chosen.forEach { (a, x) ->
            val over = a.limit > 0 && text.length > a.limit
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp)).padding(10.dp)) {
                Text("${a.label} · ${x.handle}  ${text.length}" + (if (a.limit > 0) "/${a.limit}" else "") + (if (over) "  too long" else ""),
                    color = if (over) MaterialTheme.colorScheme.error else Color(a.color), fontSize = 12.sp)
                Text(if (over) text.take(a.limit) else text)
                if (posting && !over) Strip { Chip("Open ${a.label} to post", true) { open = a to x } }
            }
        }
        Strip { Chip("Post", chosen.isNotEmpty() && text.isNotBlank()) { if (chosen.isNotEmpty() && text.isNotBlank()) { platform.actions.copy("post", text); posting = true } } }
        if (posting) Note("The text is copied. Open each platform and publish it there.")
        Field(whenText, "Schedule for (date and time)") { whenText = it }
        Strip {
            Chip("Schedule", false) {
                if (text.isNotBlank() && whenText.isNotBlank()) { save(queue + "$whenText\u001F$text"); whenText = ""; text = "" }
            }
        }
        if (queue.isNotEmpty()) Note("Scheduled posts wait here; nothing is published on its own.")
        queue.forEach { entry ->
            Line("${entry.substringBefore('\u001F')} · ${entry.substringAfter('\u001F')}", MaterialTheme.colorScheme.primary) {
                text = entry.substringAfter('\u001F'); save(queue - entry)
            }
        }
    }
}

/** Followers and posts per account, as recorded on each sync, with the hand-off of the counts in the mySocials field names. */
@Composable
private fun InsightsPage(socials: Socials, tab: String) {
    val platform = LocalAppPlatform.current
    val accounts = remember(tab) { socials.accounts(tab).filter { it.second.stats.isNotEmpty() } }
    val all by produceState(emptyMap<String, Stats>(), tab) {
        accounts.forEach { (_, x) -> fetchStats(platform, socials, x.stats)?.let { value = value + (x.stats to it) } }
    }
    val top = all.values.maxOfOrNull { it.followers ?: 0 } ?: 0
    Scroll {
        Note("Per account over time, from the public mySocials page.")
        if (accounts.isEmpty()) Note("No account here publishes counts.")
        accounts.forEach { (a, x) ->
            val s = all[x.stats]
            Column(Modifier.fillMaxWidth()) {
                Text("${a.label} · ${x.handle}: ${s?.followers ?: "—"} followers, ${s?.posts ?: "—"} posts")
                val part = if (top > 0) (s?.followers ?: 0).toFloat() / top else 0f
                if (part > 0f) Box(Modifier.fillMaxWidth(part).height(8.dp).background(Color(a.color), RoundedCornerShape(4.dp)))
                Note(platform.kv(STORE).getString("history.${x.stats}").orEmpty().lines().takeLast(5).joinToString("   "))
            }
        }
        if (all.isNotEmpty()) Strip {
            Chip("Copy counts for mySocials", false) {
                platform.actions.copy("mySocials", all.entries.joinToString(",\n", "{\n", "\n}") { "\"${it.key}\": ${it.value.fields(socials.statsFields)}" })
            }
        }
    }
}

@Composable
private fun Scroll(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(horizontal = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
}

@Composable
internal fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        fontSize = 12.sp,
    )
}

@Composable
private fun Line(label: String, dot: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(dot, CircleShape))
        Text(label)
    }
}

@Composable
private fun Field(value: String, hint: String, lines: Int = 1, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth().padding(horizontal = 12.dp), placeholder = { Text(hint) }, minLines = lines)
}
