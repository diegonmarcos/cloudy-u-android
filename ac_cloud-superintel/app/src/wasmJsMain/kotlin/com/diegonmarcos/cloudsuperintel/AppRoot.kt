package com.diegonmarcos.cloudsuperintel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsuperintel.ui.SiTheme
import com.diegonmarcos.cloudsuperintel.ui.TopicsScreen
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.themebg.themeBackground
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The documents the generated page entry carries (app/build.gradle's fleetWebDocs), set before anything reads them. */
internal object WebBaked {
    lateinit var platform: AppPlatform
    fun doc(name: String): String = platform.docs.require(name)

    private val unavailable: JsonObject by lazy { Json.parseToJsonElement(doc("web_unavailable")).jsonObject }
    fun notice(key: String): String = unavailable.getValue(key).jsonPrimitive.content
    val phonePages: Set<String> by lazy { unavailable.getValue("phone_pages").jsonArray.map { it.jsonPrimitive.content }.toSet() }
}

/**
 * The browser's MainActivity and shell: the fleet's bars over the same navigation declaration, the shared Topics screen, and on every
 * page whose screen is not in src/commonMain yet the declared notice (build.json::web.unavailable). [start] is "section" or "section/page".
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    remember(platform) { WebBaked.platform = platform }
    SiTheme {
        val nav = Decl.nav
        val asked = start?.split('/').orEmpty()
        var section by rememberSaveable { mutableStateOf(nav.section(asked.getOrNull(0))?.id ?: nav.default()?.id ?: Decl.SECTION_SI) }
        var page by rememberSaveable { mutableStateOf(asked.getOrNull(1)) }
        val sec = nav.section(section)
        val pageId = page?.takeIf { p -> sec?.path(p)?.isNotEmpty() == true }?.let { p -> sec?.page(p)?.leaf()?.id } ?: sec?.pages?.firstOrNull()?.leaf()?.id
        val topId = sec?.path(pageId)?.firstOrNull()?.id ?: pageId
        fun open(sectionId: String, to: String?) { section = sectionId; page = to }
        Box(Modifier.fillMaxSize().themeBackground(dark = true)) {
            NavBarTopFirstRowScaffold(
                title = sec?.label ?: AppConfig.APP_NAME,
                hierarchy = sec?.let { titleHierarchy(it, pageId) }.orEmpty(),
                sections = nav.sections,
                onNavigate = { e -> open(e.sectionId, if (e.depth == 0) null else e.id) },
                onAccount = rememberAccountLauncher(),
                onConfigs = { open(Decl.SECTION_CONFIGS, null) },
                onAi = { open(Decl.SECTION_SI, null) },
                appName = AppConfig.APP_NAME,
                dark = true,
            ) {
                NavBarBottomHost(entries = nav.islandEntries(), selectedId = section, onSelect = { open(it.id, null) }) {
                    val body: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) { WebPage(section, pageId, sec?.page(pageId)?.label) } }
                    if (sec != null && sec.pages.isNotEmpty()) {
                        NavSectionLayout(sec, topId, onSelect = { open(sec.id, it.id) }, modifier = Modifier.fillMaxSize(), content = body)
                    } else body()
                }
            }
        }
    }
}

@Composable
private fun WebPage(section: String, pageId: String?, label: String?) {
    if (section == Decl.SECTION_TOPICS && pageId == Decl.PAGE_TOPICS) {
        // no chat source is connected in the page yet: the shared screen with nothing loaded, saying why
        TopicsScreen(TopicsData(TopicsDecl.EMPTY, dm = null, groups = emptyList(), note = WebBaked.notice("topics")), onSend = { _, _ -> }, modifier = Modifier.fillMaxSize())
    } else {
        KitUnavailable(label, WebBaked.notice(if (pageId in WebBaked.phonePages) "phone" else "not_yet"), Modifier.fillMaxSize())
    }
}
