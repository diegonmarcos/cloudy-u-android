package com.diegonmarcos.superapp.fleetconfigs

import com.diegonmarcos.superapp.uiicons.UiIcons
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.superapp.navbartop2.NavUiConfigCard
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.themebg.ThemeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ── building blocks ─────────────────────────────────────────────────────────────────────────────────────────────

/** One General / About card: a compact header (icon, title and, right-aligned, the section's live [state]), then [body]; neutral theme colours. */
@Composable
internal fun SectionCard(title: String, icon: ImageVector, c: ThemeColors, modifier: Modifier = Modifier, state: String = "", body: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(c.tabStrip, shape).border(1.dp, c.islandBorder, shape).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = c.inkDim, modifier = Modifier.size(15.dp))
            Text(title, Modifier.padding(start = 6.dp).semantics { heading() }, color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (state.isNotBlank()) Text(state, Modifier.padding(start = 8.dp).weight(1f), color = c.inkDim, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        body()
    }
}

@Composable
internal fun Body(text: String, c: ThemeColors) {
    Text(text.ifBlank { "Not declared." }, color = c.ink, fontSize = 12.sp, lineHeight = 16.sp)
}

@Composable
internal fun KeyValue(k: String, v: String, c: ThemeColors) {
    Row(Modifier.fillMaxWidth()) {
        Text(k, Modifier.weight(1f), color = c.inkDim, fontSize = 12.sp)
        if (v.isNotEmpty()) Text(v, color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun StatusRow(label: String, ok: Boolean, c: ThemeColors) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (ok) c.accent else c.inkDim))
        Text(label, Modifier.padding(start = 8.dp).weight(1f), color = c.ink, fontSize = 12.sp)
        Text(if (ok) "On" else "Off", color = if (ok) c.accent else c.inkDim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun Link(url: String, c: ThemeColors, onClick: () -> Unit) {
    Text(url.ifBlank { "Not declared." }, Modifier.clickable(enabled = url.isNotBlank(), role = Role.Button, onClick = onClick),
        color = c.accent, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
}

/** A compact outlined action in the theme's neutral ink (no saturated fill): the row's trailing action. */
@Composable
internal fun ActionButton(label: String, c: ThemeColors, tag: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        label,
        Modifier.clip(shape).border(1.dp, c.islandBorder, shape).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp).testTag(tag),
        color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium,
    )
}

// ── shared helpers (#2216: the device reads are platform twins, FleetConfigsPlatformAndroid.kt / FleetConfigsPlatformWasm.kt) ────────────────────────────────────────────────────────────────────────────────────────────────

/** Release notes: date, short sha and the first line of each commit that changed the app. */
@Composable
internal fun ReleaseNotes(notes: List<ReleaseNote>, c: ThemeColors) {
    notes.forEach { n ->
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(n.title, color = c.ink, fontSize = 13.sp, lineHeight = 17.sp)
            Text("${n.date}  ·  ${n.sha.take(10)}", color = c.inkDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

internal fun open(ctx: Context, url: String) {
    if (url.isNotBlank()) open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

internal fun open(ctx: Context, intent: Intent) {
    runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal fun human(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB")
    var v = bytes.toDouble()
    var u = 0
    while (v >= 1024 && u < units.lastIndex) { v /= 1024; u++ }
    return if (u == 0) "$bytes B" else platformFixed1(v) + " " + units[u]
}
