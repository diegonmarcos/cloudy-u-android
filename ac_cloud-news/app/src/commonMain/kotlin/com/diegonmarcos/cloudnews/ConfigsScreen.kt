package com.diegonmarcos.cloudnews

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * #2490 the Configs groups that are the app's own (Media, Events, News, Apify), every control of the page's. [onLook] is called
 * after a change the other tabs draw with (theme, pictures, sources).
 */
@Composable
fun ConfigsScreen(host: DemoHost, page: String, dark: Boolean, onLook: () -> Unit, modifier: Modifier = Modifier) {
    val colors = remember(dark) { NewsColors(dark) }
    Column(modifier.fillMaxSize().background(colors.page).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 96.dp).testTag("news:configs:$page")) {
        Text(ConfigText.TITLE, Modifier.padding(top = 18.dp, bottom = 12.dp), color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        when (page) {
            "events" -> EventsConfigs(host, colors)
            "news" -> NewsConfigs(host, colors, onLook)
            "apify" -> ApifyConfigs(host, colors)
            else -> MediaConfigs(host, colors, onLook)
        }
    }
}

@Composable
private fun MediaConfigs(host: DemoHost, colors: NewsColors, onLook: () -> Unit) {
    Note(ConfigText.MEDIA_INTRO, colors)
    DeclaredSources(host, "media", colors, onLook)
    var has by remember { mutableStateOf(host.hasKey()) }
    var key by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    fun save(value: String) {
        val why = refusal(host.configure("setKey", value))
        message = why ?: ConfigText.SAVED
        if (why == null) {
            key = ""
            has = host.hasKey()
        }
    }
    Head(ConfigText.KEY_TITLE, colors)
    Note(ConfigText.KEY_NOTE + if (has) ConfigText.KEY_STORED else ConfigText.NO_KEY, colors)
    Field(key, ConfigText.KEY_HINT, colors, secret = true) { key = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(ConfigText.SAVE, colors) { if (key.isNotBlank()) save(key.trim()) }
        Button(ConfigText.CLEAR, colors) { save("") }
    }
    if (message.isNotEmpty()) Note(message, colors)
}

@Composable
private fun EventsConfigs(host: DemoHost, colors: NewsColors) {
    Note(ConfigText.EVENTS_INTRO, colors)
    DeclaredSources(host, "events", colors) {}
}

/** The declared sources of one area, Apify then Direct. The Events switches are the finder's own prefs; the others are sd.prefs. */
@Composable
private fun DeclaredSources(host: DemoHost, area: String, colors: NewsColors, onChange: () -> Unit) {
    val scope = rememberCoroutineScope()
    val decls = remember(host) { parseSourceDecls(host.sourceDecl()) }
    val finder = remember(host) { if (area == "events") EventsConfig(host.eventConfig()) else null }
    var mine by remember { mutableStateOf<String?>(null) }
    var events by remember { mutableStateOf<EventsPrefs?>(null) }
    var editing by remember { mutableStateOf("") }
    LaunchedEffect(host, area) {
        mine = host.stored(EventsKeys.SOURCES)
        events = finder?.let { eventsPrefs(it, host.stored(EventsKeys.PREFS)) }
    }
    fun keep(next: String) {
        mine = next
        scope.launch {
            host.store(EventsKeys.SOURCES, next)
            onChange()
        }
    }
    fun switch(row: SourceDeclRow, on: Boolean) {
        val prefs = events
        if (prefs == null) keep(sourceSwitched(mine, row.id, on))
        else prefs.copy(sources = prefs.sources + (row.id to on)).also {
            events = it
            scope.launch { host.store(EventsKeys.PREFS, it.toJson()) }
        }
    }
    listOf("apify" to ConfigText.APIFY, "direct" to ConfigText.DIRECT).forEach { (method, label) ->
        val rows = decls.section(area, method)
        Head("$label  ${rows.size}", colors)
        if (rows.isEmpty()) Note(ConfigText.NONE_DECLARED, colors)
        rows.forEach { row ->
            val on = events?.let { it.sources[row.id] == true } ?: sourceOn(mine, row)
            val actor = sourceActor(mine, row.id)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(enabled = method == "apify") { editing = if (editing == row.id) "" else row.id }) {
                    Text(row.label, color = if (row.enabled) colors.text else colors.textMuted, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    val used = if (method == "apify") actor.ifEmpty { row.actor } + " " else ""
                    Text(used + row.how, color = colors.textMuted, fontSize = 11.5.sp)
                }
                Switch(checked = on && row.enabled, onCheckedChange = { switch(row, it) }, enabled = row.enabled)
            }
            if (editing == row.id) {
                var typed by remember(row.id) { mutableStateOf(actor) }
                var bad by remember(row.id) { mutableStateOf(false) }
                Field(typed, row.actor, colors, wrong = bad) {
                    typed = it
                    bad = false
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(ConfigText.SAVE, colors) {
                        val value = typed.trim()
                        if (value.isNotEmpty() && !ACTOR_ID.matches(value)) bad = true
                        else {
                            keep(sourceActorSet(mine, row.id, value))
                            editing = ""
                        }
                    }
                    Button(ConfigText.DEFAULT, colors) {
                        keep(sourceActorSet(mine, row.id, ""))
                        editing = ""
                    }
                }
            }
        }
    }
    decls.errors.firstOrNull()?.let { Note("${decls.errors.size}${ConfigText.IGNORED}$it", colors) }
}

@Composable
private fun NewsConfigs(host: DemoHost, colors: NewsColors, onLook: () -> Unit) {
    val scope = rememberCoroutineScope()
    var theme by remember { mutableStateOf("dark") }
    var images by remember { mutableStateOf(true) }
    var demo by remember { mutableStateOf("auto") }
    var sources by remember { mutableStateOf(emptyList<FeedSource>()) }
    var active by remember { mutableStateOf("") }
    var topics by remember { mutableStateOf(emptyList<FeedTopic>()) }
    var declared by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<RunStatus?>(null) }
    var error by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var runs by remember { mutableIntStateOf(0) }
    val decls = remember(host) { parseSourceDecls(host.sourceDecl()) }

    LaunchedEffect(host, version) {
        theme = host.stored(PageStorage.THEME) ?: "dark"
        images = PageStorage.images(host.stored(PageStorage.IMAGES))
        demo = host.stored(FeedKeys.DEMO) ?: "auto"
        declared = host.stored(EventsKeys.SOURCES)
        runCatching {
            sources = sourcesOf(host.call("sources"))
            active = idOf(host.call("activeSource"))
            topics = topicsOf(host.call("topics"))
        }.onFailure { error = SavedText.LOAD_FAILED + it.message.orEmpty() }
    }
    LaunchedEffect(host, runs) {
        do {
            status = runCatching { runStatusOf(host.call("refreshStatus")) }.getOrNull()
            val running = status?.running == true
            if (running) delay(500)
        } while (running)
        if (runs > 0) version++
    }
    fun write(failed: String, done: () -> Unit = {}, call: suspend () -> String) {
        scope.launch {
            val why = runCatching { refusal(call()) }.getOrElse { it.message.orEmpty() }
            error = why?.let { "$failed: $it" }.orEmpty()
            if (why == null) done()
            version++
        }
    }
    fun refresh() {
        scope.launch {
            runCatching { host.call("refresh") }
            runs++
        }
    }
    if (error.isNotEmpty()) Text(error, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.errorBg).padding(12.dp), color = colors.errorText, fontSize = 13.sp)

    Head(ConfigText.APPEARANCE, colors)
    Note(ConfigText.APPEARANCE_NOTE, colors)
    Choice(ConfigText.THEMES, theme, colors) {
        theme = it
        scope.launch {
            host.store(PageStorage.THEME, it)
            onLook()
        }
    }

    Head(ConfigText.SOURCE, colors)
    Note(ConfigText.SOURCE_NOTE, colors)
    val offered = sources.filter { it.id == active || sourceOffered(decls, declared, "news", it.id) }
    if (sources.isEmpty()) Note(ConfigText.NO_SOURCES, colors)
    offered.forEach { s ->
        Row(
            Modifier.fillMaxWidth().clickable { if (s.id != active) write(FeedText.SWITCH_SOURCE_FAILED, { refresh() }) { host.call("setSource", s.id) } }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.label, color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(s.kind + " · " + s.capabilities.joinToString(", ") + if (s.requiresMesh) " · " + ConfigText.MESH else "", color = colors.textMuted, fontSize = 11.5.sp)
            }
            if (s.id == active) Text("✓", color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
    DeclaredSources(host, "news", colors) { version++ }
    Note(ConfigText.PRIVACY, colors)

    Head(ConfigText.TOPICS, colors)
    Note(ConfigText.TOPICS_NOTE, colors)
    var label by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    Note(ConfigText.LABEL, colors)
    Field(label, ConfigText.LABEL_HINT, colors) { label = it }
    Note(ConfigText.QUERY, colors)
    Field(query, ConfigText.QUERY_HINT, colors) { query = it }
    Button(ConfigText.ADD_TOPIC, colors) {
        val q = query.trim()
        if (q.isEmpty()) error = ConfigText.ENTER_QUERY
        else write(ConfigText.ADD_FAILED, {
            label = ""
            query = ""
        }) { host.call("addTopic", q, label.trim().ifEmpty { q }) }
    }
    val tone = sources.firstOrNull { it.id == active }?.capabilities?.contains("tone") == true
    if (topics.isEmpty()) Note(ConfigText.NO_TOPICS, colors)
    topics.forEach { t ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.label, color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                val average = if (tone) " · " + toneLabel(t.avgTone) else ""
                Text("${t.articleCount}${ConfigText.ARTICLES}$average", color = colors.textMuted, fontSize = 11.5.sp)
            }
            Switch(checked = t.enabled, onCheckedChange = { on -> write(ConfigText.UPDATE_FAILED) { host.call("setTopicEnabled", t.topic, on.toString()) } })
            Text(
                "×",
                Modifier.clickable { write(ConfigText.REMOVE_FAILED) { host.call("removeTopic", t.topic) } }.padding(12.dp).semantics { contentDescription = ConfigText.REMOVE },
                color = colors.textMuted, fontSize = 18.sp,
            )
        }
    }

    Head(ConfigText.DEMO, colors)
    Note(ConfigText.DEMO_NOTE, colors)
    Choice(ConfigText.DEMO_MODES, demo, colors) {
        demo = it
        scope.launch {
            host.setMode(it)
            version++
        }
    }
    Note(host.status(demo), colors)

    ApiConfigs(host, colors, version)

    Head(ConfigText.REFRESH, colors)
    Button(ConfigText.REFRESH_NOW, colors) { refresh() }
    status?.let { s ->
        Note(ConfigText.STATUS + " " + s.line, colors)
        s.lastFetch?.let { Note(ConfigText.LAST_FETCH + relTime(it, host.now()), colors) }
        s.messages.forEach { Note("• $it", colors) }
    }

    Head(ConfigText.IMAGES, colors)
    Note(ConfigText.IMAGES_NOTE, colors)
    Note(ConfigText.IMAGES_FAIL_NOTE, colors)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(ConfigText.SHOW_IMAGES, Modifier.weight(1f), color = colors.text, fontSize = 13.5.sp)
        Switch(checked = images, onCheckedChange = {
            images = it
            scope.launch {
                host.store(PageStorage.IMAGES, if (it) "1" else "0")
                onLook()
            }
        })
    }
}

/** The engine's own settings; [version] re-reads them when the rest of the group changed something. */
@Composable
private fun ApiConfigs(host: DemoHost, colors: NewsColors, version: Int) {
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf("") }
    var seconds by remember { mutableStateOf("") }
    var max by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(host, version) {
        runCatching { bridgeAnswer(host.call("config")).asObject() }
            .onSuccess {
                base = it["base"].str()
                seconds = it["refreshSeconds"].str()
                max = it["maxArticles"].str()
            }
            .onFailure { message = SavedText.LOAD_FAILED + it.message.orEmpty() }
    }
    Head(ConfigText.API, colors)
    Note(ConfigText.BASE_URL, colors)
    Field(base, "https://api.example.com/news", colors) { base = it }
    Note(ConfigText.REFRESH_SECONDS, colors)
    Field(seconds, "", colors) { seconds = it }
    Note(ConfigText.MAX_ARTICLES, colors)
    Field(max, "", colors) { max = it }
    Button(ConfigText.SAVE, colors) {
        scope.launch {
            message = runCatching { refusal(host.call("setConfig", configJson(base, seconds, max))) ?: ConfigText.SAVED }.getOrElse { it.message.orEmpty() }
        }
    }
    if (message.isNotEmpty()) Note(message, colors)
}

@Composable
private fun ApifyConfigs(host: DemoHost, colors: NewsColors) {
    val decls = remember(host) { parseSourceDecls(host.sourceDecl()) }
    var version by remember { mutableIntStateOf(0) }
    var mine by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(host) { mine = host.stored(EventsKeys.SOURCES) }
    Note(ConfigText.APIFY_INTRO, colors)
    val loaded = remember(host, version) { runCatching { apifySettingsOf(host.configure("apifyConfig")) } }
    val c = loaded.getOrNull()
    val current = c?.current
    if (c == null || current == null) {
        Note(loaded.exceptionOrNull()?.message.orEmpty(), colors)
        return
    }
    fun set(method: String, vararg args: String) {
        val why = refusal(host.configure(method, *args))
        message = why.orEmpty()
        if (why == null) version++
    }
    Head(ConfigText.RUN_ON, colors)
    Choice(c.backends.map { it.id to it.label }, current.id, colors) { set("apifySetBackend", it) }
    Note(if (current.cloudflare) ConfigText.ABOUT_CLOUDFLARE else if (current.selfHosted) ConfigText.ABOUT_SELF else ConfigText.ABOUT_APIFY, colors)
    if (current.cloudflare) Choice(ConfigText.CF_MODES, c.cfMode, colors) { set("apifySetCfMode", it) }
    if (current.cloudflare && c.cfMode == "worker") Setting(ConfigText.WORKER_URL, c.workerUrl, "https://edge-md-scraper.example.workers.dev", colors) { set("apifySetWorkerUrl", it) }
    if (current.cloudflare && c.cfMode == "rest") Setting(ConfigText.ACCOUNT_ID, c.accountId, ConfigText.ACCOUNT_HINT, colors) { set("apifySetAccount", it) }
    if (current.selfHosted) Setting(ConfigText.BASE_URL, c.selfUrl, "", colors) { set("apifySetSelfUrl", it) }

    var token by remember(current.id, version) { mutableStateOf("") }
    Head(if (current.selfHosted) ConfigText.FLEET_BEARER else ConfigText.API_TOKEN, colors)
    val hint = when {
        current.selfHosted -> ConfigText.FLEET_BEARER
        !current.cloudflare -> ConfigText.APIFY_TOKEN
        c.cfMode == "worker" -> ConfigText.WORKER_TOKEN
        else -> ConfigText.CF_TOKEN
    }
    Field(token, hint + if (current.hasToken) ConfigText.SAVED_ENCRYPTED else "", colors, secret = true) { token = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(ConfigText.SAVE, colors) { if (token.isNotBlank()) set("apifySetToken", current.id, token.trim()) }
        if (current.hasToken) Button(ConfigText.CLEAR, colors) { set("apifySetToken", current.id, "") }
    }
    Note(message.ifEmpty { if (current.hasToken) ConfigText.STORED else ConfigText.NOTHING_STORED }, colors)

    val rows = decls.sources.filter { it.method == "apify" }
    Head("${ConfigText.APIFY_SOURCES}  ${rows.size}", colors)
    rows.forEach { row ->
        Column(Modifier.padding(vertical = 4.dp)) {
            Text(row.label, color = colors.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(sourceActor(mine, row.id).ifEmpty { row.actor } + " " + row.area, color = colors.textMuted, fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun Head(text: String, colors: NewsColors) {
    Text(text.uppercase(), Modifier.padding(top = 20.dp, bottom = 6.dp), color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Note(text: String, colors: NewsColors) {
    Text(text, Modifier.padding(vertical = 4.dp), color = colors.textSecondary, fontSize = 11.5.sp)
}

@Composable
private fun Button(label: String, colors: NewsColors, onClick: () -> Unit) {
    Text(
        label, Modifier.padding(vertical = 6.dp).clip(RoundedCornerShape(50)).background(colors.fill).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        color = colors.fillText, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
    )
}

/** The page's segmented control. */
@Composable
private fun Choice(options: List<Pair<String, String>>, chosen: String, colors: NewsColors, onPick: (String) -> Unit) {
    Row(Modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceStrong).padding(2.dp)) {
        options.forEach { (id, label) ->
            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (id == chosen) colors.fill else colors.surfaceStrong).clickable { onPick(id) }.padding(horizontal = 12.dp, vertical = 7.dp)) {
                Text(label, color = if (id == chosen) colors.fillText else colors.textSecondary, fontSize = 12.5.sp)
            }
        }
    }
}

@Composable
private fun Field(value: String, hint: String, colors: NewsColors, secret: Boolean = false, wrong: Boolean = false, onChange: (String) -> Unit) {
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = TextStyle(color = colors.text, fontSize = 13.5.sp), cursorBrush = SolidColor(colors.text),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(colors.surface)
            .border(1.dp, if (wrong) colors.errorText else colors.border, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        decorationBox = { field ->
            if (value.isEmpty()) Text(hint, color = colors.textMuted, fontSize = 13.5.sp)
            field()
        },
    )
}

/** One stored value with its Save. */
@Composable
private fun Setting(label: String, stored: String, hint: String, colors: NewsColors, onSave: (String) -> Unit) {
    var typed by remember(stored) { mutableStateOf(stored) }
    Head(label, colors)
    Field(typed, hint, colors) { typed = it }
    Button(ConfigText.SAVE, colors) { onSave(typed.trim()) }
}
