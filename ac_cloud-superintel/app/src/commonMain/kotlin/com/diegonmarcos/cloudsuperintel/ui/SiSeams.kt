package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.runtime.Composable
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
