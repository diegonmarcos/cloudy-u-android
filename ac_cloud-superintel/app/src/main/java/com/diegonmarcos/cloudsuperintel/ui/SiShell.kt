package com.diegonmarcos.cloudsuperintel.ui

import com.diegonmarcos.cloudsuperintel.observe
import com.diegonmarcos.cloudsuperintel.observePages
import com.diegonmarcos.cloudsuperintel.readPages
import com.diegonmarcos.cloudsuperintel.SiOpen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsuperintel.AiData
import com.diegonmarcos.cloudsuperintel.BuildConfig
import com.diegonmarcos.cloudsuperintel.CgcLayout
import com.diegonmarcos.cloudsuperintel.Decl
import com.diegonmarcos.cloudsuperintel.AppConfig
import com.diegonmarcos.cloudsuperintel.SiColors
import org.jetbrains.compose.resources.StringResource
import com.diegonmarcos.cloudsuperintel.SiAi
import com.diegonmarcos.cloudsuperintel.shownPage
import com.diegonmarcos.cloudsuperintel.TopicsDecl
import com.diegonmarcos.cloudsuperintel.baked
import android.content.Intent
import android.net.Uri
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.diegonmarcos.superapp.ai.AiAttachHost
import com.diegonmarcos.superapp.ai.AiChatPage
import com.diegonmarcos.superapp.ai.AiForumChat
import com.diegonmarcos.superapp.ai.AiCatalogue
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiComposerDecl
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.ai.AiTaskCatalogue
import com.diegonmarcos.superapp.ai.ForumSessions
import com.diegonmarcos.superapp.ai.ForumTools
import com.diegonmarcos.superapp.ai.ForumWindows
import androidx.compose.runtime.mutableIntStateOf
import com.diegonmarcos.superapp.ai.ForumIcon
import com.diegonmarcos.superapp.ai.ForumStrings
import com.diegonmarcos.superapp.ai.ForumTopic
import com.diegonmarcos.superapp.ai.AiSessionGroups
import com.diegonmarcos.superapp.ai.AiSessionsPanel
import com.diegonmarcos.superapp.ai.AiSettingsPickers
import com.diegonmarcos.superapp.ai.AiStrings
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.ai.materialAiTheme
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.Paid
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Send
import com.diegonmarcos.cloudsuperintel.NotebookConfig
import com.diegonmarcos.cloudsuperintel.Persona
import com.diegonmarcos.superapp.bottomnav.TopBarDrawerWithActions
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.perms.PermsFixChip
import com.diegonmarcos.superapp.perms.rememberPermsMissing
import com.diegonmarcos.superapp.themebg.themeBackground
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.about_body
import com.diegonmarcos.cloudsuperintel.res.about_title
import com.diegonmarcos.cloudsuperintel.res.ai_not_served
import com.diegonmarcos.cloudsuperintel.res.backend_body
import com.diegonmarcos.cloudsuperintel.res.backend_gateway
import com.diegonmarcos.cloudsuperintel.res.backend_title
import com.diegonmarcos.cloudsuperintel.res.chat_failed
import com.diegonmarcos.cloudsuperintel.res.chat_hello
import com.diegonmarcos.cloudsuperintel.res.chat_hello_sub
import com.diegonmarcos.cloudsuperintel.res.chat_hint
import com.diegonmarcos.cloudsuperintel.res.chat_send
import com.diegonmarcos.cloudsuperintel.res.forum_admin
import com.diegonmarcos.cloudsuperintel.res.forum_all
import com.diegonmarcos.cloudsuperintel.res.forum_attach
import com.diegonmarcos.cloudsuperintel.res.forum_back
import com.diegonmarcos.cloudsuperintel.res.forum_call
import com.diegonmarcos.cloudsuperintel.res.forum_emoji
import com.diegonmarcos.cloudsuperintel.res.forum_empty_sub
import com.diegonmarcos.cloudsuperintel.res.forum_empty_title
import com.diegonmarcos.cloudsuperintel.res.forum_info
import com.diegonmarcos.cloudsuperintel.res.forum_message
import com.diegonmarcos.cloudsuperintel.res.forum_messages
import com.diegonmarcos.cloudsuperintel.res.forum_more
import com.diegonmarcos.cloudsuperintel.res.forum_new_session
import com.diegonmarcos.cloudsuperintel.res.forum_new_topic
import com.diegonmarcos.cloudsuperintel.res.forum_participants
import com.diegonmarcos.cloudsuperintel.res.forum_sessions
import com.diegonmarcos.cloudsuperintel.res.forum_thinking
import com.diegonmarcos.cloudsuperintel.res.forum_today
import com.diegonmarcos.cloudsuperintel.res.forum_topics
import com.diegonmarcos.cloudsuperintel.res.forum_voice
import com.diegonmarcos.cloudsuperintel.res.forum_yesterday
import com.diegonmarcos.cloudsuperintel.res.models_body
import com.diegonmarcos.cloudsuperintel.res.models_title
import com.diegonmarcos.cloudsuperintel.res.tools_missing
import com.diegonmarcos.cloudsuperintel.res.tools_opens
import com.diegonmarcos.cloudsuperintel.res.win_cost
import com.diegonmarcos.cloudsuperintel.res.win_cost_sub

/** The test tags the shell is driven by. */
object SiTags {
    const val SHELL = "si_shell"
    const val CHAT = "si_chat"
    const val SECOND_ROW = "si_second_row"
    const val CGC_ROWS = "si_cgc_rows"
    const val PAGE_TEXT = "si_page_text"
    const val NOTEBOOK_ROW = "si_notebook_row"
}

/** The chat page's look: the fleet AI default (Material colours) with Markdown answers on, in this app's words. */
@Composable
fun siAiTheme(): AiTheme = materialAiTheme(
    AiStrings(
        title = AppConfig.APP_NAME,
        hello = stringResource(Res.string.chat_hello),
        helloSub = stringResource(Res.string.chat_hello_sub),
        askAnything = stringResource(Res.string.chat_hint),
        send = stringResource(Res.string.chat_send),
        chatError = stringResource(Res.string.chat_failed),
    ),
).copy(markdown = true)

/**
 * The shell: the shared first row (Profile at the top right opens Cloud Account; the hamburger opens the sessions
 * drawer), the second row with the page icons, the bottom nav, the shared page gradient and the shared scroll collapse,
 * all from libs (#1154, #1157). Which sections and pages exist is build.json::ui, read through [Decl.nav].
 */
@Composable
fun SiShell() {
    val ctx = LocalContext.current.applicationContext
    // #1547 the personas and the notebook's knobs are served datasets: the default router and the default notebook config show while they load.
    val personas by produceState(SiAi.personas(ctx), ctx) { SiAi.observe(ctx).collect { value = SiAi.personas(ctx) } }
    val siDefault = SiAi.defaultId(ctx)
    val notebooks = remember { NotebookModel(ctx) }
    LaunchedEffect(notebooks) { NotebookConfig.observe(ctx).collect { if (it != null) notebooks.cfg = it } }
    val nav = Decl.nav
    // #1562 the page declaration is a served dataset: no Context page until it is served (never a crash), then it appears.
    val aiPages by produceState(AiData.readPages(ctx), ctx) { AiData.observePages(ctx).collect { if (it != null) value = it } }
    var section by rememberSaveable { mutableStateOf(nav.default()?.id ?: Decl.SECTION_SI) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    // #2503 the app's own Configs, drawn as Settings > Apps Configs: {Models, Backend} | the fleet-default tail (#1630).
    val sec = nav.section(section)?.let { s ->
        if (s.id == Decl.SECTION_CONFIGS) s.copy(pages = com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(s.pages)) else s
    }
    // #2083 a page may be a container (Context > CGCs holds the persona chats): the page shown is its leaf, the top strip marks its top tab.
    // #2523 a page with its own data is shown as itself (Cloudy MCP KGs holds the CGC experts).
    val pageId = sec?.shownPage(page, aiPages.keys)
    val topId = sec?.path(pageId)?.firstOrNull()?.id ?: pageId
    val inCgcs = sec?.id == Decl.SECTION_CONTEXT && sec.path(pageId).any { it.id == CgcLayout.PAGE }
    val inNotebook = sec?.id == Decl.SECTION_TOPICS && topId == Decl.PAGE_NOTEBOOK
    val theme = siAiTheme()
    // The chat the drawer, the Models page and the sessions follow: the open persona's, else the router's.
    val persona = personas.firstOrNull { it.id == pageId && (sec?.id == Decl.SECTION_SI || inCgcs) }
    // The SI tab's thread persona (the topic strip) is hoisted here so the drawer, the Tools pages and the sessions follow it.
    var forumPersona by rememberSaveable { mutableStateOf(siDefault) }
    val chatPersona = if (sec?.id == Decl.SECTION_SI) forumPersona else persona?.id
    val chat = remember(chatPersona) { SiAi.chat(ctx, chatPersona) }
    // The composer's declaration (the served dataset `composer`, #1547; this default shows while it loads): (+) attach, Task, Specialist, Agent, Model, Effort, Mode, then row 2 (#1854): Plugins, Plugins-Perf | Cloudy Apps, Weby Apps, KG-Cloud-infra | Repos, Skills, KG-Store | Hooks | More.
    val composerDecl by produceState(AiComposerDecl("cloud-superintel", listOf("plus", "task", "specialist", "agent", "model", "effort", "mode", "plugins", "perf", "kg_apps", "weby_apps", "kg_infra", "kg_repos", "skills", "kg_store", "hooks", "more")), ctx) { AiComposerDecl.observe(ctx).collect { if (it != null) value = it } }
    // The Models pages need the model list and the task list the chat page would have loaded.
    if (sec?.id == Decl.SECTION_MODELS) LaunchedEffect(chat) {
        if (chat.models.isEmpty()) chat.models = withContext(Dispatchers.IO) { runCatching { chat.host().models() }.getOrDefault(emptyList()) }
        if (chat.tasks.isEmpty()) chat.tasks = withContext(Dispatchers.IO) { runCatching { AiCatalogue.load(ctx).tasks }.getOrDefault(emptyList()).ifEmpty { AiDesign.loadTasks(ctx) } }
    }
    val entries = nav.islandEntries()
    // The (+) menu's Files, Image and Camera: their Perms rows are libs:perms' (build.json::perms.needs), shown as "Fix in Perms" while missing.
    val attachHost = remember { AiAttachHost(missing = { ids -> rememberPermsMissing(ids).map { it.id } }, fix = { ids -> PermsFixChip(ids, ATTACH_FEATURE) }) }
    // #2503 Topics > Telegram is the owner's group topic: opened outside (the Telegram app when installed, else the browser); the page stays.
    val activity = LocalContext.current
    val telegramUrl by produceState("", ctx) { TopicsDecl.baked.telegramDataset.takeIf { it.isNotBlank() }?.let { ds -> FleetData.observe(ctx, ds) { TopicsDecl.telegramUrl(it) }.collect { value = it.orEmpty() } } }
    val code = remember { com.diegonmarcos.cloudsuperintel.CodeLinks.fromSections(String(java.util.Base64.getDecoder().decode(BuildConfig.UI_SECTIONS_B64))) }
    val tools = remember { com.diegonmarcos.cloudsuperintel.ToolsDecl.fromSections(String(java.util.Base64.getDecoder().decode(BuildConfig.UI_SECTIONS_B64))) }
    // #2524 an old Models page id opens the page that holds it now; Agents opens inside the Cloudy AI Router.
    val models = remember { modelsDecl() }
    var hubStart by rememberSaveable { mutableStateOf<String?>(null) }
    fun open(sectionId: String, to: String?) {
        hubStart = to?.let { models.views[it] }
        val pageId = models.resolve(to)
        // #2503 Tools > Store and Sensors open in Cloud Tools, as a Code page opens in Cloud Code.
        if (sectionId == Decl.SECTION_TOOLS) tools.links.pages.firstOrNull { it.id == pageId }?.let { openCodeLink(activity, tools.app, it.link) }
        // #2503 picking a Code page goes to that page of Cloud Code; this side keeps the page's row, which says so when it is not installed.
        if (sectionId == Decl.SECTION_CODE) code.pages.firstOrNull { it.id == pageId }?.let { openCodeLink(activity, code.app, it.link) }
        if (pageId == Decl.PAGE_TELEGRAM) openTelegram(activity, telegramUrl) else { section = sectionId; page = pageId }
    }
    // The Cost window (#1854): the top-right icon opens it, and so does the SuperApp's AI badge (below).
    val windows = remember(aiPages) { siWindows(aiPages[PAGE_COST]) { AiPage(it) } }
    var costFromLink by remember { mutableStateOf(false) }
    // #1543 a deep link (the SuperApp AI badge -> Cost): opened once. Cost is the SI window now (#1854); any other target must be a declared section.
    val asked = SiOpen.pending
    androidx.compose.runtime.LaunchedEffect(asked) {
        if (asked != null) {
            if (asked.section == PAGE_COST) { open(Decl.SECTION_SI, siDefault); costFromLink = true }
            else nav.section(asked.section)?.let { s -> open(s.id, asked.page?.takeIf { p -> s.path(models.resolve(p).orEmpty()).isNotEmpty() }) }
            SiOpen.pending = null
        }
    }
    if (costFromLink) aiPages[PAGE_COST]?.let { spec ->
        SiWindow(stringResource(Res.string.win_cost), stringResource(Res.string.win_cost_sub), WindowTags.COST, { costFromLink = false }) { AiPage(spec) }
    }

    Box(Modifier.fillMaxSize().themeBackground(dark = true).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))) {
        NavBarTopFirstRowScaffold(
            title = sec?.label ?: AppConfig.APP_NAME,
            hierarchy = sec?.let { titleHierarchy(it, pageId) }.orEmpty(),
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = nav.sections,
            onNavigate = { e -> open(e.sectionId, if (e.depth == 0) null else e.id) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { open(Decl.SECTION_CONFIGS, null) },
            onAi = { open(Decl.SECTION_SI, siDefault) },
            dark = true,
        ) {
            NavBarBottomHost(
                entries = entries,
                selectedId = section,
                onSelect = { open(it.id, null) },
                modifier = Modifier.testTag(SiTags.SHELL),
            ) {
                // The hamburger's left drawer: new chat, then the sessions (open, rename, delete).
                TopBarDrawerWithActions { close -> AiSessionsPanel(chat, theme, onPicked = { if (persona == null) open(Decl.SECTION_SI, siDefault); close() }) }
                val pageBody: @Composable () -> Unit = {
                    Box(Modifier.fillMaxSize()) {
                        when (sec?.id) {
                            // SI (the router tab) is the chat surface: the left rail is the user's chat SESSIONS, the personas are a
                            // strip under the header (the router is "General"), and the composer carries the full AI tooling
                            // ((+) attach, Task, Agent, Model, Effort, Mode, MCP, More; model catalogue; image in/out).
                            Decl.SECTION_SI -> SiForum(ctx, personas, theme, forumPersona, { forumPersona = it }, composerDecl, attachHost, windows, Modifier.imePadding().testTag(SiTags.CHAT))
                            Decl.SECTION_TOPICS -> if (inNotebook) Decl.notebook?.let { nb ->
                                NavSectionLayout(nb, pageId, onSelect = { page = it.id }, modifier = Modifier.fillMaxSize().testTag(SiTags.NOTEBOOK_ROW)) {
                                    NotebookPage(notebooks, pageId.orEmpty(), theme, { page = it }, NotebookIds(Decl.PAGE_NB_NOTEBOOKS, Decl.PAGE_NB_SOURCES, Decl.PAGE_NB_CHAT, Decl.PAGE_NB_STUDIO))
                                }
                            } else TopicsHost(Modifier.imePadding())
                            Decl.SECTION_CODE -> CodePage(code, pageId.orEmpty(), Modifier.fillMaxSize())
                            // #2503 Cloud Tools' pages: a drawn entry keeps its own strip of sub-pages; a linked one is its row into Cloud Tools.
                            Decl.SECTION_TOOLS -> sec?.pages?.firstOrNull { it.id == topId }?.let { top ->
                                val entry = tools.entries.firstOrNull { it.id == top.id }
                                if (entry == null || entry.kind == com.diegonmarcos.cloudsuperintel.ToolsDecl.KIND_LINK) {
                                    CodePage(tools.links, top.id, Modifier.fillMaxSize(), Res.string.tools_opens, Res.string.tools_missing)
                                } else {
                                    NavSectionLayout(com.diegonmarcos.superapp.bottomnav.NavSection(top.id, top.label, top.icon, top.pages), pageId, onSelect = { page = it.id }, modifier = Modifier.fillMaxSize().testTag(ToolsTags.ROW)) {
                                        ToolsPages(tools, entry, pageId.orEmpty(), Modifier.fillMaxSize())
                                    }
                                }
                            }
                            // The Context pages and the API page are data (assets/ai/pages.json, by page id): the screen kind and the sources, no name here.
            else -> if (inCgcs) Decl.cgcs?.let { cg ->
                                // #2083 Context > CGCs: the experts keep their two rows (six groups), every expert the same shared single chat page over its own persona.
                                NavSectionLayout(cg, pageId, onSelect = { page = it.id }, modifier = Modifier.fillMaxSize().testTag(SiTags.CGC_ROWS)) {
                                    persona?.let { p ->
                                        LaunchedEffect(p.id) { SiAi.tune(p, chat) }
                                        AiChatPage(
                                            chat, theme.copy(strings = theme.strings.copy(hello = p.label, helloSub = p.role)),
                                            Modifier.imePadding().testTag(SiTags.CHAT), suggestions = p.suggestions, attach = attachHost,
                                        )
                                    }
                                }
                            } else if (pageId != null && aiPages[pageId]?.kind == AiData.KIND_APIS) Column(Modifier.fillMaxSize()) {
                                OpenRouterApiHead(theme)
                                AiPage(aiPages.getValue(pageId), onCost = { costFromLink = true }, onOpen = { open(Decl.SECTION_CONTEXT, it) })
                            } else if (Decl.llmTab(pageId) != null) LlmPage(Decl.llmTab(pageId).orEmpty(), theme, Modifier.fillMaxSize())
                            else if (pageId != null && aiPages[pageId] != null) AiPage(aiPages.getValue(pageId), onCost = { costFromLink = true }, onOpen = { open(Decl.SECTION_CONTEXT, it) }) else when (pageId) {
                                // #2524 the Models section's Tasks page: the chat's task catalogue and the other task lists.
                                Decl.PAGE_TOOLS_TASKS -> ModelTasksPage(theme, Modifier.fillMaxSize()) { AiTaskCatalogue(chat, theme, composerDecl, Modifier.fillMaxSize()) }
                                // #2217 the small models this phone can run locally when the C3 ML Routing gateway is off, per tier.
                                Decl.PAGE_SPECIALISTS_LITE -> SpecialistsPage(com.diegonmarcos.cloudsuperintel.Specialists.LITE, theme, Modifier.fillMaxSize())
                                Decl.PAGE_SPECIALISTS_TINY -> SpecialistsPage(com.diegonmarcos.cloudsuperintel.Specialists.TINY, theme, Modifier.fillMaxSize())
                                "general", "perms", "privacy", "update", "health", "storage", "backup", "export", "agents", "cache", "logcat", "xray", "remote", "notifications" -> com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(pageId.orEmpty())   // #2031 Cache & Data
                                Decl.PAGE_MODELS -> TextPage(Res.string.models_title, stringResource(Res.string.models_body)) { AiSettingsPickers(chat, theme) }
                                Decl.PAGE_ROUTER -> RouterHubPage(chat, theme, hubStart, onClose = { open(Decl.SECTION_SI, forumPersona) }, modifier = Modifier.fillMaxSize())
                                Decl.PAGE_BACKEND -> TextPage(Res.string.backend_title, stringResource(Res.string.backend_body) + "\n\n" + stringResource(Res.string.backend_gateway, BuildConfig.AI_GATEWAY_URL))
                                Decl.PAGE_ABOUT -> TextPage(Res.string.about_title, stringResource(Res.string.about_body, BuildConfig.VERSION_NAME, BuildConfig.GIT_SHORT_SHA))
                            }
                        }
                    }
                }
                // The section's child pages in the mode it declares or the user chose in Configs (one row, two rows, side menu).
                if (sec != null && sec.pages.isNotEmpty()) {
                    // #2523 a tap on the tab already on (a CGC chat under Cloudy MCP KGs) goes back to that tab's page.
                    NavSectionLayout(sec, topId, onSelect = { if (it.id != topId) open(sec.id, it.id) }, onReselect = { open(sec.id, it.id) }, modifier = Modifier.fillMaxSize().testTag(SiTags.SECOND_ROW), content = pageBody)
                } else pageBody()
            }
        }
    }
}

/** #2503 Open the declared group topic: Telegram claims the link when installed, else the browser does. */
internal fun openTelegram(ctx: android.content.Context, url: String) {
    if (url.isBlank()) android.widget.Toast.makeText(ctx, uiString(Res.string.ai_not_served), android.widget.Toast.LENGTH_LONG).show()
    else runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The pages.json key of the Cost window (the SuperApp badge's deep link names it too). */
private const val PAGE_COST = "cost"

/** The libs:perms feature the attach menu's "Fix in Perms" chip reports. */
private const val ATTACH_FEATURE = "chat"

/**
 * The SI tab as a rich chat: the left rail is the user's chat SESSIONS (the real store, one avatar each, New chat on top), the
 * personas (the router is "General", each CGC expert a topic) are a strip under the styled header, the thread is that persona's
 * libs:ai chat, and the composer carries the full AI tooling (ForumTools). The forum, bubbles, receipts, background and composer
 * are libs:ai's (AiForumChat). #1563 had replaced the chat page's tooling with a bare composer; it is back, and the sessions
 * rail replaces the topics rail.
 */
@Composable
private fun SiForum(
    ctx: android.content.Context, personas: List<Persona>, theme: AiTheme, selected: String, onSelect: (String) -> Unit,
    decl: AiComposerDecl, attachHost: AiAttachHost, windows: ForumWindows, modifier: Modifier,
) {
    val topics = remember(personas) {
        personas.map { p ->
            ForumTopic(
                id = p.id,
                label = if (p.router) "General" else p.label,
                badge = if (p.router) "#" else p.label.take(3),
                chat = SiAi.chat(ctx, p.id),
                senderName = p.label,
            )
        }
    }
    val current = personas.firstOrNull { it.id == selected } ?: personas.first()
    val chat = topics.first { it.id == current.id }.chat
    LaunchedEffect(current.id) { SiAi.tune(current, chat) }
    var tick by remember { mutableIntStateOf(0) }
    // The hamburger opens the all-chats drawer (every chat, searchable, in named groups that persist).
    val groups = remember { AiSessionGroups.prefs(ctx, "cloud-superintel") }
    val stored = remember(tick, chat.session.id, chat.session.title, chat.session.messages.size, chat.sending) { chat.host().sessions() }
    // The open session is always on the rail, first, until it is stored (a fresh chat has no message yet).
    val list = if (stored.any { it.id == chat.session.id }) stored else listOf(chat.session) + stored
    AiForumChat(
        topics = topics,
        selectedId = current.id,
        onSelect = onSelect,
        theme = theme,
        modifier = modifier,
        strings = forumStrings(),
        icon = siForumIcon,
        adminColor = SiColors.ok,
        onNewTopic = null,
        onCall = {},
        onInfo = { chat.page = AiChatState.PAGE_MODELS },
        onMore = {},
        sessions = ForumSessions(list, chat.session.id, onOpen = { chat.open(it) }, onNew = { chat.fresh(); tick++ }, groups = groups),
        tools = ForumTools(decl, attach = attachHost, windows = windows),
    )
}

/** The forum's words from this app's resources. */
@Composable
private fun forumStrings(): ForumStrings = ForumStrings(
    topics = stringResource(Res.string.forum_topics),
    all = stringResource(Res.string.forum_all),
    newTopic = stringResource(Res.string.forum_new_topic),
    newSession = stringResource(Res.string.forum_new_session),
    sessions = stringResource(Res.string.forum_sessions),
    untitled = stringResource(Res.string.forum_new_session),
    participants = stringResource(Res.string.forum_participants),
    admin = stringResource(Res.string.forum_admin),
    messages = stringResource(Res.string.forum_messages),
    message = stringResource(Res.string.forum_message),
    today = stringResource(Res.string.forum_today),
    yesterday = stringResource(Res.string.forum_yesterday),
    emptyTitle = stringResource(Res.string.forum_empty_title),
    emptySub = stringResource(Res.string.forum_empty_sub),
    thinking = stringResource(Res.string.forum_thinking),
    errorPrefix = stringResource(Res.string.chat_failed),
    back = stringResource(Res.string.forum_back),
    more = stringResource(Res.string.forum_more),
    call = stringResource(Res.string.forum_call),
    info = stringResource(Res.string.forum_info),
    emoji = stringResource(Res.string.forum_emoji),
    attach = stringResource(Res.string.forum_attach),
    voice = stringResource(Res.string.forum_voice),
    send = stringResource(Res.string.chat_send),
)

/** The forum's icon names mapped to Material symbols (material-icons-extended), drawn tinted with a content description. */
private val siForumIcon: ForumIcon = { name, size, tint, description ->
    val vector = when (name) {
        "board", "topics" -> Icons.Outlined.Menu
        "back" -> Icons.Outlined.ChevronLeft
        "more" -> Icons.Outlined.MoreVert
        "call" -> Icons.Outlined.Call
        "info" -> Icons.Outlined.Info
        "emoji" -> Icons.Outlined.Mood
        "attach" -> Icons.Outlined.AttachFile
        "mic" -> Icons.Outlined.Mic
        "send" -> Icons.Outlined.Send
        "new" -> Icons.Outlined.AddCircleOutline
        "menu" -> Icons.Outlined.Menu
        "usage" -> Icons.Outlined.Paid
        "context" -> Icons.Outlined.DataUsage
        "files" -> Icons.Outlined.Folder
        "camera" -> Icons.Outlined.PhotoCamera
        else -> Icons.Outlined.Info
    }
    Icon(imageVector = vector, contentDescription = description, tint = tint, modifier = Modifier.size(size))
}

/** A plain settings page: a title, a paragraph, and the page's own controls under them. */
@Composable
private fun TextPage(title: StringResource, body: String, extra: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp).testTag(SiTags.PAGE_TEXT))
        extra()
    }
}
