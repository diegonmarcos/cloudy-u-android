package com.diegonmarcos.superapp.bottomnav

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import kotlinx.coroutines.Dispatchers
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

    /** [background] made opaque over the fleet's dark base, so the sheet never shows the page behind it. */
    public fun opaque(background: Color): Color = background.compositeOver(Color(0xFF0E1018))

    public fun created(ms: Long, now: Long): String = if (ms <= 0L) "unknown" else ago(ms, now)

    /** Every line the card shows, as label to value, in order: the field list the parity test pins. */
    public fun lines(c: AppProfileContract.Cred, now: Long): List<Pair<String, String>> = listOf(
        "name" to c.label, "id" to c.id, "kind" to c.kind, "scope" to c.scope, "audience" to c.audience, "issuer" to c.issuer,
        "created" to created(c.createdMs, now), "expires" to expiry(c.expiresMs, now),
        "last used" to ago(c.lastUsedMs, now), "last synced" to ago(c.lastSyncedMs, now),
        "received by" to c.receivers.joinToString(", ").ifBlank { "this app: nothing handed over yet" },
        "fingerprint" to c.fingerprint.ifBlank { "none" }, "state" to c.state.word,
    )
}

/**
 * The Profile page of an app, read from Cloud Account over the provider the app already uses ([AccountClient.appProfile]). No secret value
 * is requested or shown: only metadata and fingerprints. [source] is a seam for tests; [embedded] draws it as a page (no Close, no Cloud Account link).
 */
@Composable
public fun AppProfileView(
    onClose: () -> Unit,
    onOpenAccount: () -> Unit,
    source: (android.content.Context) -> AccountClient.ProfileResult = { AccountClient.appProfile(it) },
    now: () -> Long = { System.currentTimeMillis() },
    embedded: Boolean = false,
) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<AccountClient.ProfileResult?>(null) }
    var lastRun by remember { mutableStateOf<AppProfileSync.Run?>(null) }
    var syncLine by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(tick) {
        lastRun = withContext(Dispatchers.IO) { AppProfileSync.last(ctx) }
        result = withContext(Dispatchers.IO) { source(ctx) }
    }
    val r = result
    val t = now()
    val p = r?.profile
    var open by remember { mutableStateOf("") }
    // #2264 opaque: an app's theme background may be translucent (its own gradient is painted behind), and the dialog form sits over the page
    Surface(Modifier.fillMaxSize().testTag(AppProfileTags.ROOT), color = AppProfileFormat.opaque(MaterialTheme.colorScheme.background)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Profile", style = MaterialTheme.typography.titleMedium)
            Header(r)
            ProfileActions(
                embedded = embedded,
                onRefresh = { result = null; tick++ },
                onSync = {
                    scope.launch {
                        syncLine = "syncing…"
                        val out = withContext(Dispatchers.IO) { AppProfileSync.run(ctx, p?.let { AppProfileSync.declared(it) }.orEmpty()) }
                        syncLine = out.entries.joinToString("; ") { (k, v) -> "$k: $v" }.ifBlank { "nothing declared" }
                        result = null
                        tick++
                    }
                },
                onOpenAccount = onOpenAccount,
                onClose = onClose,
            )
            if (syncLine.isNotBlank()) Text(syncLine, Modifier.testTag(AppProfileTags.SYNC_LINE), style = MaterialTheme.typography.bodySmall)
            SyncCard(p, lastRun, t)
            if (p != null) CredentialTable(p, t, open) { open = if (open == it) "" else it }
            DataSourcesSection()
        }
    }
}

/** Avatar initials, name, email, and the Cloud Account link state (the real answer of the provider, never a guess). */
@Composable
private fun Header(r: AccountClient.ProfileResult?) {
    val p = r?.profile
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(8.dp).testTag(AppProfileTags.USER), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text(AccountClient.Profile(mapOf("name" to p?.user.orEmpty())).initials(), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleMedium)
            }
            Column {
                if (p != null) {
                    Text("Connected user", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Text(p.user.ifBlank { "(no name set in Cloud Account)" }, style = MaterialTheme.typography.titleMedium)
                    if (p.email.isNotBlank()) Text(p.email, style = MaterialTheme.typography.bodySmall)
                    Text("Cloud Account: linked", color = OK, style = MaterialTheme.typography.labelSmall)
                    if (p.accounts.isNotEmpty()) Text("accounts: " + p.accounts.joinToString(", "), style = MaterialTheme.typography.labelSmall)
                    if (p.services.isNotEmpty()) Text("services: " + p.services.joinToString(", "), style = MaterialTheme.typography.labelSmall)
                } else if (r == null) {
                    Text("Reading Cloud Account…", Modifier.testTag(AppProfileTags.STATE))
                } else {
                    Text("Not connected: ${r.reason}", Modifier.testTag(AppProfileTags.STATE), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileActions(embedded: Boolean, onRefresh: () -> Unit, onSync: () -> Unit, onOpenAccount: () -> Unit, onClose: () -> Unit) {
    // a FlowRow: four buttons are wider than a phone (the dialog form drew Close off screen in a Row); the data actions first, the way out after
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val btn = Modifier.height(32.dp)   // the dense 32dp button every Configs page holds
        val pad = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
        Button(onRefresh, btn.testTag(AppProfileTags.REFRESH), contentPadding = pad) { Text("Refresh") }
        OutlinedButton(onSync, btn.testTag(AppProfileTags.SYNC_NOW), contentPadding = pad) { Text("Sync now") }
        // [embedded] = the view is a page of the app (the SuperApp's Account strip), not a dialog over it: nothing to close, and the account page is where it already is.
        if (!embedded) OutlinedButton(onOpenAccount, btn.testTag(AppProfileTags.OPEN_ACCOUNT), contentPadding = pad) { Text("Cloud Account") }
        if (!embedded) OutlinedButton(onClose, btn.testTag(AppProfileTags.CLOSE), contentPadding = pad) { Text("Close") }
    }
}

/** Two different facts, never merged: the last credential Cloud Account handed over, and the last time Sync now ran here. */
@Composable
private fun SyncCard(p: AppProfileContract.Profile?, run: AppProfileSync.Run?, now: Long) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Sync state", style = MaterialTheme.typography.titleSmall)
            if (p != null) Text("Last synced: " + AppProfileFormat.synced(p, now), Modifier.testTag(AppProfileTags.SYNCED), style = MaterialTheme.typography.bodySmall)
            Text("Last sync run: " + (run?.let { AppProfileFormat.ago(it.atMs, now) + " · " + it.result } ?: "not run from this app yet"), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val OK = Color(0xFF2E7D32)

private fun stateColor(s: AppProfileContract.State): Color =
    when (s) { AppProfileContract.State.VALID -> OK; AppProfileContract.State.EXPIRED -> Color(0xFFEF6C00); AppProfileContract.State.MISSING -> Color(0xFFC62828) }

/** The credentials shared with this app as one table: status, id, kind, audience, expiry, fingerprint; a tap opens every other field. */
@Composable
private fun CredentialTable(p: AppProfileContract.Profile, now: Long, open: String, toggle: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Credentials shared with this app (${p.creds.size}); fingerprints only, a value is never shown.", style = MaterialTheme.typography.bodySmall)
            if (p.creds.isEmpty()) {
                Text("Cloud Account declares no credential for this app.", style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            Text(AppProfileContract.State.values().joinToString(" · ") { s -> "${p.creds.count { it.state == s }} ${s.word}" }, style = MaterialTheme.typography.titleSmall)
            val head = MaterialTheme.typography.labelSmall
            val dim = MaterialTheme.colorScheme.onSurfaceVariant
            Cells("STATUS", "ID", "KIND", head, dim, dim)
            Cells("AUDIENCE", "EXPIRY", "FINGERPRINT", head, dim, dim)
            for (c in p.creds) CredRow(c, now, c.id == open) { toggle(c.id) }
        }
    }
}

/** One line of the table: a fixed first column, the wide second one, the third. */
@Composable
private fun Cells(a: String, b: String, c: String, style: TextStyle, first: Color, rest: Color, firstTag: String = "", lastTag: String = "") {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(a, Modifier.weight(0.3f).then(if (firstTag.isEmpty()) Modifier else Modifier.testTag(firstTag)), color = first, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(b, Modifier.weight(0.4f), color = rest, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(c, Modifier.weight(0.3f).then(if (lastTag.isEmpty()) Modifier else Modifier.testTag(lastTag)), color = rest, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CredRow(c: AppProfileContract.Cred, now: Long, open: Boolean, onTap: () -> Unit) {
    val small = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    HorizontalDivider()
    Column(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onTap).testTag(AppProfileTags.card(c.id)), verticalArrangement = Arrangement.Center) {
        Cells(c.state.word.uppercase(), c.id, c.kind, small, stateColor(c.state), ink, firstTag = AppProfileTags.state(c.id))
        Cells(c.audience, AppProfileFormat.expiry(c.expiresMs, now), c.fingerprint.ifBlank { "none" }, small, dim, dim, lastTag = AppProfileTags.fingerprint(c.id))
        if (c.note.isNotBlank()) Text(c.note, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (open) for ((k, v) in AppProfileFormat.lines(c, now)) Text("$k: $v", style = small, color = ink)
    }
}

/** The Profile entry of every app's Settings menu: opens [AppProfileView] full screen instead of only launching Cloud Account. */
@Composable
public fun AppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) { AppProfileView(onClose, onOpenAccount) }
}
