package com.diegonmarcos.superapp.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.AppProfileFormat
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.uikit.KitAction
import com.diegonmarcos.superapp.uikit.KitActionBar
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.KitStatusBanner
import com.diegonmarcos.superapp.uikit.LocalKitPalette

object CredentialInventoryTags {
    const val CONNECT = "inventory:connect"
    const val DRIFT = "inventory:drift"
    const val EXPOSURE = "inventory:exposure"
    const val SYNC_ALL = "inventory:sync:all"
    fun card(id: String) = "inventory:cred:$id"
    fun sync(pkg: String) = "inventory:sync:$pkg"
}

/** The fields every credential card carries on Connect, Sync and Cloud Me's Profile: the shared list, so no page shows fewer than the app's own Profile. */
object CredentialInventory {
    /** Cloud Account reads its own vault; any other host (Cloud Me) asks Cloud Account over the provider and gets metadata only. Empty profile when it cannot answer. */
    fun profile(ctx: android.content.Context): AppProfileContract.Profile =
        if (ctx.packageName == AppCredentialsContract.ACCOUNT_PACKAGE) AppProfileBuilder.build(ctx, AccountVault(ctx), ctx.packageName, all = true)
        else com.diegonmarcos.superapp.fleetendpoints.android.AccountClient.appProfile(ctx, all = true).profile
            ?: AppProfileContract.Profile("", "", emptyList(), emptyList(), emptyList(), 0)

    /** What the private vault exposes to this device and user, by kind: counts only, never a value. */
    fun exposure(p: AppProfileContract.Profile): List<Pair<String, String>> {
        val filed = p.creds.filter { it.state != AppProfileContract.State.MISSING }
        return listOf(
            "user" to p.user.ifBlank { "(no name set)" },
            "credentials filed" to "${filed.size} of ${p.creds.size} declared",
            "tokens" to filed.count { it.kind == "token" }.toString(),
            "keys" to filed.count { it.kind == "key" }.toString(),
            "passwords and secrets" to filed.count { it.kind == "password" || it.kind == "secret" }.toString(),
            "expired" to p.creds.count { it.state == AppProfileContract.State.EXPIRED }.toString(),
            "handed to apps" to p.creds.flatMap { it.receivers }.distinct().size.toString(),
        )
    }
}

@Composable
private fun CredentialCard(c: AppProfileContract.Cred, now: Long) {
    val p = LocalKitPalette.current
    KitCard(Modifier.testTag(CredentialInventoryTags.card(c.id))) {
        Text(c.label + " · " + c.state.word, color = p.textPrimary, style = MaterialTheme.typography.titleSmall)
        for ((k, v) in AppProfileFormat.lines(c, now)) if (k != "name" && k != "state")
            Text("$k: $v", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        if (c.note.isNotBlank()) Text(c.note, color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

/** Cloud Account > Connect: WHICH user is connected, its accounts, the services reachable, and its tokens and keys with their metadata (fingerprints only). */
@Composable
fun ConnectInventoryPanel() {
    val ctx = LocalContext.current
    if (!SignInOwner.isOwner(ctx)) return
    val prof = remember { CredentialInventory.profile(ctx) }
    val now = System.currentTimeMillis()
    KitSectionHeader("Connected user", "", eyebrow = true)
    Column(Modifier.testTag(CredentialInventoryTags.CONNECT), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val connected = prof.user.isNotBlank() || prof.email.isNotBlank() || prof.creds.any { it.state != AppProfileContract.State.MISSING }
        KitStatusBanner(if (connected) "Connected as ${prof.user.ifBlank { prof.email }.ifBlank { "this device" }}" else "No user connected: fill the profile or file a credential",
            if (connected) KitState.OK else KitState.WARN, tag = "inventory:user")
        KitCard {
            val p = LocalKitPalette.current
            Text("name: ${prof.user.ifBlank { "-" }} · email: ${prof.email.ifBlank { "-" }}", color = p.textPrimary, style = MaterialTheme.typography.bodySmall)
            Text("accounts (${prof.accounts.size}): ${prof.accounts.joinToString(", ").ifBlank { "none" }}", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
            Text("services with access (${prof.services.size}): ${prof.services.joinToString(", ").ifBlank { "none" }}", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
            Text("last synced: ${AppProfileFormat.ago(prof.syncedMs, now)}", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        for (c in prof.creds) CredentialCard(c, now)
    }
}

/** Cloud Account > Sync: what the vault declares vs what each app holds (missing, stale, extra, expired), with Sync per app and for all. */
@Composable
fun CredentialDriftPanel() {
    val ctx = LocalContext.current
    if (!SignInOwner.isOwner(ctx)) return
    val p = LocalKitPalette.current
    val vault = remember { AccountVault(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    var said by remember { mutableStateOf("") }
    val rows = remember(tick) { AppProfileBuilder.drift(vault) }
    val byApp = rows.groupBy { it.app }
    KitSectionHeader("Credential drift", "", eyebrow = true)
    Column(Modifier.testTag(CredentialInventoryTags.DRIFT), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (said.isNotBlank()) KitStatusBanner(said, KitState.IDLE, tag = "inventory:said")
        val counts = AppProfileContract.Drift.values().joinToString(" · ") { k -> "${k.word} ${rows.count { it.kind == k }}" }
        KitStatusBanner(if (rows.isEmpty()) "No drift: every app holds what the vault declares" else "Drift: $counts", if (rows.isEmpty()) KitState.OK else KitState.WARN, tag = "inventory:count",
            action = if (rows.isEmpty()) null else KitAction("Sync all", CredentialInventoryTags.SYNC_ALL) { said = "sync all: ${AppProfileBuilder.sync(vault, null)} change(s); an app takes the value when it reads it"; tick++ })
        for ((app, list) in byApp) KitCard {
            Text(app, color = p.textPrimary, style = MaterialTheme.typography.titleSmall)
            for (r in list) Text("${r.kind.word}: ${r.id} - ${r.detail}", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
            KitActionBar(listOf(KitAction("Sync $app", CredentialInventoryTags.sync(app)) { said = "sync $app: ${AppProfileBuilder.sync(vault, app)} change(s); the app takes the value when it reads it"; tick++ }))
        }
    }
}

/** Cloud Me > Profile > Connect > Vault source: what of the private vault is exposed to this device and user (counts and fingerprints, never a value). */
@Composable
fun VaultExposureCard() {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val prof = remember { CredentialInventory.profile(ctx) }
    KitCard(Modifier.testTag(CredentialInventoryTags.EXPOSURE)) {
        Text("Exposure of the private vault", color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
        for ((k, v) in CredentialInventory.exposure(prof)) Text("$k: $v", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        for (c in prof.creds.filter { it.fingerprint.isNotBlank() }) Text("${c.id} · ${c.fingerprint} · ${c.state.word} · to ${c.receivers.joinToString(", ").ifBlank { "no app yet" }}", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        Text("Get the private repos below: clone through the declared git forge (Gitea on the oci-apps mesh host) or mount the Cloud Drive shared drive that holds them.", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
    }
}
