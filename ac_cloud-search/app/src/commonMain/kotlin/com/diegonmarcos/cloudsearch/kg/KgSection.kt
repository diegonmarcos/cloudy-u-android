package com.diegonmarcos.cloudsearch.kg

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudsearch.GIT_SHORT_SHA
import com.diegonmarcos.cloudsearch.ui.Metrics
import com.diegonmarcos.cloudsearch.ui.NAV
import com.diegonmarcos.cloudsearch.ui.SearchState
import com.diegonmarcos.cloudsearch.ui.str
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import kotlinx.coroutines.delay

/** The ids Kotlin dispatches on; test-search-kg-parity.sh holds them to build.json::ui. */
object KgPages {
    /** The ui.sections that came from the retired Cloud KG Store: parked (off the island), reached from the title dropdown. */
    val SECTIONS = listOf("api", "me", "cloud", "phone")
    const val ME = "me_library"
    const val ASK = "kg_ask"
    const val MODELS = "kg_models"
    const val BACKEND = "kg_backend"
}

/**
 * One of [KgPages.SECTIONS]: its pages on the second row (two rows in Cloud: Application, Repo, Assistant). What a data page shows is
 * the kg dataset's entry for its id, so Kotlin names none of them.
 */
@Composable
fun KgSection(state: SearchState, section: String) {
    val host = state.services.kg
    val decl = NAV.section(section) ?: return
    val selected = state.kgPage[section]?.takeIf { id -> decl.pages.any { it.id == id } } ?: decl.pages.firstOrNull()?.id ?: return
    // #1547 the page declaration is served by Cloud Store: retry until it arrives, then draw again what depends on it.
    var ready by remember { mutableStateOf(host.kg !== KgConfig.EMPTY) }
    LaunchedEffect(Unit) { while (!ready) { ready = host.refresh(); if (!ready) delay(3_000) } }
    NavSectionLayout(
        section = decl,
        selectedId = selected,
        onSelect = { state.kgPage[section] = it.id },
        modifier = Modifier.fillMaxSize().testTag(KgTags.SECOND_ROW),
        dark = state.dark,
        surface = NAV.stripSurface(section, state.dark),
    ) {
        Box(Modifier.fillMaxSize().padding(top = Metrics.contentTop, bottom = Metrics.contentBottom)) {
            key(ready, selected) {
                val page = host.kg.page(selected)
                when {
                    selected == KgPages.ME -> host.MePage()
                    selected == KgPages.ASK -> host.Ask(ready, Modifier.imePadding().testTag(KgTags.CHAT))
                    selected == KgPages.MODELS -> TextPage("models_title", str("models_body")) { host.ModelPickers(ready) }
                    selected == KgPages.BACKEND -> TextPage("backend_title", str("backend_body") + "\n\n" + str("backend_gateway", host.gatewayUrl)) {
                        KgHeading(str("about_title"))
                        KgNote(str("about_body", host.versionName, GIT_SHORT_SHA))
                    }
                    page == null -> KgNote(str("kg_not_served"), true)
                    page.kind == KgConfig.KIND_PHONE_APPS -> PhoneAppsPage(host)
                    page.kind == KgConfig.KIND_NEWS || page.kind == KgConfig.KIND_VERTICALS -> WebPage(page, host)
                    else -> CloudPage(page, host)
                }
            }
        }
    }
}

/** A plain page: a title, a paragraph, and the page's own controls under them. */
@Composable
private fun TextPage(title: String, body: String, extra: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Metrics.gutter)) {
        Text(str(title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = Metrics.gap).testTag(KgTags.PAGE_TEXT))
        extra()
    }
}
