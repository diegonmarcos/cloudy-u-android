package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ── fragments ─────────────────────────────────────────────────────────────

private fun urlOpener(f: androidx.fragment.app.Fragment): (String) -> Unit = { (f.activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) }

class StoresCommitsFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val net = StoresNetState.shared
        val ship = ShipLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { net.refreshCommits() }
                runCatching { ship.refresh(ctx) }
                delay(60_000)
            }
        }
        StoresCommitsScreen(net.commits, ship.feed, net.loading, net.details, { c -> scope.launch { runCatching { net.detail(c.repo, c.sha) } } },
            { scope.launch { runCatching { net.refreshCommits(force = true) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresCommitsFragment() }
}

class StoresQueueFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val ship = ShipLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
            }
        }
        StoresQueueScreen(ship.feed, ship.error, ship.loading, ship.at, { scope.launch { runCatching { ship.refresh(ctx, force = true) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresQueueFragment() }
}

class StoresAppsFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val ship = ShipLiveState.shared
        val hostLive = HostLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                runCatching { hostLive.refreshPhones(ApiFleetLive(ctx.applicationContext)) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
            }
        }
        StoresAppsScreen(ship.feed, hostLive.phones, ship.error, ship.loading, ship.at) { scope.launch { runCatching { ship.refresh(ctx, force = true) }; runCatching { hostLive.refreshPhones(ApiFleetLive(ctx.applicationContext)) } } }
    }

    companion object { fun newInstance() = StoresAppsFragment() }
}

class StoresBinariesFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val net = StoresNetState.shared
        val ship = ShipLiveState.shared
        val hostLive = HostLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { net.refreshAssets() }
                runCatching { ship.refresh(ctx) }
                runCatching { hostLive.refreshPhones(ApiFleetLive(ctx.applicationContext)) }
                runCatching { hostLive.refreshInstalledAll(ApiFleetLive(ctx.applicationContext), StoresLive.hosts(hostLive.phones.keys).filter { it.kind == StoresPipeline.HostKind.VM }.map { it.id }) }
                delay(60_000)
            }
        }
        val installed = hostLive.installed.toMap()
        val binaries = StoresPipeline.imageBinaries(StoresLive.decls(), ship.feed, installed) + StoresPipeline.assetBinaries(net.assets?.rows.orEmpty(), hostLive.phones)
        StoresBinariesScreen(binaries, listOfNotNull(net.assets?.error, ship.error.takeIf { it.isNotBlank() }?.let { "/ship/progress: $it" }) + hostLive.installedError.values.toList(),
            net.loading || ship.loading, net.assets?.at ?: 0L, net.tags.toMap(), { image -> scope.launch { runCatching { net.tagsOf(image) } } },
            { scope.launch { runCatching { net.refreshAssets(force = true) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresBinariesFragment() }
}

class StoresDriftFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val ship = ShipLiveState.shared
        val hostLive = HostLiveState.shared
        val client = remember(ctx) { StoresActionClient(ctx.applicationContext) }
        val scope = rememberCoroutineScope()
        val isVisible = visible
        DriftUi.shared.runAction = { r, dry -> client.run(r, dry) }
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                runCatching { hostLive.refreshPhones(ApiFleetLive(ctx.applicationContext)) }
                runCatching { hostLive.refreshInstalledAll(ApiFleetLive(ctx.applicationContext), StoresLive.hosts(hostLive.phones.keys).filter { it.kind == StoresPipeline.HostKind.VM }.map { it.id }) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS * 2)
            }
        }
        val data = DriftData(StoresLive.hosts(hostLive.phones.keys), StoresLive.decls(), ship.feed, ship.error, hostLive.installed.toMap(), hostLive.installedError.toMap(),
            hostLive.phones, hostLive.phoneError, hostLive.history.toMap(), hostLive.historyError.toMap(), hostLive.store.toMap(), ship.loading, ship.at)
        StoresDriftScreen(data, DriftUi.shared, { host -> scope.launch { runCatching { hostLive.refreshHistory(ApiFleetLive(ctx.applicationContext), host) } } },
            { scope.launch { runCatching { ship.refresh(ctx, force = true) }; runCatching { hostLive.refreshPhones(ApiFleetLive(ctx.applicationContext)) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresDriftFragment() }
}
