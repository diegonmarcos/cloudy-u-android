package com.diegonmarcos.superapp.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.media.MediaHub
import com.diegonmarcos.superapp.notificationcenter.NotifyBackground
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.ui.Haptics
import kotlinx.coroutines.delay

/** #2088 test tags of Notify > Cards > Background: one card per declared app ([NotifyBackground]). */
object BackgroundTags {
    const val PANEL = "bg:panel"
    fun card(id: String) = "bg:card:$id"
    fun header(id: String) = "bg:header:$id"
    fun title(id: String) = "bg:title:$id"
    fun toggle(id: String) = "bg:toggle:$id"
    fun action(id: String, label: String) = "bg:action:$id:$label"
    /** where a card's stage is remembered (BadgeCollapse's store, apart from the badge ids) */
    fun stageKey(id: String) = "bg:$id"
}

/**
 * #2088 (owner order 2026-12-11) kind=background_apps: exactly ONE card per declared background app, in the declared order
 * (build.json::ui.notify_background: Cloud Mail, Cloud C3 Webserver, Cloud Tasks, Cloud Store, SuperApp Media), each THE Notify
 * card ([NotifyCard], the composable Persistents draws). A running app's card shows its live data from its own published
 * status (its posted notifications; the Media session); an app that does not run is the same card, gray, saying so. Re-read
 * every 2 s while shown; the Media session is collected. Everything the page drew before #2088 is recorded in
 * test/data/notify-background-removed-2088.json.
 */
@Composable
internal fun BackgroundAppsBody(refreshMs: Long = 2_000L) {
    val ctx = LocalContext.current
    val decls = remember {
        NotifyBackground.declared(ctx) { id ->
            Sections.externalApp(id)?.let { listOf(it.hubPackage, it.installPackage, it.altPackage).filter(String::isNotBlank) }.orEmpty()
        }
    }
    var live by remember { mutableStateOf(runCatching { BackgroundSection.liveCards(ctx) }.getOrNull()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(refreshMs)
            live = runCatching { BackgroundSection.liveCards(ctx) }.getOrNull() ?: live
        }
    }
    // #2101 each declared app is asked for its own card over its fleet door (BackgroundStatus), off the main thread, never the shade:
    // that answer is the app's liveness and the very fields its shade card shows. Older apps without the door fall back to the shade.
    var status by remember { mutableStateOf<Map<String, com.diegonmarcos.superapp.devtools.BackgroundStatus.Card>>(emptyMap()) }
    LaunchedEffect(Unit) {
        while (true) {
            status = loadOffMain {
                askStatus(ctx, decls).also { st ->
                    // #2101 one truth: a hub card whose app says it does not run leaves the shade too (the shade and Notify never disagree)
                    val stale = NotifyBackground.staleHubCards(runCatching { BackgroundSection.liveCards(ctx).first }.getOrDefault(emptyList()), st)
                    stale.forEach { p -> runCatching { com.diegonmarcos.superapp.core.BackgroundApps.hubRetract(ctx, p, null) } }
                }
            }   // resumed on main (OffMain.kt)
            delay(STATUS_REFRESH_MS)
        }
    }
    val ms by MediaHub.state.collectAsState()
    val media = ms.target?.let { NotifyBackground.Media(it.pkg, it.title, it.artist, it.playing) }
    BackgroundCardsList(decls, live?.first.orEmpty(), media, live?.second ?: false, status)
}

private const val STATUS_REFRESH_MS = 8_000L

/** #2101 the live answer of every declared shade app that carries the door: pkg -> its card. A provider call wakes the app, so this is slow-cycle. */
internal fun askStatus(ctx: android.content.Context, decls: List<NotifyBackground.Decl>): Map<String, com.diegonmarcos.superapp.devtools.BackgroundStatus.Card> =
    decls.filter { it.source == NotifyBackground.SOURCE_SHADE }.flatMap { it.packages }.distinct().mapNotNull { p ->
        runCatching { com.diegonmarcos.superapp.devtools.BackgroundStatus.ask(ctx, p) }.getOrNull()?.takeIf { it.pkg == p }?.let { p to it }
    }.toMap()

/** The declared cards drawn from what the sources returned (pure input: the tests feed it). */
@Composable
internal fun BackgroundCardsList(
    decls: List<NotifyBackground.Decl>,
    live: List<BackgroundSection.Live>,
    media: NotifyBackground.Media?,
    listenerConnected: Boolean,
    status: Map<String, com.diegonmarcos.superapp.devtools.BackgroundStatus.Card> = emptyMap(),
) {
    val ctx = LocalContext.current
    val notRunning = stringResource(R.string.bg2_not_running)
    val noDaemon = stringResource(R.string.bg2_no_daemon)
    val noAccess = stringResource(R.string.bg2_no_access)
    val prev = stringResource(R.string.bg2_prev); val playPause = stringResource(R.string.bg2_play_pause); val next = stringResource(R.string.bg2_next)
    val cards = NotifyBackground.cards(decls, live, media, listenerConnected,
        idleText = { if (it == NotifyBackground.IDLE_NO_DAEMON) noDaemon else notRunning }, noAccessText = noAccess,
        status = status,
        statusButtons = { pkg, st ->
            st.actions.map { a ->
                NotifyBackground.Button(a.label) {
                    // Open is this app's own launch of the other app; every other action runs in the app over its door (off the main thread)
                    if (a.id == "open") runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER).setPackage(pkg).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    else Thread { runCatching { com.diegonmarcos.superapp.devtools.BackgroundStatus.send(ctx, pkg, a.id) } }.start()
                }
            }
        },
        mediaButtons = {
            listOf(MediaHub.Action.PREV to prev, MediaHub.Action.PLAY_PAUSE to playPause, MediaHub.Action.NEXT to next).map { (a, l) ->
                NotifyBackground.Button(l) { runCatching { MediaHub.send(ctx, a) } }
            }
        })
    Column(Modifier.fillMaxWidth().testTag(BackgroundTags.PANEL), verticalArrangement = Arrangement.spacedBy(NotifCard.gap)) {
        for (c in cards) androidx.compose.runtime.key(c.decl.id) { BackgroundCard(c) }
    }
}

/** One declared app as THE Notify card: live (title, text, its further lines, its own buttons) or gray (its idle text). */
@Composable
private fun BackgroundCard(c: NotifyBackground.Card) {
    val ctx = LocalContext.current
    val hostView = LocalView.current
    val id = c.decl.id
    var stage by remember(id) { mutableStateOf(BadgeCollapse.stage(ctx, BackgroundTags.stageKey(id))) }
    val pkg = if (c.decl.source == NotifyBackground.SOURCE_MEDIA) ctx.packageName else c.decl.packages.firstOrNull().orEmpty()
    val tint = appTint(pkg, c.decl.label)
    NotifyCard(
        ShadeCard.BACKGROUND,
        glyph = { AppGlyph(pkg, c.decl.label, tint) },
        appName = c.decl.label,
        stage = stage,
        onStage = { s -> Haptics.tap(hostView); stage = s; BadgeCollapse.setStage(ctx, BackgroundTags.stageKey(id), s) },
        chevronTag = BackgroundTags.toggle(id),
        time = when {
            !c.running -> null
            c.whenMs > 0 -> AggregatorModel.shortAgo(System.currentTimeMillis() - c.whenMs)
            else -> stringResource(R.string.bg2_live)
        },
        title = c.title,
        titleTag = BackgroundTags.title(id),
        enabled = c.running,
        modifier = Modifier.testTag(BackgroundTags.card(id)),
        headerModifier = Modifier.testTag(BackgroundTags.header(id)),
        trailing = { ShadeCardDot(c.running, tint) },
        rows = (listOf(c.text) + c.lines).filter { it.isNotBlank() }.map { textRow(it) } + listOfNotNull(c.graphic?.let { graphicRow(it, "bg:graphic:$id") }),
        buttons = c.buttons.map { b -> NotifyCardButton(b.label, BackgroundTags.action(id, b.label)) { Haptics.tap(hostView); b.run() } },
        accent = tint,
    )
}
