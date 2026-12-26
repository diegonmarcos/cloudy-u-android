package com.diegonmarcos.cloudwiki.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudwiki.WikiData
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.cloudwiki.Decl
import com.diegonmarcos.cloudwiki.LibraryTree
import com.diegonmarcos.cloudwiki.chronosTabOf
import com.diegonmarcos.cloudwiki.chronosTabs
import com.diegonmarcos.cloudwiki.Chronos
import com.diegonmarcos.cloudwiki.ChronosRepo
import androidx.compose.ui.platform.LocalContext

/** One side-menu page: a Chronos page (#1789), a project (#1857), a hub (#1867), the graph, or a topic (its subpage tabs over the Overview or a page). [onTopic] switches the side menu to another page. */
@Composable
fun WikiPage(data: WikiData?, wiki: NavSection, pageId: String, nav: WikiNav, onTopic: (String) -> Unit) {
    // #1891 Home: the index visualiser of the whole library (from the declaration alone until the dataset arrives)
    if (pageId == LibraryTree.HOME) { HomePage(data, wiki, nav, onTopic); return }
    // #1789 a Chronos page is the repo's (#1830 runtime clone, else baked): it shows whether or not Cloud Store has served the dataset yet.
    // #1831 the Chronos topic and its simulators are one page: the era pages and the simulators are its tabs.
    val sim = Decl.chronos.page(pageId)
    if (sim != null || (pageId == Chronos.PARENT && Decl.chronos.root != null)) { ChronosTopic(data, sim, nav, onTopic); return }
    // #1857 a project of the lib-chronos repo (Sacred Geometry) is shown the same way, from the repo's own files
    val project = ChronosRepo.runtime(LocalContext.current.applicationContext).projects.firstOrNull { it.id == pageId }
    if (project != null) { ProjectPage(project, wiki.allPages().firstOrNull { it.id == pageId }?.label ?: project.id); return }
    // #1867 the hubs, the graph and the topics are the dataset's pages, drawn by the shared LibraryPage
    LibraryPage(data, wiki, pageId, nav, onTopic)
}

/**
 * #1831 the Chronos topic: ONE tab row of the lib-chronos simulators ([chronosTabs]), Home (the repo's root page) first;
 * #1843 the Overview and the dataset era tabs left this row by the owner's order. A simulator tab shows the simulator (its own
 * sub-pages as a second row); opening Chronos with no simulator chosen shows Home.
 */
@Composable
private fun ChronosTopic(@Suppress("UNUSED_PARAMETER") data: WikiData?, sim: com.diegonmarcos.cloudwiki.ChronosPage?, @Suppress("UNUSED_PARAMETER") nav: WikiNav, onTopic: (String) -> Unit) {
    val tree = Decl.chronos
    val shown = sim ?: tree.root
    val tab = chronosTabOf(tree, shown?.id)
    Column(Modifier.fillMaxSize().testTag(Tags.PAGE)) {
        NavBarTopSecondRow(
            pages = chronosTabs(tree),
            selectedId = tab,
            onSelect = { t -> onTopic(t.id) },
            modifier = Modifier.testTag(Tags.TABS),
            underTopChrome = false,
        )
        if (shown != null) ChronosSimPage(tree, shown, onOpen = onTopic)
    }
}
