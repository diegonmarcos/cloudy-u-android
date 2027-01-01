package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.fleetdata.MlCatalog

/** Models > Tasks: the chat's task catalogue as before, then Cloud Tools' apps, its quick tasks and the ML tasks. */
@Composable
fun ModelTasksPage(theme: AiTheme, modifier: Modifier = Modifier, chatTasks: @Composable () -> Unit) {
    var tab by rememberSaveable { mutableStateOf("chat") }
    Column(modifier) {
        HubChips(listOf("chat" to "Chat tasks", "apps" to "Apps", "quick" to "Quick tasks", "ml" to "ML tasks"), tab, HubTags.TAB, theme) { tab = it }
        if (tab == "chat") chatTasks()
        else Column(Modifier.verticalScroll(rememberScrollState()).padding(theme.metrics.gap).testTag("tasks_" + tab), verticalArrangement = Arrangement.spacedBy(theme.metrics.gap)) {
            val ctx = siContext()
            when (tab) {
                "apps" -> {
                    val data by remember { siToolsModels(ctx) }.collectAsState(null)
                    val apps = data?.apps.orEmpty()
                    HubHead("Apps · ${apps.size} pipelines (Cloud Tools › Apps › List)", theme)
                    TextTable(listOf("App", "Id", "Category", "Class", "What it does", "Pipeline (step · models)"), apps.map { a ->
                        listOf(a.name, a.id, data?.appCategories?.firstOrNull { it.id == a.category }?.label ?: a.category, a.cls, a.description,
                            a.pipeline.joinToString(" → ") { "${it.macro}(${it.models.joinToString(", ")})" })
                    }, theme, "tasks_apps", wide = setOf(4, 5))
                }
                "quick" -> {
                    val quick = remember { modelsDecl().quickTasks }
                    HubHead("Quick tasks · ${quick.size}", theme)
                    TextTable(listOf("Task", "Id", "What it does", "Worker model (API id)", "Max tokens"),
                        quick.map { listOf(it.label, it.id, it.blurb, it.worker, it.maxTokens.toString()) }, theme, "tasks_quick", wide = setOf(2, 3))
                }
                else -> {
                    val catalog by produceState<MlCatalog?>(null) { value = siMlCatalog(ctx) }
                    val tasks = catalog?.rows.orEmpty().filter { it.task.isNotBlank() }.groupBy { it.task }
                    HubHead("ML tasks · ${tasks.size}", theme)
                    if (catalog == null) HubLine("The ML catalogue is read on the phone (Cloud Store serves it).", theme)
                    TextTable(listOf("Task", "Tiers", "Models"), tasks.entries.sortedBy { it.key }.map { (t, rows) ->
                        listOf(t, rows.map { it.tier }.distinct().joinToString(", "), rows.joinToString(", ") { it.id })
                    }, theme, "tasks_ml", wide = setOf(2))
                }
            }
        }
    }
}
