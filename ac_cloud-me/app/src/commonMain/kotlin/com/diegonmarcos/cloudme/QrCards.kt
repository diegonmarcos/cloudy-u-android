package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.vcard.QrCode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.fleetString
import kotlinx.coroutines.launch

/** One card of a `qr_links` block: [id] is the me-links entry id; [url] is blank when the page names an entry the table does not hold. */
data class QrItem(val id: String, val label: String, val url: String)

/** What the host does for a card: each answers the line to show under the buttons, or null. */
class QrActions(val open: (QrItem) -> String?, val copy: (QrItem) -> String?, val save: suspend (QrItem) -> String?)

const val QR_QUIET = 4

/** The `qr_links` block on both targets: per site its code, its address and Open, Copy, Download. */
@Composable
internal fun QrCards(items: List<QrItem>, actions: QrActions) {
    Column(Modifier.fillMaxWidth().testTag("me:qr:list")) { for (item in items) QrCard(item, actions) }
}

@Composable
private fun QrCard(item: QrItem, actions: QrActions) {
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(16.dp)
    var note by remember(item.id) { mutableStateOf<String?>(null) }
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth().clip(shape).background(MeColors.surface).border(1.dp, MeColors.outline, shape)
            .padding(16.dp).testTag("me:qr:${item.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(item.label, color = MeColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (item.url.isBlank()) {
            Text(fleetString("qr_no_link"), color = MeColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        } else {
            QrPicture(item.url, fleetString("qr_code_of").replace("%1\$s", item.label), Modifier.padding(top = 12.dp).size(224.dp).testTag("me:qr:${item.id}:code"))
            Text(
                item.url, color = MeColors.textDim, fontSize = 13.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp).testTag("me:qr:${item.id}:url"),
            )
            Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pad = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                Button(
                    onClick = { note = actions.open(item) }, contentPadding = pad, modifier = Modifier.weight(1f).testTag("me:qr:${item.id}:open"),
                    colors = ButtonDefaults.buttonColors(containerColor = MeColors.primary, contentColor = MeColors.onPrimary),
                ) { Text(fleetString("qr_open"), fontSize = 13.sp, maxLines = 1) }
                OutlinedButton(onClick = { actions.copy(item)?.let { note = it } }, contentPadding = pad, modifier = Modifier.weight(1f).testTag("me:qr:${item.id}:copy")) {
                    Text(fleetString("qr_copy"), color = MeColors.primary, fontSize = 13.sp, maxLines = 1)
                }
                OutlinedButton(onClick = { scope.launch { note = actions.save(item) } }, contentPadding = pad, modifier = Modifier.weight(1f).testTag("me:qr:${item.id}:download")) {
                    Text(fleetString("qr_download"), color = MeColors.primary, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        note?.let { Text(it, color = MeColors.textDim, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).testTag("me:qr:${item.id}:note")) }
    }
}

/** Black on white, the standard four-module quiet zone. */
@Composable
private fun QrPicture(url: String, description: String, modifier: Modifier) {
    val m = remember(url) { QrCode.matrix(url) }
    Canvas(modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).semantics { contentDescription = description }) {
        val cell = size.minDimension / (m.size + 2 * QR_QUIET)
        for (y in m.indices) for (x in m[y].indices) if (m[y][x]) {
            drawRect(Color.Black, Offset((x + QR_QUIET) * cell, (y + QR_QUIET) * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
