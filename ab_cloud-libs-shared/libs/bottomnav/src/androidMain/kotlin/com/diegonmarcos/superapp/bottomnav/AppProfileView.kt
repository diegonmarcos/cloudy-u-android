package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/** The one Settings > Profile of every app (#2140): the user, the credentials shared with THIS app, when synced, their state. Fingerprints only. */
public object AppProfileFormat {
    public fun ago(ms: Long, now: Long): String = when {
        ms <= 0L -> "never"
        now - ms < 60_000 -> "just now"
        now - ms < 3_600_000 -> "${(now - ms) / 60_000} min ago"
        now - ms < 86_400_000 -> "${(now - ms) / 3_600_000} h ago"
        else -> "${(now - ms) / 86_400_000} d ago"
    }

    public fun expiry(ms: Long, now: Long): String = when {
        ms <= 0L -> "no expiry known"
        ms < now -> "expired ${ago(ms, now)}"
        else -> "in ${(ms - now) / 86_400_000} d ${((ms - now) % 86_400_000) / 3_600_000} h"
    }

    /** "never" says why: nothing is declared for the app, or nothing was handed over yet. */
    public fun synced(p: AppProfileContract.Profile, now: Long): String = when {
        p.syncedMs > 0L -> ago(p.syncedMs, now)
        p.creds.isEmpty() -> "never: no credential is declared for this app"
        else -> "never: no credential handed over yet"
    }

    /** [background] made opaque over the fleet's dark base, so the page never shows what is behind it. */
    public fun opaque(background: Color): Color = background.compositeOver(Color(0xFF0E1018))

    public fun created(ms: Long, now: Long): String = if (ms <= 0L) "unknown" else ago(ms, now)

    /** Every field of a credential, as label to value, in order: the field list the parity test pins. */
    public fun lines(c: AppProfileContract.Cred, now: Long): List<Pair<String, String>> = listOf(
        "name" to c.label, "id" to c.id, "kind" to c.kind, "scope" to c.scope, "audience" to c.audience, "issuer" to c.issuer,
        "created" to created(c.createdMs, now), "expires" to expiry(c.expiresMs, now),
        "last used" to ago(c.lastUsedMs, now), "last synced" to ago(c.lastSyncedMs, now),
        "received by" to c.receivers.joinToString(", ").ifBlank { "this app: nothing handed over yet" },
        "fingerprint" to c.fingerprint.ifBlank { "none" }, "state" to c.state.word,
    )

    /** The count line of the Keys tab. */
    public fun counts(creds: List<AppProfileContract.Cred>): String =
        AppProfileContract.State.values().joinToString(" · ") { s -> "${creds.count { it.state == s }} ${s.word}" }
}

/** The installed app as Android reports it. The versionName carries the build commit as " (sha-xxxxxxxx)". */
public data class AppFacts(val packageName: String, val versionName: String, val versionCode: Long, val label: String) {
    public val version: String get() = versionName.substringBefore(" (sha-").ifBlank { "unknown" }
    public val commit: String get() = Regex("""\(sha-([0-9a-f]{7,40})\)""").find(versionName)?.groupValues?.get(1).orEmpty()

    /** Is the published build this one? Null when either commit is unknown: never a guess. */
    public fun upToDate(published: String?): Boolean? =
        if (published.isNullOrBlank() || commit.isEmpty()) null else published.startsWith(commit) || commit.startsWith(published)
}

private fun appFacts(ctx: Context): AppFacts {
    val pi = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
    @Suppress("DEPRECATION")
    val code = if (pi == null) 0L else if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    val label = runCatching { ctx.applicationInfo.loadLabel(ctx.packageManager).toString() }.getOrDefault(ctx.packageName)
    return AppFacts(ctx.packageName, pi?.versionName.orEmpty(), code, label)
}

/** The colour of one fact: it is the fact's real state, never decoration. */
public enum class Tone { OK, WARN, BAD, OFF }

/** One of the four facts of the readiness ring; [share] is how much of its quarter is achieved (0..1). */
public data class Fact(val label: String, val says: String, val tone: Tone, val share: Float)

public object Readiness {
    public fun facts(p: AppProfileContract.Profile?, sources: DataSources.Status?, upToDate: Boolean?, lastSyncMs: Long, now: Long): List<Fact> {
        val creds = p?.creds
        val valid = creds?.count { it.state == AppProfileContract.State.VALID } ?: 0
        return listOf(
            when {
                creds == null -> Fact("Credentials", "unknown", Tone.OFF, 0f)
                creds.isEmpty() -> Fact("Credentials", "none declared", Tone.OK, 1f)
                else -> Fact("Credentials", "$valid / ${creds.size}",
                    if (creds.any { it.state == AppProfileContract.State.MISSING }) Tone.BAD else if (valid < creds.size) Tone.WARN else Tone.OK,
                    valid.toFloat() / creds.size)
            },
            when {
                sources == null -> Fact("Sources synced", "reading", Tone.OFF, 0f)
                sources.error.isNotBlank() -> Fact("Sources synced", "failed", Tone.BAD, 0f)
                sources.synced -> Fact("Sources synced", "yes", Tone.OK, 1f)
                else -> Fact("Sources synced", "not yet", Tone.WARN, 0f)
            },
            when (upToDate) {
                true -> Fact("App up to date", "yes", Tone.OK, 1f)
                false -> Fact("App up to date", "update", Tone.WARN, 0f)
                null -> Fact("App up to date", "unknown", Tone.OFF, 0f)
            },
            if (lastSyncMs > 0L) Fact("Last sync", AppProfileFormat.ago(lastSyncMs, now), Tone.OK, 1f) else Fact("Last sync", "never", Tone.OFF, 0f),
        )
    }

    public fun percent(facts: List<Fact>): Int = if (facts.isEmpty()) 0 else (facts.sumOf { it.share.toDouble() } * 100 / facts.size).toInt()
}

/** The approved mock's palette (dark, opaque: the page never shows what is behind it). */
internal object ProfileInk {
    val bg = AppProfileFormat.opaque(Color(0xFF090B12))
    val card = Color(0xFF11141F)
    val card2 = Color(0xFF161A28)
    val line = Color(0xFF22283A)
    val tx = Color(0xFFEEF1F8)
    val mut = Color(0xFF8F98AD)
    val dim = Color(0xFF5F677C)
    val ok = Color(0xFF3DDC97)
    val warn = Color(0xFFFFB547)
    val bad = Color(0xFFFF5D6C)
    val accent = Brush.linearGradient(listOf(Color(0xFF7C6CFF), Color(0xFF2FB6FF)))
    val small = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    val body = TextStyle(fontSize = 13.sp, lineHeight = 17.sp)
    val strong = body.copy(fontWeight = FontWeight.SemiBold)
    fun tone(t: Tone): Color = when (t) { Tone.OK -> ok; Tone.WARN -> warn; Tone.BAD -> bad; Tone.OFF -> Color(0xFF3A4260) }
}

private enum class ProfileTab(val id: String, val title: String) { OVERVIEW("overview", "Overview"), KEYS("keys", "Keys"), SOURCES("sources", "Sources"), SYNC("sync", "Sync"), APP("app", "App") }

/** The kind's declared icon and colour; a kind without one reads as a plain secret. */
private fun kindIcon(kind: String): Pair<ImageVector, Color> = when (kind) {
    "password" -> Icons.Filled.Key to Color(0xFF7C6CFF)
    "token" -> Icons.Filled.CreditCard to Color(0xFF2FB6FF)
    "topic" -> Icons.Filled.Notifications to Color(0xFFFF6BD6)
    "key" -> Icons.Filled.VpnKey to Color(0xFF2BB7A3)
    else -> Icons.Filled.Lock to Color(0xFF6B7392)
}

private fun stateTone(s: AppProfileContract.State): Tone =
    when (s) { AppProfileContract.State.VALID -> Tone.OK; AppProfileContract.State.EXPIRED -> Tone.WARN; AppProfileContract.State.MISSING -> Tone.BAD }

/**
 * The Profile page of an app, read from Cloud Account over the provider the app already uses ([AccountClient.appProfile]). No secret value
 * is requested or shown: only metadata and fingerprints. [source] is a seam for tests. #2326 [hosted] = a page of the app's navigation (the
 * top bar says "{App} / Profile" and Back leaves it: no Close); [embedded] = a page of an app that already is the account page (no Close, no
 * Cloud Account link); neither = the dialog form of a host without a navigation scaffold.
 */
@Composable
public fun AppProfileView(
    onClose: () -> Unit,
    onOpenAccount: () -> Unit,
    source: (Context) -> AccountClient.ProfileResult = { AccountClient.appProfile(it) },
    now: () -> Long = { System.currentTimeMillis() },
    embedded: Boolean = false,
    hosted: Boolean = false,
    app: (Context) -> AppFacts = ::appFacts,
    dataSource: (Context) -> Flow<String?> = { c -> FleetData.observe(c, DataSources.DATASET) { it } },
    dataStatus: (Context) -> DataSources.Status = ::readStatus,
) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<AccountClient.ProfileResult?>(null) }
    var lastRun by remember { mutableStateOf<AppProfileSync.Run?>(null) }
    var history by remember { mutableStateOf<List<AppProfileSync.Entry>>(emptyList()) }
    var syncLine by remember { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(ProfileTab.OVERVIEW.id) }
    var open by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tick) {
        lastRun = withContext(Dispatchers.IO) { AppProfileSync.last(ctx) }
        history = withContext(Dispatchers.IO) { AppProfileSync.history(ctx) }
        result = withContext(Dispatchers.IO) { source(ctx) }
    }
    val facts = remember(ctx) { app(ctx) }
    val releaseSource = LocalAppRelease.current
    val release by produceState<AppRelease?>(null, releaseSource, tick) { value = releaseSource?.invoke() }
    val json by remember(tick) { dataSource(ctx) }.collectAsState(null)
    val status by produceState<DataSources.Status?>(null, tick, tab) { value = withContext(Dispatchers.IO) { dataStatus(ctx) } }
    val sources = json?.let { runCatching { DataSources.forPackage(it, ctx.packageName) }.getOrNull() }
    val r = result
    val p = r?.profile
    val t = now()
    val upToDate = facts.upToDate(release?.commit)
    val refresh: () -> Unit = { result = null; tick++ }
    val sync: () -> Unit = {
        scope.launch {
            syncLine = "syncing…"
            val out = withContext(Dispatchers.IO) { AppProfileSync.run(ctx, p?.let { AppProfileSync.declared(it) }.orEmpty()) }
            syncLine = out.entries.joinToString("; ") { (k, v) -> "$k: $v" }.ifBlank { "nothing declared" }
            result = null
            tick++
        }
    }
    val store: () -> Unit = { openProvider(ctx).let { if (it.isNotEmpty()) syncLine = it } }
    val account = if (embedded) null else onOpenAccount
    Surface(Modifier.fillMaxSize().testTag(AppProfileTags.ROOT), color = ProfileInk.bg, contentColor = ProfileInk.tx) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (tab == ProfileTab.OVERVIEW.id) {
                Hero(r, facts, cover = !hosted)
                Chips(r)
                Actions(refresh, sync, account, store, if (hosted || embedded) null else onClose)
            } else if (!hosted && !embedded) Spacer(Modifier.height(8.dp))
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Tabs(tab, p?.creds?.count { it.state != AppProfileContract.State.VALID } ?: 0, { tab = it }, if (tab == ProfileTab.OVERVIEW.id) null else refresh)
                if (syncLine.isNotBlank()) Text(syncLine, Modifier.testTag(AppProfileTags.SYNC_LINE), color = ProfileInk.mut, style = ProfileInk.small)
                if (p == null && tab != ProfileTab.OVERVIEW.id) StateText(r)
                when (tab) {
                    ProfileTab.KEYS.id -> { if (p != null) Keys(p, t, open, { open = if (open == it) "" else it }, sync, account) }
                    ProfileTab.SOURCES.id -> {
                        DataSourcesSection(source = dataSource, status = dataStatus)
                    }
                    ProfileTab.SYNC.id -> SyncTimeline(p, lastRun, history, t)
                    ProfileTab.APP.id -> AppTab(facts, release, releaseSource != null, upToDate, store)
                    else -> Overview(p, facts, release, upToDate, sources, status, lastRun, t) { tab = it }
                }
            }
        }
    }
}

@Composable
private fun StateText(r: AccountClient.ProfileResult?) {
    Text(
        if (r == null) "Reading Cloud Account…" else "Not connected: ${r.reason}",
        Modifier.testTag(AppProfileTags.STATE), color = if (r == null) ProfileInk.mut else ProfileInk.bad, style = ProfileInk.body,
    )
}

/** The cover band, the avatar with its status dot (green linked, red not connected, grey reading), name and email. */
@Composable
private fun Hero(r: AccountClient.ProfileResult?, facts: AppFacts, cover: Boolean) {
    val p = r?.profile
    val band = if (cover) 108.dp else 56.dp
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(band).background(ProfileCover.Band))
        // the dialog and embedded forms have no "{App} / Profile" bar above: the band names the app and the page itself
        if (cover) Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfileAppIcon(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)))
            Text(facts.label, style = ProfileInk.strong)
            Text("Profile", style = ProfileInk.body, color = ProfileInk.mut)
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = band - 42.dp).testTag(AppProfileTags.USER), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Box {
                Box(
                    Modifier.size(84.dp).clip(RoundedCornerShape(26.dp)).background(ProfileInk.bg).padding(4.dp).clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFB49BFF), Color(0xFF6AA8FF)))),
                    contentAlignment = Alignment.Center,
                ) { Text(AccountClient.Profile(mapOf("name" to p?.user.orEmpty())).initials(), color = Color(0xFF0B0D18), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold) }
                val dot = if (r == null) ProfileInk.dim else if (p != null) ProfileInk.ok else ProfileInk.bad
                val said = if (r == null) "status: reading" else if (p != null) "status: linked" else "status: not connected"
                Box(Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(20.dp).background(ProfileInk.bg, CircleShape).padding(3.dp).background(dot, CircleShape).semantics { contentDescription = said })
            }
            Column(Modifier.padding(bottom = 4.dp)) {
                if (p != null) {
                    Text("Connected user", color = ProfileInk.mut, style = ProfileInk.small)
                    Text(p.user.ifBlank { "(no name set in Cloud Account)" }, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (p.email.isNotBlank()) Text(p.email, color = ProfileInk.mut, style = ProfileInk.body)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(r: AccountClient.ProfileResult?) {
    val p = r?.profile
    FlowRow(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (p == null) Chip { StateText(r) }
        else {
            Chip { Box(Modifier.size(6.dp).background(ProfileInk.ok, CircleShape)); Text("Cloud Account linked", color = ProfileInk.mut, style = ProfileInk.small) }
            if (p.services.isNotEmpty()) Chip { Text("services · " + p.services.joinToString(", "), color = ProfileInk.mut, style = ProfileInk.small) }
            if (p.accounts.isNotEmpty()) Chip { Text("accounts · " + p.accounts.joinToString(", "), color = ProfileInk.mut, style = ProfileInk.small) }
        }
    }
}

@Composable
private fun Chip(content: @Composable () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(20.dp)).background(ProfileInk.card2).border(1.dp, ProfileInk.line, RoundedCornerShape(20.dp)).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) { content() }
}

/** The action row: round buttons with labels, Sync now the primary one. */
@Composable
private fun Actions(onRefresh: () -> Unit, onSync: () -> Unit, onAccount: (() -> Unit)?, onStore: () -> Unit, onClose: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        RoundAction("Refresh", Icons.Filled.Refresh, AppProfileTags.REFRESH, onClick = onRefresh)
        RoundAction("Sync now", Icons.Filled.Sync, AppProfileTags.SYNC_NOW, primary = true, onClick = onSync)
        if (onAccount != null) RoundAction("Account", Icons.Filled.Person, AppProfileTags.OPEN_ACCOUNT, said = "Cloud Account", onClick = onAccount)
        RoundAction("Store", Icons.Filled.Menu, AppProfileTags.STORE, said = "Cloud Store", onClick = onStore)
        if (onClose != null) RoundAction("Close", Icons.Filled.Close, AppProfileTags.CLOSE, onClick = onClose)
    }
}

@Composable
private fun RoundAction(label: String, icon: ImageVector, tag: String, primary: Boolean = false, said: String = label, onClick: () -> Unit) {
    Column(
        Modifier.testTag(tag).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = said, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val shape = RoundedCornerShape(16.dp)
        Box(
            Modifier.size(48.dp).clip(shape).then(if (primary) Modifier.background(ProfileInk.accent) else Modifier.background(ProfileInk.card2).border(1.dp, ProfileInk.line, shape)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) }
        Text(label, color = ProfileInk.mut, style = ProfileInk.small)
    }
}

@Composable
private fun Tabs(selected: String, bad: Int, onPick: (String) -> Unit, onRefresh: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(ProfileInk.card).border(1.dp, ProfileInk.line, RoundedCornerShape(14.dp)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            for (t in ProfileTab.values()) {
                val on = t.id == selected
                Row(
                    Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(11.dp)).background(if (on) ProfileInk.card2 else Color.Transparent)
                        .selectable(selected = on, role = Role.Tab) { onPick(t.id) }.testTag(AppProfileTags.tab(t.id)),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(t.title, color = if (on) ProfileInk.tx else ProfileInk.mut, fontSize = 11.5.sp, maxLines = 1)
                    if (t == ProfileTab.KEYS && bad > 0) Text("$bad", Modifier.padding(start = 2.dp).offset(y = (-4).dp).testTag(AppProfileTags.KEYS_BADGE), color = ProfileInk.bad, fontSize = 9.sp)
                }
            }
        }
        // the other tabs have no action row: Refresh stays one tap away
        if (onRefresh != null) Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(ProfileInk.card2).clickable(role = Role.Button, onClick = onRefresh)
                .testTag(AppProfileTags.REFRESH).semantics { contentDescription = "Refresh" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
internal fun ProfileCard(modifier: Modifier = Modifier, border: Color = ProfileInk.line, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(modifier.clip(shape).background(ProfileInk.card).border(1.dp, border, shape).padding(11.dp)) { content() }
}

/** A section line: what follows, and on the right what it counts. */
@Composable
internal fun SectionLine(left: String, right: String = "") {
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(left.uppercase(), Modifier.semantics { contentDescription = left }, color = ProfileInk.mut, style = ProfileInk.small)
        if (right.isNotEmpty()) Text(right.uppercase(), Modifier.semantics { contentDescription = right }, color = ProfileInk.mut, style = ProfileInk.small)
    }
}

@Composable
private fun Overview(
    p: AppProfileContract.Profile?, app: AppFacts, release: AppRelease?, upToDate: Boolean?, sources: List<DataSources.Source>?,
    status: DataSources.Status?, run: AppProfileSync.Run?, now: Long, onTab: (String) -> Unit,
) {
    val facts = Readiness.facts(p, status, upToDate, maxOf(p?.syncedMs ?: 0L, run?.atMs ?: 0L), now)
    ProfileCard(Modifier.fillMaxWidth().testTag(AppProfileTags.RING)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(86.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(86.dp)) {
                    val w = 9.dp.toPx()
                    facts.forEachIndexed { i, f ->
                        drawArc(ProfileInk.tone(f.tone), -90f + 90f * i, 90f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${Readiness.percent(facts)}%", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("profile ready", color = ProfileInk.mut, fontSize = 9.5.sp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in facts) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).background(ProfileInk.tone(f.tone), RoundedCornerShape(3.dp)))
                    Text(f.label, Modifier.weight(1f), color = ProfileInk.mut, style = ProfileInk.body)
                    Text(f.says, color = if (f.tone == Tone.OFF) ProfileInk.tx else ProfileInk.tone(f.tone), style = ProfileInk.strong)
                }
            }
        }
    }
    val creds = p?.creds
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tile("Keys", creds?.size?.toString() ?: "—", ProfileTab.KEYS.id, onTab) {
            val words = AppProfileContract.State.values().mapNotNull { s -> creds?.count { it.state == s }?.takeIf { it > 0 }?.let { "$it ${s.word}" } }
            Sub(if (creds == null) "not read" else words.joinToString(" · ").ifEmpty { "none declared" })
            IconStack(creds.orEmpty().map { it.kind }.distinct().map { kindIcon(it) })
        }
        Tile("Sources", sources?.size?.toString() ?: "—", ProfileTab.SOURCES.id, onTab) {
            val split = sources.orEmpty().groupingBy { it.visibility }.eachCount()
            Sub(if (sources == null) "no list yet" else split.entries.joinToString(" · ") { (seen, n) -> "$n $seen" }.ifEmpty { "reads none" })
            IconStack(split.keys.map { (if (it == "public") Icons.Filled.Public else Icons.Filled.Lock) to Color(0xFF1F2A44) })
        }
    }
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val last = p?.syncedMs ?: 0L
        Tile("Sync", AppProfileFormat.ago(last, now), ProfileTab.SYNC.id, onTab) {
            val why = if (p == null) "not read" else if (last > 0L) "credential handed over" else AppProfileFormat.synced(p, now).substringAfter(": ")
            Sub(why + " · " + (run?.let { "run " + AppProfileFormat.ago(it.atMs, now) } ?: "not run from this app"))
        }
        Tile("This app", app.version, ProfileTab.APP.id, onTab, bigSp = 15) {
            val (word, tone) = when (upToDate) {
                true -> "latest published" to Tone.OK
                false -> "update available" to Tone.WARN
                null -> (if (release == null) "published build unknown" else release.error.ifBlank { "published build unknown" }) to Tone.OFF
            }
            Text("● $word", color = if (tone == Tone.OFF) ProfileInk.mut else ProfileInk.tone(tone), style = ProfileInk.small)
            Sub("code ${app.versionCode}")
        }
    }
}

@Composable
private fun Sub(text: String) { Text(text, color = ProfileInk.mut, style = ProfileInk.small) }

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tile(title: String, big: String, tab: String, onTab: (String) -> Unit, bigSp: Int = 22, content: @Composable () -> Unit) {
    ProfileCard(Modifier.weight(1f).fillMaxHeight().heightIn(min = 112.dp).clickable { onTab(tab) }.testTag(AppProfileTags.tile(tab))) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title.uppercase(), color = ProfileInk.mut, style = ProfileInk.small)
            Text(big, fontSize = bigSp.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun IconStack(icons: List<Pair<ImageVector, Color>>) {
    Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        for ((icon, color) in icons) Box(Modifier.size(26.dp).background(ProfileInk.card, RoundedCornerShape(9.dp)).padding(2.dp).background(color, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
        }
    }
}

/** The Keys tab: one vault row per credential, a tap opens its other fields. */
@Composable
private fun Keys(p: AppProfileContract.Profile, now: Long, open: String, toggle: (String) -> Unit, onSync: () -> Unit, onAccount: (() -> Unit)?) {
    SectionLine("Shared with this app · ${p.creds.size}", AppProfileFormat.counts(p.creds))
    if (p.creds.isEmpty()) Text("Cloud Account declares no credential for this app.", color = ProfileInk.mut, style = ProfileInk.body)
    for (c in p.creds) {
        CredRow(c, now) { toggle(c.id) }
        if (c.id == open) CredFields(c, now)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WideButton("Sync now", AppProfileTags.SYNC_NOW, primary = true, onClick = onSync)
        if (onAccount != null) WideButton("Open Cloud Account", AppProfileTags.OPEN_ACCOUNT, onClick = onAccount)
    }
    SectionLine("Fingerprints only · a value is never shown")
}

@Composable
private fun CredRow(c: AppProfileContract.Cred, now: Long, onTap: () -> Unit) {
    val (icon, color) = kindIcon(c.kind)
    ProfileCard(Modifier.fillMaxWidth().clickable(onClick = onTap).testTag(AppProfileTags.card(c.id))) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(38.dp).background(color, RoundedCornerShape(12.dp)).semantics { contentDescription = "kind " + c.kind }, contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(c.label, style = ProfileInk.strong)
                Text(c.id, color = ProfileInk.mut, style = ProfileInk.small.copy(fontFamily = FontFamily.Monospace))
                Text("${c.kind} · ${c.audience} · ${if (c.expiresMs <= 0L) "no expiry" else AppProfileFormat.expiry(c.expiresMs, now)}", color = ProfileInk.dim, style = ProfileInk.small)
                if (c.note.isNotBlank()) Text(c.note, color = ProfileInk.bad, style = ProfileInk.small)
            }
            val tone = ProfileInk.tone(stateTone(c.state))
            Text(c.state.word.uppercase(), Modifier.background(tone.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 3.dp).testTag(AppProfileTags.state(c.id)),
                color = tone, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The fields the row does not already show. */
@Composable
private fun CredFields(c: AppProfileContract.Cred, now: Long) {
    val onRow = setOf("name", "id", "kind", "audience", "state")
    ProfileCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((k, v) in AppProfileFormat.lines(c, now)) if (k !in onRow) Field(k, v, if (k == "fingerprint") Modifier.testTag(AppProfileTags.fingerprint(c.id)) else Modifier)
        }
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.width(96.dp), color = ProfileInk.mut, style = ProfileInk.small)
        Text(value, modifier.weight(1f), style = ProfileInk.small)
    }
}

@Composable
internal fun androidx.compose.foundation.layout.RowScope.WideButton(label: String, tag: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.weight(1f).height(38.dp).clip(shape).then(if (primary) Modifier.background(ProfileInk.accent) else Modifier.background(ProfileInk.card2).border(1.dp, ProfileInk.line, shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = LocalContentColor.current, style = ProfileInk.strong, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Two different facts, never merged (the last credential Cloud Account handed over, the last time Sync now ran here), then every run kept. */
@Composable
private fun SyncTimeline(p: AppProfileContract.Profile?, run: AppProfileSync.Run?, history: List<AppProfileSync.Entry>, now: Long) {
    SectionLine("Sync state")
    if (p != null) {
        val said = AppProfileFormat.synced(p, now)
        Event(if (p.syncedMs > 0L) Tone.OK else Tone.BAD, "Last synced: " + said.substringBefore(": "), said.substringAfter(": ", "credential handed over"), AppProfileTags.SYNCED)
    }
    Event(if (run != null) Tone.OK else Tone.OFF, "Last sync run: " + (run?.let { AppProfileFormat.ago(it.atMs, now) + " · " + it.result } ?: "not run from this app yet"),
        if (history.isEmpty()) "Sync now writes a row here: time · result per key" else "the last ${AppProfileSync.KEPT} runs are kept")
    for (e in history) {
        val results = e.results.entries.joinToString("\n") { (k, v) -> "$k: $v" }.ifEmpty { "nothing declared" }
        val all = e.results.values.all { it == "synced" }
        Event(if (all) Tone.OK else Tone.WARN, java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(e.atMs)), results)
    }
}

@Composable
private fun Event(tone: Tone, title: String, detail: String, tag: String = "") {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 3.dp).size(10.dp).border(2.dp, ProfileInk.tone(tone), CircleShape))
        Column {
            Text(title, if (tag.isEmpty()) Modifier else Modifier.testTag(tag), style = ProfileInk.body)
            Text(detail, color = ProfileInk.dim, style = ProfileInk.small)
        }
    }
}

@Composable
private fun AppTab(app: AppFacts, release: AppRelease?, canRead: Boolean, upToDate: Boolean?, onStore: () -> Unit) {
    SectionLine("This app")
    val published = when {
        upToDate == true -> app.version + " (the installed build)"
        upToDate == false -> "build " + release?.commit.orEmpty().take(8)
        !canRead -> "unknown: this page reads no release"
        release == null -> "reading…"
        else -> release.error.ifBlank { "unknown" }
    }
    ProfileCard(Modifier.fillMaxWidth().testTag(AppProfileTags.APP)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Field("package", app.packageName)
            Field("installed", app.version)
            Field("version code", app.versionCode.toString())
            Field("published", published)
            Field("build commit", app.commit.ifEmpty { "unknown" })
            Text(
                when (upToDate) { true -> "up to date"; false -> "update available"; null -> "published build unknown" },
                color = when (upToDate) { true -> ProfileInk.ok; false -> ProfileInk.warn; null -> ProfileInk.mut }, style = ProfileInk.strong,
            )
        }
    }
    if (upToDate == false) Row { WideButton("Update", AppProfileTags.UPDATE, primary = true, onClick = onStore) }
}

/** The dialog form of the Profile: for a host with no navigation scaffold. */
@Composable
public fun AppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) { AppProfileView(onClose, onOpenAccount) }
}
