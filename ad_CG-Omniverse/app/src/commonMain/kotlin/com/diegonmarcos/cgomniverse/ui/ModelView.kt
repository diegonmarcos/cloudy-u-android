package com.diegonmarcos.cgomniverse.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cgomniverse.ModelRef
import com.diegonmarcos.cgomniverse.World
import com.diegonmarcos.cgomniverse.modelFacts
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * One 3D model filling its Galaxy tab: the model viewer page ([PlatformModelStage]) under a bar with reload and the originals repo in
 * the browser. The page downloads the GLB at runtime and says why when it cannot.
 */
@Composable
fun ModelView(w: World, m: ModelRef, modifier: Modifier = Modifier) {
    val openInBrowser = rememberBrowser()
    val p = LocalKitPalette.current
    var generation by remember(w.id) { mutableIntStateOf(0) }
    Column(modifier.background(Color.Black).testTag(Tags.MODEL)) {
        Row(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ViewInAr, null, tint = p.accent, modifier = Modifier.padding(start = 10.dp).size(20.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(w.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(modelFacts(m), style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { generation++ }, modifier = Modifier.testTag(Tags.MODEL_RELOAD)) {
                Icon(Icons.Filled.Refresh, fleetString("world_reload"), tint = p.textPrimary)
            }
            IconButton(onClick = { openInBrowser(w.url) }, modifier = Modifier.testTag(Tags.MODEL_SOURCE)) {
                Icon(Icons.Filled.OpenInBrowser, fleetString("open_browser"), tint = p.textPrimary)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(w.id, generation) { PlatformModelStage(w, m, Modifier.fillMaxSize().testTag(Tags.MODEL_WEB)) { generation++ } }
        }
    }
}
