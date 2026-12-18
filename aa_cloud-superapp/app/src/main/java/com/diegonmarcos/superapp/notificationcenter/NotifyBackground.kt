package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.BuildConfig
import org.json.JSONArray

/**
 * #2088 (owner order 2026-12-11) Notify > Cards > Background: exactly ONE card per declared background app, in the declared
 * order (build.json::ui.notify_background, served as the dataset notify-background): Cloud Mail, Cloud C3 Webserver,
 * Cloud Tasks (the alarm and the tasks, one card), Cloud Store, SuperApp Media.
 *
 * Every card reads its app's EXISTING published status, never a new one:
 *  - `shade`: the app's own posted notifications as the notification centre holds them ([BackgroundSection.liveCards]: the
 *    listener for other apps, this app's NotificationManager, the Background Apps hub card for the app), i.e. exactly what its
 *    real Android notification shows. Running (`posted`) = at least one ongoing / foreground / hub card of the app is posted.
 *  - `media_hub`: [com.diegonmarcos.superapp.media.MediaHub.state], the session the Media badge and the Island Media Card drive.
 *    Running (`media_playing`) = the target session plays and its package is declared (Spotify, Tidal).
 * A card whose app does not run is the same card, gray, titled by its declared `idle` text.
 *
 * Pure apart from [declared]: [cards] builds the card models from what the sources returned (NotifyBackground2088Test G3).
 */
object NotifyBackground {
    const val SOURCE_SHADE = "shade"
    const val SOURCE_MEDIA = "media_hub"
    const val RUN_POSTED = "posted"
    const val RUN_MEDIA = "media_playing"
    const val IDLE_NOT_RUNNING = "not_running"
    const val IDLE_NO_DAEMON = "no_daemon"

    /** One declared card. [packages]: for `shade` the ext app's packages (resolved by the caller), for `media_hub` the players. */
    data class Decl(val id: String, val label: String, val extId: String, val source: String, val running: String, val idle: String,
                    val packages: List<String>)

    fun parse(json: String): List<Decl> = runCatching {
        // #1477 the served dataset is {"schemaVersion", "_doc", "cards": [...]}; the former BuildConfig bake was the bare array
        val a = json.trim().let { if (it.startsWith("[")) JSONArray(it) else org.json.JSONObject(it).getJSONArray("cards") }
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ps = o.optJSONArray("packages") ?: JSONArray()
            Decl(o.getString("id"), o.getString("label"), o.optString("ext_id"), o.getString("source"), o.getString("running"),
                o.optString("idle", IDLE_NOT_RUNNING), (0 until ps.length()).map { ps.getString(it) })
        }
    }.getOrDefault(emptyList())

    /** The declaration; [packagesOf] resolves an `ext_id` to its packages (ui.external_apps: hub, install, alt). */
    fun declared(ctx: android.content.Context, packagesOf: (String) -> List<String>): List<Decl> =
        declaredRaw(ctx).map { d ->
            if (d.source == SOURCE_SHADE && d.extId.isNotBlank()) d.copy(packages = (d.packages + packagesOf(d.extId)).distinct()) else d
        }

    /**
     * #1477 (runtime-data guard D3) the declaration is the shared tier-3 dataset notify-background (data/fleet, generated from
     * build.json::ui.notify_background by aa_cloud-superapp/data/gen-ui-datasets.py), served by Cloud Store; until it is served,
     * the byte-identical cold-start seed. No longer a BuildConfig field.
     */
    const val DATASET = "notify-background"
    const val SEED = "seed/notify-background.json"
    private fun declaredRaw(ctx: android.content.Context): List<Decl> {
        val app = ctx.applicationContext
        return runCatching { com.diegonmarcos.superapp.fleetdata.FleetData.get(app, DATASET) { parse(it) } }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: parse(runCatching { app.assets.open(SEED).bufferedReader().use { it.readText() } }.getOrDefault("[]"))
    }

    /**
     * #2101 the card an app's own status makes: title = THE shade card's title rule ([com.diegonmarcos.superapp.core.BackgroundApps.summaryLine]:
     * app and headline), rows = the same fields the shade card draws ([com.diegonmarcos.superapp.devtools.BackgroundStatus.Card.lines]),
     * first row the collapsed text. Gray (the declared idle text) when the app says it does not run.
     */
    fun fromStatus(d: Decl, pkg: String, st: com.diegonmarcos.superapp.devtools.BackgroundStatus.Card, idleText: (String) -> String,
                   statusButtons: (String, com.diegonmarcos.superapp.devtools.BackgroundStatus.Card) -> List<Button>): Card {
        if (!st.running) return Card(d, false, idleText(d.idle), "", emptyList(), 0L, emptyList())
        val rows = st.lines()
        val title = com.diegonmarcos.superapp.core.BackgroundApps.summaryLine(
            com.diegonmarcos.superapp.core.BackgroundApps.Card(pkg, st.id, "", st.app.ifBlank { d.label }, st.title, emptyList())).ifBlank { d.label }
        // #2126 P3 the Store's bar (downloaded vs total of the running batch): the same model the shade card carries
        val g = if (d.id == "cloud-store") CardGraphic.storeOverall(st.fields.map { it.key to it.value })   // #2175 download, install, status else null
        return Card(d, true, title, rows.firstOrNull().orEmpty(), rows.drop(1), st.generated, statusButtons(pkg, st), g)
    }

    /**
     * #2101 the hub cards that contradict their app's own word: the app answered its door "not running" while the SuperApp's card for it
     * is still in the shade (the app died without retracting it). The caller retracts them, so the shade and Notify agree. Pure.
     */
    fun staleHubCards(live: List<BackgroundSection.Live>, status: Map<String, com.diegonmarcos.superapp.devtools.BackgroundStatus.Card>): Set<String> =
        live.filter { it.hub && status[it.pkg]?.running == false }.map { it.pkg }.toSet()

    /** A button of a card: its label and what it does. */
    class Button(val label: String, val run: () -> Unit)

    /** What the media source answered: the target session, as the Media badge reads it. */
    data class Media(val pkg: String, val title: String, val artist: String, val playing: Boolean)

    /**
     * One card: [running] false = gray, titled [title] = the declared idle text. [whenMs] the newest posted card's time (0 =
     * none); [text] Android's collapsed second line; [lines] the expanded lines (every further line and every other posted card
     * of the app, each with its own title); [buttons] the app's own actions.
     */
    data class Card(val decl: Decl, val running: Boolean, val title: String, val text: String, val lines: List<String>,
                    val whenMs: Long, val buttons: List<Button>, val graphic: CardGraphic.G? = null)

    /**
     * Pure: the declared cards, in the declared order, from the shade's [live] cards, the [media] target and whether the
     * listener could read other apps ([listenerConnected]; false = the shade cards of other apps cannot be read, said so).
     * [idleText] maps a declared idle id to its words; [mediaButtons] the transport buttons for a playing media card.
     */
    fun cards(
        decls: List<Decl>,
        live: List<BackgroundSection.Live>,
        media: Media?,
        listenerConnected: Boolean,
        idleText: (String) -> String,
        noAccessText: String,
        mediaButtons: () -> List<Button> = { emptyList() },
        actionButtons: (BackgroundSection.Live) -> List<Button> = { l -> l.actions.map { a -> Button(a.label) { runCatching { a.intent?.send() } } } },
        status: Map<String, com.diegonmarcos.superapp.devtools.BackgroundStatus.Card> = emptyMap(),
        statusButtons: (String, com.diegonmarcos.superapp.devtools.BackgroundStatus.Card) -> List<Button> = { _, _ -> emptyList() },
    ): List<Card> = decls.map { d ->
        // #2101 liveness is the app's own word over its fleet door (BackgroundStatus: `background/card`), never "is a card posted in the shade":
        // an app that answers is judged by its `running` claim (a running Store with no batch is running, a stopped Mail push is not), and only an
        // app with no door (an older build, not installed) falls back to the shade below.
        val answered = if (d.source == SOURCE_SHADE) d.packages.firstNotNullOfOrNull { p -> status[p]?.let { p to it } } else null
        // #2101 ONE source of truth with the shade: when the SuperApp's own hub card for the app is in the shade, THAT card is what this card
        // draws (the shade branch below reads the very notification the shade shows), so the two can never disagree. The door decides
        // liveness only: an app that says it does not run is gray (its stale hub card is retracted by the caller, staleHubCards), and an app
        // whose door answers but has no hub card is drawn from its answer.
        val hubShown = d.source == SOURCE_SHADE && live.any { it.hub && it.pkg in d.packages }
        if (answered != null && (!answered.second.running || !hubShown)) return@map fromStatus(d, answered.first, answered.second, idleText, statusButtons)
        when (d.source) {
            SOURCE_MEDIA -> if (media != null && media.playing && media.pkg in d.packages)
                Card(d, true, media.title.ifBlank { d.label }, media.artist, listOf(media.pkg), 0L, mediaButtons())
            else Card(d, false, idleText(d.idle), "", emptyList(), 0L, emptyList())
            else -> {
                val mine = live.filter { it.pkg in d.packages && BackgroundSection.background(it) }.sortedByDescending { it.at }
                val top = mine.firstOrNull()
                when {
                    top != null -> Card(d, true, top.title.ifBlank { d.label }, top.text,
                        top.lines + mine.drop(1).flatMap { o -> listOf(listOf(o.title, o.text).filter { it.isNotBlank() }.joinToString(" · ")) + o.lines }
                            .filter { it.isNotBlank() },
                        top.at, mine.flatMap(actionButtons))
                    // the app's own cards are read from this app's NotificationManager even without the listener
                    !listenerConnected && d.packages.none { it == BuildConfig.APPLICATION_ID } -> Card(d, false, noAccessText, "", emptyList(), 0L, emptyList())
                    else -> Card(d, false, idleText(d.idle), "", emptyList(), 0L, emptyList())
                }
            }
        }
    }
}
