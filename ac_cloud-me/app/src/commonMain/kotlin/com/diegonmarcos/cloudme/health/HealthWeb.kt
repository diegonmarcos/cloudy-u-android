package com.diegonmarcos.cloudme.health

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.MeColors
import com.diegonmarcos.cloudme.WebFiles
import com.diegonmarcos.cloudme.objs
import com.diegonmarcos.cloudme.parseJson
import com.diegonmarcos.cloudme.str
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** One Health section of build.json::ui.sections[pers].details. */
private data class Section(val id: String, val label: String, val group: String)

/**
 * Pers > Trackers > Health in the browser: the same declared sections as the phone's one Health page, the Plan and Performance pages drawn
 * by the code the phone draws them with. The Trackers read Health Connect and the record is read behind the owner's sign-in; both say so.
 */
@Composable
internal fun WebHealth(platform: AppPlatform, files: WebFiles?, tab: String) {
    val sections = remember {
        (parseJson(platform.docs.require("details.json")) as JsonObject).objs("pers").filter { it.str("tab") == tab }
            .map { Section(it.str("id"), it.str("label"), it.str("group")) }
    }
    var content by remember { mutableStateOf<HealthContent?>(null) }
    var why by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val texts = listOf(HealthContent.HOME, HealthContent.FORMULAS, HealthContent.PLAN, HealthContent.WORKOUT).map { file ->
            val r = platform.http.send(FleetRequest("health/$file"))
            if (!r.ok) why = "health/$file: " + if (r.code < 0) r.body else "HTTP ${r.code}"
            r.body.takeIf { r.ok }
        }
        if (texts.all { it != null }) content = HealthContent.parse(texts[0]!!, texts[1]!!, texts[2]!!, texts[3]!!)
    }
    val c = content ?: run {
        if (why.isNotEmpty()) Text("Could not load this page: $why", Modifier.padding(16.dp), color = MeColors.textDim, fontSize = 13.sp)
        return
    }
    val kv = remember { platform.kv("health_user") }
    var user by remember { mutableStateOf(webHealthUser(kv.getString("data"), platform.kv("health").getString("bodyweight"), platform.kv("health").getString("logs"))) }
    var opened by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    LaunchedEffect(opened) { scroll.scrollTo(0) }
    val label: (String) -> String = { id -> sections.firstOrNull { it.id == id }?.label ?: id }
    val env = HealthEnv(
        c, user,
        update = { f -> user = f(user).also { kv.putString("data", it.toJson()) } },
        go = { opened = it },
        pageLabel = label,
        labNote = "in this browser",
        logNote = "stays in this browser",
    )
    val gym = remember { GymDecl.parse(platform.docs.require("health_gym.json")) }
    val body: @Composable (String) -> Unit = { id ->
        when (id) {
            "home" -> HomePage(env)
            "bio" -> BioPage(env)
            "circadian" -> CircadianPage(env)
            "biomarkers" -> BiomarkersPage(env)
            "timeline" -> TimelinePage(env)
            "objectives" -> ObjectivesPage(env)
            "matrix" -> MatrixPage(env)
            "culinary" -> CulinaryPage(env)
            "clash" -> ClashPage(env)
            "thermal" -> ThermalPage(env)
            "hemo" -> HemoPage(env)
            "shop" -> ShopPage(env)
            "workout" -> WorkoutBoard(env)
            "dossier" -> DossierBoard(
                env, emptyList(), "A clinical summary for medical review, saved as a text file.", "Save report",
                "The PDF export and the Health Connect summary are on the phone.", message,
            ) { report ->
                val text = report.joinToString("\n\n") { s -> s.title + "\n" + s.lines.joinToString("\n") }
                if (files == null) message = "This browser cannot save files." else files.save("dossier-${FleetDate.now()}.txt", text)
            }
            "gym" -> GymBoard(
                gym, env.user.gymBodyweight ?: gym.defaultBodyweight, env.user.gymLogs, FleetDate.now().toString(), FleetClock::nowMs,
                onBodyweight = { kg -> env.update { it.copy(gymBodyweight = kg) } },
                onLogs = { logs -> env.update { it.copy(gymLogs = logs) } },
            )
            else -> HEmpty(
                if (sections.firstOrNull { it.id == id }?.group == "Trackers") "${label(id)} reads Health Connect, which needs the phone."
                else "${label(id)} holds your own record, which needs the Cloud Me web sign-in (not built yet). Open it in Cloud Me on Android.",
            )
        }
    }
    val tree = remember(sections) {
        PageNode(tab, "Health", sections.groupBy { it.group }.map { (g, pages) -> PageNode("group:$g", g, pages.map { PageNode(it.id, it.label) }) })
    }
    Column(Modifier.fillMaxSize()) {
        HealthMenu(tree, opened ?: tab, { id -> opened = id.takeIf { i -> sections.any { it.id == i } } })
        Column(Modifier.fillMaxWidth().weight(1f).testTag("me:health:page").verticalScroll(scroll).padding(start = 12.dp, end = 12.dp, bottom = 28.dp)) {
            opened?.let { id ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label(id), color = MeColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Pill("Close") { opened = null }
                }
                body(id)
            }
            sections.filter { it.id != opened }.groupBy { it.group }.forEach { (group, pages) ->
                SectionLabel(group)
                TwoColumns(pages) { s, mod ->
                    val face = when (group) {
                        "Trackers" -> Face(NONE, sub = "on the phone")
                        "Plan" -> planFace(s.id, c, env.user, pages.size)
                        else -> if (s.id == "gym") gymFace(env.user) else Face(NONE, sub = "needs sign-in")
                    }
                    HCard(mod.testTag("me:health:section:${s.id}"), onClick = { message = ""; opened = s.id }) {
                        Text(s.label, color = MeColors.textDim, fontSize = 12.sp)
                        Text(listOf(face.big, face.unit).filter { it.isNotEmpty() }.joinToString(" "), color = MeColors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(face.sub, color = MeColors.textDim, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** The browser's Health record. A browser that only ever used Gym holds its bodyweight and sets under the older keys: they are kept. */
internal fun webHealthUser(data: String?, oldBodyweight: String?, oldLogs: String?): HealthUserData {
    if (data != null) return HealthUserData.fromJson(data)
    val logs = runCatching {
        (oldLogs?.let(::parseJson) as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map {
            GymLog(it.str("date"), it.str("muscle"), it.str("weight").toDouble(), it.str("reps").toInt(), it.str("exercise"), it.str("t").toLong())
        }
    }.getOrDefault(emptyList())
    return HealthUserData(gymBodyweight = oldBodyweight?.toDoubleOrNull(), gymLogs = logs)
}
