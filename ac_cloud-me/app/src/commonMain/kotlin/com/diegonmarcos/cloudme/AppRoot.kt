package com.diegonmarcos.cloudme

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.health.GymBoard
import com.diegonmarcos.cloudme.health.GymDecl
import com.diegonmarcos.cloudme.health.GymLog
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The web host's file picker and download. Android draws its pages with its own Activity launchers, so it has none. */
internal class WebFiles(val pick: (onText: (String?) -> Unit) -> Unit, val save: (name: String, text: String) -> Unit)

internal expect val webFiles: WebFiles?

/**
 * #2354 the root the web page draws, from the same documents the APK packs (build.json::web.docs): the sections and pages of
 * build.json::ui, with the screens the APK draws for the pages whose code is in commonMain. Every other page says so.
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val scheme = darkColorScheme(
        primary = MeColors.primary, onPrimary = MeColors.onPrimary, background = MeColors.bg, surface = MeColors.surface,
        onSurface = MeColors.text, onSurfaceVariant = MeColors.textDim, surfaceVariant = MeColors.surfaceHigh, outline = MeColors.outline,
    )
    val nav = remember { NavDecl.parse(platform.docs.require("sections.json"), platform.docs.require("bottom_nav.json")) }
    val home = remember {
        nav.sections.firstOrNull { s -> s.pages.any { it.id == start } } ?: nav.section(start) ?: nav.default()!!
    }
    var sectionId by remember { mutableStateOf(home.id) }
    var pageId by remember { mutableStateOf(start) }
    val section = nav.section(sectionId) ?: home
    val page = section.pages.firstOrNull { it.id == pageId } ?: section.pages.firstOrNull() ?: NavPage(section.id, section.label, section.icon)
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        MaterialTheme(colorScheme = scheme) {
            Column(Modifier.fillMaxSize().background(MeColors.bg)) {
                NavBarTopSecondRow(
                    nav.sections.map { NavPage(it.id, it.label, it.icon) }, section.id,
                    onSelect = { sectionId = it.id; pageId = null }, underTopChrome = false,
                )
                if (section.pages.size > 1) NavBarTopSecondRow(section.pages, page.id, onSelect = { pageId = it.id }, underTopChrome = false)
                Box(Modifier.weight(1f).fillMaxWidth().fleetPage(page.id)) {
                    when (page.id) {
                        "heritage" -> WebHeritage(platform)
                        "trk-health" -> WebGym(platform)
                        "nav-value", "performance" -> Notes(platform.docs.require("${page.id}.json"), Modifier)
                        else -> NotInWeb(section.label, page)
                    }
                }
            }
        }
    }
}

/** Heritage in the browser: the published tree is fetched with no credential; edits stay in this browser. */
@Composable
private fun WebHeritage(platform: AppPlatform) {
    val kv = remember { platform.kv("heritage") }
    val source = remember {
        val url = ((parseJson(platform.docs.require("heritage.json")) as JsonArray).first() as JsonObject).str("url")
        HeritageSource(
            cached = { kv.getString("published") },
            fetch = { heritageFetch(url, { platform.http.send(FleetRequest(it, anonymous = true)) }) },
            keep = { kv.putString("published", it) },
        )
    }
    var incoming by remember { mutableStateOf<HeritageIncoming?>(null) }
    HeritageScreen(
        stored = { kv.getString("tree") },
        save = { kv.putString("tree", it) },
        pick = { toEditor -> webFiles?.pick?.invoke { text -> incoming = HeritageIncoming(text, toEditor) } },
        export = { webFiles?.save?.invoke("family-tree.json", it) },
        incoming = incoming,
        source = source,
    )
}

/** Health > Gym, the one Health section whose code is shared; the rest of Health reads Health Connect on the phone. */
@Composable
private fun WebGym(platform: AppPlatform) {
    val decl = remember { GymDecl.parse(platform.docs.require("health_gym.json")) }
    val kv = remember { platform.kv("health") }
    var bodyweight by remember { mutableStateOf(kv.getString("bodyweight")?.toDoubleOrNull() ?: decl.defaultBodyweight) }
    var logs by remember { mutableStateOf(readLogs(kv.getString("logs"))) }
    Column(Modifier.fillMaxSize().verticalScroll(remember { ScrollState(0) })) {
        Text("Gym only: the rest of Health reads Health Connect, which needs the phone. Logs stay in this browser.",
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = MeColors.textDim, fontSize = 12.sp)
        GymBoard(
            decl, bodyweight, logs, FleetDate.now().toString(), FleetClock::nowMs,
            onBodyweight = { bodyweight = it; kv.putString("bodyweight", it.toString()) },
            onLogs = { logs = it; kv.putString("logs", writeLogs(it)) },
        )
    }
}

private fun writeLogs(logs: List<GymLog>): String = buildJsonArray {
    logs.forEach { l ->
        add(buildJsonObject {
            put("date", l.date); put("muscle", l.muscle); put("weight", l.weight); put("reps", l.reps); put("exercise", l.exercise); put("t", l.t)
        })
    }
}.toString()

private fun readLogs(text: String?): List<GymLog> = (text?.let(::parseJson) as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
    GymLog(it.str("date"), it.str("muscle"), it.str("weight").toDouble(), it.str("reps").toInt(), it.str("exercise"), it.str("t").toLong())
}

/** A page whose screen is not shared code yet: said plainly, never stand-in content. */
@Composable
private fun NotInWeb(section: String, page: NavPage) {
    Column(Modifier.padding(16.dp)) {
        Text("$section > ${page.label}", color = MeColors.text, fontSize = 17.sp)
        Text("Not in the web build yet: this page is still Android code. Open it in Cloud Me on your phone.",
            Modifier.padding(top = 8.dp), color = MeColors.textDim, fontSize = 13.sp)
        Text(page.id, Modifier.padding(top = 8.dp), color = MeColors.textDim, fontSize = 11.sp)
    }
}

/** A page whose stack holds notes only (data/ui/<section>/<page>.json). */
@Composable
private fun Notes(stack: String, modifier: Modifier) {
    val notes = remember(stack) { (parseJson(stack) as JsonArray).filterIsInstance<JsonObject>().filter { it.str("kind") == "note" } }
    StackColumn(modifier.fillMaxSize().verticalScroll(remember(stack) { ScrollState(0) })) { notes.forEach { NoteCard(it.str("title"), it.str("body")) } }
}
