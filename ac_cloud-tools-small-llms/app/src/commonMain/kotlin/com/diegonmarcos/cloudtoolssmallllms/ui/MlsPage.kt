package com.diegonmarcos.cloudtoolssmallllms.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import com.diegonmarcos.cloudtoolssmallllms.core.MlGroup
import com.diegonmarcos.cloudtoolssmallllms.core.MlLib
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreDot
import com.diegonmarcos.superapp.uikit.KitStoreName
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.KitStoreRowLine

/**
 * MLs ([page] = one of the ui.ml_pages): the Cloud Store's ML libs of that group as its dense rows (ui-kit KitStoreRow, its
 * type ramp), under the group's blurb and one heading per application. Every name and line is the Store's own declaration.
 */
@Composable
fun MlsPage(groups: List<MlGroup>, page: String, note: String? = null) {
    val group = groups.firstOrNull { it.page == page }
    LazyColumn(Modifier.fillMaxSize().testTag(Tags.MLS)) {
        if (group == null) {
            if (note != null) item(key = "note") {
                Text(fleetString("mls_unavailable").fleetFormat(note), fontSize = KitStoreRow.meta, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV))
            }
            return@LazyColumn
        }
        item(key = "blurb") {
            Text(group.blurb, fontSize = KitStoreRow.meta, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV))
        }
        group.libs.groupBy { it.application.orEmpty() }.forEach { (application, libs) ->
            item(key = "h_$application") {
                Line(CAPTION_LINE) {
                    KitStoreCaption(application.replaceFirstChar { it.uppercase() }, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(Tags.mlHeader(application)))
                }
            }
            items(libs, key = { it.id }) { MlRow(it) }
        }
        item(key = "count") {
            KitStoreCaption(fleetString("mls_count").fleetFormat(group.libs.size), color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(KitStoreRow.padH))
        }
    }
}

/** One lib as the Store's row: a state dot, the name over its description. */
@Composable
private fun MlRow(lib: MlLib) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.testTag(Tags.mlRow(lib.id))) {
        KitStoreRowLine {
            Line(DOT_LINE) { KitStoreDot(fleetString("mls_dot"), scheme.onSurfaceVariant) }
            Column(Modifier.weight(1f)) {
                Line(NAME_LINE) { KitStoreName(lib.label, color = scheme.onSurface) }
                lib.description?.let { Line(CAPTION_LINE) { KitStoreCaption(it, color = scheme.onSurfaceVariant) } }
            }
        }
        Box(Modifier.fillMaxWidth().height(ToolsMetrics.hairline).background(KitStoreRow.RULE))
    }
}

// #2353 row line heights that are whole pixels at 420 dpi (34, 27 and 32 px) and kept by Android on a single line: without them the
// phone and the browser round each line differently and a long list drifts apart (runtime parity G4).
private val NAME_LINE = KitStoreRow.title * 1.186f
private val CAPTION_LINE = KitStoreRow.caption * 1.198f
private val DOT_LINE = KitStoreRow.body * 1.202f

@Composable
private fun Line(height: TextUnit, content: @Composable () -> Unit) {
    ProvideTextStyle(TextStyle(lineHeight = height, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)), content)
}
