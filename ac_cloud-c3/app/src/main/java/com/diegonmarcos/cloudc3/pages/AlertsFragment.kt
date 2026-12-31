package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.delay

/** This phone's read state: per channel the epoch second of the newest post it has seen, kept in the app's own SharedPreferences. */
class AlertsReadStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("c3_alerts_read", Context.MODE_PRIVATE)
    fun all(): Map<String, Long> = prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
    fun save(m: Map<String, Long>) { prefs.edit().apply { m.forEach { (k, v) -> putLong(k, v) } }.apply() }
}

/**
 * Obsv > Alerts > Channels Apps | Channels Websites | Channels Infra: one page per declared section ([ARG_SECTION]), a channel READER.
 * The channels (names, groups, topics) come from c3-infra-api (the declared `source`, mesh first then the public route with the bearer, via
 * [ApiFleetLive]; the last answer is kept on disk); the posts are read from ntfy by the phone itself ([AlertsFeedClient] over [AlertsFeed]:
 * batched, incremental, cached, backed off on 429) and shown cache first with an "as of" stamp.
 */
class AlertsFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val section = arguments?.getString(ARG_SECTION).orEmpty()
        val decl = remember { Alerts.decl(Declarations.uiSectionsJson) }
        val live = remember { ApiFleetLive(ctx) }
        val client = remember { AlertsFeedClient(ctx) }
        val store = remember { AlertsReadStore(ctx) }
        var reads by remember { mutableStateOf(store.all()) }
        var cache by remember { mutableStateOf(client.loadCache()) }
        var snap by remember {
            mutableStateOf(client.loadCatalogue()?.let { runCatching { Alerts.parseLive(it, Alerts.layout(Declarations.alertChannels)) }.getOrNull() }
                ?: Alerts.parseBaked(Declarations.alertChannels, ctx.getString(R.string.alerts_no_topics)))
        }
        var catalogueWhy by remember { mutableStateOf<String?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        var manual by remember { mutableStateOf(false) }
        LaunchedEffect(refresh) {
            val force = manual; manual = false
            cache = client.loadCache()
            when (val r = live.get(Alerts.sourcePath(decl))) {
                is FleetLive.Result.Body -> runCatching { Alerts.parseLive(r.text, Alerts.layout(Declarations.alertChannels)) }
                    .onSuccess { snap = it; client.saveCatalogue(r.text); catalogueWhy = null }
                    .onFailure { catalogueWhy = "channel list not readable: ${it.message}" }
                is FleetLive.Result.Failed -> catalogueWhy = r.why
            }
            val topics = snap.channels.mapNotNull { it.topic }
            if (topics.isNotEmpty()) cache = client.sync(cache, topics, C3Clock.nowMs() / 1000, force).cache
        }
        // a page that stays open keeps reading, at a pace the floor and the back-off bound
        LaunchedEffect(Unit) { while (true) { delay(120_000); refresh++ } }
        val error = listOfNotNull(
            catalogueWhy?.let { if (snap.live) "$it (showing the last channel list)" else it },
            cache.lastError?.let { if (cache.posts.isEmpty()) it else "$it (showing cached posts)" },
        ).joinToString("\n").ifEmpty { null }
        AlertsBody(section, snap, cache, reads, C3Clock.nowMs() / 1000, error,
            onOpenChannel = { c -> reads = AlertsReader.markRead(reads, c, cache, C3Clock.nowMs() / 1000).also { store.save(it) } },
            onMarkAllRead = { reads = AlertsReader.markAllRead(reads, snap.channels, cache, C3Clock.nowMs() / 1000).also { store.save(it) } },
            onRefresh = { manual = true; refresh++ })
    }

    companion object {
        const val ARG_SECTION = "section"
        fun newInstance(section: String) = AlertsFragment().apply { arguments = Bundle().apply { putString(ARG_SECTION, section) } }
    }
}
