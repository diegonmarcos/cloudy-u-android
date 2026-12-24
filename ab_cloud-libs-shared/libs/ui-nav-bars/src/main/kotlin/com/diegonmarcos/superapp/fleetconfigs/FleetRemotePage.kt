package com.diegonmarcos.superapp.fleetconfigs

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test tags of Configs > Remote Control (also UiAutomator resource ids). */
public object FleetRemoteTags {
    public const val PAGE: String = "fleetcfg_remote"
    public const val GATING: String = "fleetcfg_remote_gating"
    public const val AUDIT: String = "fleetcfg_remote_audit"
    public const val REFRESH: String = "fleetcfg_remote_refresh"
    public fun tool(id: String): String = "fleetcfg_remote_$id"
    public fun toggle(id: String): String = "fleetcfg_remote_switch_$id"
}

/**
 * #2301 Configs > Remote Control: one card per remote tool ([FleetRemoteTools]) with its real state, its switch, when it was last used
 * and a test button, then the gating and the audit log of remote captures and actions.
 */
@Composable
public fun FleetRemotePage(dark: Boolean) {
    val c = ThemeBackground.colors(dark)
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val audit = remember { androidx.compose.runtime.mutableStateMapOf<String, List<String>>() }
    Column(
        Modifier.fillMaxSize().testTag(FleetRemoteTags.PAGE).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RemoteButton("Refresh", c, FleetRemoteTags.REFRESH) { tick++ }
        FleetRemoteTools.all().forEach { tool -> ToolCard(tool, ctx, c, tick, onAudit = { audit[tool.id] = it }, changed = { tick++ }) }
        RemoteCard("Gating", c, FleetRemoteTags.GATING) {
            Line("who", "fleet-signed apps (CONSTELLATION_DATA signature permission), mesh peers through Cloud C3 Webserver, the fleet token at the SuperApp gateway", c)
            Line("public", "never: no door listens on a public address", c)
            Line("audit", "caller, time and tool per call; never the image, the screen text or a typed value", c)
        }
        RemoteCard("Audit log", c, FleetRemoteTags.AUDIT) {
            val lines = audit.values.flatten().sortedByDescending { FleetRemoteTools.atOf(it) }.take(30)
            if (lines.isEmpty()) Line("", "no remote capture or action recorded", c)
            lines.forEach { l ->
                Text(FleetRemoteTools.time(FleetRemoteTools.atOf(l)) + " " + l.substringAfter(' '), color = c.ink, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolCard(tool: FleetRemoteTools.Tool, ctx: Context, c: ThemeColors, tick: Int, onAudit: (List<String>) -> Unit, changed: () -> Unit) {
    var state by remember(tool.id) { mutableStateOf<FleetRemoteTools.State?>(null) }
    var answer by remember(tool.id) { mutableStateOf<FleetRemoteTools.Answer?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tool.id, tick) {
        state = withContext(Dispatchers.IO) {
            runCatching { tool.state(ctx) }.getOrElse { FleetRemoteTools.State(false, "state could not be read: ${it.message}") }
        }
        onAudit(state?.audit.orEmpty())
    }
    RemoteCard(tool.title, c, FleetRemoteTags.tool(tool.id)) {
        val s = state
        Row(Modifier.fillMaxWidth()) {
            Text(
                s?.let { (if (it.up) "● " else "○ ") + it.status } ?: "reading…",
                Modifier.weight(1f).padding(top = 6.dp), color = if (s?.up == true) c.accent else c.inkDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
            val on = s?.on
            if (on != null && tool.setOn != null) {
                Switch(on, { v -> scope.launch { withContext(Dispatchers.IO) { tool.setOn.invoke(ctx, v) }; changed() } }, Modifier.testTag(FleetRemoteTags.toggle(tool.id)))
            }
        }
        s?.rows?.forEach { Line(it.first, it.second, c) }
        if (tool.tests.isNotEmpty()) Line("last use", FleetRemoteTools.time(s?.lastUse ?: 0L), c)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tool.tests.forEach { (label, run) ->
                RemoteButton("Test: $label", c, FleetRemoteTags.tool(tool.id) + "_test_" + label) {
                    scope.launch {
                        answer = FleetRemoteTools.Answer("running…")
                        answer = withContext(Dispatchers.IO) { runCatching { run(ctx) }.getOrElse { FleetRemoteTools.Answer("failed: ${it.message}") } }
                        changed()
                    }
                }
            }
            tool.opens.forEach { (label, intent) ->
                RemoteButton(label, c, FleetRemoteTags.tool(tool.id) + "_open_" + label) {
                    val opened = runCatching { ctx.startActivity(intent(ctx)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                    if (!opened) Toast.makeText(ctx, "$label could not be opened", Toast.LENGTH_SHORT).show()
                }
            }
        }
        answer?.let { a ->
            Text(a.text, color = c.ink, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            val bitmap = remember(a) { a.image?.let { runCatching { Base64.decode(it, Base64.DEFAULT).let { b -> BitmapFactory.decodeByteArray(b, 0, b.size) } }.getOrNull() } }
            if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = "Test capture", Modifier.height(220.dp))
        }
    }
}

@Composable
private fun RemoteCard(title: String, c: ThemeColors, tag: String, body: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().testTag(tag).clip(shape).background(c.tabStrip, shape).border(1.dp, c.islandBorder, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        body()
    }
}

@Composable
private fun Line(k: String, v: String, c: ThemeColors) {
    Row(Modifier.fillMaxWidth()) {
        if (k.isNotEmpty()) Text(k, Modifier.padding(end = 10.dp), color = c.inkDim, fontSize = 12.sp)
        Text(v, color = c.ink, fontSize = 12.sp)
    }
}

@Composable
private fun RemoteButton(label: String, c: ThemeColors, tag: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        label, Modifier.clip(shape).background(c.tabSelected, shape).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp).testTag(tag),
        color = c.onTabSelected, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
    )
}
