package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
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
import com.diegonmarcos.superapp.fleetdata.FleetData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The test tags of Models > Specialists Lite / Tiny. */
object SpecialistsTags {
    const val PAGE = "sp_page_"
    const val HEAD = "sp_head"
    const val ROW = "sp_row_"
    const val SOURCE = "sp_source"
}

/** The columns of the Specialists tables (one table per tier). */
val SPECIALIST_COLUMNS = listOf("label", "state", "task", "size", "runtime", "licence", "source", "id", "description")

@Composable
private fun spHead(col: String): String = when (col) {
    "label" -> stringResource(R.string.sp_col_name)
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
 * #2217 Models > Specialists Lite (tier lite) and Specialists Tiny (tier tiny): the gateway's device experts and every
 * member of the Store's Lite-ML / Tiny-ML groups, in one table per page ([DenseTable], the Models catalogue's layout).
 * A line under the title says where the gateway rows come from (live, the last answer kept, or none yet).
 */
@Composable
fun SpecialistsPage(tier: String, theme: AiTheme, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = theme.colors
    val t = theme.type
    val m = theme.metrics
    var rows by remember(tier) { mutableStateOf<List<Specialists.Row>>(emptyList()) }
    var gatewayKnown by remember(tier) { mutableStateOf(false) }
    LaunchedEffect(tier) {
        withContext(Dispatchers.IO) {
            val experts = Specialists.experts(ctx)
            val fleet = runCatching { FleetData.get(ctx, "constellation-fleet") { JSONObject(it) } }.getOrNull()
            gatewayKnown = experts != null
            rows = Specialists.page(tier, experts, fleet, Specialists.installed(ctx))
        }
    }
    val stateText = mapOf(
        Specialists.State.INSTALLED to stringResource(R.string.sp_state_installed),
        Specialists.State.NOT_INSTALLED to stringResource(R.string.sp_state_not_installed),
        Specialists.State.GATEWAY_READY to stringResource(R.string.sp_state_gateway_ready),
        Specialists.State.GATEWAY_MISSING to stringResource(R.string.sp_state_gateway_missing),
        Specialists.State.DISABLED to stringResource(R.string.sp_state_disabled),
        Specialists.State.REFERENCE to stringResource(R.string.sp_state_reference),
    )
    val sourceText = mapOf("gateway" to stringResource(R.string.sp_source_gateway), "store" to stringResource(R.string.sp_source_store))
    Column(modifier.verticalScroll(rememberScrollState()).padding(m.gap).testTag(SpecialistsTags.PAGE + tier), verticalArrangement = Arrangement.spacedBy(m.gap)) {
        Text(
            stringResource(if (tier == Specialists.LITE) R.string.sp_lite_intro else R.string.sp_tiny_intro),
            color = c.text2, style = t.style(t.small),
        )
        Text(
            stringResource(if (gatewayKnown) R.string.sp_gateway_known else R.string.sp_gateway_unknown),
            Modifier.testTag(SpecialistsTags.SOURCE), color = c.text2, style = t.style(t.small),
        )
        DenseTable(
            cols = SPECIALIST_COLUMNS,
            head = { spHead(it) },
            width = ::spWidth,
            ids = rows.map { it.id },
            cell = { i, col ->
                val r = rows[i]
                when (col) {
                    "label" -> r.label
                    "state" -> stateText[r.state].orEmpty()
                    "task" -> r.task
                    "size" -> Specialists.size(r.bytes)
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
            clamp2 = { col -> col == "description" || col == "licence" },
            theme = theme,
            headTag = SpecialistsTags.HEAD,
            rowTag = SpecialistsTags.ROW,
        )
    }
}
