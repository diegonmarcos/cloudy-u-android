package com.diegonmarcos.cloudstore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.appstore.StoreDensity
import com.diegonmarcos.superapp.core.StoreNotifyPrefs
import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataEndpoint
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataSchedule
import com.diegonmarcos.superapp.fleetdata.ui.FleetDataActivity

/**
 * Settings > Configs: a PAGE with its own top tabs, not a screen that is one thing. The tabs are the
 * build.json::ui.sections `settings` pages, drawn by MainActivity's strip like every other section's: the Store's own row
 * (Cloud | Phone | Torrent) above the fleet's default row (#2271), where Notifications and About are still drawn here.
 * [page] is the open one. All sizes read [StoreDensity]; the app is wrapped in KitDenseMaterial.
 */
object ConfigsPages {
    const val GENERAL = "general"
    const val NOTIFICATIONS = "notifications"
    const val PHONE = "phone"
    const val DATA = "data"
    const val TORRENT = "torrent"
    const val ABOUT = "about"

    /** Test tags: the open page's body, and a switch by what it flips. */
    fun body(page: String) = "configs_page_$page"
    fun notifySwitch(kind: StoreNotifyPrefs.Kind, channel: StoreNotifyPrefs.Channel) = "configs_notify_${StoreNotifyPrefs.key(kind, channel)}"
}

/** #2271 Notifications sits in the fleet's default row; the Store's own page (update checks, the kinds x channels matrix) is what it shows. */
fun registerStoreNotifications() {
    com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.register(
        com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab(ConfigsPages.NOTIFICATIONS, "Notifications", "notifications") { dark ->
            val pad = StoreDensity.dpValue(StoreDensity.S12).dp
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad), verticalArrangement = Arrangement.spacedBy(StoreDensity.dpValue(StoreDensity.S8).dp)) {
                NotificationsPage()
                com.diegonmarcos.superapp.fleetconfigs.FleetNotificationsSection(dark)
            }
        },
    )
}

@Composable
fun ConfigsPage(page: String, onAppConfigs: () -> Unit = {}) {
    // #2318 General is the fleet's shared page, under the Store's two rows (it scrolls itself).
    if (page == ConfigsPages.GENERAL) {
        val pad = StoreDensity.dpValue(StoreDensity.S12).dp
        Column(Modifier.fillMaxSize().testTag(ConfigsPages.body(page))) {
            Column(Modifier.padding(horizontal = pad)) { FleetAccessRow(); ShellBrokerRow() }
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(page, onAppConfigs = onAppConfigs)
            }
        }
        return
    }
    // #1630 the fleet-default tail pages (Agents, Perms, Logcat, X-Ray App) are libs:ui-nav-bars' and scroll themselves; About stays the Store's own.
    if (page == "perms" || com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.isOptInTail(page)) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().testTag(ConfigsPages.body(page))) {
            com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(page)
        }
        return
    }
    val pad = StoreDensity.dpValue(StoreDensity.S12).dp
    // #1512 every page is a column this host scrolls.
    Column(
        Modifier.fillMaxSize().testTag(ConfigsPages.body(page)).verticalScroll(rememberScrollState()).padding(pad),
        verticalArrangement = Arrangement.spacedBy(StoreDensity.dpValue(StoreDensity.S8).dp),
    ) {
        when (page) {
            ConfigsPages.PHONE -> PhonePage()
            ConfigsPages.DATA -> DataPage()
            ConfigsPages.TORRENT -> TorrentConfigPage()
            ConfigsPages.ABOUT -> AboutPage()
            else -> DataPage()
        }
    }
}

@Composable internal fun Head(text: String) = Text(text, fontSize = StoreDensity.T_TITLE.sp, color = MaterialTheme.colorScheme.onSurface)
@Composable internal fun Note(text: String) = Text(text, fontSize = StoreDensity.T_CAPTION.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable internal fun Body(text: String) = Text(text, fontSize = StoreDensity.T_BODY.sp, color = MaterialTheme.colorScheme.onSurface)

@Composable
internal fun SwitchRow(label: String, sub: String?, on: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) { Body(label); if (sub != null) Note(sub) }
        Switch(on, onChange, Modifier.testTag(tag))
    }
}

// ── Phone ─────────────────────────────────────────────────────────────────────────────────────────────

/** How this phone takes updates (the silent-update switch and what the phone can do with it). */
@Composable
private fun PhonePage() {
    SilentUpdatesCard()
    Note("Silent installs and the self-update run through the ADB shell of Cloud C3 Webserver (the APK is streamed over its stdin door), under this app's own allowlist entry.")
}

// ── Notifications ─────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun NotificationsPage() {
    val ctx = LocalContext.current
    UpdateChecksCard()   // #1078
    Head("Store notifications")
    Note("What Cloud Store tells you, and where. Each kind has a switch for the system notification and one for the in-app feed.")
    StoreNotifyPrefs.Kind.values().forEach { kind ->
        Body(kind.label)
        Note(kind.blurb)
        StoreNotifyPrefs.Channel.values().forEach { ch ->
            var on by remember(kind, ch) { mutableStateOf(StoreNotifyPrefs.allows(StoreNotifyPrefs.off(ctx), kind, ch)) }
            SwitchRow(ch.label, null, on, ConfigsPages.notifySwitch(kind, ch)) { on = it; StoreNotifyPrefs.set(ctx, kind, ch, it) }
        }
    }
}

// ── About ─────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun AboutPage() {
    val ctx = LocalContext.current
    val info = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull() }
    Head(ctx.getString(R.string.app_name))
    Body("Version ${info?.versionName ?: BuildConfig.VERSION_NAME}")
    Note("Build ${BuildConfig.GIT_SHORT_SHA}  ·  ${BuildConfig.BUILD_TIMESTAMP}")
    Note(ctx.packageName)
    Head("Navigation")
    com.diegonmarcos.superapp.navbartop2.NavModeConfigCard(MainActivity.NAV.sections)
    Head("Licence")
    Body("Part of the Cloud constellation (diegonmarcos/cloudy-u-android).")
    Note("The licence of every file and the attribution for the open-source components built in (Shizuku API, libadb-android, BouncyCastle, AndroidX, Compose) are in LICENSING.md and licenses/inventory.json in the repository.")
}

// ── Data (#1547) ─────────────────────────────────────────────────────────────

/** The fleet data this provider serves (authority cloud.store.data): what it holds, when it last synced, and the browser (tree, JSON viewer, sync, consumers, diff). */
@Composable
private fun DataPage() {
    val ctx = LocalContext.current
    val ep = remember { FleetDataEndpoint.of(ctx, FleetDataRouting.STORE) }
    val held = remember { ep.store.list().size }
    val st = remember { ep.status() }
    Head("Fleet data")
    Note("Cloud Store serves the engine defaults and reference data every fleet app reads at runtime. Nothing here is baked into an APK.")
    Body("$held datasets held" + if (st != null) ", ${st.failed.size} failed in the last sync" else ", not synced yet")
    Button(onClick = { FleetDataActivity.open(ctx, FleetDataRouting.STORE) }) { Text("Open the data browser") }
    Button(onClick = { FleetDataSchedule.syncNow(ctx, FleetDataRouting.STORE) }) { Text("Sync now") }
}
