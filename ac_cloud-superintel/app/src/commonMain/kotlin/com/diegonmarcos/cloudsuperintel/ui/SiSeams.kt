package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.runtime.Composable
import com.diegonmarcos.cloudsuperintel.OrSnapshot
import com.diegonmarcos.cloudsuperintel.RouterStatus
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsuperintel.AiPageSpec
import com.diegonmarcos.cloudsuperintel.ToolsDecl
import com.diegonmarcos.cloudsuperintel.ToolsEntry
import com.diegonmarcos.cloudsuperintel.NotebookConfig
import com.diegonmarcos.cloudsuperintel.NotebookStore
import com.diegonmarcos.cloudsuperintel.Ranker
import com.diegonmarcos.cloudsuperintel.Source
import com.diegonmarcos.superapp.ai.AiCtx
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.bottomnav.NavSection
import kotlinx.coroutines.flow.Flow

/* What the shared pages ask of the platform: SiSeamsAndroid.kt on the phone, SiSeamsWasm.kt in the browser. */

/** The application's Context on the phone, the page's one value in a browser. */
@Composable
internal expect fun siContext(): AiCtx

internal expect fun siNotebookStore(ctx: AiCtx): NotebookStore

/** The fleet's embeddings and reranker, or null where they cannot be reached: the notebook then ranks by words alone. */
internal expect fun siRanker(cfg: NotebookConfig): Ranker?

/** The headers a fetched web source is asked with. */
internal expect val siFetchHeaders: Map<String, String>

/** Opens the platform's file picker; [onPicked] gets the document as a source, or null when it is not readable text. */
@Composable
internal expect fun rememberDocPicker(cfg: NotebookConfig, onPicked: (Source?) -> Unit): () -> Unit

/** Whether this platform can open another app at all. */
internal expect val siOpensApps: Boolean

internal expect fun siInstalled(ctx: AiCtx, app: String): Boolean

/** #2503 Open one declared Cloud Code / Cloud Tools page; false when the app is not there (nothing else claims the link). */
internal expect fun openCodeLink(ctx: AiCtx, app: String, link: String): Boolean

/** #2503 The router's live state through the doors this platform has. */
internal expect suspend fun siRouterStatus(ctx: AiCtx): RouterStatus

/** #2524 One GET of the router through the doors this platform has; null when none answered 2xx. */
internal expect suspend fun siGateway(ctx: AiCtx, path: String): String?

/** #2524 One keyless GET of a public address; null on any failure. */
internal expect suspend fun siPublicGet(ctx: AiCtx, url: String): String?

/** #2524 The tasks of the fleet's ML catalogue; null where this platform is not served it. */
internal expect suspend fun siMlTasks(ctx: AiCtx): List<com.diegonmarcos.cloudsuperintel.MlTask>?

/** #2524 Cloud Tools' model data (its apps), as the platform reads it. */
internal expect fun siToolsModels(ctx: AiCtx): kotlinx.coroutines.flow.Flow<com.diegonmarcos.cloudtoolssmallllms.data.ModelsData?>

/** OpenRouter's model list with its daily cache. */
internal interface OrList {
    suspend fun cached(): OrSnapshot?
    suspend fun stale(): Boolean
    suspend fun refresh(): OrSnapshot?
}

@Composable
internal expect fun rememberOrList(): OrList

/** A UTC time as the tables stamp it: date, minutes, "UTC". */
internal expect fun siStamp(atMs: Long): String

/** The test tags of the Tools section (the pages inside it carry :tools-pages' own). */
object ToolsTags {
    const val ROW = "tools_section_row"
    const val LOADING = "tools_section_loading"
    const val NO_RUNTIME = "tools_section_no_runtime"
    const val OPEN = "tools_section_open"
}

/* The shell's seams. */

/** The Context and API pages' declaration, now and after every update. */
internal expect fun siReadPages(ctx: AiCtx): Map<String, AiPageSpec>
internal expect fun siPages(ctx: AiCtx): Flow<Map<String, AiPageSpec>?>
internal expect fun siNotebookConfig(ctx: AiCtx): Flow<NotebookConfig?>

/** Topics > Telegram's link, "" while not known; [openTelegram] opens it outside the app. */
internal expect fun siTelegramUrl(ctx: AiCtx): Flow<String>
internal expect fun openTelegram(ctx: AiCtx, url: String)

/** The Configs section with the tail this platform has. */
internal expect fun siConfigsSection(section: NavSection): NavSection

@Composable
internal expect fun SiConfigsBody(pageId: String, label: String?)

@Composable
internal expect fun siMissingPerms(ids: List<String>): List<String>

@Composable
internal expect fun SiPermsFix(ids: List<String>, feature: String)

@Composable
internal expect fun SiTopics(modifier: Modifier)

@Composable
internal expect fun SiToolsPages(tools: ToolsDecl, entry: ToolsEntry, pageId: String, modifier: Modifier)

@Composable
internal expect fun SiSpecialists(lite: Boolean, theme: AiTheme, modifier: Modifier)

/** What a page needs before it can call the fleet from here: nothing on the phone, the fleet bearer in a browser. */
@Composable
internal expect fun SiAccess(sectionId: String?, page: AiPageSpec?)

internal expect val siVersionName: String
internal expect val siShortSha: String
