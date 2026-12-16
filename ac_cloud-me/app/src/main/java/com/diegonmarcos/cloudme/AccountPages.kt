package com.diegonmarcos.cloudme

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudaccount.ShellBrokerPanel
import com.diegonmarcos.cloudaccount.ShellBrokerPanelActions
import com.diegonmarcos.cloudaccount.hub.AppProfilesPage
import com.diegonmarcos.cloudaccount.hub.ConnectionsPage
import com.diegonmarcos.cloudaccount.hub.DriveSetupPage
import com.diegonmarcos.cloudaccount.hub.FleetServicesSetupPage
import com.diegonmarcos.cloudaccount.hub.ImportPage
import com.diegonmarcos.cloudaccount.hub.SecretsProvidersPage
import com.diegonmarcos.cloudaccount.hub.TokensPage
import com.diegonmarcos.superapp.accountui.AccountUi
import com.diegonmarcos.superapp.accountui.AccountUiPage
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.fleetconfigs.ConfigsCard
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRow
import com.diegonmarcos.superapp.fleetconfigs.ConfigsTable
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import com.diegonmarcos.superapp.fleetdata.ui.FleetDataPage
import com.diegonmarcos.superapp.profile.VaultSourcePage
import com.diegonmarcos.superapp.profile.AccountConnectPage
import com.diegonmarcos.superapp.profile.AccountPermsPage
import com.diegonmarcos.superapp.profile.AccountSettingsPage
import com.diegonmarcos.superapp.profile.AuthProvidersPage
import com.diegonmarcos.superapp.profile.ActivityPage
import com.diegonmarcos.superapp.profile.AccountModel
import com.diegonmarcos.superapp.profile.FleetSetupTab
import com.diegonmarcos.superapp.profile.ProfilesDevicesPage
import com.diegonmarcos.superapp.profile.ProfilesDiffPage
import com.diegonmarcos.superapp.profile.ProfilesWorkingPage
import com.diegonmarcos.superapp.profile.BackupsPage
import com.diegonmarcos.superapp.profile.ConnectionsTab
import com.diegonmarcos.superapp.profile.DevicesMeshPage
import com.diegonmarcos.superapp.profile.FleetEndpointsPage
import com.diegonmarcos.superapp.profile.GrantsTab
import com.diegonmarcos.superapp.profile.SecretsTab
import com.diegonmarcos.superapp.themebg.ThemeBackground
import org.json.JSONObject

/**
 * #2091 P6 / P5 / P4 Cloud Account's pages, drawn natively in Cloud Me: the fragment `account_page` with a `page` key names which one
 * (Provider keys, Fleet keys, Tokens, Grants, Import under Secrets; Mesh, Peer Control, Backup, Setup under Devices; Drift, Sync now, Health,
 * Activity and Fleet Data under Profile > Sync; Sign-in providers, Sign in and Settings under Profile > Connect > Sign-in; Drive under Drive connections). The pages ARE libs:account's composables (the same code Cloud Account draws; there is no second copy), over THIS
 * app's stores (it owns the credential stores since the migration). A page that holds sub-pages draws them as a second strip, as Cloud Account did.
 */
@Composable
fun AccountPageScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val target = LocalMeTarget.current
    val go: (String, String) -> Unit = { s, p -> target(if (s == "vault" || s == "secrets") "page:secrets/acct-keys" else "page:me-profile/connect") }
    // the picker of Import and Backup > Bundle: the system document chooser, its text handed back
    var pending by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb = pending; pending = null
        if (uri != null && cb != null) cb(ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty())
    }
    var exporting by remember { mutableStateOf<Pair<String, String>?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val e = exporting; exporting = null
        if (uri != null && e != null) ctx.contentResolver.openOutputStream(uri)?.use { it.write(e.second.toByteArray()) }
    }
    val pickText: ((String) -> Unit) -> Unit = { onText -> pending = onText; picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
    val links = remember(decl) { decl.optJSONArray("links")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty() }
    Column(modifier.fillMaxSize().testTag("me:account-page:" + decl.optString("page"))) {
      Box(Modifier.weight(1f).fillMaxWidth()) {
        when (decl.optString("page")) {
            "providers" -> SecretsProvidersPage(go)
            "keys" -> SecretsTab(openVault = { target("extapp:cloud-vault") })
            "tokens" -> TokensPage()
            "grants" -> GrantsTab()
            "import" -> ImportPage(pickText)
            "mesh" -> DevicesMeshPage()
            "peer-control" -> PeerRows(decl)
            "backup" -> Tabbed(listOf(
                AccountTab("databases", "Databases") { BackupsPage() },
                AccountTab("bundle", "Bundle") { ConnectionsTab(pickBundle = pickText, export = { name, text -> exporting = name to text; exporter.launch(name) }) },
                AccountTab("me", "Me") { AccountUiPage(AccountUi.PERSONAL, "me", go) },
            ))
            "setup" -> Tabbed(listOf(
                AccountTab("services", "Services") { FleetServicesSetupPage() },
                AccountTab("perms", "Perms") { AccountPermsPage(go) },
                AccountTab("adb-shell", "ADB Shell") {
                    // #1682 ADB lives in Cloud C3 Webserver: entering this page opens the owner's ADB Shell page once; the status panel stays.
                    var opened by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(opened) { if (!opened) { opened = true; ShellBrokerPanelActions.openOwnerAdbPage(ctx) } }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { ShellBrokerPanel() }
                },
            ))
            // #2153 Profile > Sync detail views: each page that was a second strip (Drift: Per app | Files | Working | Diff; Sync now: Push | Import configs; Health: Connections | Apps |
            // Endpoints; Activity: Activity | Fleet Data) is now a view of its own, opened from a row of the Sync tab, so no strip sits inside a page
            "drift" -> SyncDriftEngine(decl)
            "drift_files" -> ProfilesDevicesPage()
            "drift_working" -> ProfilesWorkingPage()
            "drift_diff" -> ProfilesDiffPage(AccountModel.get(ctx))
            "push" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { FleetSetupTab(AccountModel.get(ctx)) }
            "import_configs" -> HostedFragment("me:sync:import-configs", Modifier.fillMaxSize()) { com.diegonmarcos.superapp.settings.ImportConfigsFragment() }
            "health_connections" -> ConnectionsPage(go)
            "health_apps" -> AppProfilesPage()
            "health_endpoints" -> FleetEndpointsPage()
            // #2091 Profile > Sync > Activity: the on-device log, and Fleet Data (Cloud Account's old Activity > Fleet Data) beside it. The Fleet Data page
            // browses THIS app's own endpoint over the declared account authority (App.kt registers its source): the same libs:fleet-data-ui page and the
            // same tiers 1-2 from the same authenticated route, with Cloud Me's vault bearer.
            "activity" -> ActivityPage()
            "fleet_data" -> FleetDataPage(FleetDataRouting.ACCOUNT, Modifier.fillMaxSize())
            // #2091 Profile > Connect > Sign-in: Cloud Account's old Connect pages, run here because Cloud Me is the sign-in owner (SignInOwner.isOwner)
            // #2153 the Providers and Sign-in providers pages are ONE list, the Connect tab (ProfileTabs.kt); a row opens this view for ONE provider (the detail argument names its family): its sign-in ways
            "signin_hub" -> AuthProvidersPage(LocalProfileDetailArg.current)
            "signin" -> AccountConnectPage()
            // #2080 R1b Profile > Connect > Vault source: the explicit source selector, the Active source card, the folder picker and Fetch now
            "vault_source" -> VaultSourcePage()
            "signin_settings" -> AccountSettingsPage("${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHORT_SHA} · built ${BuildConfig.BUILD_TIMESTAMP}")
            // #2091 Profile > Connect > Drive connections > Drive: the credential and mount definitions (rclone remotes, git ssh, mounts), Cloud Account's old Connect > Drive
            "drive" -> DriveSetupPage()
            else -> Column(Modifier.padding(16.dp)) { androidx.compose.material3.Text("Unknown account page: " + decl.optString("page")) }
        }
      }
      // what is still Cloud Account's (a link, never hidden): the declared `links` of the page
      if (links.isNotEmpty()) {
        val c = ThemeBackground.colors(true)
        ConfigsCard("Still in Cloud Account", c, Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            links.forEach { l -> ConfigsRow(l.optString("label"), "opens in Cloud Account", c, Modifier.testTag("me:account-page:link:" + l.optString("label")), onClick = { target(l.optString("target")) }) }
        }
      }
    }
}

/** One sub-page of a page: its id, its label and what it draws. */
internal class AccountTab(val id: String, val label: String, val content: @Composable () -> Unit)

/** A page with sub-pages: the second strip of the Cloud Account page, then the chosen one. */
@Composable
internal fun Tabbed(tabs: List<AccountTab>, modifier: Modifier = Modifier) {
    var sel by rememberSaveable { mutableStateOf(tabs.first().id) }
    Column(modifier.fillMaxSize()) {
        NavBarTopSecondRow(
            pages = tabs.map { NavPage(it.id, it.label, "tune") }, selectedId = sel,
            onSelect = { p -> sel = p.id }, modifier = Modifier.testTag("me:account-page:strip"), dark = true, underTopChrome = false,
        )
        Box(Modifier.weight(1f)) { tabs.firstOrNull { it.id == sel }?.content?.invoke() }
    }
}

/**
 * Devices > Peer Control: the peers the page file declares (`rows`: title, caption, state ok | warn | bad). Cloud Account's page was sample data
 * only (it said so in its own declaration: no live peer-control source exists yet), and so is this one: it says so on screen and invents nothing.
 */
@Composable
private fun PeerRows(decl: JSONObject) {
    val c = ThemeBackground.colors(true)
    val rows = remember(decl) {
        val a = decl.optJSONArray("rows") ?: org.json.JSONArray()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { listOf(it.optString("title"), it.optString("state"), it.optString("caption")) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ConfigsCard("Peer Control", c) {
            com.diegonmarcos.superapp.fleetconfigs.ConfigsSubheading(decl.optString("body"), c)
            ConfigsTable(listOf("Peer", "State", "Note"), rows, c)
        }
    }
}
