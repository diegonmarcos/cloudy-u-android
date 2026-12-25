package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch
import com.diegonmarcos.cloudsuperintel.specialists.DeviceSpecialists
import com.diegonmarcos.cloudsuperintel.specialists.MlLibs
import com.diegonmarcos.cloudsuperintel.specialists.MlUpdateWorker
import com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore
import com.diegonmarcos.cloudsuperintel.specialists.StoreLibInstall
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.padding
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsuperintel.R
import com.diegonmarcos.cloudsuperintel.Specialists
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.fleetdata.MlCatalog
import com.diegonmarcos.superapp.fleetdata.MlRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The test tags of Models > Specialists Lite / Tiny. */
object SpecialistsTags {
    const val PAGE = "sp_page_"
    const val HEAD = "sp_head"
    const val ROW = "sp_row_"
    const val SOURCE = "sp_source"
    const val ACTION = "sp_action_"
    const val PROGRESS = "sp_progress"
    /** #2217 A3 the storage quota line and its choices (sp_quota_<MB>). */
    const val QUOTA = "sp_quota"
    const val QUOTA_CHOICE = "sp_quota_"
    /** #2336 the filter chips (sp_filter_<NAME>) and the all-libs verbs (sp_verb_<name>). */
    const val FILTER = "sp_filter_"
    const val VERB = "sp_verb_"
}

/** The columns of the Specialists tables (one table per tier). */
val SPECIALIST_COLUMNS = listOf("label", "kind", "state", "task", "size", "runs_on", "action", "apps", "runtime", "licence", "source", "id", "description")

@Composable
private fun spHead(col: String): String = when (col) {
    "label" -> stringResource(R.string.sp_col_name)
    "kind" -> stringResource(R.string.sp_col_kind)
    "runs_on" -> stringResource(R.string.sp_col_runs_on)
    "action" -> stringResource(R.string.sp_col_action)
    "apps" -> stringResource(R.string.sp_col_apps)
    "state" -> stringResource(R.string.sp_col_state)
    "task" -> stringResource(R.string.sp_col_task)
    "size" -> stringResource(R.string.sp_col_size)
    "runtime" -> stringResource(R.string.sp_col_runtime)
    "licence" -> stringResource(R.string.sp_col_licence)
    "source" -> stringResource(R.string.sp_col_source)
    "id" -> stringResource(R.string.sp_col_id)
    "description" -> stringResource(R.string.sp_col_description)
    else -> col
}

private fun spWidth(col: String): Dp = when (col) {
    "label" -> 190.dp
    "kind" -> 110.dp
    "runs_on" -> 110.dp
    "action" -> 190.dp
    "apps" -> 200.dp
    "state" -> 130.dp
    "task" -> 130.dp
    "size" -> 76.dp
    "runtime" -> 80.dp
    "licence" -> 200.dp
    "source" -> 80.dp
    "id" -> 230.dp
    "description" -> 360.dp
    else -> 90.dp
}

/**
 * #2217 / #2336 Models > Specialists Lite (tier lite) and Specialists Tiny (tier tiny): every row of the fleet's ML
 * catalogue for the tier in one table ([DenseTable]), grouped by category, with the filters, the all-libs verbs (moved from
 * Cloud Store), the storage quota and the per-row action.
 */
@Composable
fun SpecialistsPage(tier: String, theme: AiTheme, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var catalog by remember(tier) { mutableStateOf<MlCatalog?>(null) }
    var rows by remember(tier) { mutableStateOf<List<Specialists.Row>>(emptyList()) }
    var gatewayKnown by remember(tier) { mutableStateOf(false) }
    var device by remember(tier) { mutableStateOf<Map<String, String>>(emptyMap()) }
    // #2217 A3 the lib rows whose fleet release is newer than the phone's copy (Update is offered for these).
    var updates by remember(tier) { mutableStateOf<Set<String>>(emptySet()) }
    var progress by remember(tier) { mutableStateOf("") }
    var busy by remember(tier) { mutableStateOf(false) }
    var reload by remember(tier) { mutableStateOf(0) }
    var quota by remember(tier) { mutableStateOf(SpecialistsCore.DEFAULT_QUOTA_BYTES) }
    var used by remember(tier) { mutableStateOf(0L) }
    var auto by remember { mutableStateOf(MlLibs.autoUpdate(ctx)) }
    var wifi by remember { mutableStateOf(MlLibs.wifiOnly(ctx)) }
    val local = remember { DeviceSpecialists(ctx) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tier, reload) {
        withContext(Dispatchers.IO) {
            val experts = Specialists.experts(ctx)
            catalog = Specialists.catalog(ctx)
            gatewayKnown = experts != null
            // #2217 A3 the state on this phone (the binder's specialists() rows), merged over the gateway's.
            device = runCatching { local.rows().associate { it.id to it.state } }.getOrDefault(emptyMap())
            rows = Specialists.page(tier, catalog, experts, device, Specialists.installed(ctx))
            updates = runCatching { StoreLibInstall.updates(ctx, rows) }.getOrDefault(emptySet())
            quota = local.quotaBytes()
            used = runCatching { local.usedBytes() + MlLibs.usedBytes(ctx) }.getOrDefault(0L)
        }
    }
    val doneText = stringResource(R.string.sp_done)
    fun run(label: String, work: ((String) -> Unit) -> String) {
        if (busy) return
        busy = true
        progress = ""
        scope.launch {
            val why = withContext(Dispatchers.IO) { runCatching { work { progress = it } }.getOrElse { it.message ?: it.javaClass.simpleName } }
            progress = if (why.isEmpty()) "$label: $doneText" else "$label: $why"
            busy = false
            reload++
        }
    }
    val quotaSet = stringResource(R.string.sp_quota_set)
    SpecialistsView(
        tier = tier, theme = theme, modifier = modifier, catalog = catalog, rows = rows, gatewayKnown = gatewayKnown,
        device = device, updates = updates, progress = progress, busy = busy, quota = quota, used = used, auto = auto, wifi = wifi,
        onAction = { r, what ->
            when {
                what == Specialists.ACTION_OPEN -> {
                    val e = catalog?.endpoints?.firstOrNull { it.id == "c3-ml-routing-api" }
                    val url = e?.public?.ifEmpty { e.mesh }
                    if (url != null) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$url/v1/experts"))) }
                }
                what == Specialists.ACTION_REMOVE && r.source == "store" -> r.pkg?.let { MlLibs.remove(ctx, it) }
                else -> run(r.label) { step ->
                    when {
                        r.source == "store" -> MlLibs.install(ctx, r.id, step)
                        what == Specialists.ACTION_REMOVE -> local.uninstall(r.id)
                        else -> local.install(r.id) { line -> step(line) }
                    }
                }
            }
        },
        onVerb = { verb, label ->
            when (verb) {
                "check" -> reload++
                "install" -> run(label) { MlLibs.installEach(ctx, MlLibs.missing(rows), it) }
                "download" -> run(label) { MlLibs.downloadEach(ctx, MlLibs.downloadable(rows, updates), it) }
                "update" -> run(label) { MlLibs.installEach(ctx, MlLibs.updatable(rows, updates), it) }
                "adopt" -> run(label) { MlLibs.adopt(ctx, rows, it) }
                "auto" -> { auto = !auto; MlLibs.setAutoUpdate(ctx, auto); MlUpdateWorker.schedule(ctx) }
                "wifi" -> { wifi = !wifi; MlLibs.setWifiOnly(ctx, wifi); MlUpdateWorker.schedule(ctx) }
            }
        },
        onQuota = { mb -> if (local.setQuotaMb(mb)) { quota = local.quotaBytes(); progress = quotaSet.format(Specialists.size(quota)) } },
    )
}

/** The page's drawing, with nothing read or done here (tests render it from one catalogue fixture). */
@Composable
fun SpecialistsView(
    tier: String, theme: AiTheme, modifier: Modifier = Modifier, catalog: MlCatalog?, rows: List<Specialists.Row>, gatewayKnown: Boolean,
    device: Map<String, String> = emptyMap(), updates: Set<String> = emptySet(), progress: String = "", busy: Boolean = false,
    quota: Long = SpecialistsCore.DEFAULT_QUOTA_BYTES, used: Long = 0L, auto: Boolean = true, wifi: Boolean = true,
    onAction: (Specialists.Row, String) -> Unit = { _, _ -> }, onVerb: (String, String) -> Unit = { _, _ -> }, onQuota: (Long) -> Unit = {},
) {
    val c = theme.colors
    val t = theme.type
    val m = theme.metrics
    var filter by remember(tier) { mutableStateOf(Specialists.Filter.ALL) }
    val stateText = mapOf(
        Specialists.State.INSTALLED to stringResource(R.string.sp_state_installed),
        Specialists.State.NOT_INSTALLED to stringResource(R.string.sp_state_not_installed),
        Specialists.State.GATEWAY_READY to stringResource(R.string.sp_state_gateway_ready),
        Specialists.State.GATEWAY_MISSING to stringResource(R.string.sp_state_gateway_missing),
        Specialists.State.DISABLED to stringResource(R.string.sp_state_disabled),
        Specialists.State.REFERENCE to stringResource(R.string.sp_state_reference),
        Specialists.State.GATEWAY_UNKNOWN to stringResource(R.string.sp_state_gateway_unknown),
        Specialists.State.COMPILED_IN to stringResource(R.string.sp_state_compiled_in),
    )
    val sourceText = mapOf("gateway" to stringResource(R.string.sp_source_gateway), "store" to stringResource(R.string.sp_source_store), "build" to stringResource(R.string.sp_source_build))
    val filterText = mapOf(
        Specialists.Filter.ALL to stringResource(R.string.sp_filter_all), Specialists.Filter.INSTALLED to stringResource(R.string.sp_state_installed),
        Specialists.Filter.UPDATES to stringResource(R.string.sp_filter_updates), Specialists.Filter.MISSING to stringResource(R.string.sp_filter_missing),
        Specialists.Filter.GATEWAY to stringResource(R.string.sp_source_gateway), Specialists.Filter.LOCAL to stringResource(R.string.sp_filter_local),
        Specialists.Filter.BUILD_TIME to stringResource(R.string.sp_filter_build), Specialists.Filter.REFERENCE to stringResource(R.string.sp_state_reference),
    )
    val kindText = mapOf(
        MlRow.GATEWAY to stringResource(R.string.sp_kind_gateway), MlRow.LOCAL to stringResource(R.string.sp_kind_local),
        MlRow.BUILD_TIME to stringResource(R.string.sp_filter_build), MlRow.REFERENCE to stringResource(R.string.sp_state_reference),
    )
    val actionText = mapOf(
        Specialists.ACTION_INSTALL to stringResource(R.string.sp_install), Specialists.ACTION_REMOVE to stringResource(R.string.sp_remove),
        Specialists.ACTION_UPDATE to stringResource(R.string.sp_update), Specialists.ACTION_OPEN to stringResource(R.string.sp_open_gateway),
    )
    val groups = Specialists.groups(catalog, Specialists.filter(rows, filter, updates))
    val shown = groups.flatMap { it.second }
    val heads = groups.map { it.second.first().id to it.first }.toMap()

    @Composable
    fun chip(text: String, on: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
        TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
            Text(text, color = if (on) c.accent else c.text2, style = t.style(t.small, if (on) FontWeight.SemiBold else FontWeight.Normal))
        }

    Column(modifier.verticalScroll(rememberScrollState()).padding(m.gap).testTag(SpecialistsTags.PAGE + tier), verticalArrangement = Arrangement.spacedBy(m.gap)) {
        Text(stringResource(if (tier == Specialists.LITE) R.string.sp_lite_intro else R.string.sp_tiny_intro), color = c.text2, style = t.style(t.small))
        Text(
            stringResource(when { catalog == null -> R.string.sp_catalog_missing; gatewayKnown -> R.string.sp_gateway_known; else -> R.string.sp_gateway_unknown }),
            Modifier.testTag(SpecialistsTags.SOURCE), color = c.text2, style = t.style(t.small),
        )
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("check" to R.string.sp_check_all, "install" to R.string.sp_install_all, "download" to R.string.sp_download_all, "update" to R.string.sp_update_all).forEach { (verb, res) ->
                val label = stringResource(res)
                chip(label, true, SpecialistsTags.VERB + verb, !busy) { onVerb(verb, label) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            val on = stringResource(R.string.sp_on)
            val off = stringResource(R.string.sp_off)
            chip(stringResource(R.string.sp_auto_update, if (auto) on else off), auto, SpecialistsTags.VERB + "auto") { onVerb("auto", "") }
            chip(stringResource(R.string.sp_wifi_only, if (wifi) on else off), wifi, SpecialistsTags.VERB + "wifi") { onVerb("wifi", "") }
            val adopt = stringResource(R.string.sp_adopt_all)
            chip(adopt, false, SpecialistsTags.VERB + "adopt", !busy) { onVerb("adopt", adopt) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Specialists.Filter.values().forEach { f ->
                chip(filterText.getValue(f) + " " + Specialists.filter(rows, f, updates).size, f == filter, SpecialistsTags.FILTER + f.name) { filter = f }
            }
        }
        DenseTable(
            cols = SPECIALIST_COLUMNS,
            head = { spHead(it) },
            width = ::spWidth,
            ids = shown.map { it.id },
            cell = { i, col ->
                val r = shown[i]
                when (col) {
                    "label" -> r.label
                    "kind" -> kindText[r.kind] ?: r.kind
                    "state" -> stateText[r.state].orEmpty()
                    "task" -> r.task
                    "size" -> Specialists.size(r.bytes)
                    "runs_on" -> r.runsOn
                    "apps" -> r.apps.joinToString(", ")
                    "runtime" -> r.runtime
                    "licence" -> r.licence
                    "source" -> sourceText[r.source] ?: r.source
                    "id" -> r.id
                    "description" -> r.description
                    else -> ""
                }
            },
            mono = { col -> col == "id" || col == "size" || col == "task" },
            strong = { col -> col == "label" || col == "state" },
            bold = { col -> col == "label" },
            clamp2 = { col -> col == "description" || col == "licence" || col == "apps" },
            theme = theme,
            headTag = SpecialistsTags.HEAD,
            rowTag = SpecialistsTags.ROW,
            groupOf = { i -> heads[shown[i].id] },
            action = { i, cellModifier ->
                val r = shown[i]
                val what = Specialists.action(r, device, updates)
                val removable = r.source == "store" && r.installable && r.state == Specialists.State.INSTALLED
                Row(cellModifier) {
                    what?.let { chip(actionText.getValue(it), true, SpecialistsTags.ACTION + r.id, !busy) { onAction(r, it) } }
                    if (removable) chip(actionText.getValue(Specialists.ACTION_REMOVE), false, SpecialistsTags.ACTION + Specialists.ACTION_REMOVE + "_" + r.id, !busy) { onAction(r, Specialists.ACTION_REMOVE) }
                }
            },
        )
        // #2217 A3 the storage quota setting (plan 8.2, default 500 MB): what the ML libs and model files take, and the choices.
        Text(stringResource(R.string.sp_quota, Specialists.size(used), Specialists.size(quota)), Modifier.testTag(SpecialistsTags.QUOTA), color = c.text, style = t.style(t.small))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SpecialistsCore.QUOTA_CHOICES_MB.forEach { mb ->
                val on = quota == mb * 1024 * 1024
                chip(Specialists.size(mb * 1024 * 1024), on, SpecialistsTags.QUOTA_CHOICE + mb, !busy) { if (!on) onQuota(mb) }
            }
        }
        if (progress.isNotEmpty()) Text(progress, Modifier.testTag(SpecialistsTags.PROGRESS), color = c.text2, style = t.style(t.small))
    }
}
