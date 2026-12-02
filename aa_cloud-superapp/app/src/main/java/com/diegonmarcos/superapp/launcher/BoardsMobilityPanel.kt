package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.location.NavLocation
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitListRow
import com.diegonmarcos.superapp.uikit.KitSearchBar
import com.diegonmarcos.superapp.uikit.KitTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** #2017 (amendment 2) The pure part of the Mobility trip planner. */
internal object MobilityModel {
    /** [template] with {from} and {to} replaced by the URL-encoded places; null until both places are given and the template names both. */
    fun tripUrl(template: String, from: String, to: String): String? {
        val f = from.trim(); val t = to.trim()
        if (f.isEmpty() || t.isEmpty() || !template.contains("{from}") || !template.contains("{to}")) return null
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return template.replace("{from}", enc(f)).replace("{to}", enc(t))
    }

    /** From and To exchanged. */
    fun swap(from: String, to: String): Pair<String, String> = to to from

    /** A fix as the From text: "lat,lon", five decimals. */
    fun place(lat: Double, lon: Double): String = String.format(Locale.US, "%.5f,%.5f", lat, lon)
}

internal object MobilityTags {
    const val FROM = "mobility:from"
    const val TO = "mobility:to"
    const val SWAP = "mobility:swap"
    const val HERE = "mobility:here"
    const val HERE_WHY = "mobility:here-why"
    const val OPEN = "mobility:open"
    fun mode(label: String) = "mobility:mode:$label"
}

/**
 * #2017 (amendment 2) Boards > Mobility: From and To, a swap, and use-my-location for From (Cloud Nav's fix: this app starts no
 * location fix of its own). The modes are the card's declared `rows`; a mode whose source (`value`) is empty has NO timetable
 * source and says so, it never lists a departure. The open-in action sends the trip to the declared trip site (`url`, named by
 * `note`) only on its tap. Nothing leaves the phone before that tap.
 */
@Composable
internal fun BoardMobilityBody(panel: Sections.StackPanel, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    var hereWhy by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().testTag(MobilityTags.FROM)) {
            KitSearchBar(from, { from = it }, {}, placeholder = stringResource(R.string.board_mobility_from), clearLabel = stringResource(R.string.board_mobility_clear))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = KitDensity.small / 2)) {
            KitTextButton({ val s = MobilityModel.swap(from, to); from = s.first; to = s.second }, Modifier.testTag(MobilityTags.SWAP)) {
                Text(stringResource(R.string.board_mobility_swap))
            }
            KitTextButton({
                scope.launch {
                    when (val a = withContext(Dispatchers.IO) { NavLocation.ask(ctx) }) {
                        is NavLocation.Answer.Ok -> { from = MobilityModel.place(a.fix.lat, a.fix.lon); hereWhy = "" }
                        is NavLocation.Answer.Unavailable -> hereWhy = a.detail
                    }
                }
            }, Modifier.testTag(MobilityTags.HERE)) { Text(stringResource(R.string.board_mobility_here)) }
        }
        if (hereWhy.isNotBlank()) AggCaption(hereWhy, Modifier.testTag(MobilityTags.HERE_WHY))
        Box(Modifier.fillMaxWidth().testTag(MobilityTags.TO)) {
            KitSearchBar(to, { to = it }, {}, placeholder = stringResource(R.string.board_mobility_to), clearLabel = stringResource(R.string.board_mobility_clear))
        }
        for (m in panel.rows) KitListRow(m.label,
            secondary = if (m.value.isBlank()) stringResource(R.string.board_mobility_no_source) else stringResource(R.string.board_mobility_source, m.value),
            tag = MobilityTags.mode(m.label))
        val url = MobilityModel.tripUrl(panel.url, from, to)
        if (panel.url.isNotBlank()) {
            KitTextButton({ url?.let(onOpen) }, Modifier.testTag(MobilityTags.OPEN), enabled = url != null) {
                Text(stringResource(R.string.board_mobility_open, panel.note.ifBlank { panel.url }))
            }
            AggCaption(stringResource(R.string.board_mobility_open_note, panel.note.ifBlank { panel.url }))
        }
    }
}
