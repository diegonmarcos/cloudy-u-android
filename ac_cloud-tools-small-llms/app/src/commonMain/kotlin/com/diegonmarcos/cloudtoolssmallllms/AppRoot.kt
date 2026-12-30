package com.diegonmarcos.cloudtoolssmallllms

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudtoolssmallllms.core.MlCatalogue
import com.diegonmarcos.cloudtoolssmallllms.data.AppsState
import com.diegonmarcos.cloudtoolssmallllms.ui.AppsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.MlsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsView
import com.diegonmarcos.cloudtoolssmallllms.ui.ToolsChrome
import com.diegonmarcos.cloudtoolssmallllms.ui.ToolsTheme
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.NavDecl

/**
 * The app outside the phone: the APK's theme and chrome ([ToolsChrome]) over its Models, MLs and Apps pages, the same files the APK draws.
 * [onPhone] draws the sections that act on the phone. The data is the app's own documents (build.json::web.docs: the files the Cloud Store
 * serves the APK as runtime datasets).
 */
@Composable
fun AppRoot(
    platform: AppPlatform,
    nav: NavDecl,
    apps: AppsState,
    section: String,
    page: String?,
    onOpen: (String, String?) -> Unit,
    onPhone: @Composable (String) -> Unit,
) {
    val groups = remember(platform) {
        MlCatalogue.parse(platform.docs.require("constellation-fleet"), MlCatalogue.pages(platform.docs.require("ml-pages")))
    }
    var view by remember { mutableStateOf(ModelsView.TABLE) }
    ToolsTheme {
        ToolsChrome(
            nav = nav, section = section, page = page, appName = fleetString("app_name"), onOpen = onOpen,
            onConfigs = { onOpen("settings", null) }, onAi = { onOpen("ai", null) },
        ) { shown, pageId ->
            Box(Modifier.fillMaxSize().fleetPage(pageId ?: shown)) {
                when (shown) {
                    "apps" -> AppsPage(apps, pageId ?: "apps_grid")
                    "models" -> ModelsPage(apps.models, pageId ?: "small", view) { view = it }
                    "mls" -> MlsPage(groups, pageId ?: "ml_lite")
                    else -> onPhone(shown)
                }
            }
        }
    }
}
