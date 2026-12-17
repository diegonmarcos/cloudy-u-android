package com.diegonmarcos.superapp.launcher

import android.os.Bundle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.superapp.ui.LauncherPalette
import com.diegonmarcos.superapp.uikit.KitComposeFragment

/**
 * Phone ▸ Configs: Android's own Settings screens grouped by topic (build.json `tile_groups_configs`), drawn with the Quickmarks
 * components of Cloud ▸ Apps and Phone ▸ Apps (GroupTitle, the wrapped TileStrip, TileCell, the folder sheet for sub pages), then
 * the Configs section's Actions as the last group. Every `intent:` tile is checked on this device first ([PhoneConfigIntents]).
 */
class PhoneConfigsFragment : KitComposeFragment() {
    override fun palette() = LauncherPalette.kit(requireContext())

    @Composable
    override fun Content() {
        val click = { id: String -> (activity as? TileGridFragment.TileClickListener)?.onTileClicked(id); Unit }
        PhoneConfigsPage(arguments?.getString(ARG_SECTION_ID).orEmpty(), arguments?.getString(ARG_PAGE_ID).orEmpty(), click)
    }

    companion object {
        private const val ARG_SECTION_ID = "section_id"
        private const val ARG_PAGE_ID = "page_id"
        const val TAG_LIST = "phoneconfigs:list"
        fun newInstance(sectionId: String, pageId: String) = PhoneConfigsFragment().apply {
            arguments = Bundle().apply { putString(ARG_SECTION_ID, sectionId); putString(ARG_PAGE_ID, pageId) }
        }
    }
}

@Composable
internal fun PhoneConfigsPage(sectionId: String, pageId: String, click: (String) -> Unit) {
    val ctx = LocalContext.current
    val section = Sections.byId(sectionId)
    // Each `intent:` tile: its own screen, else its parent screen, else drawn disabled (PhoneConfigIntents).
    val groups = remember(section) {
        val r = PhoneConfigIntents.resolverFor(ctx)
        section?.configGroups.orEmpty().map { it.copy(tiles = PhoneConfigIntents.resolve(it.tiles, r)) }
    }
    // The Actions the page borrows (`actions_from_section`): declared once in the Configs section, drawn as the last group.
    val actions = remember(section, pageId) {
        section?.pages?.firstOrNull { it.id == pageId }?.actionsFromSection?.takeIf { it.isNotBlank() }
            ?.let { Sections.byId(it) }?.let { actionTiles(it) }.orEmpty()
    }
    var folder by remember { mutableStateOf<Sections.AggTile?>(null) }
    LazyColumn(Modifier.fillMaxSize().testTag(PhoneConfigsFragment.TAG_LIST), contentPadding = PaddingValues(TILE_PAGE_PADDING)) {
        groups.forEachIndexed { gi, g ->
            item(key = "g:$gi") {
                Column {
                    GroupTitle(g.title, g.glyph)
                    TileStrip(g.tiles, click, { folder = it }, wrap = true)
                }
            }
        }
        if (actions.isNotEmpty()) item(key = "g:actions") {
            Column { GroupTitle("Actions"); TileStrip(actions, click, { folder = it }, wrap = true) }
        }
    }
    folder?.let { f -> TileFolderSheet(f, onDismiss = { folder = null }, onPick = { child -> click(child.target) }) }
}

/** A section's Actions as tiles: its `is_action` pages plus its star extras (the same list a plain grid draws). */
private fun actionTiles(section: Sections.Section): List<Sections.AggTile> =
    section.pages.filter { it.isAction }.map { p ->
        Sections.AggTile(id = p.id, label = p.label, iconName = p.iconName.orEmpty(),
            target = if (p.action.isNotBlank()) p.action else "page:${section.id}/${p.id}")
    } + (com.diegonmarcos.superapp.onehand.CircularMenu.config().nodes.firstOrNull { it.childKey == section.id }?.actions.orEmpty()
        .map { Sections.AggTile(it.target, it.label, it.iconName, it.target) })
