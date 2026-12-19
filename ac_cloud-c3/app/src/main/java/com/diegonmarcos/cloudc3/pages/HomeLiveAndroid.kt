package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.DaguRunsFeed
import com.diegonmarcos.cloudc3.cloud.DaguRunsFeedLoad
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.cloud.GitHubFeedLoad
import com.diegonmarcos.cloudc3.cloud.StatusLight
import com.diegonmarcos.cloudc3.cloud.StatusLightAndroid
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** #2207 stage B: the Android half of Home (HomeLive.kt is the pure model shared with the wasm page): the pages card and the loader of the Home sources. */
/** The rows, dense, one line each: light glyph, label, summary. A tap hands the row's target (a tab id or `page:c3/<id>`) to [onOpen]. */
@Composable
fun ColumnScope.HomePagesCard(rows: List<HomeLive.Row>, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    C3Card {
        Text("Pages", color = p.accent, style = MaterialTheme.typography.titleMedium)
        rows.forEach { r ->
            val colour = r.reading.light?.let { Color(StatusLightAndroid.colour(ctx, it)) } ?: p.textSecondary
            val glyph = r.reading.light?.let { StatusLight.glyph(it) } ?: "-"
            Text("$glyph ${r.label} - ${r.reading.text}", color = if (r.page == null) p.accent else colour, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(start = (r.depth * 10).dp, top = 3.dp, bottom = 3.dp).clickable { onOpen(r.target) }.testTag(HomeTags.row(r.section, r.page)))
        }
    }
}

/** Reads the Home sources the pages already read (GitHubFeed, DaguRunsFeed, OpsLive, the mail stack answer); each failure keeps its reason. FleetDown is read by the Home page itself. */
object HomeLiveLoader {
    suspend fun load(ctx: android.content.Context, release: TopologyModel.ReleaseSource?): HomeLive.Inputs {
        val src = ApiFleetLive(ctx)
        val runs: HomeLive.Live<List<GitHubFeed.Run>> = if (release == null) HomeLive.Live.Failed("ui.topology.release is not declared") else {
            val feed = GitHubFeedLoad.runs(ctx, release.owner, release.repo, perPage = 30)
            val r = feed.items.filter { it.name.contains(release.workflow, ignoreCase = true) }.take(8)
            if (feed.status != GitHubFeed.Status.OK && r.isEmpty()) HomeLive.Live.Failed(if (feed.status == GitHubFeed.Status.RATE_LIMITED) "GitHub rate limit reached" else "GitHub unreachable") else HomeLive.Live.Ok(r)
        }
        val dagu: HomeLive.Live<List<DaguRunsFeed.Run>> = runCatching {
            val prefs = com.diegonmarcos.superapp.ops.dagu.DaguPrefs(ctx)
            DaguRunsFeedLoad.recentRuns(prefs.serverUrl, prefs.bearerToken, 10)
        }.fold({ HomeLive.Live.Ok(it) }, { HomeLive.Live.Failed(it.message ?: it.javaClass.simpleName) })
        suspend fun <T> via(path: String, parse: (String) -> T?): HomeLive.Live<T> = when (val r = src.get(path)) {
            is FleetLive.Result.Body -> parse(r.text)?.let { HomeLive.Live.Ok(it) } ?: HomeLive.Live.Failed("unreadable answer from $path")
            is FleetLive.Result.Failed -> HomeLive.Live.Failed(r.why)
        }
        return HomeLive.Inputs(
            runs = runs, dagu = dagu,
            uptime = via(OpsLive.UPTIME_PATH) { OpsLive.parseUptime(it) }, reports = via(OpsLive.REPORTS_PATH) { OpsLive.parseReports(it) },
            mail = via(Declarations.mailStack.apiPath) { MailStack.parseAnswer(it) },
        )
    }
}
