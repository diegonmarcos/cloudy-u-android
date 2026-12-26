package com.diegonmarcos.cloudtoolssmallllms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudtoolssmallllms.core.MlCatalogue
import com.diegonmarcos.cloudtoolssmallllms.data.ModelsData
import com.diegonmarcos.cloudtoolssmallllms.ui.MlsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsPage
import com.diegonmarcos.cloudtoolssmallllms.ui.ModelsView
import com.diegonmarcos.cloudtoolssmallllms.ui.ToolsTheme
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import org.json.JSONObject

/**
 * #2353 the screens of this app that are in commonMain, one page of build.json::ui at a time (web.entry, partial mode #2351): the generated web
 * host draws the pages of web.screens_on_web through it. The data is the app's own documents (build.json::web.docs: the files the Cloud Store
 * serves the APK as runtime datasets). The APK's shell draws the same ModelsPage and MlsPage.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        ToolsTheme {
            val root = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            when (start) {
                "medium" -> Box(root.fleetPage("medium")) { Models(platform, "medium") }
                "retrieval" -> Box(root.fleetPage("retrieval")) { Models(platform, "retrieval") }
                "ml_lite" -> Box(root.fleetPage("ml_lite")) { Mls(platform, "ml_lite") }
                "ml_tiny" -> Box(root.fleetPage("ml_tiny")) { Mls(platform, "ml_tiny") }
                else -> Box(root.fleetPage("small")) { Models(platform, "small") }
            }
        }
    }
}

@Composable
private fun Models(platform: AppPlatform, page: String) {
    val data = remember(platform) { ModelsData(platform.docs.require(ModelsData.DATASET)) }
    var view by remember { mutableStateOf(ModelsView.TABLE) }
    ModelsPage(data, page, view) { view = it }
}

@Composable
private fun Mls(platform: AppPlatform, page: String) {
    val groups = remember(platform) {
        MlCatalogue.parse(platform.docs.require("constellation-fleet"), MlCatalogue.pages(JSONObject(platform.docs.require("ml-pages"))))
    }
    MlsPage(groups, page)
}
