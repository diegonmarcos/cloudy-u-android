package com.diegonmarcos.watchtower

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.FleetResources
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.fleet.platform.fleetResources
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** One rendered block of the screen, built by [load] and painted by [WtItemView]. */
internal sealed interface WtItem {
    data class Caption(val text: String) : WtItem
    data class Header(val text: String) : WtItem
    data class StatRow(val label: String?, val line: String) : WtItem
    data class StatLine(val left: String, val right: String, val bad: Boolean = false) : WtItem
    data object Refresh : WtItem
}

@Composable
private fun WtItemView(item: WtItem, onRefresh: () -> Unit) {
    val p = LocalKitPalette.current
    val t = MaterialTheme.typography
    when (item) {
        is WtItem.Caption -> Text(item.text, color = p.textSecondary, style = t.bodySmall)
        is WtItem.Header -> Text(
            item.text, color = p.accent, style = t.titleMedium,
            modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
        )
        is WtItem.StatRow -> Column(
            Modifier.fillMaxWidth().padding(top = 6.dp).background(p.surfaceSelected)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            item.label?.let { Text(it, color = p.textPrimary, style = t.bodyMedium) }
            Text(item.line, color = p.textSecondary, style = t.bodySmall)
        }
        is WtItem.StatLine -> Column(
            Modifier.fillMaxWidth().padding(top = 4.dp)
                .background(if (item.bad) p.bad else p.hairline)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(item.left, color = p.textPrimary, style = t.bodyMedium)
            Text(item.right, color = p.textSecondary, style = t.bodySmall)
        }
        WtItem.Refresh -> Text(
            fleetString("refresh"), color = p.accent, style = t.labelLarge,
            modifier = Modifier.clickable(onClick = onRefresh).padding(10.dp, 18.dp, 10.dp, 10.dp),
        )
    }
}

/**
 * WatchTower — analytics over the cloud's delivery pipeline.
 *
 * Watchdog watches what is running. Morpheus decides what runs. WatchTower
 * counts what ran: per repo and per workflow, over a window, how many runs
 * there were, what share of the finished ones went green, and how long ago the
 * last green was.
 *
 * ONE SCREEN, REAL NUMBERS. There is no placeholder here and no mock row. If
 * GitHub answers, the figures are GitHub's; if it does not, the screen says
 * which way it failed. The three states are kept apart on purpose — an empty
 * window, a spent quota and an unreachable network are different facts, and
 * rendering all three as zero is the silent failure aa_cloud-superapp's
 * GitHubFeed was fixed for.
 *
 * THE SAME SUBJECT AS THE SUPERAPP'S ANALYTICS CARD. C3 to Observability
 * carries a card reading the same endpoint with the same anonymous client and
 * the same fifteen-minute TTL; it shows one aggregate line per repo. This is
 * that card's detail view, and the per-WORKFLOW breakdown below is the part the
 * card has no room for. The two cannot disagree about a number without one of
 * them simply being older.
 *
 * NO CREDENTIAL. Deliberate, and the reason this app can exist at all: the
 * anonymous GitHub Actions API is the one analytics-grade source reachable with
 * no token that actually answers. See build.json::_doc_why_not_pub_analytics
 * for why /pub/analytics/ is not it.
 */
@Composable
internal fun WatchtowerScreen() {
    val platform = LocalAppPlatform.current
    val res = fleetResources()
    val cfg = remember { parseConfig() }
    var items by remember { mutableStateOf<List<WtItem>>(emptyList()) }
    var pass by remember { mutableIntStateOf(0) }
    LaunchedEffect(pass) {
        items = listOf(WtItem.Caption(res.text("loading")))
        items = load(platform, res, cfg)
    }
    val p = LocalKitPalette.current
    val title = fleetString("app_name")
    // #2484 the fleet's first row (Url | Home AI Settings): Home is the icon grid of the pages, Settings draws its parents inline
    var configs by remember { mutableStateOf(false) }
    NavBarTopFirstRowScaffold(
        title = title,
        hierarchy = listOf(HierarchyEntry("overview", "Overview", 0, "overview", selected = true)),
        sections = listOf(NavSection("overview", "Overview", "monitor_heart")),
        onNavigate = {},
        onAccount = rememberAccountLauncher(),
        onConfigs = { configs = true },
        modifier = Modifier.background(p.surface).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)),
    ) {
    Column(
        Modifier.fillMaxSize().background(p.surface).fleetPage("overview")
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 28.dp),
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(title, color = p.textPrimary, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            // #1352 Configs ▸ General / ▸ About (libs:ui-nav-bars)
            ConfigsMenu(tint = p.accent)
        }
        Text(fleetString("screen_subtitle").fleetFormat(cfg.windowRuns),
            color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        items.forEach { WtItemView(it, onRefresh = { pass++ }) }
    }
    }
    // Settings > Apps Configs: this app has no page of its own, so it is the shared Configs, drawn inline under Settings
    if (configs) FleetConfigsScreen(FleetConfigsPage.General, dark = true, onDismiss = { configs = false }, onAppConfigs = { configs = false })
}

// ── the declaration, as data ───────────────────────────────────────
// Everything below comes out of build.json via AppConfig (build.json::app_config). Nothing about
// which repos are counted, how wide the window is, or how long an answer is
// cached is a constant in this file — the same rule ac_c3-morpheus follows
// for its surfaces. Adding a repo is an edit to build.json.

internal data class RepoRef(val owner: String, val repo: String, val label: String)

internal data class Config(
    val repos: List<RepoRef>,
    val windowRuns: Int,
    val cacheMinutes: Int,
)

/** One finished-or-running workflow run, reduced to what gets counted. */
internal data class Run(
    val workflow: String,
    val conclusion: String,
    val status: String,
    val tsMillis: Long,
    /** #2307 a red push run on a commit main has since moved past: not a failure. */
    val superseded: Boolean = false,
)

/** Why a fetch looks the way it does. OK means GitHub answered, so an
 *  empty list genuinely means "nothing ran in this window". */
internal enum class Status { OK, RATE_LIMITED, UNREACHABLE }

/** Runs plus the reason they are what they are. [stale] is true when these
 *  came from cache because the live call failed, so cached counts are never
 *  passed off as current. */
internal data class Fetched(
    val runs: List<Run>,
    val status: Status,
    val stale: Boolean,
)

/**
 * The counts, for any set of runs.
 *
 * [finished] — NOT [total] — is the denominator, and that distinction is
 * the whole correctness of this screen. A run that is still in progress
 * carries an empty `conclusion`; counting it as "not green" would make the
 * success rate sag every time the fleet is mid-build, which is exactly when
 * somebody opens this app. Queued and running are neither green nor failed:
 * they are not yet anything.
 */
internal data class Stats(
    val total: Int,
    val finished: Int,
    val green: Int,
    val failed: Int,
    val lastGreenMs: Long,
    val superseded: Int = 0,
) {
    /** Integer percent of FINISHED runs that concluded success. Zero
     *  finished runs is reported by the caller as "no data", never as 0%
     *  — a rate with an empty denominator is not a rate. */
    val greenPct: Int get() = if (finished == 0) 0 else (green * 100) / finished
}

internal fun parseConfig(json: String = AppConfig.ANALYTICS_JSON): Config {
    val o = Json.parseToJsonElement(json).jsonObject
    val repos = (o["repos"] as? JsonArray).orEmpty().map { e ->
        val r = e.jsonObject
        val repo = requireNotNull(r.str("repo")) { "analytics.repos[].repo" }
        RepoRef(
            owner = requireNotNull(r.str("owner")) { "analytics.repos[].owner" },
            repo  = repo,
            label = r.str("label") ?: repo,
        )
    }
    return Config(
        repos        = repos,
        windowRuns   = (o["window_runs"] as? JsonPrimitive)?.intOrNull ?: 30,
        cacheMinutes = (o["cache_minutes"] as? JsonPrimitive)?.intOrNull ?: 15,
    )
}

/** The string at [key]; null when it is absent or JSON null (GitHub's `conclusion` of a run still in progress). */
private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** The res/values string [name], its placeholders filled. */
internal fun FleetResources.text(name: String, vararg args: Any?): String {
    val s = requireNotNull(string(name)) { "res: no string $name" }
    return if (args.isEmpty()) s else s.fleetFormat(*args)
}

// ── render ─────────────────────────────────────────────────────────

private suspend fun load(platform: AppPlatform, res: FleetResources, cfg: Config): List<WtItem> = coroutineScope {
    val now = FleetClock.nowMs()
    // Stagger the fan-out. Five repos hitting the anonymous API at once
    // spends five of the hour's sixty requests in one burst; the same
    // trickle aa_cloud-superapp's feeds use.
    val results = cfg.repos.mapIndexed { i, ref ->
        async {
            delay(i * STAGGER_MS)
            ref to fetchRuns(platform, cfg, ref)
        }
    }.awaitAll()
    render(res, results, now)
}

internal fun render(res: FleetResources, results: List<Pair<RepoRef, Fetched>>, now: Long): List<WtItem> {
    val out = mutableListOf<WtItem>()
    val everything = results.flatMap { it.second.runs }
    if (everything.isEmpty()) {
        // Report the WORST thing that happened, not the first. A single
        // reachable repo with nothing in its window must not present as
        // a healthy empty fleet when the other four were rate limited.
        val worst = results.map { it.second.status }
            .firstOrNull { it != Status.OK } ?: Status.OK
        out += WtItem.Caption(errorText(res, worst))
        out += WtItem.Refresh
        return out
    }
    if (results.any { it.second.stale }) {
        out += WtItem.Caption(res.text("stale_notice"))
    }

    out += WtItem.Header(res.text("fleet_header"))
    out += statRow(res, null, stats(everything), now)

    for ((ref, fetched) in results) {
        val label = "${ref.label}  ·  ${ref.owner}/${ref.repo}"
        if (fetched.runs.isEmpty()) {
            out += WtItem.StatLine(label, errorText(res, fetched.status))
            continue
        }
        out += statRow(res, label, stats(fetched.runs), now)
    }

    out += workflowItems(res, everything)
    out += WtItem.Refresh
    return out
}

/**
 * Per-workflow breakdown, WORST FIRST — the reason to open this app rather
 * than glance at the card.
 *
 * Ordered by green ratio ascending, then by run count descending, so the
 * workflow that is failing most often and runs most often is the first
 * thing read. Workflows with nothing finished yet sort last rather than
 * first: a workflow with no verdict is not the worst workflow, it is an
 * unknown one, and putting it at the top would bury the real answer.
 */
internal fun workflowItems(res: FleetResources, runs: List<Run>): List<WtItem> {
    val byWorkflow = runs
        .filter { it.workflow.isNotBlank() }
        .groupBy { it.workflow }
        .mapValues { (_, rs) -> stats(rs) }
    if (byWorkflow.isEmpty()) return emptyList()

    return listOf<WtItem>(WtItem.Header(res.text("workflows_header"))) + byWorkflow.entries
        .sortedWith(
            compareBy<Map.Entry<String, Stats>> { it.value.finished == 0 }
                .thenBy { it.value.greenPct }
                .thenByDescending { it.value.total },
        )
        .map { (name, s) ->
            val right = if (s.finished == 0) {
                res.text("stat_no_green")
            } else {
                res.text("workflow_row", s.green, s.finished)
            }
            WtItem.StatLine(name, right, bad = s.finished > 0 && s.green < s.finished)
        }
}

internal fun stats(runs: List<Run>): Stats {
    val finished = runs.filter { it.conclusion.isNotBlank() && !it.superseded }
    val green = finished.filter { it.conclusion == "success" }
    return Stats(
        total       = runs.size,
        superseded  = runs.count { it.superseded },
        finished    = finished.size,
        green       = green.size,
        // cancelled is NOT a failure. A cancel-in-progress concurrency
        // group cancels the older run on every rapid push, so counting
        // those would report a busy afternoon as an outage.
        failed      = finished.count { it.conclusion == "failure" || it.conclusion == "timed_out" },
        lastGreenMs = green.maxOfOrNull { it.tsMillis } ?: 0L,
    )
}

private fun statRow(res: FleetResources, label: String?, s: Stats, now: Long): WtItem {
    val green = if (s.finished == 0) {
        res.text("stat_no_green")
    } else {
        res.text("stat_success_rate", s.greenPct)
    }
    val last = if (s.lastGreenMs > 0L) {
        res.text("stat_last_green", ago(now - s.lastGreenMs))
    } else {
        res.text("stat_no_green")
    }
    return WtItem.StatRow(
        label,
        res.text("stat_runs", s.total) + "  ·  " + green +
            "  ·  " + res.text("stat_failures", s.failed) + "  ·  " + last +
            (if (s.superseded > 0) "  ·  " + res.text("stat_superseded", s.superseded) else ""),
    )
}

private fun errorText(res: FleetResources, s: Status): String = when (s) {
    Status.RATE_LIMITED -> res.text("err_rate_limited")
    Status.UNREACHABLE  -> res.text("err_unreachable")
    Status.OK           -> res.text("err_empty")
}

// ── the client ─────────────────────────────────────────────────────

/**
 * One request per repo. `per_page` costs the same as `per_page=1` against
 * the anonymous 60-per-hour budget, so the window is as wide as build.json
 * asks for without costing anything extra.
 *
 * On a failed live call the cached body is still served — a
 * quarter-hour-old count beats a blank screen — but the failure travels
 * with it as [Fetched.stale] so the screen can say so.
 */
private suspend fun fetchRuns(platform: AppPlatform, cfg: Config, ref: RepoRef): Fetched {
    val sp = platform.kv(PREFS)
    val key = "${ref.owner}/${ref.repo}/runs"
    val now = FleetClock.nowMs()
    val ttl = cfg.cacheMinutes * 60_000L

    if (now - sp.getLong("$key.ts", 0L) < ttl) {
        sp.getString("$key.body")?.let {
            return Fetched(parseRuns(it), Status.OK, stale = false)
        }
    }
    val url = "https://api.github.com/repos/${ref.owner}/${ref.repo}" +
        "/actions/runs?per_page=${cfg.windowRuns}"
    val fresh = get(platform, url)
    if (fresh.first == null) {
        val cached = sp.getString("$key.body")
            ?: return Fetched(emptyList(), fresh.second, stale = false)
        return Fetched(parseRuns(cached), fresh.second, stale = true)
    }
    sp.putLong("$key.ts", now)
    sp.putString("$key.body", fresh.first!!)
    return Fetched(parseRuns(fresh.first!!), Status.OK, stale = false)
}

internal fun parseRuns(body: String): List<Run> = runCatching {
    val arr = Json.parseToJsonElement(body).jsonObject["workflow_runs"]?.jsonArray ?: return emptyList()
    val all = arr.map { it.jsonObject }
    // #2307 the head of main is the commit of the newest push run (run ids only grow).
    val head = all.filter { it.str("event") == "push" && (it.str("head_branch") ?: "") in setOf("", "main") }
        .maxByOrNull { (it["id"] as? JsonPrimitive)?.longOrNull ?: 0L }?.str("head_sha").orEmpty()
    all.map { o ->
        Run(
            superseded = head.isNotBlank() && o.str("event") == "push" && o.str("head_sha") != head &&
                o.str("conclusion") in setOf("failure", "timed_out", "startup_failure"),
            workflow   = o.str("name") ?: "",
            conclusion = o.str("conclusion") ?: "",
            status     = o.str("status") ?: "",
            tsMillis   = parseIso8601(o.str("created_at") ?: ""),
        )
    }
}.getOrDefault(emptyList())

private suspend fun get(platform: AppPlatform, url: String): Pair<String?, Status> = runCatching {
    val r = platform.http.send(
        FleetRequest(url, accept = "application/vnd.github+json", anonymous = true, timeoutMs = 5_000),
    )
    when {
        r.ok -> r.body to Status.OK
        // An exhausted quota is a 403 (legacy) or 429 (current)
        // carrying x-ratelimit-remaining: 0. The same codes WITHOUT
        // that header are a real permission refusal, which is a
        // different problem and must not be mislabelled.
        (r.code == 403 || r.code == 429) && r.headers["x-ratelimit-remaining"] == "0" ->
            null to Status.RATE_LIMITED
        else -> null to Status.UNREACHABLE
    }
}.getOrElse { null to Status.UNREACHABLE }

@OptIn(ExperimentalTime::class)
private fun parseIso8601(s: String): Long =
    runCatching { Instant.parse(s).toEpochMilliseconds() }.getOrDefault(0L)

private fun ago(ms: Long): String = when {
    ms < 60_000 -> "just now"
    ms < 3_600_000 -> "${ms / 60_000}m ago"
    ms < 86_400_000 -> "${ms / 3_600_000}h ago"
    else -> "${ms / 86_400_000}d ago"
}

/** The cache store: on the phone the same SharedPreferences file as ever. */
internal const val PREFS = "watchtower_cache"
private const val STAGGER_MS = 120L
