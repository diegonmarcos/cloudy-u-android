package com.diegonmarcos.clouddrive.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import com.diegonmarcos.clouddrive.sync.ProjectsPage
import com.diegonmarcos.clouddrive.ui.DriveColors
import com.diegonmarcos.clouddrive.ui.DriveShellFrame
import com.diegonmarcos.clouddrive.ui.DriveThemeFrame
import com.diegonmarcos.clouddrive.ui.webColor
import com.diegonmarcos.clouddrive.ui.webString
import com.diegonmarcos.clouddrive.ui.DriveTopRow
import com.diegonmarcos.clouddrive.web.generated.Res
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.PageTabs
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.bottomnav.appTopBarLabels
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.uiicons.UiIcons
import kotlinx.browser.document
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport(document.body!!) { WebRoot() }
}

/** build.json::ui and the app's res/values (colours, strings), as the page's build copied them. */
private class Declared(val nav: NavDecl, val topBar: Boolean, val appName: String, val colors: Map<String, String>, val strings: Map<String, String>) {
    fun string(name: String): String = strings.getValue(name)

    /** An Android #AARRGGBB (or #RRGGBB) colour of res/values/colors.xml. */
    fun color(name: String): Color {
        val hex = colors.getValue(name).removePrefix("#")
        return Color(hex.padStart(8, 'F').toLong(16).toInt())
    }
}

private val COLOR = Regex("<color name=\"(\\w+)\">([^<]*)</color>")
private val STRING = Regex("<string name=\"(\\w+)\"[^>]*>([^<]*)</string>")

private suspend fun declared(): Declared {
    val root = Json.parseToJsonElement(Res.readBytes("files/drive-nav.json").decodeToString()).jsonObject
    val nav = NavDecl.parse(
        sections = root["sections"].toString(),
        bottomNav = root["bottom_nav"].toString(),
        defaultSection = root["default_section"]?.jsonPrimitive?.contentOrNull ?: "",
    )
    fun values(file: String, bytes: ByteArray, pattern: Regex) =
        pattern.findAll(bytes.decodeToString()).associate { it.groupValues[1] to it.groupValues[2] }.also { require(it.isNotEmpty()) { "$file is empty" } }
    return Declared(
        nav = nav,
        topBar = root["top_bar"] is JsonObject,
        appName = root["display_name"]?.jsonPrimitive?.contentOrNull ?: "",
        colors = values("colors.xml", Res.readBytes("files/colors.xml"), COLOR),
        strings = values("strings.xml", Res.readBytes("files/strings.xml"), STRING),
    )
}

@Composable
private fun WebRoot() {
    var decl by remember { mutableStateOf<Declared?>(null) }
    LaunchedEffect(Unit) { decl = declared() }
    val d = decl ?: return
    webString = d::string
    webColor = d::color
    DriveThemeFrame(
        DriveColors(
            background = d.color("drive_background"),
            surface = d.color("drive_surface"),
            raised = d.color("drive_surface_raised"),
            accent = d.color("drive_accent"),
            accentOnCard = d.color("drive_accent_on_card"),
            onAccent = d.color("drive_on_accent"),
            text = d.color("drive_text"),
            textSecondary = d.color("drive_text_secondary"),
            outline = d.color("drive_outline"),
            off = d.color("status_light_off"),
        ),
    ) { Shell(d) }
}

/** The app's own shell (DriveShellFrame, the one the APK draws); a page that is not in commonMain yet says so. */
@Composable
private fun Shell(d: Declared) {
    val entries = d.nav.islandEntries()
    val topRow: DriveTopRow = { title, hierarchy, onNavigate, onConfigs, onAi, page ->
        val labels = appTopBarLabels().let { it.copy(account = d.string("top_bar_profile")) }
        NavBarTopFirstRowScaffold(
            title = title,
            hierarchy = hierarchy,
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = d.nav.sections,
            onNavigate = onNavigate,
            onAccount = rememberAccountLauncher(),
            onConfigs = onConfigs,
            onAi = onAi,
            labels = labels,
            content = page,
        )
    }
    Surface(Modifier.fillMaxSize()) {
        DriveShellFrame(
            nav = d.nav,
            island = { selectedId, onSelect, modifier, page ->
                NavBarBottomHost(entries = entries, selectedId = selectedId, onSelect = onSelect, modifier = modifier, content = page)
            },
            defaultTab = d.nav.default()?.id.orEmpty(),
            topRow = topRow.takeIf { d.topBar },
            appName = d.appName,
            drawerIcon = { UiIcons.painter(it) },
            select = null,
            onSelected = {},
            resolve = { it },
            unknown = { Text(d.string("chrome_unknown_tab")) },
        ) { tabId, _ ->
            val section = d.nav.section(tabId)
            var page by remember(tabId) { mutableStateOf(section?.pages?.firstOrNull()?.id) }
            if (tabId == "projects") {
                ProjectsPage(d.string("projects_sample_header"))
            } else Column(Modifier.fillMaxSize()) {
                if (section != null && section.pages.size > 1) {
                    PageTabs(section.pages, page ?: section.pages.first().id, onSelect = { page = it.id })
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
                    Text("${section?.label.orEmpty()}: not on web yet, this page is still in the Android app only", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
