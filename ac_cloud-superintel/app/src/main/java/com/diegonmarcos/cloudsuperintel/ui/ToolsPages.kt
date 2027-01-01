package com.diegonmarcos.cloudsuperintel.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsuperintel.ToolsDecl
import com.diegonmarcos.cloudsuperintel.ToolsEntry
import com.diegonmarcos.cloudtoolssmallllms.core.MlCatalogue
import com.diegonmarcos.cloudtoolssmallllms.data.AppDef
import com.diegonmarcos.cloudtoolssmallllms.data.AppRun
import com.diegonmarcos.cloudtoolssmallllms.data.AppsState
import com.diegonmarcos.cloudtoolssmallllms.data.ModelsData
import com.diegonmarcos.cloudtoolssmallllms.data.StepRun
import com.diegonmarcos.cloudtoolssmallllms.ui.AppsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.MlsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsView
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.tools_loading
import com.diegonmarcos.cloudsuperintel.res.tools_no_runtime
import com.diegonmarcos.cloudsuperintel.res.tools_open_app
import com.diegonmarcos.cloudsuperintel.res.tools_step_not_run

/** The test tags of the Tools section (the pages inside it carry :tools-pages' own). */
object ToolsTags {
    const val ROW = "tools_section_row"
    const val LOADING = "tools_section_loading"
    const val NO_RUNTIME = "tools_section_no_runtime"
    const val OPEN = "tools_section_open"
}

/** The shared fleet declaration the MLs pages derive from. */
private const val FLEET = "constellation-fleet"

/**
 * #2503 The Apps page without Cloud Tools' on-device runtime: every app is browsed here; a run says it did not run, and
 * "Try in AI" opens Cloud Tools, which holds the models.
 */
class SiApps(override val models: ModelsData, private val notRun: String, private val openTools: () -> Unit) : AppsState {
    override var appFilter by mutableStateOf(models.appFilters.first().id)
    override var appId by mutableStateOf<String?>(null)
    override var appRun by mutableStateOf<AppRun?>(null)
        private set

    override fun closeApp() {
        appId = null
        appRun = null
    }

    override fun runApp(a: AppDef, input: String) {
        if (input.isBlank()) return
        appRun = AppRun(a.id, a.pipeline.map { StepRun(it.macro, it.models.firstOrNull(), null, notRun, null) }, null, false)
    }

    override fun tryInAi(model: String) = openTools()
}

/**
 * #2503 Cloud Tools' Models, MLs and Apps pages (:tools-pages, the files Cloud Tools draws) over the same data: its `tools-models`
 * dataset (served to this app by the fleet data manifest) and the shared fleet declaration.
 */
@Composable
fun ToolsPages(tools: ToolsDecl, entry: ToolsEntry, pageId: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val data by produceState<ModelsData?>(null, ctx) { FleetData.observe(ctx, ModelsData.DATASET) { ModelsData(it) }.collect { value = it } }
    val fleet by produceState<String?>(null, ctx) { FleetData.observe(ctx, FLEET) { it }.collect { value = it } }
    var view by remember { mutableStateOf(ModelsView.TABLE) }
    Column(modifier) {
        if (entry.kind == ToolsDecl.KIND_MLS) {
            val parsed = remember(fleet, tools) { fleet?.let { f -> runCatching { MlCatalogue.parse(f, tools.mlPages) } } }
            MlsPage(parsed?.getOrNull().orEmpty(), pageId, parsed?.exceptionOrNull()?.message ?: stringResource(Res.string.tools_loading).takeIf { parsed == null })
            return@Column
        }
        val models = data
        if (models == null) {
            Text(stringResource(Res.string.tools_loading), Modifier.padding(16.dp).testTag(ToolsTags.LOADING), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        if (entry.kind == ToolsDecl.KIND_MODELS) {
            ModelsPage(models, pageId, view, onView = { view = it })
        } else {
            val open = { openCodeLink(ctx, tools.app, entry.link.link); Unit }
            val notRun = stringResource(Res.string.tools_step_not_run)
            val apps = remember(models) { SiApps(models, notRun, open) }
            Text(
                stringResource(Res.string.tools_no_runtime),
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp).testTag(ToolsTags.NO_RUNTIME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = open, modifier = Modifier.testTag(ToolsTags.OPEN)) { Text(stringResource(Res.string.tools_open_app)) }
            AppsPage(apps, pageId) { BackHandler(onBack = it) }
        }
    }
}
