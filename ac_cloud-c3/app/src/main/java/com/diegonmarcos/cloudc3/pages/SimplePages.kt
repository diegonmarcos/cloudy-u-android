package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.BuildConfig
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * #648 the two tabs that are a single page each: Home and Configs ▸ About.
 *
 * Both report only what they can MEASURE. Home counts the declared estate and the declared
 * pages; About reads what gradle baked. Neither claims a status it has not established —
 * on an ops surface a confident number nobody verified is the defect, not the feature.
 *
 * 2026-10-16 owner decision: all apps must be Compose — both pages are [KitComposeFragment]s.
 */

/**
 * HOME — the centre tab, the position every fleet five-tab shell gives it: the grouped icon grid of [HomeGrid] (#2182), generated from the declared
 * page hierarchy (#2250), so it cannot drift from what the app offers. The down-containers report it used to carry is [DownContainersCard].
 */
class HomeFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        // #2182 the page is the grouped icon grid (HomeGrid): the declared hierarchy, a tile per declared page
        val grid = remember { HomeGrid.live() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            HomeGridContent(grid) { page -> (activity as? com.diegonmarcos.cloudc3.cloud.C3StackFragment.TargetListener)?.onTargetClicked("page:c3/$page") }
        }
    }

    /** A card title names a TAB, so it is read from the tab declaration, never spelled. */
    private fun label(tabId: String): String =
        Declarations.tabs.firstOrNull { it.id == tabId }?.label ?: tabId
}

/** CONFIGS ▸ ABOUT — everything here was baked by gradle, so it reports and never guesses. */
class AboutFragment : KitComposeFragment() {

    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            Card(
                stringResource(R.string.about_title),
                listOf(
                    "${stringResource(R.string.about_version)}: ${BuildConfig.VERSION_NAME}",
                    "${stringResource(R.string.about_commit)}: ${BuildConfig.GIT_SHORT_SHA}",
                    "${stringResource(R.string.about_build)}: ${BuildConfig.BUILD_TIMESTAMP}",
                ),
            )
        }
    }
}

/** The card title: the accent-on-card subhead both pages use. */
@Composable
private fun ColumnScope.Title(text: String) {
    val p = LocalKitPalette.current
    Text(text, color = p.accent, style = MaterialTheme.typography.titleMedium)
}

/**
 * The one card shape both pages use. Declared here once rather than per page, for the same
 * reason the colours live in colors.xml: a second copy is a second thing to keep in step.
 */
@Composable
private fun Card(title: String, lines: List<String>) {
    val p = LocalKitPalette.current
    C3Card {
        Title(title)
        for (line in lines) {
            Text(line, color = p.textSecondary, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}
