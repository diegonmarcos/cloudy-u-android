package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.runtime.Composable
import com.diegonmarcos.cloudsuperintel.OrSnapshot
import com.diegonmarcos.cloudsuperintel.RouterStatus
import com.diegonmarcos.cloudsuperintel.NotebookConfig
import com.diegonmarcos.cloudsuperintel.NotebookStore
import com.diegonmarcos.cloudsuperintel.Ranker
import com.diegonmarcos.cloudsuperintel.Source
import com.diegonmarcos.superapp.ai.AiCtx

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

/** #2524 The fleet's ML catalogue where this platform is served it. */
internal expect suspend fun siMlCatalog(ctx: AiCtx): com.diegonmarcos.superapp.fleetdata.MlCatalog?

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
