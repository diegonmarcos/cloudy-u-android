package com.diegonmarcos.cloudnav.configs

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudnav.tracker.TrackerInk
import com.diegonmarcos.cloudnav.maps.MapsLayerPrefs
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette

/**
 * Layers tab: per-layer visual settings, one section per layer. Currently
 * just Terrain's exaggeration, since that's the only layer with a tunable
 * knob today — [MapsLayerPrefs] is the native, persisted source of truth,
 * and the Terrain view pushes/reads this same value into its WebView page
 * (see terrain_map.html's `AndroidBridge` wiring) so this tab and the
 * in-view slider never drift out of sync.
 */
class LayersConfigFragment : KitComposeFragment() {
    override fun palette(): KitPalette = TrackerInk.palette()

    @Composable
    override fun Content() {
        val prefs = MapsLayerPrefs(LocalContext.current)
        LayersPage(prefs.terrainExaggeration) { prefs.terrainExaggeration = it }
    }
}
