package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.diegonmarcos.cloudsuperintel.Notebook
import com.diegonmarcos.cloudsuperintel.NotebookConfig
import com.diegonmarcos.cloudsuperintel.NotebookStore
import com.diegonmarcos.cloudsuperintel.Ranker
import com.diegonmarcos.cloudsuperintel.Source
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.superapp.ai.AiCtx
import com.diegonmarcos.superapp.ai.AiWeb
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch

@Composable
internal actual fun siContext(): AiCtx = AiWeb.context

internal actual fun siNotebookStore(ctx: AiCtx): NotebookStore {
    val kv = FleetPlatform.current.kv("si-notebooks")
    return NotebookStore({ kv.getString("notebooks").orEmpty() }, { kv.putString("notebooks", it) })
}

/** The embeddings service is mesh only: a page ranks by words. */
internal actual fun siRanker(cfg: NotebookConfig): Ranker? = null

/** A browser names itself; any header of ours would only add a preflight the site refuses. */
internal actual val siFetchHeaders: Map<String, String> get() = emptyMap()

@OptIn(ExperimentalUuidApi::class)
@Composable
internal actual fun rememberDocPicker(cfg: NotebookConfig, onPicked: (Source?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            val f = FleetPlatform.current.files.pick() ?: return@launch
            val text = if (f.mime.startsWith("text/") || f.mime in cfg.docMime) {
                val raw = f.bytes.decodeToString().take(cfg.urlMaxChars)
                if (f.mime == "text/html") Notebook.htmlText(raw) else raw
            } else ""
            onPicked(if (text.isBlank()) null else Source(Uuid.random().toString(), f.name, "doc", text, f.name))
        }
    }
}
