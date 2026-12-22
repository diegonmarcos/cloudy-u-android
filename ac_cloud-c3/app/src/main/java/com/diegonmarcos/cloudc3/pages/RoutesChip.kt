package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.pages.RoutesTableModel.Column as Col

/** #2207 stage B: the test tags, the filter-chip row and the filter chip, moved unchanged out of RoutesTable.kt (an Android screen) so the shared pages that draw it compile on the wasm page. */
@Composable
internal fun Chip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.padding(end = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.primary.copy(alpha = 0.22f) else c.surfaceVariant.copy(alpha = 0.5f))
            .border(BorderStroke(1.dp, if (selected) c.primary else c.outline.copy(alpha = 0.4f)), RoundedCornerShape(12.dp))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .testTag(tag).semantics { this.selected = selected; contentDescription = label },
    ) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = if (selected) c.primary else c.onSurface,
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Test tags of the Table page, for the Compose suite. */
object RoutesTags {
    const val SCREEN = "routes_screen"
    const val COUNT = "routes_count"
    const val CATEGORY_CHIP = "routes_category_chip"
    const val MENU_COPY = "routes_menu_copy"
    const val MENU_OPEN = "routes_menu_open"
    const val MENU_COPY_OPEN = "routes_menu_copy_open"
    const val SHEET = "routes_sheet"
    const val RETEST = "routes_retest"
    const val REFRESH = "routes_refresh"
    const val EXPORT = "routes_export"
    const val EXPORT_COPY = "routes_export_copy"
    const val EXPORT_CSV = "routes_export_csv"
    const val EXPORT_MD = "routes_export_md"
    const val DECL_PAGE = "routes_decl_page"
    const val DECL_RAW = "routes_decl_raw"
    const val DECL_COPY = "routes_decl_copy"
    const val DECL_BACK = "routes_decl_back"
    const val DECL_META = "routes_decl_meta"
    fun light(i: Int) = "routes_light_$i"
    fun more(i: Int) = "routes_more_$i"
    fun lightChip(id: String) = "routes_lightchip_$id"
    fun leg(id: String) = "routes_leg_$id"
    const val SEARCH = "routes_search"
    const val SEARCH_CLEAR = "routes_search_clear"
    const val LIST = "routes_list"
    fun header(c: Col) = "routes_header_${c.key}"
    fun cell(c: Col) = "routes_cell_${c.key}"
    fun authChip(id: String) = "routes_auth_$id"
    fun vmChip(vm: String) = "routes_vm_$vm"
    fun filterLabel(label: String) = "routes_filter_${label.lowercase()}"
    fun projectChip(project: String) = "routes_project_$project"
    fun typeChip(type: String) = "routes_type_$type"
    fun driftChip(drift: String) = "routes_drift_$drift"
    const val LIVE_SUMMARY = "routes_live_summary"
}

@Composable
internal fun ChipRow(label: String, chips: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(52.dp).testTag(RoutesTags.filterLabel(label)), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        chips()
    }
}
