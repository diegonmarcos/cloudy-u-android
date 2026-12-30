package com.diegonmarcos.cloudnav.places

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudnav.PoiField
import com.diegonmarcos.cloudnav.maps.SearchHit
import com.diegonmarcos.superapp.uikit.LocalKitPalette

object PlaceDetailTags {
    const val SHEET = "place:detail"
    const val TITLE = "place:detail:title"
    const val META = "place:detail:meta"
    const val DIRECTIONS = "place:detail:directions"
    fun row(key: String) = "place:detail:row:$key"
}

/**
 * Rich POI detail card (tap a Places pin or result row). Shows everything the provider returned: name, type,
 * distance-from-here, then the data-driven [fields] rows (phone/website/hours/address/...) with tap actions, an
 * "Open in maps / Directions" action, and a dump of any remaining raw OSM tags.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceDetailSheet(
    hit: SearchHit, originLat: Double, originLon: Double, fields: List<PoiField>, actions: PlaceActions, onDismiss: () -> Unit,
) {
    val p = LocalKitPalette.current
    val d = remember(hit, originLat, originLon) { PlaceDetailLogic.build(hit, originLat, originLon, fields) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = p.surfaceSelected, contentColor = p.textPrimary) {
        Column(Modifier.fillMaxWidth().testTag(PlaceDetailTags.SHEET).verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(hit.title, Modifier.testTag(PlaceDetailTags.TITLE), color = p.textPrimary,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (d.meta.isNotEmpty()) Text(d.meta, Modifier.padding(top = 4.dp, bottom = 10.dp).testTag(PlaceDetailTags.META),
                color = p.accent, style = MaterialTheme.typography.bodyMedium)
            d.rows.forEach { r ->
                val action = PlaceDetailLogic.actionOf(r)
                Text("${r.field.emoji}  ${r.field.label}: ${r.value}",
                    Modifier.fillMaxWidth().testTag(PlaceDetailTags.row(r.key))
                        .then(if (action != null) Modifier.clickable { actions.open(action.first, action.second, hit.title) } else Modifier)
                        .padding(vertical = 9.dp),
                    color = if (action != null) p.accent else p.textPrimary, style = MaterialTheme.typography.bodyLarge)
            }
            if (d.extra.isNotEmpty()) {
                Text("More (raw OSM tags)", Modifier.padding(top = 14.dp, bottom = 6.dp), color = p.textSecondary,
                    style = MaterialTheme.typography.bodySmall)
                d.extra.forEach { (k, v) ->
                    Text("$k = $v", Modifier.padding(vertical = 2.dp), color = p.textSecondary, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Button(onClick = { actions.open(PlaceAction.MAPS, "${hit.lat},${hit.lon}", hit.title) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag(PlaceDetailTags.DIRECTIONS),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.tileInk)) {
                Text("🧭  Directions / open in maps")
            }
        }
    }
}
