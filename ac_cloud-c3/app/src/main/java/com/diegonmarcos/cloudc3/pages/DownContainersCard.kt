package com.diegonmarcos.cloudc3.pages

import android.content.ContextWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.cloud.ContainerSheet
import com.diegonmarcos.cloudc3.cloud.containerStateText
import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.cloud.FleetDownLoad
import com.diegonmarcos.cloudc3.cloud.StatusLight
import com.diegonmarcos.cloudc3.cloud.StatusLightAndroid
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The last measurement, kept while the card is scrolled out of the Health list. */
private object DownStore {
    var report by mutableStateOf<FleetDown.Report?>(null)
    var at = 0L
}

/** A measurement this fresh is shown again as it is; an older one is taken again when the card is shown. */
private const val FRESH_MS = 30_000L

/**
 * #2250 the down-containers report (#648), MOVED from Home to Obsv > Health > Containers: every declared container that is DOWN across the fleet
 * ([FleetDown]), grouped by VM; a row opens the same [ContainerSheet] the Topology dashboards open, so start / stop / restart / logs are one
 * implementation. The fleet runs with compose restart "no", so a box that exits stays exited until someone looks. It has three honest faces: the API
 * did not answer (said so, with its reason), some VMs could not be listed (named, with their declared count, never folded into "up"), or the list —
 * and an EMPTY list only ever means every declared container was seen running. Held, on-demand and one-shot containers are listed with their reason.
 */
@Composable
actual fun DownContainersCard() {
    val ctx = LocalContext.current
    val host = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? C3HealthFragment.UrlClickListener }
    // Re-measured when shown after [FRESH_MS], on Refresh, and whenever a container sheet closes.
    var measureKey by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<ContainerSheet.Target?>(null) }
    LaunchedEffect(measureKey) {
        if (measureKey == 0 && DownStore.report != null && System.currentTimeMillis() - DownStore.at < FRESH_MS) return@LaunchedEffect
        DownStore.report = null
        val bearer = com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx)
        val measured = withContext(Dispatchers.IO) { FleetDownLoad.load(bearer) }
        DownStore.at = System.currentTimeMillis()
        DownStore.report = measured
    }
    DownCard(DownStore.report, onRefresh = { measureKey++ }) { name -> sheet = ContainerSheet.Target(name, name, "") }
    sheet?.let { target ->
        ContainerSheet.Sheet(
            target = target,
            onOpenUrl = { url -> host?.onUrlClicked(url) },
            onDismiss = { sheet = null; measureKey++ },
        )
    }
}

@Composable
private fun DownCard(report: FleetDown.Report?, onRefresh: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    C3Card {
        Text(stringResource(R.string.down_title), color = LocalKitPalette.current.accent, style = MaterialTheme.typography.titleMedium)
        if (report == null) {
            val declared = remember { FleetDownLoad.declared() }
            Line(stringResource(R.string.down_measuring, declared.size, declared.map { it.vm }.distinct().size))
            return@C3Card
        }
        when (report) {
            is FleetDown.Report.Unreachable -> Line(
                stringResource(R.string.down_unreachable, report.kind.name, report.detail), StatusLight.State.UNKNOWN)
            FleetDown.Report.NothingDeclared -> Line(stringResource(R.string.down_nothing_declared), StatusLight.State.UNKNOWN)
            is FleetDown.Report.Measured -> {
                val downCount = report.down.values.sumOf { it.size }
                val heldCount = report.held.values.sumOf { it.size }
                if (downCount == 0 && heldCount == 0 && report.blind.isEmpty()) {
                    Line(stringResource(R.string.down_all_up, report.declared, report.declaredPerVm.size), StatusLight.State.ON)
                } else {
                    Line(stringResource(R.string.down_summary, downCount, heldCount, report.declared),
                        if (downCount == 0 && report.blind.isEmpty()) StatusLight.State.ON else null)
                }
                for (vm in (report.down.keys + report.blind.keys).sorted()) {
                    report.blind[vm]?.let {
                        Line(stringResource(R.string.down_vm_blind, vm, report.declaredPerVm[vm] ?: 0, it),
                            StatusLight.State.UNKNOWN)
                    }
                    val rows = report.down[vm] ?: continue
                    Line(stringResource(R.string.down_vm_heading, vm, rows.size))
                    for (r in rows) {
                        Line(stringResource(R.string.down_row, StatusLight.glyph(StatusLight.State.OFF), r.name,
                                            containerStateText(ctx, r.state)), StatusLight.State.OFF) { onOpen(r.name) }
                    }
                }
                // #2178 declared held / on-demand / one-shot: grey, with the declaration's reason, still listed and tappable
                for (vm in report.held.keys.sorted()) {
                    val rows = report.held[vm] ?: continue
                    Line(stringResource(R.string.down_held_heading, vm, rows.size))
                    for (r in rows) {
                        Line(stringResource(R.string.down_held_row, StatusLight.glyph(StatusLight.State.UNKNOWN), r.name, r.lifecycle.kind,
                                            containerStateText(ctx, r.state), r.lifecycle.reason), StatusLight.State.UNKNOWN) { onOpen(r.name) }
                    }
                }
            }
        }
        Line(stringResource(R.string.down_refresh, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(DownStore.at))),
            onTap = onRefresh)
    }
}

/** One line of a card; [light] colours it with the StatusLight, [onTap] makes it a button (else it is selectable). */
@Composable
private fun ColumnScope.Line(text: String, light: StatusLight.State? = null, onTap: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val colour = light?.let { Color(StatusLightAndroid.colour(ctx, it)) } ?: p.textSecondary
    val line = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    if (onTap != null) {
        Text(text, color = colour, style = MaterialTheme.typography.bodySmall,
            modifier = line.testTag("c3:line:$text").clickable { onTap() })
    } else {
        SelectionContainer { Text(text, color = colour, style = MaterialTheme.typography.bodySmall, modifier = line) }
    }
}
