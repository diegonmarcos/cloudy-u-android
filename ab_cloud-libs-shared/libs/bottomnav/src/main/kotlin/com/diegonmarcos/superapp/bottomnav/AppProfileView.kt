package com.diegonmarcos.superapp.bottomnav

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

public object AppProfileTags {
    public const val ROOT: String = "appprofile:root"
    public const val USER: String = "appprofile:user"
    public const val STATE: String = "appprofile:state"
    public const val SYNCED: String = "appprofile:synced"
    public const val REFRESH: String = "appprofile:refresh"
    public const val OPEN_ACCOUNT: String = "appprofile:open-account"
    public const val CLOSE: String = "appprofile:close"
    public const val SYNC_NOW: String = "appprofile:sync-now"
    public const val SYNC_LINE: String = "appprofile:sync-line"
    public fun card(id: String): String = "appprofile:cred:$id"
    public fun fingerprint(id: String): String = "appprofile:fp:$id"
    public fun state(id: String): String = "appprofile:state:$id"
}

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
@OptIn(ExperimentalLayoutApi::class)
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
    var syncLine by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(tick) { result = withContext(Dispatchers.IO) { source(ctx) } }
    val r = result
    val t = now()
    Surface(Modifier.fillMaxSize().testTag(AppProfileTags.ROOT), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Profile", style = MaterialTheme.typography.headlineSmall)
            val p = r?.profile
            when {
                r == null -> Text("Reading Cloud Account…", Modifier.testTag(AppProfileTags.STATE))
                p == null -> Text("Not connected: ${r.reason}", Modifier.testTag(AppProfileTags.STATE), color = MaterialTheme.colorScheme.error)
                else -> {
                    Text("Connected user: ${p.user.ifBlank { "(no name set in Cloud Account)" }}" + if (p.email.isNotBlank()) " · ${p.email}" else "", Modifier.testTag(AppProfileTags.USER))
                    Text("Last synced: ${AppProfileFormat.ago(p.syncedMs, t)}", Modifier.testTag(AppProfileTags.SYNCED))
                    Text("Credentials shared with this app (${p.creds.size}); fingerprints only, a value is never shown.", style = MaterialTheme.typography.bodySmall)
                    if (p.creds.isEmpty()) Text("Cloud Account declares no credential for this app.")
                    for (c in p.creds) CredCard(c, t)
                }
            }
            if (syncLine.isNotBlank()) Text(syncLine, Modifier.testTag(AppProfileTags.SYNC_LINE), style = MaterialTheme.typography.bodySmall)
            // a FlowRow: four buttons are wider than a phone (the dialog form drew Close off screen in a Row)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val btn = if (embedded) Modifier.height(32.dp) else Modifier   // a page of the SuperApp draws the dense 32dp button every Configs page holds
                val pad = if (embedded) PaddingValues(horizontal = 12.dp, vertical = 0.dp) else ButtonDefaults.ContentPadding
                Button({ result = null; tick++ }, btn.testTag(AppProfileTags.REFRESH), contentPadding = pad) { Text("Refresh") }
                OutlinedButton({ scope.launch { syncLine = "syncing…"; syncLine = withContext(Dispatchers.IO) { AppProfileSync.run(ctx, p?.let { AppProfileSync.declared(it) }.orEmpty()) }.entries.joinToString("; ") { (k, v) -> "$k: $v" }.ifBlank { "nothing declared" }; result = null; tick++ } },
                    btn.testTag(AppProfileTags.SYNC_NOW), contentPadding = pad) { Text("Sync now") }
                // [embedded] = the view is a page of the app (the SuperApp's Account strip), not a dialog over it: nothing to close, and the account page is where it already is.
                if (!embedded) OutlinedButton(onOpenAccount, Modifier.testTag(AppProfileTags.OPEN_ACCOUNT)) { Text("Cloud Account") }
                if (!embedded) OutlinedButton(onClose, Modifier.testTag(AppProfileTags.CLOSE)) { Text("Close") }
            }
        }
    }
}

@Composable
private fun CredCard(c: AppProfileContract.Cred, now: Long) {
    val color = when (c.state) { AppProfileContract.State.VALID -> Color(0xFF2E7D32); AppProfileContract.State.EXPIRED -> Color(0xFFEF6C00); AppProfileContract.State.MISSING -> Color(0xFFC62828) }
    Card(Modifier.fillMaxWidth().testTag(AppProfileTags.card(c.id))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(c.label + " · " + c.state.word.uppercase(), color = color, style = MaterialTheme.typography.titleSmall, modifier = Modifier.testTag(AppProfileTags.state(c.id)))
            for ((k, v) in AppProfileFormat.lines(c, now)) if (k != "name" && k != "state")
                Text("$k: $v", style = MaterialTheme.typography.bodySmall, modifier = if (k == "fingerprint") Modifier.testTag(AppProfileTags.fingerprint(c.id)) else Modifier)
            if (c.note.isNotBlank()) Text(c.note, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The Profile entry of every app's Settings menu: opens [AppProfileView] full screen instead of only launching Cloud Account. */
@Composable
public fun AppProfileDialog(onClose: () -> Unit, onOpenAccount: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) { AppProfileView(onClose, onOpenAccount) }
}
