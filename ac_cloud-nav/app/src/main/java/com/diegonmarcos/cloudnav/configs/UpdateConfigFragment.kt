package com.diegonmarcos.cloudnav.configs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudnav.tracker.TrackerInk
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.updater.AbiUpdateTag
import com.diegonmarcos.superapp.updater.BuildConfig as UpdBuildConfig
import com.diegonmarcos.superapp.updater.UpdateProgress
import com.diegonmarcos.superapp.updater.Updater

/**
 * Configs → Update tab. The in-app self-updater surface:
 *   • current installed version + the GHCR image:tag this device pulls
 *     (ABI-aware — arm64 → latest, x86_64 → latest-x86_64),
 *   • a live status line driven by [UpdateProgress] (checking → downloading
 *     % → installing → done / failed),
 *   • "Check for updates now" → [Updater.checkNow],
 *   • "Allow app installs" → the per-app unknown-sources settings screen
 *     (Android requires the user to permit install-from-this-app once).
 *
 * All config is data-driven from build.json::release.{ghcr,auto_update} baked
 * into the updater BuildConfig — nothing hardcoded here. Compose (KitComposeFragment).
 */
class UpdateConfigFragment : KitComposeFragment() {

    private var status by mutableStateOf("Idle")

    override fun palette(): KitPalette = TrackerInk.palette()

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        UpdatePage(
            facts = listOf(
                "Installed version" to version,
                "Package" to ctx.packageName,
                "Channel" to AbiUpdateTag.current(),
                "Source" to "${UpdBuildConfig.GHCR_REGISTRY}/${UpdBuildConfig.GHCR_NAMESPACE}/${UpdBuildConfig.GHCR_IMAGE}",
                "Auto-check" to if (UpdBuildConfig.AUTO_UPDATE_ENABLED) "every ${UpdBuildConfig.AUTO_UPDATE_INTERVAL_HOURS}h" else "off",
            ),
            status = status,
            onCheck = { Updater.checkNow(ctx); status = "Checking…" },
            onAllow = { openUnknownSourcesSettings() },
        )
    }

    override fun onResume() {
        super.onResume()
        UpdateProgress.setListener { state -> status = UpdateStatus.render(state) }
    }

    override fun onPause() {
        UpdateProgress.setListener(null)
        super.onPause()
    }

    private fun openUnknownSourcesSettings() {
        // #1515 the install grant lives in Configs > Perms: open it on the install_unknown row.
        val ctx = context ?: return
        runCatching { com.diegonmarcos.superapp.perms.PermsLink.open(ctx, "Auto-update", listOf("install_unknown")) }
    }
}

object UpdateStatus {
    fun render(state: UpdateProgress.State): String = when (state) {
        is UpdateProgress.State.Idle             -> "Idle"
        is UpdateProgress.State.CheckingManifest -> "Checking GHCR for a newer build…"
        is UpdateProgress.State.Downloading      -> "Downloading… ${state.percent}%"
        is UpdateProgress.State.Installing       -> "Installing — confirm the system prompt…"
        is UpdateProgress.State.Done             -> "Up to date / installed ✓"
        is UpdateProgress.State.Failed           -> "Failed: ${state.message}"
        is UpdateProgress.State.UpdateAvailable  -> "Update ready — held back on a metered network"
        is UpdateProgress.State.Cancelled        -> "Cancelled"
        // A pass held by a policy constraint, not by a failing network: the reason is the point of
        // the state. No `else` on purpose: a new state must be a compile error, not a blank line.
        is UpdateProgress.State.Waiting          -> "Waiting — ${state.reason}"
    }
}
