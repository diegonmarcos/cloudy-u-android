package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudlib.projhome.ProjBannerImage
import com.diegonmarcos.cloudlib.projhome.ProjBanners
import com.diegonmarcos.cloudlib.projhome.ProjHomeGroup
import com.diegonmarcos.cloudlib.projhome.ProjHomeLeaf
import com.diegonmarcos.cloudlib.projhome.ProjHomeTags
import com.diegonmarcos.cloudlib.projhome.ProjTileIcons
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** #2320 the sizes of the Projects > Home rows (8 dp grid): one leading column and one icon size for every main project, then a fixed grid of its services. */
object ProjectsConsoleDims {
    val leading = 96.dp
    val projectIcon = 48.dp
    val serviceChip = 40.dp
    val banner = 56.dp
    const val SERVICE_COLUMNS = 4
}

/**
 * #2320 Projects > Home as a console list: per group a compact header (emoji, name, count), a slim banner only when its image loads, then one row per project:
 * the project (fixed leading column) first, its services (#2270) on a [ProjectsConsoleDims.SERVICE_COLUMNS]-column grid to its right. [icons] = page id -> declared drawable.
 */
@Composable
fun ProjectsConsole(groups: List<ProjHomeGroup>, icons: Map<String, String>, banners: Map<String, ProjBanners.Entry>, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    val card = RoundedCornerShape(8.dp)
    LazyColumn(Modifier.fillMaxSize().testTag(ProjHomeTags.GRID), contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (g in groups) {
            val name = ProjTileIcons.plainLabel(g.label)
            item(key = "h-${g.id}") {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp).testTag(ProjHomeTags.header(g.id)), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.label.removeSuffix(name).trim(), Modifier.width(32.dp), style = MaterialTheme.typography.titleMedium)
                    Text(name, Modifier.weight(1f), color = p.textPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (g.leaves.isNotEmpty()) Text(g.leaves.size.toString(), color = p.textSecondary, style = MaterialTheme.typography.labelMedium)
                }
            }
            banners[g.bannerKey]?.let { item(key = "b-${g.id}") { ProjBannerImage(it, name, ProjHomeTags.banner(g.id), ProjectsConsoleDims.banner, panel = false) } }
            item(key = "c-${g.id}") {
                Column(Modifier.fillMaxWidth().background(p.surface, card).border(1.dp, p.hairline, card)) {
                    // a group that is a page of its own (Repos): one row that opens it
                    if (g.leaves.isEmpty()) Row(Modifier.fillMaxWidth().clickable { onOpen(g.id) }.heightIn(min = 48.dp).padding(horizontal = 16.dp).testTag(ProjHomeTags.tile(g.id)), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.projects_open_repos), Modifier.weight(1f), color = p.textPrimary, style = MaterialTheme.typography.bodyMedium)
                        Image(painterResource(R.drawable.ic_chevron_right), contentDescription = null, modifier = Modifier.size(24.dp), colorFilter = ColorFilter.tint(p.textSecondary))
                    }
                    g.leaves.forEachIndexed { i, leaf ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.hairline))
                        ProjectRow(leaf, icons, onOpen)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectRow(leaf: ProjHomeLeaf, icons: Map<String, String>, onOpen: (String) -> Unit) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag(ProjHomeTags.row(leaf.id))) {
        Column(Modifier.width(ProjectsConsoleDims.leading).clickable { onOpen(leaf.id) }.padding(horizontal = 4.dp).testTag(ProjHomeTags.tile(leaf.id)), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(drawableOf(icons[leaf.id])), contentDescription = null, modifier = Modifier.size(ProjectsConsoleDims.projectIcon).clip(RoundedCornerShape(12.dp)).testTag(ProjHomeTags.icon(leaf.id)))
            Text(ProjTileIcons.plainLabel(leaf.label), color = p.textPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (line in leaf.services.chunked(ProjectsConsoleDims.SERVICE_COLUMNS)) Row(Modifier.fillMaxWidth()) {
                for (s in line) Column(Modifier.weight(1f).clickable { onOpen(s.id) }.heightIn(min = 56.dp).testTag(ProjHomeTags.service(s.id)), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(ProjectsConsoleDims.serviceChip).background(p.surfaceSelected, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        Image(painterResource(drawableOf(icons[s.id])), contentDescription = null, modifier = Modifier.size(24.dp).testTag(ProjHomeTags.icon(s.id)), colorFilter = ColorFilter.tint(p.accent))
                    }
                    Text(ProjTileIcons.plainLabel(s.label), color = p.textSecondary, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                repeat(ProjectsConsoleDims.SERVICE_COLUMNS - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The declared drawable [name]; a name that resolves to nothing draws the generic service vector, never a letter. */
@Composable
private fun drawableOf(name: String?): Int {
    val ctx = LocalContext.current
    return name?.let { ctx.resources.getIdentifier(it, "drawable", ctx.packageName) }?.takeIf { it != 0 } ?: R.drawable.ic_row_api
}
