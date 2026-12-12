package com.diegonmarcos.superapp.notificationcenter

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.service.notification.StatusBarNotification
import org.json.JSONArray

/**
 * #2055 Notify > Cards > Background: every fleet app that posts notification-centre cards because it runs in the background
 * (foreground services, persistent work), one row per app.
 *
 *  - WHO: each app declares its background cards in its own build.json::background_cards (package, label, and per card its id,
 *    label, channel, what it does, its controls); app/build.gradle gathers them from the monorepo into BACKGROUND_APPS_B64
 *    ([declared]). A declared app with nothing in the shade is still a row (Idle, or Not installed), with every declared card.
 *  - WHAT NOW: the cards in the shade, read live, never from the history store: other apps' through the notification listener
 *    (PhoneNotificationListenerService.background), this app's from its own NotificationManager, and the Background Apps hub's
 *    cards (#1965, the rich card with the app's own buttons) under the app they speak for ([fromNotification]).
 *  - A fleet app (com.diegonmarcos.*, cld.*) whose persistent card is not declared still shows, marked not declared.
 *
 * [group] is the pure rule (rows, their order, which live card is which declared card); BackgroundSectionTest holds it.
 */
object BackgroundSection {
    /** The channels a keep-alive card is posted on: the hub's rich card for an app stands for the same work as these. */
    val KEEP_ALIVE_CHANNELS = setOf("fleet_background_service", "fleet_keep_alive", "fleet_background_hidden")   // #2101 hidden: the blocked channel of an app whose card the hub shows
    const val HUB_CHANNEL = "fleet_background_apps"

    data class DeclCard(val id: String, val label: String, val channel: String, val what: String, val controls: List<String>)
    data class Decl(val dir: String, val pkg: String, val label: String, val cards: List<DeclCard>)

    /** One button of a live card: the app's own action. */
    class Action(val label: String, val intent: PendingIntent?)

    /** One card in the shade now. [hub]: the Background Apps hub's card for [pkg] (posted by the SuperApp for it). */
    data class Live(
        val key: String,
        val pkg: String,
        val appLabel: String,
        val channel: String,
        val title: String,
        val text: String,
        val lines: List<String> = emptyList(),
        val ongoing: Boolean = true,
        val foreground: Boolean = false,
        val hub: Boolean = false,
        val at: Long = 0,
        val actions: List<Action> = emptyList(),
    )

    enum class State { RUNNING, IDLE, NOT_INSTALLED }

    /** A line of a row: a live card (with the declared card it is, when declared) or a declared card not posted now. */
    data class RowCard(val live: Live?, val decl: DeclCard?)

    data class Row(val pkg: String, val label: String, val declared: Boolean, val dir: String, val state: State, val cards: List<RowCard>) {
        val liveCount: Int get() = cards.count { it.live != null }
    }

    /** A fleet package: the apps the fleet builds (com.diegonmarcos.*) and its terminal forks (cld.*). */
    fun fleet(pkg: String): Boolean = pkg.startsWith("com.diegonmarcos.") || pkg.startsWith("cld.")

    /** A card that is there because the app works in the background: ongoing, a foreground service's, or the hub's. */
    fun background(l: Live): Boolean = l.ongoing || l.foreground || l.hub

    /** A silent app (Cloud Store) posts on its channel id + this suffix (libs:core SilentChannels): it is the same declared channel. */
    const val SILENT_SUFFIX = "_silent_v2"

    fun channelOf(id: String): String = id.removeSuffix(SILENT_SUFFIX)

    /** Whether live card [l] is declared card [c]: the same channel, or the hub's card for an app's declared keep-alive. */
    fun matches(l: Live, c: DeclCard): Boolean = channelOf(l.channel) == c.channel || (l.hub && c.channel in KEEP_ALIVE_CHANNELS)

    /**
     * The rows: one per declared app (declarations of one package merged, in declaration order) and one per other fleet package
     * with a background card now. Running rows first, then Idle, then Not installed; within each, by label (case-insensitive),
     * then package. In a row: each declared card in its order, with every live card that is it (newest first), or alone when
     * not posted; then the live cards no declared card covers (newest first).
     */
    fun group(decls: List<Decl>, live: List<Live>, installed: (String) -> Boolean): List<Row> {
        val bg = live.filter { fleet(it.pkg) && background(it) }
        val byPkg = LinkedHashMap<String, Decl>()
        decls.forEach { d -> byPkg[d.pkg] = byPkg[d.pkg]?.let { it.copy(cards = it.cards + d.cards) } ?: d }
        val rows = mutableListOf<Row>()
        byPkg.values.forEach { d ->
            val mine = bg.filter { it.pkg == d.pkg }.sortedByDescending { it.at }
            val used = mutableSetOf<String>()
            val cards = mutableListOf<RowCard>()
            d.cards.forEach { c ->
                val hits = mine.filter { it.key !in used && matches(it, c) }
                if (hits.isEmpty()) cards += RowCard(null, c) else hits.forEach { used += it.key; cards += RowCard(it, c) }
            }
            mine.filter { it.key !in used }.forEach { cards += RowCard(it, null) }
            val state = when {
                mine.isNotEmpty() -> State.RUNNING
                installed(d.pkg) -> State.IDLE
                else -> State.NOT_INSTALLED
            }
            rows += Row(d.pkg, d.label, true, d.dir, state, cards)
        }
        bg.filter { it.pkg !in byPkg }.groupBy { it.pkg }.forEach { (pkg, l) ->
            val sorted = l.sortedByDescending { it.at }
            rows += Row(pkg, sorted.first().appLabel.ifBlank { pkg }, false, "", State.RUNNING, sorted.map { RowCard(it, null) })
        }
        return rows.sortedWith(compareBy<Row>({ it.state.ordinal }, { it.label.lowercase() }, { it.pkg }))
    }

    // ── the declarations ─────────────────────────────────────────────────────────────────────────────────────────────

    fun parse(json: String): List<Decl> = runCatching {
        // #1477 the served dataset is {"schemaVersion", "apps": [...]}; the former BuildConfig bake was the bare array
        val a = json.trim().let { if (it.startsWith("[")) JSONArray(it) else org.json.JSONObject(it).getJSONArray("apps") }
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val cs = o.optJSONArray("cards") ?: JSONArray()
            Decl(o.optString("dir"), o.getString("package"), o.optString("label"), (0 until cs.length()).map { j ->
                val c = cs.getJSONObject(j)
                val ctl = c.optJSONArray("controls") ?: JSONArray()
                DeclCard(c.optString("id"), c.optString("label"), c.getString("channel"), c.optString("what"), (0 until ctl.length()).map { ctl.getString(it) })
            })
        }
    }.getOrDefault(emptyList())

    /**
     * #1477 (runtime-data guard D3) the declarations are the shared tier-3 dataset background-apps (data/fleet, generated from
     * every app's build.json::background_cards by aa_cloud-superapp/data/gen-background-apps.py), served by Cloud Store; until it
     * is served, the byte-identical cold-start seed [SEED]. No longer a BuildConfig field.
     */
    const val DATASET = "background-apps"
    const val SEED = "seed/background-apps.json"
    fun declared(ctx: Context): List<Decl> {
        val app = ctx.applicationContext
        return runCatching { com.diegonmarcos.superapp.fleetdata.FleetData.get(app, DATASET) { parse(it) } }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: parse(runCatching { app.assets.open(SEED).bufferedReader().use { it.readText() } }.getOrDefault("[]"))
    }

    // ── the live cards ───────────────────────────────────────────────────────────────────────────────────────────────

    /** [sbn] as a live card; a hub card is filed under the app it speaks for. Null for the hub's summary or an empty card. */
    fun fromNotification(sbn: StatusBarNotification, label: (String) -> String): Live? {
        val n = sbn.notification ?: return null
        val x = n.extras
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val source = x?.getString(com.diegonmarcos.superapp.core.BackgroundApps.X_SOURCE_PKG)
        val hub = source != null && n.channelId == HUB_CHANNEL
        val pkg = if (hub) source!! else sbn.packageName
        val title = x?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = x?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = x?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank() && big.isBlank() && n.actions.isNullOrEmpty()) return null
        val lines = big.lines().map { it.trim() }.filter { it.isNotBlank() && it != text }
        return Live(
            key = sbn.key, pkg = pkg, appLabel = label(pkg), channel = n.channelId.orEmpty(), title = title, text = text, lines = lines,
            ongoing = sbn.isOngoing, foreground = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0, hub = hub, at = sbn.postTime,
            actions = n.actions.orEmpty().map { Action(it.title?.toString().orEmpty(), it.actionIntent) },
        )
    }

    /** What the page shows now, with whether other apps' cards could be read (the listener is connected). */
    data class Snapshot(val rows: List<Row>, val listenerConnected: Boolean)

    /**
     * #2088 the cards in the shade now (other apps' through the listener, this app's own, the hub's under the app they speak
     * for), with whether other apps' cards could be read (the listener is connected): the source Notify > Cards > Background
     * ([NotifyBackground]) reads.
     */
    fun liveCards(ctx: Context): Pair<List<Live>, Boolean> {
        val pm = ctx.packageManager
        val label: (String) -> String = { p -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) }
        val others = PhoneNotificationListenerService.background()
        val own = runCatching { ctx.getSystemService(NotificationManager::class.java)?.activeNotifications.orEmpty().toList() }.getOrDefault(emptyList())
        val live = (others.orEmpty() + own).distinctBy { it.key }.mapNotNull { runCatching { fromNotification(it, label) }.getOrNull() }
        return live to (others != null)
    }

    fun snapshot(ctx: Context): Snapshot {
        val pm = ctx.packageManager
        val (live, connected) = liveCards(ctx)
        val installed: (String) -> Boolean = { p -> runCatching { pm.getApplicationInfo(p, 0); true }.getOrDefault(false) }
        return Snapshot(group(declared(ctx), live, installed), connected)
    }
}
