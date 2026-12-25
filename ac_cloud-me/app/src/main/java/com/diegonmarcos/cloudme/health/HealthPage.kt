package com.diegonmarcos.cloudme.health

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudme.LocalMeTarget
import com.diegonmarcos.cloudme.LocalProfileDetailRequest
import com.diegonmarcos.cloudme.ProfileRecordBlock
import com.diegonmarcos.cloudme.ProfileStore
import com.diegonmarcos.cloudme.Sections
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * One Health page (`{"kind":"fragment","id":"healthpage","page":"<id>"}` in data/ui/health/<id>.json). The page is ONE vertical
 * scroller, which MeBody's chrome connection follows; nothing inside nests another vertical scroller (choices and tables scroll
 * sideways at most). The declared content is read from assets once, the user's data from [HealthUserStore] and every change is
 * written straight back.
 */
@Composable
fun HealthPage(pageId: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val onTarget = LocalMeTarget.current
    val content = remember { runCatching { HealthContent.load(ctx) } }
    var user by remember { mutableStateOf(HealthUserStore.load(ctx)) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp)) {
        val c = content.getOrNull()
        if (c == null) {
            HEmpty("The Health content files are missing from this build: ${content.exceptionOrNull()?.message}")
            return@Column
        }
        val env = HealthEnv(
            c, user,
            update = { f -> user = f(user).also { HealthUserStore.save(ctx, it) } },
            go = { onTarget("page:pers/$it") },
            pageLabel = { healthLabel(ctx, it) },
        )
        HealthBody(pageId, env)
    }
}

/** The label of a Health page: since #2403 the pages are details of the one Health tab (ui.sections[pers].details), not tabs. */
private fun healthLabel(ctx: android.content.Context, id: String) = Sections.detail(ctx, "pers", id)?.label ?: id

/**
 * #2403 Pers > Trackers > Health: ONE page holding every former Health subpage as a section, in the declared order
 * (ui.sections[pers].details of [tab]: id, label, group, page file), with an index on top. An index chip, a page's own link to another
 * page and a deep link to an old page id all scroll to that section; the first drag by hand ends the anchoring.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HealthFullPage(tab: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val sections = remember(tab) { Sections.details(ctx, "pers").filter { it.tab == tab } }
    val content = remember { runCatching { HealthContent.load(ctx) } }
    var user by remember { mutableStateOf(HealthUserStore.load(ctx)) }
    val request = LocalProfileDetailRequest.current
    var anchor by rememberSaveable(request) { mutableStateOf(request) }
    val tops = remember { mutableStateMapOf<String, Int>() }
    val scroll = rememberScrollState()
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) anchor = null }
    // the sections above grow as Health Connect answers, so the anchor follows its section's top
    val at = anchor?.let { tops[it] }
    LaunchedEffect(anchor, at) { at?.let { scroll.scrollTo(it) } }
    Column(modifier.fillMaxSize().testTag("me:health:page").verticalScroll(scroll).padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp)) {
        val c = content.getOrNull()
        if (c == null) {
            HEmpty("The Health content files are missing from this build: ${content.exceptionOrNull()?.message}")
            return@Column
        }
        val env = HealthEnv(
            c, user,
            update = { f -> user = f(user).also { HealthUserStore.save(ctx, it) } },
            go = { anchor = it },
            pageLabel = { healthLabel(ctx, it) },
        )
        val groups = sections.groupBy { it.group }
        groups.forEach { (group, pages) ->
            HHead(group)
            FlowRow { pages.forEach { p -> Pill(p.label, p.id == anchor, modifier = Modifier.testTag("me:health:index:${p.id}")) { anchor = p.id } } }
        }
        groups.forEach { (group, pages) ->
            HTitle(group)
            pages.forEach { d ->
                key(d.id) {
                    Column(Modifier.fillMaxWidth().onGloballyPositioned { tops[d.id] = it.positionInParent().y.roundToInt() }.testTag("me:health:section:${d.id}")) {
                        SectionLabel(d.label)
                        val block = remember { Sections.detailStack(ctx, "pers", d).optJSONObject(0) }
                        when {
                            block?.optString("id") == "healthpage" -> HealthBody(block.optString("page"), env)
                            // the record: the same schema and store as the web record page, drawn natively so it scrolls with this page
                            block?.optString("inject")?.isNotBlank() == true -> ProfileRecordBlock(JSONObject().put("schema", block.optString("inject")).put("store", ProfileStore.HEALTH))
                            else -> HEmpty("Unknown Health section: ${d.id}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthBody(pageId: String, env: HealthEnv) {
    when (pageId) {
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
        "dossier" -> DossierPage(env)
        "workout" -> WorkoutPage(env)
        "tracked" -> TrackedPage(env)
        "activities" -> ActivitiesPage(env)
        "bodycomp" -> BodyCompPage(env)
        "hr" -> HrPage(env)
        "sleep" -> SleepPage(env)
        else -> HEmpty("Unknown Health page: $pageId")
    }
}
