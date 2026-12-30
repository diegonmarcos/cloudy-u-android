package com.diegonmarcos.cloudstore

import android.app.Application
import android.util.Log
import com.diegonmarcos.superapp.appstore.AppStoreHost
import com.diegonmarcos.superapp.appstore.ConstellationWorker
import com.diegonmarcos.superapp.appstore.FeedViewer
import com.diegonmarcos.superapp.appstore.FleetBearer
import com.diegonmarcos.cloudlib.sysdns.FleetDnsBridge
import com.diegonmarcos.superapp.appstore.StoreDns
import com.diegonmarcos.superapp.apps.StoreShelves
import com.diegonmarcos.superapp.appstore.StoreDebugApi
import com.diegonmarcos.superapp.core.SilentChannels

/**
 * #865 Cloud Store: hosts libs:appstore as its own app.
 *
 * The store code lives once, in ab_cloud-libs-shared/libs/appstore, and
 * cloud-superapp hosts the same code. This class supplies only what a host
 * must: where a notification tap lands, which icon it uses, and the claim on
 * the unattended fleet pass. Cloud Store always runs that pass; SuperApp
 * stands down once this app is installed (see [AppStoreHost.runsFleetPass]).
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // libs:core's log and crash upload needs the fleet bearer on the public path (else 401)
        runCatching { com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot.start(this) }
        registerStoreNotifications()
        // Cloud Store's notifications are silent (libs:core SilentChannels): it posts on new "_silent_v2"
        // channels, and the old ones, whose sound Android will not let an app change, are deleted here,
        // before any service or worker of this process can post.
        runCatching { SilentChannels.retireLegacy(this) }.onFailure { Log.w(TAG, "old channels not retired", it) }
        // #2101 Cloud Store posts no keep-alive, progress or group-summary card of its own any more (the SuperApp hosts its process and
        // shows its card): the first start of this version clears what older builds left in the shade and deletes those channels.
        runCatching {
            com.diegonmarcos.superapp.core.FleetNotify.retireOwnNotifications(this, BuildConfig.VERSION_CODE.toLong(),
                com.diegonmarcos.superapp.core.FleetNotify.RETIRED_OWN_CHANNELS +
                    listOf(com.diegonmarcos.superapp.updater.BatchForeground.CHANNEL, TorrentService.LEGACY_CHANNEL))
        }.onFailure { Log.w(TAG, "own notifications not retired", it) }
        AppStoreHost.apply {
            launchActivity = MainActivity::class.java
            notificationIcon = R.drawable.ic_stat_notify
            launchExtras = mapOf(MainActivity.EXTRA_TAB to MainActivity.TAB_CLOUD)
            // No DNS page of its own: a row that fails on name resolution
            // offers SuperApp's DNS page (the same extras SuperApp's App.kt
            // puts on its launcher), when SuperApp is installed.
            dnsPagePackage = "com.diegonmarcos.superapp"
            dnsPageExtras = mapOf("shortcut_action" to BuildConfig.DNS_HANDOFF_ACTION)
            runsFleetPass = { true }
            com.diegonmarcos.superapp.updater.UpdaterHost.apply {
                // #894 the pass summary and result alerts open Cloud Store itself, on the fleet tab.
                alertLink = "intent:#Intent;action=com.diegonmarcos.cloudstore.OPEN;package=com.diegonmarcos.cloudstore;S.tab=cloud;end"
                storeName = "Cloud Store"
            }
            // #866 the same shelves as SuperApp's Store pages (libs:appstore StoreShelves,
            // over the one taxonomy SuperApp's build.json declares).
            classify = StoreShelves::of
        }
        // #860/#866/#874 downloads resolve through the same StoreDns path as SuperApp:
        // this process's fleet DNS bridge. Cloud Store has no DNS page, so the bridge's
        // default plan applies: Mirror — Android's resolver on each underlying network,
        // then the uid's default.
        FleetDnsBridge.start(this, com.diegonmarcos.cloudlib.sysdns.BuildConfig.BRIDGE_PORT)
        StoreDns.apply {
            resolve = FleetDnsBridge::resolve
            resolverLabel = { FleetDnsBridge.label }
            tried = { FleetDnsBridge.lastFailure }
            forget = FleetDnsBridge::forget
            // #2338 the last rung: the fleet's mesh resolvers, asked directly over the tunnel.
            meshResolve = { host -> FleetDnsBridge.askServers(host, BuildConfig.MESH_RESOLVERS.split(','), BuildConfig.MESH_DNS_TIMEOUT_MS) }
        }
        StoreDns.start(this)
        com.diegonmarcos.superapp.devtools.AppDebugServer.dnsVia = { FleetDnsBridge.label }
        // #866 the fleet bearer for the Commits / CI-CD feeds: SuperApp's token over its
        // CONSTELLATION_DATA provider when SuperApp is installed, else the token typed
        // into this app's Settings tab. Read per request; never logged.
        FeedViewer.fleetBearer = { runCatching { FleetBearer.resolve(this) }.getOrDefault("") }
        // #2140 P6 the commit list reads the same git-proxy (the commits feed's declared `proxy`) with that bearer before GitHub.
        com.diegonmarcos.superapp.appstore.GhActions.proxyBase = { FeedViewer.proxyRepoBase(this).orEmpty() }
        // #1512 No shell channel of its own: Fleet.commit and the self-update install through the SuperApp's shell broker
        // (libs:shell-client, the stdin door), no prompt. Nothing to pair, re-arm or keep alive here, so Store has zero
        // background wakes for it.
        // Periodic fleet check + the Wi-Fi trigger + the auto chain, which
        // updates every constellation app (SuperApp included) and this one last.
        runCatching { ConstellationWorker.start(this) }
            .onFailure { Log.w(TAG, "fleet pass not scheduled", it) }
        // #2149 P4 report this phone's per-app install state (Fetch, Download, Install, Verify) to the c3 API, mesh first: Cloud C3's Stores factory floor reads it
        runCatching { com.diegonmarcos.superapp.appstore.StorePhoneReporter.start(this) }
            .onFailure { Log.w(TAG, "phone report not armed", it) }
        // /api/store/... on the fleet debug server, as in SuperApp (#774).
        runCatching { StoreDebugApi.register(this) }
            .onFailure { Log.w(TAG, "store debug API not registered", it) }
        // #2101 the card the SuperApp shows (`background/card` + `background/act` on the fleet door): the Store's full status from the one
        // StoreStages read (idle, checking, downloading per app, installing, updated N, errors), and Stop. The card is also published to the
        // hub now, idle, so the SuperApp's notification centre has it between batches; the Store posts no card of its own.
        com.diegonmarcos.superapp.devtools.BackgroundStatus.producer = { ctx -> com.diegonmarcos.superapp.appstore.StoreStages.statusCard(ctx) }
        com.diegonmarcos.superapp.devtools.BackgroundStatus.actor = { ctx, id -> com.diegonmarcos.superapp.appstore.StoreStages.statusAct(ctx, id) }
        runCatching { com.diegonmarcos.superapp.updater.BatchForeground.publishIdle(this) }
        // An import a self-update (or any process death) cut short picks up where it stopped.
        runCatching { StoreDebugApi.resumePendingImport(this) }
            .onFailure { Log.w(TAG, "pending import not resumed", it) }
        // Search > Torrent hands its results to the torrent engine (libs:torrent) through this host.
        // A device where libtorrent cannot load leaves the engine Unavailable with a reason: nothing here can crash the app.
        com.diegonmarcos.superapp.appstore.StoreTorrentHost.host = TorrentHost(this)
        // Search > Phone's curated recommendations are a runtime fleet dataset (#1749); this app serves and reads it.
        com.diegonmarcos.superapp.appstore.StoreRecs.dataset = { name ->
            runCatching { com.diegonmarcos.superapp.fleetdata.FleetData.get(applicationContext, name) { it } }.getOrNull()
        }
        // #2039 A PROCESS START MOVES NO TORRENT BYTE. Nothing here opens the BitTorrent session, reads the remembered list or
        // starts the torrent service: this only names the service the engine asks for when the USER adds or resumes a torrent.
        // A process start is also a WorkManager wake or a broadcast, so anything started here would run with no one watching
        // (it did: the session and its seeding ran from every start, on any network). The engine opens its session only for a
        // torrent the user started, and only on an unmetered network (libs:torrent TorrentEngine).
        runCatching {
            com.diegonmarcos.superapp.torrent.TorrentEngines.get(this).onDownloadStarted = { TorrentService.start(this) }
        }.onFailure { Log.w(TAG, "torrent host not set", it) }
        // #2030 Configs > Cache & Data: the torrents and the APK cache as sections of their own (registered before any page opens;
        // nothing is read until the page measures)
        runCatching { StoreCacheDetails.register(this) }.onFailure { Log.w(TAG, "cache sections not registered", it) }
    }

    private companion object { const val TAG = "CloudStore" }
}
