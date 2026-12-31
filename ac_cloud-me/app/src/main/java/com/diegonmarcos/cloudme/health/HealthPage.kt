package com.diegonmarcos.cloudme.health

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudme.LocalMeTarget
import com.diegonmarcos.cloudme.LocalProfileDetailRequest
import com.diegonmarcos.cloudme.Sections
import kotlin.math.roundToInt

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
            body = { deviceBody(ctx) },
        )
        HealthBody(pageId, env)
    }
}

/** Mass, height and body fat as Health Connect holds them, to prefill Anthropometrics. */
private suspend fun deviceBody(ctx: android.content.Context): Triple<Double?, Double?, Double?> {
    val wf = HealthHc.guarded(ctx, HealthHc.BODY) { c -> HealthHc.weight(c, 365).lastOrNull()?.value to HealthHc.bodyFat(c, 365).lastOrNull()?.value }
    val h = HealthHc.guarded(ctx, HealthHc.HEIGHT) { c -> HealthHc.height(c)?.value }
    return Triple((wf as? HcState.Ready)?.data?.first, (h as? HcState.Ready)?.data, (wf as? HcState.Ready)?.data?.second)
}

/** The Health tab's own label. */
private fun healthTab(tab: String) = Sections.byId("pers")?.nav?.path(tab)?.lastOrNull()?.label ?: "Health"

/** The label of a Health page: since #2403 the pages are details of the one Health tab (ui.sections[pers].details), not tabs. */
private fun healthLabel(ctx: android.content.Context, id: String) = Sections.detail(ctx, "pers", id)?.label ?: id

/**
 * #2403 Pers > Trackers > Health: ONE page holding every former Health subpage (ui.sections[pers].details of [tab]: id, label, group,
 * page file). #2408 the subpages are the page's own UI: a rings hero, then per group a bento of tiles ([HEALTH_ROWS]) that open in
 * place, and the record as a health-ID card. A tile, a page's own link to another page and a deep link to an old page id all open that
 * section and scroll to it; the first drag by hand ends the anchoring.
 */
@Composable
fun HealthFullPage(tab: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val sections = remember(tab) { Sections.details(ctx, "pers").filter { it.tab == tab } }
    val content = remember { runCatching { HealthContent.load(ctx) } }
    var user by remember { mutableStateOf(HealthUserStore.load(ctx)) }
    val request = LocalProfileDetailRequest.current
    var opened by rememberSaveable(request) { mutableStateOf(request) }
    var anchor by rememberSaveable(request) { mutableStateOf(request) }
    var metric by remember { mutableStateOf<String?>(null) }
    val tops = remember { mutableStateMapOf<String, Int>() }
    var viewport by remember { mutableFloatStateOf(0f) }
    val scroll = rememberScrollState()
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) anchor = null }
    // the page grows as Health Connect answers, so the anchor follows its tile's top
    val at = anchor?.let { tops[it] }
    LaunchedEffect(anchor, at, scroll.maxValue) { at?.let { scroll.scrollTo(it) } }
    val read = LocalHealthSummary.current
    // read again when a tile opens or closes: what was granted or logged inside it shows outside
    val summary by produceState<HealthSummary?>(null, read, opened) { value = read(ctx) }
    val metrics = remember { runCatching { Tracked.load(ctx) }.getOrDefault(emptyList()) }
    // #2471 the top menu: Pers > Trackers > Health, then the declared chapters and their sections
    val tree = remember(sections) {
        val chapters = sections.groupBy { it.group }.map { (g, pages) -> PageNode("group:$g", g, pages.map { PageNode(it.id, it.label) }) }
        PageNode("pers", Sections.byId("pers")?.label ?: "Pers", listOf(PageNode("trackers", "Trackers", listOf(PageNode(tab, healthTab(tab), chapters)))))
    }
    Column(modifier.fillMaxSize().background(PageBg)) {
    HealthMenu(tree, opened ?: tab, { metric = null; opened = it; anchor = it })
    Column(
        Modifier.fillMaxWidth().weight(1f).testTag("me:health:page").onGloballyPositioned { viewport = it.positionInRoot().y }
            .verticalScroll(scroll).padding(bottom = 28.dp),
    ) {
        val c = content.getOrNull()
        if (c == null) {
            HEmpty("The Health content files are missing from this build: ${content.exceptionOrNull()?.message}")
            return@Column
        }
        val show: (String) -> Unit = { metric = null; opened = it; anchor = it }
        val env = HealthEnv(
            c, user,
            update = { f -> user = f(user).also { HealthUserStore.save(ctx, it) } },
            go = show,
            pageLabel = { healthLabel(ctx, it) },
            openMetric = metric,
            body = { deviceBody(ctx) },
        )
        fun placed(id: String) = Modifier.onGloballyPositioned { tops[id] = (it.positionInRoot().y - viewport + scroll.value).roundToInt() }
        HealthHero(summary, metrics)
        sections.groupBy { it.group }.entries.forEachIndexed { number, (group, pages) ->
            Chapter(number + 1, group, when (group) { "Trackers" -> "tap a tile, it opens here"; "Plan" -> "all ${pages.size} pages · tap opens in place"; else -> "gym benchmarks · your health ID" })
            val byId = pages.associateBy { it.id }
            val declared = HEALTH_ROWS[group].orEmpty()
            val listed = declared.flatten().map { it.first }.toSet()
            val rows = declared.map { row -> row.filter { it.first in byId } }.filter { it.isNotEmpty() } + pages.filter { it.id !in listed }.map { listOf(it.id to 6) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                @Composable
                fun tile(id: String, span: Int, modifier: Modifier) {
                    val d = byId.getValue(id)
                    val block = remember { Sections.detailStack(ctx, "pers", d).optJSONObject(0) }
                    val open = opened == id
                    val close = { opened = null; anchor = id }
                    // the record: the same schema and store as the web record page, drawn natively so it scrolls with this page
                    val inject = block?.optString("inject").orEmpty()
                    if (inject.isNotBlank()) HealthIdCard(inject, open, { if (open) close() else show(id) }, modifier.then(placed(id)))
                    else {
                        val face = when (group) { "Trackers" -> trackerFace(id, summary, user); "Plan" -> planFace(id, c, user, pages.size); else -> gymFace(user) }
                        Tile(
                            id, d.label, face, span, open, summary, modifier.then(placed(id)), { show(id) }, close,
                            detail = { if (id == "tracked") TrackedLine(summary, metrics) { metric = "water" } },
                        ) {
                            if (block?.optString("id") == "healthpage") HealthBody(block.optString("page"), env) else HEmpty("Unknown Health section: $id")
                        }
                    }
                }
                rows.forEach { row ->
                    val (big, rest) = row.partition { it.first == opened }
                    big.forEach { (id, _) -> key(id) { tile(id, 6, Modifier.fillMaxWidth()) } }
                    if (rest.isNotEmpty()) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rest.forEach { (id, span) -> key(id) { tile(id, span, Modifier.weight(span.toFloat()).fillMaxHeight()) } }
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
        "gym" -> GymPage(env)
        "tracked" -> TrackedPage(env)
        "activities" -> ActivitiesPage(env)
        "bodycomp" -> BodyCompPage(env)
        "hr" -> HrPage(env)
        "sleep" -> SleepPage(env)
        else -> HEmpty("Unknown Health page: $pageId")
    }
}
