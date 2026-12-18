package com.diegonmarcos.superapp.accountpage

import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.bottomnav.AppProfileView
import com.diegonmarcos.superapp.ui.LauncherPalette
import com.diegonmarcos.superapp.uikit.GroupTitle
import com.diegonmarcos.superapp.uikit.KitAction
import com.diegonmarcos.superapp.uikit.KitActionBar
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitListRow
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.KitStatusBanner
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Cloud Account as a Cloud SuperApp page: Setup > Apps > Account (page:config/profile). Three declared pages under it, drawn by the shared
 * strip (build.json: `profile` declares `tabs` [profile-connect, profile-sync, profile-credentials]; no tab or chip row of its own here):
 *  - Connect: the identities and providers of Cloud Me > Profile > Connect, read over IPC (profile.connect.state), actions through profile.connect.run;
 *  - Sync: the per-app secrets and configs state of Cloud Me > Profile > Sync (profile.sync.state), Sync All / Dry run / Push / Pull through profile.sync.run.
 *  - Profile (#2140): the shared in-app credential Profile (AppProfileView, embedded), the same page every other app shows.
 * Cloud Me owns the data. Each view paints its cache at once with an "as of" stamp, then refreshes; a failure shows Cloud Me's real reason.
 */
class AccountPageFragment : KitComposeFragment() {
    override fun palette() = LauncherPalette.kit(requireContext())

    @Composable
    override fun Content() {
        val client = remember { AccountPageData.client(requireContext()) }
        when (requireArguments().getString(ARG_PAGE)) {
            AccountPageModel.PAGE_SYNC -> SyncView(client)
            // #2140 P3 the one shared Profile of every app (libs:bottomnav), drawn as a page of this strip: nothing to close, the account pages are its siblings.
            AccountPageModel.PAGE_PROFILE -> AppProfileView(onClose = {}, onOpenAccount = {}, embedded = true)
            else -> ConnectView(client)
        }
    }

    companion object {
        private const val ARG_PAGE = "page"
        fun newInstance(pageId: String) = AccountPageFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, pageId) } }
    }
}

private val pageModifier = Modifier.fillMaxWidth().padding(16.dp)

/** Cloud Me is not installed: the clear message and the install action (the old app's "Cloud Me is not installed" line). */
@Composable
private fun NotInstalled(failure: AccountIpc.Failure, page: String) {
    val ctx = LocalContext.current
    var note by remember { mutableStateOf("") }
    KitStatusBanner(failure.reason, KitState.BAD, tag = "account:not-installed:$page")
    KitActionBar(listOf(KitAction("Install Cloud Me", "account:install-cloud-me") { note = AccountPageData.installCloudMe(ctx) }))
    if (note.isNotBlank()) Text(note, color = LocalKitPalette.current.textSecondary, modifier = Modifier.testTag("account:install-note"))
}

@Composable
private fun LinkRow(caption: String, target: String, tag: String) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    KitListRow(caption, tag = tag, onClick = {
        if (!AccountPageData.openLink(ctx, target)) Toast.makeText(ctx, AccountPageModel.MISSING, Toast.LENGTH_SHORT).show()
    }, trailing = { Text("Open", color = p.accent) })
}

@Composable
private fun ConnectView(client: AccountIpc.Client) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<AccountIpc.Result<AccountIpc.ConnectState>?>(client.cachedConnect()) }
    var busy by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<Pair<String, KitState>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { result = withContext(Dispatchers.IO) { client.connectState(refresh = true) } }

    fun run(provider: String, action: String) {
        busy = "$provider:$action"; note = "Running ${AccountPageModel.actionLabel(action)} on $provider" to KitState.BUSY
        scope.launch {
            val r = withContext(Dispatchers.IO) { client.connectRun(provider, action) }
            busy = ""
            note = when (r) {
                is AccountIpc.Run.Done -> { reload++; "$provider: ${AccountPageModel.actionLabel(action)} done" to KitState.OK }
                is AccountIpc.Run.Open -> {
                    if (!AccountPageData.launch(ctx, r.ui)) "$provider needs Cloud Me's screen and it did not open" to KitState.BAD
                    else "$provider continues in Cloud Me" to KitState.IDLE
                }
                is AccountIpc.Run.Err -> "$provider: ${AccountPageModel.actionLabel(action)} failed, ${r.failure.reason}" to KitState.BAD
            }
        }
    }

    Column(pageModifier.verticalScroll(rememberScrollState()).testTag("account:connect"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val r = result) {
            null -> KitStatusBanner("Asking Cloud Me", KitState.BUSY, tag = "account:connect:loading")
            is AccountIpc.Result.Err -> {
                if (r.failure.why == AccountIpc.Why.NOT_INSTALLED) NotInstalled(r.failure, "connect")
                else KitStatusBanner(r.failure.reason, KitState.BAD, tag = "account:connect:error", action = KitAction("Retry", "account:retry") { reload++ })
            }
            is AccountIpc.Result.Ok -> {
                val s = r.value
                val (line, st) = AccountPageModel.banner(s.asOf, r.fromCache, r.cachedAtMs, r.staleReason)
                KitStatusBanner(line, st, tag = "account:connect:asof", action = KitAction("Refresh", "account:refresh") { reload++ })
                note?.let { KitStatusBanner(it.first, it.second, tag = "account:connect:note") }
                GroupTitle("Providers")
                if (s.providers.isEmpty()) Text("Cloud Me lists no providers yet.", color = LocalKitPalette.current.textSecondary)
                s.providers.forEach { pr ->
                    KitCard(Modifier.testTag("account:provider:${pr.provider}")) {
                        KitListRow(pr.label.ifBlank { pr.provider }, secondary = AccountPageModel.providerSecondary(pr.kind, pr.reason, pr.ids),
                            pill = pr.status.ifBlank { "unknown" } to AccountPageModel.stateOf(pr.status), tag = "provider:${pr.provider}")
                        if (pr.actions.isNotEmpty()) KitActionBar(pr.actions.map { a ->
                            KitAction(AccountPageModel.actionLabel(a), "account:action:${pr.provider}:$a", enabled = busy.isEmpty()) { run(pr.provider, a) }
                        }, filledFirst = false)
                    }
                }
                GroupTitle("Identities")
                if (s.identities.isEmpty()) Text("No identity is proved yet.", color = LocalKitPalette.current.textSecondary)
                s.identities.forEach { i ->
                    KitListRow(i.label.ifBlank { i.id }, secondary = AccountPageModel.identitySecondary(i), leading = i.provider.take(1).uppercase(),
                        tag = "identity:${i.provider}:${i.id}")
                }
            }
        }
        GroupTitle("Cloud Me")
        LinkRow(AccountPageModel.CONNECT_CAPTION, AccountPageModel.CONNECT_TARGET, "account:connect-link")
    }
}

@Composable
private fun SyncView(client: AccountIpc.Client) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<AccountIpc.Result<AccountIpc.SyncState>?>(client.cachedSync()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Pair<String, KitState>?>(null) }
    var report by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { result = withContext(Dispatchers.IO) { client.syncState(refresh = true) } }

    fun run(scopeId: String, app: String?, kind: String, mode: String) {
        busy = true; note = "Running ${AccountPageModel.actionLabel(mode)}${app?.let { " on $it" }.orEmpty()}" to KitState.BUSY
        scope.launch {
            val r = withContext(Dispatchers.IO) { client.syncRun(scopeId, app, kind, mode) }
            busy = false
            note = when (r) {
                is AccountIpc.Run.Done -> { report = AccountIpc.reportLines(r.body).joinToString("\n"); if (mode != "dryRun") reload++; "${AccountPageModel.actionLabel(mode)} done" to KitState.OK }
                is AccountIpc.Run.Open -> "Cloud Me needs its own screen for this" to KitState.WARN
                is AccountIpc.Run.Err -> "${AccountPageModel.actionLabel(mode)} failed, ${r.failure.reason}" to KitState.BAD
            }
        }
    }

    Column(pageModifier.verticalScroll(rememberScrollState()).testTag("account:sync"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val r = result) {
            null -> KitStatusBanner("Asking Cloud Me", KitState.BUSY, tag = "account:sync:loading")
            is AccountIpc.Result.Err -> {
                if (r.failure.why == AccountIpc.Why.NOT_INSTALLED) NotInstalled(r.failure, "sync")
                else KitStatusBanner(r.failure.reason, KitState.BAD, tag = "account:sync:error", action = KitAction("Retry", "account:retry") { reload++ })
            }
            is AccountIpc.Result.Ok -> {
                val s = r.value
                val (line, st) = AccountPageModel.banner(s.asOf, r.fromCache, r.cachedAtMs, r.staleReason)
                KitStatusBanner(line, st, tag = "account:sync:asof", action = KitAction("Refresh", "account:refresh") { reload++ })
                note?.let { KitStatusBanner(it.first, it.second, tag = "account:sync:note") }
                GroupTitle("All apps: secrets and configs")
                KitActionBar(listOf(
                    KitAction("Sync All", "account:sync-all", !busy) { run("all", null, "both", "sync") },
                    KitAction("Dry run", "account:dry-run", !busy) { run("all", null, "both", "dryRun") },
                    KitAction("Push", "account:push", !busy) { run("all", null, "both", "push") },
                    KitAction("Pull", "account:pull", !busy) { run("all", null, "both", "pull") },
                ))
                GroupTitle("Apps")
                if (s.apps.isEmpty()) Text("Cloud Me lists no apps to sync yet.", color = LocalKitPalette.current.textSecondary)
                s.apps.forEach { a ->
                    KitCard(Modifier.testTag("account:app:${a.app}")) {
                        val sec = AccountPageModel.stateOf(a.secrets.state); val cfg = AccountPageModel.stateOf(a.configs.state)
                        KitListRow(a.label.ifBlank { a.app }, secondary = AccountPageModel.sideLine("secrets", a.secrets) + "\n" + AccountPageModel.sideLine("configs", a.configs),
                            pill = listOf(a.secrets.state, a.configs.state).firstOrNull { it.isNotBlank() }.orEmpty().ifBlank { "unknown" } to AccountPageModel.worst(sec, cfg),
                            tag = "app:${a.app}")
                        KitActionBar(listOf(
                            KitAction("Sync", "account:sync:${a.app}", !busy) { run("app", a.app, "both", "sync") },
                            KitAction("Dry run", "account:dry-run:${a.app}", !busy) { run("app", a.app, "both", "dryRun") },
                            KitAction("Secrets", "account:sync-secrets:${a.app}", !busy) { run("app", a.app, "secrets", "sync") },
                            KitAction("Configs", "account:sync-configs:${a.app}", !busy) { run("app", a.app, "configs", "sync") },
                        ), filledFirst = false)
                    }
                }
                val last = if (report.isNotBlank()) report else s.lastReport
                if (last.isNotBlank()) {
                    GroupTitle(if (report.isNotBlank()) "Report" else "Last report")
                    KitCard(Modifier.testTag("account:report")) { Text(last, color = LocalKitPalette.current.textSecondary) }
                }
            }
        }
        GroupTitle("Cloud Me")
        LinkRow(AccountPageModel.SYNC_CAPTION, AccountPageModel.SYNC_TARGET, "account:sync-link")
    }
}
