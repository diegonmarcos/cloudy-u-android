package com.diegonmarcos.cloudme.health

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.diegonmarcos.cloudme.ProfileRecord
import com.diegonmarcos.cloudme.ProfileRecordBlock
import com.diegonmarcos.cloudme.ProfileStore
import com.diegonmarcos.cloudme.exportRecord
import com.diegonmarcos.cloudme.loadSchema
import com.diegonmarcos.cloudme.rememberRecordImport
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONObject

/*
 * #2408 the Health page's own UI (mock 4___ASSETS___/2408/health-mock.html): the full-bleed rings hero, the bento tiles that ARE the
 * subpages (a tap opens one in place) and the health-ID card. Every figure comes from Health Connect ([HealthSummary]), the plan files
 * or the user's own store; a figure with no source value is "—" with the reason. Nothing here draws sample data.
 */

/** What the hero and the closed Trackers tiles show; a missing value is null or empty and [why] says why, by key. */
data class HealthSummary(
    val days: Map<String, MetricDay> = emptyMap(),
    val why: Map<String, String> = emptyMap(),
    val syncedAt: Instant? = null,
    val restingHr: List<Reading> = emptyList(),
    val hrv: List<Reading> = emptyList(),
    val night: SleepNight? = null,
    val sessions: List<Workout> = emptyList(),
    val weight: Double? = null,
    val bodyFat: Double? = null,
)

/** Where the page reads its summary: Health Connect. A test hands in its own. */
internal val LocalHealthSummary = staticCompositionLocalOf<suspend (Context) -> HealthSummary> { ::readHealthSummary }

internal suspend fun readHealthSummary(ctx: Context): HealthSummary {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val why = mutableMapOf<String, String>()
    suspend fun <T> read(key: String, needed: Set<String>, f: suspend (HealthConnectClient) -> T): T? = when (val s = HealthHc.guarded(ctx, needed, f)) {
        is HcState.Ready -> s.data
        is HcState.Unavailable -> { why[key] = s.why; null }
        is HcState.NeedPermission -> { why[key] = "not allowed in Health Connect"; null }
        HcState.Loading -> null
    }
    val metrics = runCatching { Tracked.load(ctx) }.getOrDefault(emptyList())
    val days = mutableMapOf<String, MetricDay>()
    for (m in metrics) read(m.id, TrackedHc.readPerms(listOf(m.id))) { trackedDays(it, listOf(m), zone).getValue(m.id) }?.let {
        days[m.id] = it
        if (it.today == null) why[m.id] = "nothing in Health Connect today"
    }
    if (metrics.isNotEmpty() && days.size == metrics.size) cacheTracked(ctx, days)
    val synced = read("sync", setOf(HealthHc.perm(StepsRecord::class))) { c ->
        val range = TimeRangeFilter.between(Instant.now().minus(Duration.ofDays(7)), Instant.now())
        c.readRecords(ReadRecordsRequest(StepsRecord::class, range, ascendingOrder = false, pageSize = 1)).records.firstOrNull()?.metadata?.lastModifiedTime
    }
    val resting = read("hr", setOf(HealthHc.perm(RestingHeartRateRecord::class))) { HealthHc.restingHr(it, 30) }.orEmpty()
    val hrv = read("hrv", setOf(HealthHc.perm(HeartRateVariabilityRmssdRecord::class))) { HealthHc.hrv(it, 30) }.orEmpty()
    val night = read("night", HealthHc.SLEEP) { c -> HealthHc.sleep(c, 2, zone).lastOrNull { it.day == today } }
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone).toInstant()
    val sessions = read("activities", HealthHc.ACTIVITY) { c -> HealthHc.workouts(c, 7).filter { !it.start.isBefore(monday) } }.orEmpty()
    val weight = read("weight", setOf(HealthHc.perm(WeightRecord::class))) { HealthHc.weight(it, 366).lastOrNull()?.value }
    val fat = read("bodyfat", setOf(HealthHc.perm(BodyFatRecord::class))) { HealthHc.bodyFat(it, 366).lastOrNull()?.value }
    return HealthSummary(days, why, synced, resting, hrv, night, sessions, weight, fat)
}

private const val NONE = "—"
private val PageInk = Color(0xFFF1F3F8)
internal val PageBg = Color(0xFF07080D)
private val heroDay = DateTimeFormatter.ofPattern("EEEE · d MMM", Locale.US)
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/** 5835 -> "5 835". */
internal fun grouped(v: Double): String = "%,d".format(Locale.US, v.toLong()).replace(',', ' ')

/** The reason a figure is missing: the source's own, or [fallback] once it answered; while reading, that. */
private fun HealthSummary?.reason(key: String, fallback: String = "no data in Health Connect") = if (this == null) "reading Health Connect" else why[key] ?: fallback

@Composable
private fun Tx(text: String, size: Int, modifier: Modifier = Modifier, color: Color = PageInk, weight: FontWeight = FontWeight.Normal, spacing: Float = 0f, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(text, modifier = modifier, color = color, fontSize = size.sp, lineHeight = (size * 1.2f).sp, fontWeight = weight, letterSpacing = spacing.sp, maxLines = lines, textAlign = align)

/** The full-bleed hero: steps, calories and active minutes as rings, the step count, and calories / active / distance cards. */
@Composable
internal fun HealthHero(s: HealthSummary?, metrics: List<TrackedMetric>) {
    val byId = metrics.associateBy { it.id }
    fun value(id: String) = s?.days?.get(id)?.today
    fun goal(id: String) = byId[id]?.goal ?: 0.0
    fun fraction(id: String) = Tracked.progress(value(id), goal(id)) ?: 0f
    val steps = value("steps")
    Box(
        Modifier.fillMaxWidth().height(430.dp).testTag("me:health:hero").drawBehind {
            fun glow(c: Long, x: Float, y: Float, r: Float) = drawRect(Brush.radialGradient(listOf(Color(c), Color.Transparent), Offset(size.width * x, size.height * y), size.width * r))
            glow(0xFF0F5F58, 0.5f, 0.38f, 0.65f); glow(0xFF5B2A86, 0.85f, 0.10f, 0.45f); glow(0xFF7A3B10, 0.10f, 0.90f, 0.50f)
        },
    ) {
        Tx(LocalDate.now().format(heroDay).uppercase(), 11, Modifier.padding(start = 18.dp, top = 14.dp), Color(0xFF9AA6BD), spacing = 2f)
        Tx(
            s?.syncedAt?.let { "● synced " + it.atZone(ZoneId.systemDefault()).let { z -> if (z.toLocalDate() == LocalDate.now()) z.format(clock) else z.format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.US)) } }
                ?: "○ " + s.reason("sync", "no steps synced this week"),
            10, Modifier.align(Alignment.TopEnd).padding(start = 180.dp, top = 14.dp, end = 18.dp).testTag("me:health:hero:sync"), Color(0xFF63E6BE), lines = 2, align = TextAlign.End,
        )
        HeroRings(
            listOf(fraction("steps") to Color(0xFF38D9A9), fraction("calories") to Color(0xFFFF922B), fraction("active") to Color(0xFFA9E34B)),
            Modifier.align(Alignment.TopCenter).offset(y = 40.dp),
        )
        Column(Modifier.fillMaxWidth().padding(top = if ((steps ?: 0.0) >= 10_000) 131.dp else 121.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Tx(steps?.let(::grouped) ?: NONE, if ((steps ?: 0.0) >= 10_000) 52 else 68, Modifier.testTag("me:health:hero:steps"), weight = FontWeight.ExtraBold, lines = 1)
            Tx("STEPS OF ${grouped(goal("steps"))}", 10, color = Color(0xFFA9B3C7), spacing = 1.6f, lines = 1)
            val g = goal("steps")
            Tx(
                when {
                    steps == null -> s.reason("steps")
                    steps >= g -> "${(steps / g * 100).roundToInt()}% · goal reached"
                    else -> "${(steps / g * 100).roundToInt()}% · ${grouped(g - steps)} to go"
                },
                if (steps == null) 9 else 12, Modifier.padding(start = 110.dp, end = 110.dp, top = 4.dp).testTag("me:health:hero:goal"), Color(0xFF38D9A9), lines = 3, align = TextAlign.Center,
            )
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = 16.dp).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Triple("calories", "Calories", 0xFFFF922B), Triple("active", "Active", 0xFFA9E34B), Triple("distance", "Distance", 0xFF4DABF7)).forEach { (id, label, color) ->
                val shape = RoundedCornerShape(18.dp)
                Column(Modifier.weight(1f).fillMaxHeight().clip(shape).background(Color(0x0DFFFFFF)).border(1.dp, Color(0x14FFFFFF), shape).padding(10.dp).testTag("me:health:hero:$id")) {
                    Tx(label.uppercase(), 9, color = Color(0xFFAAB4C8), spacing = 1.1f)
                    val m = byId[id]
                    val v = value(id)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Tx(if (m == null || v == null) NONE else Tracked.format(m, v), 22, weight = FontWeight.Bold, lines = 1)
                        Tx(" " + when (id) { "calories" -> "/${grouped(goal(id))}"; "active" -> "/${goal(id).toInt()}m"; else -> "km" }, 11, Modifier.padding(bottom = 3.dp), Color(0xFF8B93A5), lines = 1)
                    }
                    if (v == null) Tx(s.reason(id), 9, color = Color(0xFF8B93A5), lines = 3)
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x14FFFFFF))) {
                        Box(Modifier.fillMaxWidth(fraction(id)).fillMaxHeight().background(Color(color)))
                    }
                }
            }
        }
    }
}

/** A chapter header inside the page: "01 Trackers ... tap a tile". */
@Composable
internal fun Chapter(number: Int, title: String, note: String) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 26.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Tx("%02d".format(number), 44, color = Color(0xFF1F2533), weight = FontWeight.ExtraBold)
        Tx(title, 26, Modifier.padding(start = 10.dp), weight = FontWeight.ExtraBold, spacing = -0.5f)
        Tx(note, 11, Modifier.weight(1f).padding(start = 8.dp, bottom = 4.dp), Color(0xFF7D879B), align = TextAlign.End)
    }
}

/** The mock's bento: per chapter, rows of (section id to columns out of 6). A section not listed still gets a full-width tile. */
internal val HEALTH_ROWS: Map<String, List<List<Pair<String, Int>>>> = mapOf(
    "Trackers" to listOf(listOf("tracked" to 6), listOf("hr" to 3, "sleep" to 3), listOf("activities" to 4, "bodycomp" to 2)),
    "Plan" to listOf(
        listOf("home" to 6), listOf("bio" to 3, "circadian" to 3), listOf("biomarkers" to 4, "timeline" to 2), listOf("objectives" to 2, "matrix" to 4),
        listOf("culinary" to 3, "clash" to 3), listOf("thermal" to 2, "hemo" to 2, "shop" to 2), listOf("dossier" to 3, "workout" to 3),
    ),
    "Performance" to listOf(listOf("gym" to 6), listOf("health-profile" to 6)),
)

/** Gradient and ornament icon of each tile, from the mock. */
private val TILE_LOOK: Map<String, Triple<Long, Long, String>> = mapOf(
    "tracked" to Triple(0xFF0B7A6C, 0xFF0D3B4A, ""), "hr" to Triple(0xFF8A1C3A, 0xFF2A0A16, ""), "sleep" to Triple(0xFF283D9E, 0xFF0B1033, "☾"),
    "activities" to Triple(0xFFA8551A, 0xFF3A1C0C, ""), "bodycomp" to Triple(0xFF3B3F8F, 0xFF14163A, "⧗"),
    "home" to Triple(0xFF1864AB, 0xFF0B2747, "🧭"), "bio" to Triple(0xFF2B8A3E, 0xFF0C2A14, "📏"), "circadian" to Triple(0xFF862E9C, 0xFF24082B, "🌗"),
    "biomarkers" to Triple(0xFFC92A2A, 0xFF3A0B0B, "🧪"), "timeline" to Triple(0xFF495057, 0xFF16181C, "⎯"), "objectives" to Triple(0xFFE8590C, 0xFF3A1604, "🎯"),
    "matrix" to Triple(0xFF0C8599, 0xFF06272D, "▦"), "culinary" to Triple(0xFFD6336C, 0xFF3D0A1D, "🍲"), "clash" to Triple(0xFFF08C00, 0xFF3D2400, "⚡"),
    "thermal" to Triple(0xFFFA5252, 0xFF3D0B0B, "♨"), "hemo" to Triple(0xFF4C6EF5, 0xFF101A45, "♡"), "shop" to Triple(0xFF37B24D, 0xFF0C2E14, "🛒"),
    "dossier" to Triple(0xFF868E96, 0xFF1C1F23, "▣"), "workout" to Triple(0xFF1C7ED6, 0xFF07233F, "🏋"),
    "gym" to Triple(0xFFB45309, 0xFF3A1C04, "🏋"),
)

/** A tile's headline: the big figure, its unit and one line under it. */
internal data class Face(val big: String, val unit: String = "", val sub: String = "")

/** The Trackers tiles' headlines, from Health Connect (and the measurements saved on Anthropometrics). */
internal fun trackerFace(id: String, s: HealthSummary?, user: HealthUserData): Face = when (id) {
    "tracked" -> {
        val best = s?.days?.get("steps")?.week.orEmpty().filter { it.value != null }.maxByOrNull { it.value!! }
        Face(s?.days?.get("steps")?.today?.let(::grouped) ?: NONE, "steps today",
            best?.let { "Best day this week was ${it.start.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)}, ${grouped(it.value!!)}" } ?: s.reason("steps"))
    }
    "hr" -> {
        val rest = s?.restingHr?.lastOrNull()?.value
        val hrv = s?.hrv?.lastOrNull()?.value
        val before = s?.hrv?.dropLast(1)?.lastOrNull()?.value
        val line = if (hrv == null) "HRV $NONE ${s.reason("hrv")}" else "HRV %.0f ms".format(Locale.US, hrv) +
            (before?.let { " · ${if (hrv >= it) "▲" else "▼"} %.0f".format(Locale.US, kotlin.math.abs(hrv - it)) } ?: "")
        Face(rest?.let { "%.0f".format(Locale.US, it) } ?: NONE, "bpm", if (rest == null) "resting HR: ${s.reason("hr")}" else line)
    }
    "sleep" -> s?.night?.let { Face("%.1f".format(Locale.US, it.totalMin / 60), "h", "last night") } ?: Face(NONE, "h", s.reason("night", "no session last night"))
    "activities" -> {
        val n = s?.sessions.orEmpty()
        if (n.isEmpty()) Face(NONE, "this week", s.reason("activities", "no session this week"))
        else Face("${n.size}", "this week", n.map { workoutKind(it.type).first.lowercase() }.distinct().joinToString(" · "))
    }
    "bodycomp" -> {
        val saved = user.latestMeasure()
        val kg = s?.weight ?: saved?.massKg
        val fat = s?.bodyFat ?: saved?.bfPct
        Face(kg?.let { "%.1f".format(Locale.US, it) } ?: NONE, if (kg == null) "" else "kg", if (kg == null) s.reason("weight", "no weight recorded") else fat?.let { "fat %.1f %%".format(Locale.US, it) } ?: "no body fat recorded")
    }
    else -> Face(NONE, sub = "no figure for this section")
}

/** The Performance tile's headline: how many muscles have a working set logged today. */
internal fun gymFace(u: HealthUserData): Face = GymMath.day(u.gymLogs, LocalDate.now().toString()).size.let { Face("$it", "muscles", if (it == 0) "no set logged today" else "logged today") }

/** The Plan tiles' headlines, from the plan files and the user's own store. [pages] is how many sections the chapter holds. */
internal fun planFace(id: String, c: HealthContent, u: HealthUserData, pages: Int): Face {
    val plan = c.plan
    val now = LocalTime.now().let { it.hour * 60 + it.minute }
    val day = LocalDate.now()
    return when (id) {
        "home" -> Face("$pages plans", sub = "${c.home.clusters.size} clusters · ${plan.timeline.count { "$day:${it.id}" in u.done }} of ${plan.timeline.size} done today")
        "bio" -> u.latestMeasure()?.let { m ->
            Face(m.massKg?.let { "${HealthFormulas.num(it)} kg" } ?: NONE, sub = listOfNotNull(m.heightCm?.let { "${HealthFormulas.num(it)} cm" }, m.bfPct?.let { "${HealthFormulas.num(it)} % fat" }).joinToString(" · "))
        } ?: Face(NONE, sub = "no measurement saved")
        "circadian" -> HealthFormulas.nextEvent(plan, now)?.let { Face(it.time, sub = "next · ${it.window}") } ?: Face(NONE, sub = "the plan has no window")
        "biomarkers" -> {
            val last = plan.biomarkers.mapNotNull { b -> u.labsFor(b.id).lastOrNull()?.let { b to it.value } }
            val out = last.count { (b, v) -> HealthFormulas.biomarkerStatus(b, v) != HealthFormulas.Status.InRange }
            Face("${plan.biomarkers.size}", sub = if (last.isEmpty()) "labs · no result entered" else "labs · $out out of range")
        }
        "timeline" -> Face("${plan.timeline.count { "$day:${it.id}" in u.done }}/${plan.timeline.size}", sub = "done today")
        "objectives" -> Face("${plan.objectives.size}", sub = "goals")
        "matrix" -> Face("${plan.timeline.size}", sub = "windows mapped")
        "culinary" -> Face("${plan.culinary.size}", sub = "methods")
        "clash" -> Face("${plan.timeline.count { HealthFormulas.clashForWindow(plan.clash, it)?.level in setOf("antagonism", "suboptimal") }}", sub = "timing conflicts")
        "thermal" -> Face("sauna", sub = "sodium · fluid")
        "hemo" -> HealthFormulas.mealGaps(c.formulas, plan).let { g -> if (g.isEmpty()) Face(NONE, sub = "no meal before training") else Face("${g.count { it.ok }}/${g.size}", sub = "meal gaps clear") }
        "shop" -> Face("${HealthFormulas.shopping(plan).size + u.shopExtra.size}", sub = "items")
        "dossier" -> Face("PDF", sub = "full health report")
        "workout" -> {
            val monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val logged = u.workout.filter { it.done && runCatching { !LocalDate.parse(it.date).isBefore(monday) }.getOrDefault(false) }.map { it.date }.distinct().size
            Face("Wk ${day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}", sub = "$logged of ${c.workout.size} plan days logged")
        }
        else -> Face(NONE, sub = "no figure for this section")
    }
}

/**
 * One bento tile: the section [id] closed (a tap opens it) or, with [open], expanded in place: a close button, what the closed tile
 * showed plus [detail], and the section's full page ([content]).
 */
@Composable
internal fun Tile(
    id: String, label: String, face: Face, span: Int, open: Boolean, s: HealthSummary?, modifier: Modifier,
    onOpen: () -> Unit, onClose: () -> Unit, detail: @Composable () -> Unit = {}, content: @Composable () -> Unit = {},
) {
    val look = TILE_LOOK[id] ?: Triple(0xFF495057, 0xFF16181C, "")
    val shape = RoundedCornerShape(26.dp)
    val small = span == 2 && !open
    Column(
        modifier.testTag("me:health:section:$id").clip(shape).background(Brush.linearGradient(listOf(Color(look.first), Color(look.second))))
            .then(if (open) Modifier.border(2.dp, Color(0x6663E6BE), shape) else Modifier.clickable(onClick = onOpen)),
    ) {
        Box(Modifier.fillMaxWidth().then(if (open) Modifier else Modifier.weight(1f, fill = true)).heightIn(min = if (small) 128.dp else 150.dp)) {
            if (!open) Ornament(id, look.third, small)
            Column(Modifier.padding(14.dp)) {
                Tx(if (open) "${label.uppercase()} · OPEN" else label.uppercase(), if (small) 9 else 10, Modifier.padding(end = 30.dp), PageInk.copy(alpha = 0.8f), spacing = if (small) 0.8f else 1.6f)
                val size = when { open -> 40; small -> 24; span == 6 -> 40; else -> 32 }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
                    Tx(face.big, size, Modifier.testTag("me:health:figure:$id"), weight = FontWeight.ExtraBold, spacing = -0.8f, lines = 1)
                    if (face.unit.isNotBlank()) Tx(" " + face.unit, 12, Modifier.padding(bottom = 4.dp), PageInk.copy(alpha = 0.75f), lines = 2)
                }
                Tx(face.sub, 11, Modifier.padding(top = 4.dp).testTag("me:health:sub:$id"), PageInk.copy(alpha = 0.85f), lines = 3)
                if (id == "tracked") WeekBars(s?.days?.get("steps")?.week.orEmpty())
                if (open) detail()
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(12.dp).size(28.dp).clip(CircleShape).background(Color(0x22FFFFFF))
                    .then(if (open) Modifier.clickable(onClick = onClose).testTag("me:health:close:$id") else Modifier),
                contentAlignment = Alignment.Center,
            ) { Tx(if (open) "✕" else "↗", 13) }
        }
        if (open) Column(Modifier.fillMaxWidth().padding(6.dp).clip(RoundedCornerShape(22.dp)).background(PageBg).padding(10.dp).testTag("me:health:open:$id")) { content() }
    }
}

@Composable
private fun BoxScope.Ornament(id: String, icon: String, small: Boolean) {
    val bottom = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(60.dp)
    when (id) {
        "hr" -> HeartLine(bottom)
        "activities" -> TileWave(bottom)
        "sleep" -> NightSky(Modifier.matchParentSize())
    }
    if (icon.isNotBlank()) Tx(icon, if (small) 34 else 46, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 6.dp), PageInk.copy(alpha = 0.35f))
}

/** The last 7 days of steps as bars, today in white; a day with no data is a stub. */
@Composable
private fun WeekBars(week: List<Bucket>) {
    if (week.isEmpty()) return
    val max = week.mapNotNull { it.value }.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(90.dp).testTag("me:health:week"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        week.forEachIndexed { i, b ->
            Box(Modifier.weight(1f).fillMaxHeight(((b.value ?: 0.0) / max).toFloat().coerceIn(0.03f, 1f)).clip(RoundedCornerShape(8.dp)).background(if (i == week.lastIndex) Color.White else Color(0x40FFFFFF)))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        week.forEachIndexed { i, b ->
            Tx(if (i == week.lastIndex) "Today" else b.label.take(1), 9, Modifier.weight(1f), PageInk.copy(alpha = 0.75f), lines = 1, align = TextAlign.Center)
        }
    }
}

/** The open Tracked tile's line under the bars: water, sleep, distance and "+ log water". */
@Composable
internal fun TrackedLine(s: HealthSummary?, metrics: List<TrackedMetric>, logWater: () -> Unit) {
    fun part(id: String) = metrics.firstOrNull { it.id == id }?.let { m -> "${m.label} ${s?.days?.get(id)?.today?.let { v -> Tracked.format(m, v) } ?: NONE} ${m.unit}" }
    val parts = listOfNotNull(part("water"), part("sleep"), part("distance"))
    Tx(parts.joinToString(" · "), 11, Modifier.padding(top = 10.dp), PageInk.copy(alpha = 0.85f))
    Tx("+ log water", 12, Modifier.clickable(onClick = logWater).testTag("me:health:log-water").padding(vertical = 6.dp), weight = FontWeight.Bold)
}

/**
 * Chapter 03: the record as a health-ID card (name, blood type, allergies, medication, emergency contact), from the same schema and
 * store as the full record, which "Open record" shows in place.
 */
@Composable
internal fun HealthIdCard(schemaId: String, open: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val schema = remember(schemaId) { loadSchema(ctx, schemaId) }
    var values by remember { mutableStateOf(runCatching { ProfileStore.load(ctx, ProfileStore.HEALTH) }.getOrNull()) }
    var message by remember { mutableStateOf("") }
    var imports by remember { mutableIntStateOf(0) }
    val pick = rememberRecordImport(schema, ProfileStore.HEALTH) { data, line -> if (data != null) { values = data; imports++ }; message = line }
    // the open record below may have imported: read the store again whenever the card is opened or closed
    LaunchedEffect(open) { values = runCatching { ProfileStore.load(ctx, ProfileStore.HEALTH) }.getOrNull() }
    val doc = schema?.let { ProfileRecord.merge(it, values, LocalDate.now().toString()) }
    val fields = doc?.sections.orEmpty().flatMap { it.fields }.associateBy { it.id }
    fun value(vararg ids: String) = ids.mapNotNull { fields[it]?.value?.takeIf(String::isNotBlank) }.joinToString(", ").ifBlank { NONE }
    val red = Color(0xFFC92A2A)
    val dark = Color(0xFF0B0D14)
    Column(modifier.testTag("me:health:section:health-profile")) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(Color(0xFFF1F3F8), Color(0xFFC9D1E0)))).testTag("me:health:id")) {
            Tx("✚", 120, Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-24).dp), Color(0x18C92A2A), FontWeight.Black)
            Column(Modifier.padding(18.dp)) {
                Tx("HEALTH RECORD", 11, color = red, weight = FontWeight.Bold, spacing = 2f)
                Tx(value("identity_and_emergency_contacts.full_name"), 26, Modifier.padding(top = 6.dp).testTag("me:health:id:name"), dark, FontWeight.ExtraBold)
                val cells = listOf(
                    "Blood type" to value("blood_type.abo_rh"),
                    "Allergies" to value("allergies.drug", "allergies.food", "allergies.latex", "allergies.contrast", "allergies.environmental"),
                    "Medication" to value("current_medications_and_supplements.prescriptions", "current_medications_and_supplements.over_the_counter", "current_medications_and_supplements.supplements", "current_medications_and_supplements.anticoagulants"),
                    "Emergency contact" to value("identity_and_emergency_contacts.emergency_contact_1", "identity_and_emergency_contacts.emergency_contact_2"),
                )
                cells.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        row.forEach { (k, v) ->
                            Column(Modifier.weight(1f)) {
                                Tx(k.uppercase(), 10, color = Color(0xFF5B6478), spacing = 0.8f)
                                Tx(v, 12, Modifier.testTag("me:health:id:$k"), dark)
                            }
                        }
                    }
                }
                if (doc == null) Tx("The $schemaId schema asset was not found.", 11, Modifier.padding(top = 8.dp), red)
                else if (doc.filled == 0) Tx("$NONE means nothing is recorded: import your record to fill the card.", 11, Modifier.padding(top = 8.dp), Color(0xFF5B6478))
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardButton(if (open) "Close record" else "Open record", true, "me:health:id:open", onToggle)
                    CardButton("Import", false, "me:health:id:import") { pick() }
                    CardButton("Export PDF", false, "me:health:id:export") { doc?.let { message = exportRecord(ctx, it) } }
                }
                if (message.isNotBlank()) Tx(message, 11, Modifier.padding(top = 8.dp), dark)
            }
        }
        if (open) Column(Modifier.fillMaxWidth().testTag("me:health:open:health-profile")) {
            androidx.compose.runtime.key(imports) { ProfileRecordBlock(JSONObject().put("schema", schemaId).put("store", ProfileStore.HEALTH)) }
        }
    }
}

@Composable
private fun CardButton(label: String, solid: Boolean, tag: String, onClick: () -> Unit) {
    val dark = Color(0xFF0B0D14)
    val shape = RoundedCornerShape(16.dp)
    Tx(
        label, 12,
        Modifier.clip(shape).then(if (solid) Modifier.background(dark) else Modifier.border(1.5.dp, dark, shape)).clickable(onClick = onClick).testTag(tag).padding(horizontal = 14.dp, vertical = 8.dp),
        if (solid) Color.White else dark, FontWeight.SemiBold, lines = 1,
    )
}
