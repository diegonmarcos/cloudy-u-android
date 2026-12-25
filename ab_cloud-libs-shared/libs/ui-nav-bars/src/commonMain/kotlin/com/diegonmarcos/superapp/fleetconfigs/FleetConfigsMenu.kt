package com.diegonmarcos.superapp.fleetconfigs

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.superapp.navbartop1.platformTestTagsAsResourceId
import com.diegonmarcos.superapp.uiicons.UiIcons

/**
 * The two entries for a Compose shell that does not draw the shared first row: a Configs icon whose menu holds
 * "Configs ▸ General" and "Configs ▸ About" (test tags navtop1_configs_general / navtop1_configs_about, the same the
 * scaffold's dropdown uses, so the runtime nav walk opens both the same way). The APK opens FleetConfigsActivity; a
 * page has no activity and draws the same [FleetConfigsScreen] in place.
 */
@Composable
public fun FleetConfigsMenu(modifier: Modifier = Modifier, tint: Color = Color.Unspecified) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var inline by remember { mutableStateOf<FleetConfigsPage?>(null) }
    val dark = isSystemInDarkTheme()
    Box(modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.menuTag("navtop1_dropdown_open")) {
            Icon(UiIcons.filled("Settings"), contentDescription = "Configs", tint = if (tint == Color.Unspecified) LocalContentColor.current else tint)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.menuTag("navtop1_dropdown")) {
            for ((page, tag) in listOf(FleetConfigsPage.General to "navtop1_configs_general", FleetConfigsPage.About to "navtop1_configs_about")) {
                DropdownMenuItem(
                    text = { Text(fleetConfigsEntryLabel(page)) },
                    onClick = { open = false; if (!platformOpenFleetConfigsPage(ctx, page)) inline = page },
                    modifier = Modifier.menuTag(tag),
                )
            }
        }
    }
    inline?.let { FleetConfigsScreen(it, dark, onDismiss = { inline = null }, onAppConfigs = { inline = null }) }
}

private fun Modifier.menuTag(tag: String): Modifier = platformTestTagsAsResourceId().testTag(tag)
