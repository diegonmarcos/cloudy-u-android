package com.diegonmarcos.cloudcontacts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as Line
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcontacts.facets.ContactFacets
import com.diegonmarcos.cloudcontacts.facets.ContactOrigin
import com.diegonmarcos.cloudcontacts.facets.OriginCategory
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.contacts.ChannelConfig
import com.diegonmarcos.superapp.contacts.Channels
import com.diegonmarcos.superapp.contacts.MergeEngine
import com.diegonmarcos.superapp.contacts.PersonChannel
import com.diegonmarcos.superapp.contacts.SocialImport
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** build.json::ui: the bottom nav Groups | Business | All | People | Configs (#1671) and its sections. */
val NAV: NavDecl by lazy { NavDecl.parse(AppConfig.UI_SECTIONS, AppConfig.UI_BOTTOM_NAV, AppConfig.UI_DEFAULT_SECTION) }

// one dark theme, on purpose: a monochrome list lit by the channel dots
private val Dim = Color(0xFF9AA5B3)
private val Faint = Color(0xFF5B6473)
private val Ink = Color(0xFFF2F4F7)
private val Surface = Color(0xFF10151C)
private val Surface2 = Color(0xFF171E28)
private val Edge = Color(0xFF1C2430)
private val Back = Color(0xFF0B0F14)
private val Danger = Color(0xFFFF7A6B)

private fun channelColor(hex: String): Color =
    hex.removePrefix("#").toLongOrNull(16)?.let { Color(0xFF000000 or it) } ?: Faint

/** The one root: the phone's activity and the web page's main() both call it. [start] is a build.json::ui page id, else the default section. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        // the shared Configs pages (General, Perms, About) draw with libs:ui-kit, which needs its theme around them
        CloudKitTheme(KitPalette(surface = Surface, surfaceSelected = Surface2, textPrimary = Ink, textSecondary = Dim, accent = Ink, hairline = Edge, tileInk = Back)) {
            ContactsShell(remember { contactsHost(platform) }, start)
        }
    }
}

/** What the pages read and do. */
private class Screen(val host: ContactsHost, val platform: AppPlatform) {
    var data by mutableStateOf<ContactsData?>(null)
    var problem by mutableStateOf<String?>(null)
    var reload by mutableIntStateOf(0)
    var open by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)
    val registry: List<ChannelConfig> = Channels.parse(AppConfig.CHANNELS).sortedBy { it.order }

    suspend fun load() {
        val fetched = host.fetch()
        problem = fetched.problem
        data = ContactsData(
            MergeEngine.merge(fetched.contacts), registry, ContactFacets.decode(host.groups),
            fetched.contacts.groupingBy { it.source }.eachCount(),
        )
    }

    fun toggle(id: String, group: String, on: Boolean) {
        val old = data ?: return
        val next = ContactFacets.assign(ContactFacets.decode(host.groups), id, group, on)
        host.groups = ContactFacets.encode(next)
        data = ContactsData(old.rows.map { it.person }, registry, next, old.sources)
        toast = (if (on) "Added to " else "Removed from ") + group
    }

    fun copy(text: String) {
        platform.actions.copy("Contact", text)
        toast = "Copied"
    }

    suspend fun import() {
        val picked = platform.files.pick() ?: return
        // capped at ~20MB: a runaway export is truncated rather than exhausting memory
        val result = SocialImport.parse(picked.bytes.decodeToString(0, minOf(picked.bytes.size, 20 * 1024 * 1024)))
        if (result == null) {
            toast = "Could not read that file"
            return
        }
        host.replaceImport(result.source, result.contacts)
        toast = "Imported ${result.contacts.size} from ${ContactsData.classifySource(result.source)}"
        reload++
    }

    fun remove(source: String) {
        host.removeImport(source)
        toast = "Removed ${ContactsData.classifySource(source)}"
        reload++
    }
}

@Composable
private fun ContactsShell(host: ContactsHost, start: String?) {
    val platform = LocalAppPlatform.current
    val screen = remember { Screen(host, platform) }
    LaunchedEffect(host.generation, screen.reload) { screen.load() }
    val configsDecl = NAV.section("configs")
    val startsInConfigs = start != null && configsDecl?.pages?.any { it.id == start } == true
    var section by rememberSaveable {
        mutableStateOf(if (startsInConfigs) "configs" else start?.takeIf { NAV.section(it) != null } ?: NAV.default()?.id ?: "all")
    }
    var configsPage by rememberSaveable { mutableStateOf(start?.takeIf { startsInConfigs }) }
    val goConfigs: (String?) -> Unit = { page ->
        section = "configs"
        configsPage = page
        screen.open = null
    }
    val go: (String) -> Unit = { id ->
        if (id == "configs") {
            goConfigs(configsPage)
        } else {
            section = id
            screen.open = null
        }
    }
    val current = NAV.section(section)
    val configs = if (section == "configs") configsDecl else null
    // Configs ends with the fleet-default tail: {General + own tabs} | Agents, Perms, Logcat, X-Ray App, About (strip and dropdown).
    val configsPages = if (configs != null) FleetConfigsExtensions.withTail(configs.pages) else emptyList()
    val page = configsLeaf(configs, configsPage)
    Box(Modifier.fillMaxSize().themeBackground(dark = true).statusBarsPadding()) {
        NavBarTopFirstRowScaffold(
            title = current?.label ?: fleetString("app_name"),
            // the open section (and in Configs its pages): the title path starts at the first section entry, so only the open one is listed;
            // #1483 every other section stays a peer in the title dropdown through [sections]
            hierarchy = if (configs != null) {
                titleHierarchy(configs.copy(pages = configsPages), page)
            } else {
                listOfNotNull(current?.let { HierarchyEntry(it.id, it.label, 0, it.id, selected = true) })
            },
            sections = NAV.sections,
            onNavigate = { e -> if (e.depth > 0 && e.sectionId == "configs") goConfigs(e.id) else go(e.sectionId) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { goConfigs(null) },
            onAi = host.aiAction(),
            modifier = Modifier.fillMaxSize(),
        ) {
            TopBarDrawer { close ->
                NAV.bottomSections().forEach { sec ->
                    Text(sec.label, Modifier.fillMaxWidth().clickable { go(sec.id); close() }.padding(horizontal = 20.dp, vertical = 14.dp))
                }
            }
            NavBarBottomHost(entries = NAV.islandEntries(), selectedId = section, onSelect = { go(it.id) }) {
                Column(Modifier.fillMaxSize()) {
                    if (configs != null) {
                        NavBarTopSecondRow(
                            pages = configsPages,
                            selectedId = page,
                            onSelect = { p -> goConfigs(p.leaf().id) },
                            underTopChrome = false,
                            surface = NAV.stripSurface(configs.id, darkTheme = true),
                        )
                    }
                    Box(Modifier.fillMaxSize().fleetPage(if (configs != null) page else section)) {
                        val person = screen.data?.rows?.firstOrNull { it.person.id == screen.open }
                        host.Back(person != null) { screen.open = null }
                        when {
                            person != null -> Switchboard(screen, person)
                            configs == null -> ContactsPage(screen, section)
                            page == "import" -> ImportPage(screen)
                            page == "channels" -> ChannelsPage(screen)
                            isFleetConfigsPage(page) -> FleetConfigsPageBody(page, onAppConfigs = { goConfigs("import") })
                        }
                    }
                }
            }
        }
        screen.toast?.let { message ->
            LaunchedEffect(message) {
                delay(2200)
                screen.toast = null
            }
            Text(
                message,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).clip(CircleShape).background(Ink).padding(horizontal = 18.dp, vertical = 10.dp),
                color = Back, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
        }
    }
}

/** The Configs page to draw: the selected one when it is declared or an opt-in tail tab, else the first. */
private fun configsLeaf(configs: NavSection?, selected: String?): String {
    if (configs == null) return ""
    if (selected != null && (configs.path(selected).lastOrNull()?.id == selected || FleetConfigsExtensions.isOptInTail(selected))) return selected
    return configs.pages.firstOrNull()?.leaf()?.id.orEmpty()
}

private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

/** Groups | Business | All | People. */
@Composable
private fun ContactsPage(screen: Screen, section: String) {
    val data = screen.data
    var query by rememberSaveable(section) { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf<String?>(null) }
    var origin by rememberSaveable { mutableStateOf("all") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val hint = when {
        data == null || data.rows.isNotEmpty() -> "Try a different search or filter."
        screen.host.device -> "Grant Contacts in Configs > Perms, or import LinkedIn / Instagram in Configs > Import."
        else -> "Sign in to the fleet contacts server, or import LinkedIn / Instagram in Configs > Import."
    }
    val rows: LazyListScope.(List<com.diegonmarcos.cloudcontacts.Row>, Boolean, String, String) -> Unit = { list, tags, title, text ->
        if (data != null && list.isEmpty()) item { Empty(title, text) }
        items(list, key = { it.person.id }) { PersonRow(screen, it, tags) }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp).testTag("contacts_page:$section")) {
        screen.problem?.let { why ->
            item {
                Text(why, Modifier.padding(vertical = 8.dp), color = Danger, fontSize = 12.5.sp)
                // #1693 only Cloud Me starts a sign-in: the page sends the reader there and reads with the fleet session
                ActionButton("Sign in with Cloud Me") { screen.platform.actions.openFleetApp("cloud-me") }
            }
        }
        when (section) {
            "groups" -> {
                val groups = data?.groups.orEmpty()
                item { Header("Groups", "${groups.size} groups") }
                item { Chips(groups.map { Chip(it.name, it.name, it.count) }, group) { group = if (group == it) null else it } }
                val open = group?.takeIf { g -> groups.any { it.name == g } }
                if (open == null) {
                    items(groups) { g ->
                        ListRow(g.name, plural(g.count, "member", "members") + if (g.default) " · default group" else "") { group = g.name }
                    }
                    item { Note("Open a contact and tap a group to add or remove it.") }
                } else {
                    rows(data?.members(open).orEmpty(), true, "Nobody in $open yet", "Open a contact and tap $open to add it.")
                }
            }
            "business" -> {
                val total = data?.business("")?.size ?: 0
                item { Header("Business", plural(total, "company", "companies")) }
                item { Search(query, "Search company, email, phone…") { query = it } }
                rows(
                    data?.business(query).orEmpty(), true, if (total > 0) "No matches" else "No business contacts",
                    if (total > 0) "Try a different search." else hint,
                )
            }
            "people" -> {
                val persons = data?.persons("", null, null).orEmpty()
                val categories = OriginCategory.entries.filter { c -> persons.any { c in it.categories } }
                val origins = ContactOrigin.entries.filter { o -> persons.any { o in it.origins } }.sortedBy { it.label }
                val category = categories.firstOrNull { "cat:${it.label}" == origin }
                val app = origins.firstOrNull { "org:${it.label}" == origin }
                item { Header("People", plural(persons.size, "person", "people")) }
                item { Search(query, "Search name, org, email, phone…") { query = it } }
                item {
                    val chips = listOf(Chip("all", "All", persons.size)) +
                        categories.map { c -> Chip("cat:${c.label}", c.label, persons.count { c in it.categories }) } +
                        origins.map { o -> Chip("org:${o.label}", o.label, persons.count { o in it.origins }) }
                    Chips(chips, if (category == null && app == null) "all" else origin) { origin = it }
                }
                rows(data?.persons(query, category, app).orEmpty(), true, if (persons.isEmpty()) "No people yet" else "No matches", hint)
            }
            else -> {
                val total = data?.rows?.size ?: 0
                val labels = data?.sourceLabels.orEmpty()
                val selected = label?.takeIf { it in labels }
                fun count(keys: List<String>) = keys.sumOf { data?.sources?.get(it) ?: 0 }
                item { Header("Cloud Contacts", plural(total, "person", "people")) }
                item { Search(query, "Search name, org, email, phone…") { query = it } }
                item {
                    val chips = listOf(Chip("", "All", data?.sources?.values?.sum() ?: 0)) + labels.keys.sorted().map { Chip(it, it, count(labels.getValue(it))) }
                    Chips(chips, selected.orEmpty()) { label = it.ifEmpty { null } }
                }
                rows(
                    data?.all(query, selected).orEmpty(), false, if (total == 0) "No contacts yet" else "No matches",
                    if (total > 0) {
                        "Try a different search or filter."
                    } else if (screen.host.device) {
                        "Grant device contacts or import LinkedIn/Instagram from the Import tab."
                    } else {
                        hint
                    },
                )
            }
        }
        item { Spacer(Modifier.height(100.dp)) }
    }
}

@Composable
private fun Header(title: String, count: String) {
    Line(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(count, color = Faint, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Search(value: String, hint: String, onChange: (String) -> Unit) {
    BasicTextField(
        value, onChange,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface).border(1.dp, Edge, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp).testTag("contacts_search"),
        singleLine = true, textStyle = TextStyle(color = Ink, fontSize = 14.5.sp), cursorBrush = SolidColor(Ink),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, color = Faint, fontSize = 14.5.sp)
                field()
            }
        },
    )
}

private data class Chip(val id: String, val label: String, val count: Int?)

@Composable
private fun Chips(chips: List<Chip>, selected: String?, onPick: (String) -> Unit) {
    Line(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        chips.forEach { Pill(it.label + (it.count?.let { n -> "  $n" } ?: ""), it.id == selected) { onPick(it.id) } }
    }
}

@Composable
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(CircleShape).background(if (on) Ink else Surface).border(1.dp, if (on) Ink else Edge, CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        color = if (on) Back else Dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

@Composable
private fun Tag(text: String) {
    Text(
        text.uppercase(),
        Modifier.clip(CircleShape).background(Surface2).border(1.dp, Edge, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
        color = Dim, fontSize = 11.sp, fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun Avatar(row: com.diegonmarcos.cloudcontacts.Row, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Color.hsl(ContactsData.hue(row.person.name).toFloat(), 0.46f, 0.42f)),
        Alignment.Center,
    ) { Text(row.initials, color = Color.White, fontSize = (size / 3).sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun PersonRow(screen: Screen, row: com.diegonmarcos.cloudcontacts.Row, tags: Boolean) {
    val p = row.person
    Line(
        Modifier.fillMaxWidth().clickable { screen.open = p.id }.padding(vertical = 12.dp).testTag("contacts_row"),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Avatar(row, 44)
        Column(Modifier.weight(1f)) {
            Text(p.name.ifEmpty { p.org }, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(p.org, p.title).filter { it.isNotEmpty() }.joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = Faint, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Line(Modifier.padding(top = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                row.channels.take(6).forEach { Box(Modifier.size(8.dp).clip(CircleShape).background(channelColor(it.config.color))) }
                if (row.channels.size > 6) Text("+${row.channels.size - 6}", color = Faint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                if (tags) row.groups.forEach { Tag(it) }
            }
        }
        Text("›", color = Faint, fontSize = 20.sp)
    }
}

@Composable
private fun ListRow(title: String, meta: String, onClick: () -> Unit) {
    Line(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 13.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column {
            Text(title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(meta, color = Faint, fontSize = 12.sp)
        }
        Text("›", color = Faint, fontSize = 20.sp)
    }
}

@Composable
private fun Empty(title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Dim, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(text, Modifier.padding(top = 8.dp), color = Faint, fontSize = 13.5.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(top = 16.dp), color = Faint, fontSize = 11.5.sp)
}

@Composable
private fun SectionHeading(text: String) {
    Text(text.uppercase(), Modifier.padding(top = 24.dp, bottom = 10.dp), color = Faint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

/** One person: hero, group toggles, a tile per reachable channel with its actions, and the raw values (tap to copy). */
@Composable
private fun Switchboard(screen: Screen, row: com.diegonmarcos.cloudcontacts.Row) {
    val p = row.person
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp).testTag("contacts_switchboard")) {
        item {
            Line(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text("‹ Close", Modifier.clickable { screen.open = null }.padding(8.dp), color = Ink, fontSize = 14.sp)
                Text("Switchboard", color = Dim, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(row, 84)
                Text(p.name, Modifier.padding(top = 14.dp), color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                val sub = listOf(p.org, p.title).filter { it.isNotEmpty() }.joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = Faint, fontSize = 13.5.sp)
                Line(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp)) { p.sources.map { ContactsData.classifySource(it) }.distinct().forEach { Tag(it) } }
            }
        }
        item {
            SectionHeading("Groups")
            Line(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                screen.data?.groupNames.orEmpty().forEach { g -> Pill(g, g in row.groups) { screen.toggle(p.id, g, g !in row.groups) } }
            }
        }
        item { SectionHeading("Switchboard") }
        if (row.channels.isEmpty()) item { Empty("No channels", "No reachable channels for this contact yet.") }
        items(row.channels.chunked(2)) { pair ->
            Line(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
                pair.forEach { ChannelTile(screen, it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        val raw = p.phones.map { "Phone" to it } + p.emails.map { "Email" to it } + p.urls.map { "URL" to it } + p.handles.values.map { "Handle" to it }
        if (raw.isNotEmpty()) item { SectionHeading("Raw data") }
        items(raw) { (label, value) ->
            Line(Modifier.fillMaxWidth().clickable { screen.copy(value) }.padding(vertical = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Text(label.uppercase(), Modifier.width(54.dp), color = Faint, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                Text(value, Modifier.weight(1f), color = Ink, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Copy", color = Faint, fontSize = 11.sp)
            }
        }
        item { Spacer(Modifier.height(100.dp)) }
    }
}

@Composable
private fun Glyph(channel: ChannelConfig, size: Int) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(channelColor(channel.color)), Alignment.Center) {
        Text(channel.glyph, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun ChannelTile(screen: Screen, channel: PersonChannel, modifier: Modifier) {
    val installed = screen.host.installed(channel.config.pkg)
    Column(
        modifier.alpha(if (installed) 1f else 0.55f).clip(RoundedCornerShape(16.dp)).background(Surface).border(1.dp, Edge, RoundedCornerShape(16.dp)).padding(12.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Glyph(channel.config, 34)
        Text(channel.config.label, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(channel.value.ifEmpty { "—" }, color = Faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!installed) Text(if (screen.host.device) "app not installed — opens in browser" else "opens in the browser", color = Faint, fontSize = 10.5.sp)
        channel.actions.forEach { action ->
            Text(
                action.label,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(channelColor(channel.config.color))
                    .clickable { screen.host.open(action.uri, channel.config.pkg.orEmpty()) }.padding(vertical = 8.dp),
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(18.dp)).background(Surface).border(1.dp, Edge, RoundedCornerShape(18.dp)).padding(18.dp),
        Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun ActionButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ink).clickable(onClick = onClick).padding(vertical = 12.dp),
        color = Back, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    )
}

@Composable
private fun ImportPage(screen: Screen) {
    val scope = rememberCoroutineScope()
    val sources = screen.data?.sources.orEmpty()
    val pick: () -> Unit = { scope.launch { screen.import() } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp).testTag("contacts_page:import")) {
        item {
            Header("Import", "")
            Note(
                (if (screen.host.device) "Bring in device contacts and export files" else "Bring in export files") +
                    " from LinkedIn and Instagram. Everything merges into one people list — nothing is ever uploaded anywhere.",
            )
            Spacer(Modifier.height(14.dp))
        }
        if (screen.host.device && !screen.host.permissionGranted()) {
            item {
                Card {
                    Text("Merge device contacts", color = Ink, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    Text("Reads phone contacts and any synced accounts (e.g. Gmail) already on this device — nothing leaves the phone.", color = Dim, fontSize = 12.5.sp)
                    ActionButton("Grant access") { screen.host.requestPermission() }
                }
            }
        }
        item {
            Card {
                Text("LinkedIn", color = Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                Text("1. Settings → Data privacy\n2. Get a copy of your data → Connections\n3. Download the emailed Connections.csv", color = Dim, fontSize = 12.5.sp)
                ActionButton("Import Connections.csv", pick)
            }
            Card {
                Text("Instagram", color = Ink, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                Text(
                    "1. Accounts Center → Your information and permissions\n2. Download your information\n3. Select followers/following as JSON",
                    color = Dim, fontSize = 12.5.sp,
                )
                ActionButton("Import followers/following JSON", pick)
            }
        }
        val imported = sources.filterKeys { it != VCards.SOURCE && ContactsData.classifySource(it) !in listOf("Phone", "Gmail") }
        if (imported.isNotEmpty()) item { SectionHeading("Imported sources") }
        items(imported.toList()) { (source, count) ->
            Line(Modifier.fillMaxWidth().padding(vertical = 13.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column {
                    Text(ContactsData.classifySource(source), color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("$count contacts", color = Faint, fontSize = 12.sp)
                }
                Text("Remove", Modifier.clip(CircleShape).background(Surface2).clickable { screen.remove(source) }.padding(horizontal = 13.dp, vertical = 7.dp), color = Danger, fontSize = 12.sp)
            }
        }
        item {
            Note("LinkedIn: ${sources["linkedin"] ?: 0} connections imported · Instagram: ${sources["instagram"] ?: 0} contacts imported.")
            Spacer(Modifier.height(100.dp))
        }
    }
}

/** Configs > Channels: the build, the channel registry with each channel's install state, and the stack. */
@Composable
private fun ChannelsPage(screen: Screen) {
    val facts = screen.host.facts
    val stack = remember(facts) {
        runCatching { Json.parseToJsonElement(facts.stackLanguages).jsonObject }.getOrDefault(JsonObject(emptyMap()))
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp).testTag("contacts_page:channels")) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Cloud Contacts", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("v${facts.version} · ${facts.sha}", color = Faint, fontSize = 12.5.sp)
                Text(facts.buildTime, color = Faint, fontSize = 12.5.sp)
            }
            SectionHeading("Channel registry")
        }
        items(screen.registry) { c ->
            Line(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Glyph(c, 28)
                Text(c.label, Modifier.weight(1f), color = Ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                // a browser cannot ask what is installed
                val state = when {
                    !screen.host.device -> if (c.pkg.isNullOrEmpty()) "opens in the browser" else "on the phone"
                    screen.host.installed(c.pkg) -> "installed"
                    else -> "not installed"
                }
                Text(state, color = Faint, fontSize = 11.sp)
            }
        }
        if (stack.isNotEmpty()) item { SectionHeading("Stack") }
        items(stack.keys.sorted()) { language ->
            val d = stack.getValue(language).jsonObject
            Line(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween) {
                Text(language, color = Dim, fontSize = 12.5.sp)
                Text("${d["files"]?.jsonPrimitive?.content} files · ${d["loc"]?.jsonPrimitive?.content} loc", color = Faint, fontSize = 12.5.sp)
            }
        }
        item { Spacer(Modifier.height(100.dp)) }
    }
}
