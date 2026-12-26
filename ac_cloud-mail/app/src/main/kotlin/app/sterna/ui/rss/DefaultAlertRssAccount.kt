package app.sterna.ui.rss

import app.sterna.core.data.rss.AlertRssAccount
import app.sterna.core.data.rss.AlertRssChannel
import com.diegonmarcos.superapp.fleetendpoints.FleetHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The default Alert (RSS) Account (#1624): the c3-notify RSS system. It ships with the app — present
 * out of the box, not removable — but, unlike mail accounts, its channels are NOT baked into the APK
 * (the runtime-data guard forbids new baked JSON / BuildConfig data: an APK is an engine). Instead the
 * channel list is SYNCED from the fleet at runtime, the same shape as Cloud-chat's fleet-provided
 * account: the account is declared in code (its endpoints), its channels come from the server.
 *
 * The source is the rss-gateway's anonymous channel registry ([AlertRssRegistry.channelsUrl]); each channel is read
 * through its anonymous per-channel Atom route, reachable from any device without
 * the mesh. When the registry cannot be reached, the account degrades to the single "all" fan-out feed
 * ([AlertRssRegistry.allFeed], every channel merged) so the Alerts view is never empty — never a silent stub.
 */
object DefaultAlertRssAccount {

    const val ID = "c3-notify"
    const val NAME = "Fleet Alerts (c3)"

    @Volatile private var cached: List<AlertRssChannel>? = null

    /** The default account with its channels as last synced (empty until [syncChannels] has run). */
    fun account(): AlertRssAccount =
        AlertRssAccount(id = ID, name = NAME, channels = cached ?: emptyList(), builtIn = true)

    /** The feed addresses the default account contributes, as last synced; the "all" feed before a
     *  first successful sync so the Alerts view has the fleet's alerts out of the box. */
    fun feedUrls(): List<String> =
        (cached?.map { it.url }).orEmpty().ifEmpty { listOf(AlertRssRegistry.allFeed(platformRssBase())) }

    /**
     * Fetch the channel registry and build one feed per channel, off the main thread. Falls back to
     * the "all" fan-out feed when the registry is unreachable or lists nothing. The result is cached
     * so [account] and [feedUrls] can answer synchronously afterwards.
     */
    suspend fun syncChannels(): List<AlertRssChannel> = withContext(Dispatchers.IO) {
        val channels = AlertRssRegistry.channels(
            platformRssBase(),
            runCatching { fetch(AlertRssRegistry.channelsUrl(platformRssBase())) }.getOrNull(),
        )
        cached = channels
        channels
    }

    /** Read the registry through the fleet transport (#1093): [FleetHttp] carries the same routing and
     *  bearer interceptors the mail client wears, and a host that is not a registered fleet endpoint —
     *  as this public anonymous RSS edge is — passes through untouched as a plain request. */
    private fun fetch(url: String): String {
        val (code, body) = FleetHttp.call(
            FleetHttp.shared, "GET", url, mapOf("Accept" to "application/json"), null,
        )
        if (code !in 200..299) throw RuntimeException("HTTP $code")
        return body
    }
}
