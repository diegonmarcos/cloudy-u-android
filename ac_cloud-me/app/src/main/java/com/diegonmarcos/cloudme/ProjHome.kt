package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudlib.projhome.ProjBanners
import com.diegonmarcos.cloudlib.projhome.ProjHome
import com.diegonmarcos.cloudlib.projhome.ProjHomeGroup
import com.diegonmarcos.cloudlib.projhome.ProjHomeLeaf
import com.diegonmarcos.cloudlib.projhome.ProjHomeScreen as SharedProjHomeScreen

/**
 * #2182 the page itself (banners, group headings, one icon tile per project, sizing, ProjBanners, drawBannerCropped, ProjHomeTags, LocalBannerLoadContext) moved to
 * libs:proj-home (ab_cloud-libs-shared/libs/proj-home/.../ProjHome.kt), so Cloud C3's Projects > Docs > Home draws the very same component and the two cannot drift.
 * What stays here is Cloud Me's own data: the declared Lnktree > Projects page tree and its `tile_icon` table.
 */
object ProjTileIcons {
    /** #2048 the section that holds the Proj pages: Lnktree (row Projects); the Proj bottom-nav section is gone, page:proj/<id> resolves there through ui.renamed. */
    const val SECTION = "lnktree"

    fun parse(sections: org.json.JSONArray): Map<String, String> = com.diegonmarcos.cloudlib.projhome.ProjTileIcons.parse(sections, SECTION)

    val declared: Map<String, String> by lazy {
        runCatching { parse(org.json.JSONArray(String(android.util.Base64.decode(BuildConfig.UI_SECTIONS_B64, android.util.Base64.DEFAULT)))) }.getOrDefault(emptyMap())
    }

    /** The tile's text: the label without its leading emoji (the emoji stays on the top-nav chips and the area headings). */
    fun plainLabel(label: String): String = com.diegonmarcos.cloudlib.projhome.ProjTileIcons.plainLabel(label)
}

/** #1914 Proj > Home: every group of the Lnktree > Projects row as a header and one icon tile per leaf, all read from the declared page tree. Tapping a tile opens the leaf. */
@Composable
fun ProjHomeScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val onTarget = LocalMeTarget.current
    val banners = remember { ProjBanners.entries(ctx) }
    // #1918 the groups with leaves, and Repos (a leaf that is its own category): each main category shows its Linktree banner
    // #2048 the Proj pages are Lnktree > Projects now (ProjTileIcons.SECTION): its groups with leaves, and Repos; the Lnktree site and the area trees are neither
    val groups = ProjHome.visibleGroups(Sections.byId(ProjTileIcons.SECTION)?.pages.orEmpty().map { g -> ProjHomeGroup(g.id, g.label, g.pages.map { ProjHomeLeaf(it.id, it.label) }) }, banners)
    SharedProjHomeScreen(groups, ProjTileIcons.declared, banners, { id -> onTarget("page:${ProjTileIcons.SECTION}/$id") }, modifier.fillMaxWidth())
}
