package com.diegonmarcos.cloudtoolssmallllms.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudtoolssmallllms.Decl
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudtoolssmallllms.R
import com.diegonmarcos.superapp.ai.AiChatPage
import com.diegonmarcos.superapp.ai.AiStrings
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.ai.materialAiTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width

/**
 * The shell: the fleet's shared bars (#1154, #1157) - the first row (Profile at the top right opens Cloud Account, the
 * gear opens Settings), the second row with the view icons of S-Models and M-Models, the bottom nav, the page gradient
 * and the one scroll collapse the scaffold owns - around the page build.json::ui declares for the section.
 */
@Composable
fun ToolsShell(model: ToolsModel) {
    val theme = toolsAiTheme()
    LaunchedEffect(Unit) { model.refreshStore() }
    // Apps' Try in AI sets the task from outside: the composer's Task control follows it.
    LaunchedEffect(model.chatTask) { if (model.chat.task != model.chatTask) model.chat.chooseTask(model.chatTask) }
    Chrome(model.section, model.page, onOpen = { s, p -> model.section = s; model.page = p }) { section, pageId ->
        fun open(sectionId: String, page: String?) { model.section = sectionId; model.page = page }
        when (section) {
            Decl.SECTION_APPS -> AppsPage(model, pageId ?: Decl.PAGE_APPS_GRID) { BackHandler(onBack = it) }
            Decl.SECTION_MODELS -> ModelsPage(model.models, pageId ?: Decl.PAGE_SMALL, model.view) { model.view = it }
            Decl.SECTION_AI -> AiChatPage(model.chat, theme, Modifier.imePadding().testTag(Tags.CHAT), aboveInput = { TaskRow(model) }, header = {
                Chip(stringResource(R.string.backend_auto), selected = model.backend == ToolsModel.AUTO, tag = Tags.BACKEND_AUTO) { model.chooseBackend(ToolsModel.AUTO) }
                Spacer(Modifier.width(ToolsMetrics.small))
                Chip(stringResource(com.diegonmarcos.cloudtoolssmallllms.pages.R.string.backend_openrouter), selected = model.backend == ToolsModel.OPENROUTER, tag = Tags.BACKEND_OPENROUTER) { model.chooseBackend(ToolsModel.OPENROUTER) }
                Spacer(Modifier.width(ToolsMetrics.small))
                Chip(stringResource(com.diegonmarcos.cloudtoolssmallllms.pages.R.string.backend_local), selected = model.backend == ToolsModel.LOCAL, tag = Tags.BACKEND_LOCAL) { model.chooseBackend(ToolsModel.LOCAL) }
                if (model.backend != ToolsModel.OPENROUTER && model.loadedNames().isEmpty()) {
                    Spacer(Modifier.width(ToolsMetrics.small))
                    Chip(stringResource(R.string.backend_load_in_store), icon = IconCatalog.vector("tasks")) { open(Decl.SECTION_STORE, Decl.PAGE_LOADED) }
                }
            })
            Decl.SECTION_STORE -> StorePage(model, pageId ?: Decl.PAGE_INSTALLED)
            Decl.SECTION_MLS -> MlsPage(model.mls, pageId ?: Decl.PAGE_ML_LITE, model.mlsNote)
            Decl.SECTION_SENSORS -> SensorsPage(pageId ?: Decl.PAGE_SENSORS_INBUILT, model.sensorsJson)
            Decl.SECTION_SETTINGS -> when (pageId) {
                "perms", "about", "privacy", "update", "health", "storage", "backup", "export", "agents", "cache", "logcat", "xray", "remote", "notifications" -> com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(pageId)   // #2031 Cache & Data
                else -> SettingsPage(model)
            }
            else -> {}
        }
    }
}

/**
 * #1483 Before Cloud Store has served this app's data (#1547: first run, Store not installed, nothing synced yet) the app still draws the
 * fleet's shared bars, so every section and page is reachable and says why it is empty, instead of a bare full-screen loading line.
 * Settings' fleet tail (Perms, About, ...) needs no app data and renders for real.
 */
@Composable
fun ToolsLoadingShell() {
    var section by remember { mutableStateOf(Decl.nav.default()?.id ?: Decl.nav.bottomNav.firstOrNull().orEmpty()) }
    var page by remember { mutableStateOf<String?>(null) }
    Chrome(section, page, onOpen = { s, p -> section = s; page = p }) { s, pageId ->
        if (s == Decl.SECTION_SETTINGS && pageId in setOf("perms", "about", "privacy", "update", "health", "storage", "backup", "export", "agents", "cache", "logcat", "xray", "remote", "notifications")) {
            com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(pageId!!)
        } else {
            Box(Modifier.fillMaxSize().padding(ToolsMetrics.gap).testTag(Tags.LOADING), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.data_loading), color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** The shared [ToolsChrome] with what only the phone adds: its declared nav and the fleet's Configs tail on Settings. */
@Composable
private fun Chrome(section: String, page: String?, onOpen: (String, String?) -> Unit, body: @Composable (String, String?) -> Unit) {
    ToolsChrome(
        nav = Decl.nav, section = section, page = page, appName = stringResource(R.string.app_name), onOpen = onOpen,
        // #1630 Settings (the app's Configs) is one page of its own, then the fleet-default tail: Settings | Agents, Perms, Logcat, X-Ray App, About.
        pages = { s ->
            if (s.id != Decl.SECTION_SETTINGS) s
            else s.copy(pages = com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(
                s.pages.ifEmpty { listOf(com.diegonmarcos.superapp.bottomnav.NavPage("settings", "Settings", "settings")) }))
        },
        onConfigs = { onOpen(Decl.SECTION_SETTINGS, null) },
        onAi = { onOpen(Decl.SECTION_AI, null) },
        body = body,
    )
}

/** The AI page's note for the task in force and the Stronger chip (the medium model at once); the TASK itself is the shared composer's Task control. */
@Composable
private fun TaskRow(model: ToolsModel) {
    Column(Modifier.fillMaxWidth().padding(horizontal = ToolsMetrics.gap), verticalArrangement = Arrangement.spacedBy(ToolsMetrics.small)) {
        val note = model.models.chatTasks.firstOrNull { it.id == model.chatTask }?.note
        if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row { Chip(stringResource(R.string.chat_stronger), selected = model.stronger, tag = Tags.STRONGER) { model.stronger = !model.stronger } }
    }
}

/** The Chat page's look: the fleet AI default (Material colours) in this app's words. */
@Composable
fun toolsAiTheme(): AiTheme = materialAiTheme(AiStrings(
    title = stringResource(R.string.app_name),
    hello = stringResource(R.string.chat_empty_title), helloSub = stringResource(R.string.chat_empty_body),
    askAnything = stringResource(R.string.chat_hint), send = stringResource(R.string.chat_send),
    thinking = stringResource(R.string.chat_working), chatError = stringResource(R.string.chat_failed),
))
