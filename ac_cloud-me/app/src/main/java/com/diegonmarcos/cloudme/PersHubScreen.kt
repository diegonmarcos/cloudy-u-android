package com.diegonmarcos.cloudme

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** #2538 Pers > Personal: the category hub. A tile opens its first page, a page name opens that page; Orrery is the former page (the block's `url`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersHubScreen(block: JSONObject, pageId: String, modifier: Modifier = Modifier) {
    var orrery by rememberSaveable { mutableStateOf(false) }
    if (orrery) {
        BackHandler { orrery = false }
        WebPage(block, modifier, pageId = pageId)
        return
    }
    val open = LocalMeTarget.current
    val tiles = remember(block) {
        val groups = Sections.byId("pers")?.nav?.rowGroups().orEmpty()
        PersHub.tiles(block.getJSONArray("categories"), groups.map { it.id to it.label }) { g -> groups.firstOrNull { it.id == g }?.pages.orEmpty().map { it.id to it.label } }
    }
    Column(modifier.fillMaxSize().background(MeColors.bg).verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Orrery", Modifier.testTag("pers-hub-orrery")) { orrery = true }
        tiles.forEach { t ->
            val hue = Color(android.graphics.Color.parseColor(t.hue))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MeColors.surface).border(1.dp, MeColors.outline, RoundedCornerShape(12.dp))
                .clickable { t.pages.firstOrNull()?.let { open("page:pers/${it.first}") } }.testTag("pers-hub-${t.group}").padding(10.dp)) {
                Row {
                    Text(t.label, Modifier.weight(1f), color = hue, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("${t.count}", color = hue, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Text(t.line, Modifier.padding(top = 2.dp, bottom = 6.dp), color = MeColors.textDim, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    t.pages.forEach { (id, label) -> Pill(label) { open("page:pers/$id") } }
                }
            }
        }
    }
}

@Composable
private fun Pill(label: String, modifier: Modifier = Modifier, click: () -> Unit) {
    Text(label, modifier.clip(RoundedCornerShape(9.dp)).background(MeColors.surfaceHigh).clickable(onClick = click).padding(horizontal = 9.dp, vertical = 5.dp), color = MeColors.text, fontSize = 12.sp)
}
