package com.diegonmarcos.superapp.appstore

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * #2141 THE TOP-LEVEL SUB-PAGES of the Cloud page: Releases (today's page, every group tab, list, feed button and status as it was),
 * Workflow (the second row: Repos | Commits | Actions) and Drive (Overview | Processes). One row above everything; each page keeps its
 * own state while another is open.
 */
internal object StoreCloudNav {
    const val RELEASES = "releases"
    const val WORKFLOW = "workflow"
    const val DRIVE = "drive"
    /** The sub-pages in order: id to label. */
    val PAGES: List<Pair<String, String>> = listOf(RELEASES to "Releases", WORKFLOW to "Workflow", DRIVE to "Drive")

    fun tabTag(id: String) = "store-cloudnav:$id"

    @Composable
    fun Bar(selected: String, onSelect: (String) -> Unit) {
        val style = rememberStoreControls().groupTab
        Row(Modifier.fillMaxWidth().padding(bottom = sdp(StoreDensity.S8)).horizontalScroll(rememberScrollState()).testTag("store-cloudnav")) {
            for ((id, label) in PAGES) {
                val on = id == selected
                Box(Modifier.padding(end = sdp(StoreDensity.S8)).storeSurface(style, on).testTag(tabTag(id)).semantics(mergeDescendants = true) { role = Role.Tab }
                    .tap { onSelect(id) }
                    .padding(horizontal = sdp(StoreDensity.S12), vertical = sdp(StoreDensity.S8))) {
                    Text(label, color = (if (on) style.textActive else style.text).ink(), fontSize = StoreDensity.T_TITLE.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}
