package com.diegonmarcos.cloudnav.configs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudnav.tracker.TrackerPage
import com.diegonmarcos.cloudnav.tracker.fixed
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlin.math.roundToInt

// Cloud Nav's own Configs pages (Layers, Cache & Data, Update), drawn by the APK's fragments and by the web build.
// Each takes what the platform read and reports what the user tapped.

object LayersTags {
    const val TERRAIN = "layers:terrain"
    fun label(tag: String) = "$tag:label"
}

@Composable
fun LayersPage(terrainExaggeration: Int, onTerrainExaggeration: (Int) -> Unit) {
    TrackerPage {
        KitSectionHeader("Layers", "Per-layer visual settings. Changes apply immediately, including live inside an already-open view.")
        KitSectionHeader("Terrain", "3D mountain relief exaggeration in the Terrain view (Map style menu > Terrain).")
        KitCard {
            LabelledSlider(LayersTags.TERRAIN, "Exaggeration", terrainExaggeration, 1, 100, "x", onTerrainExaggeration)
        }
    }
}

/** "title = 12x" over a slider; [onChange] fires when the finger lifts, the label follows the drag. */
@Composable
internal fun LabelledSlider(tag: String, title: String, current: Int, min: Int, max: Int, unit: String, onChange: (Int) -> Unit) {
    val p = LocalKitPalette.current
    var v by remember { mutableFloatStateOf(current.coerceIn(min, max).toFloat()) }
    Text("$title = ${v.roundToInt()}$unit", Modifier.testTag(LayersTags.label(tag)), color = p.textPrimary, style = MaterialTheme.typography.bodyLarge)
    Slider(value = v, onValueChange = { v = it }, onValueChangeFinished = { onChange(v.roundToInt()) },
        valueRange = min.toFloat()..max.toFloat(), modifier = Modifier.testTag(tag))
}

object CacheTags {
    const val MAPLIBRE = "cache:maplibre"
    const val WEBVIEW = "cache:webview"
    const val APP = "cache:app"
    fun value(tag: String) = "$tag:value"
    fun clear(tag: String) = "$tag:clear"
}

data class CacheSizes(val mapLibre: Long = 0L, val webView: Long = 0L, val appCache: Long = 0L)

object CacheFormat {
    fun size(bytes: Long): String = when {
        bytes >= 1_073_741_824 -> format("%.2f GiB", bytes / 1_073_741_824.0)
        bytes >= 1_048_576 -> format("%.2f MiB", bytes / 1_048_576.0)
        bytes >= 1024 -> format("%.1f KiB", bytes / 1024.0)
        else -> "$bytes B"
    }

    /** A "%.<n>f <unit>" pattern, which common Kotlin cannot format by itself. */
    private fun format(pattern: String, value: Double): String = fixed(value, pattern[2].digitToInt()) + pattern.substringAfter('f')
}

/** [below] is the platform's own breakdown, drawn under the three map caches. */
@Composable
fun CachePage(sizes: CacheSizes, onClearMapLibre: () -> Unit, onClearWebView: () -> Unit, onClearApp: () -> Unit, below: @Composable () -> Unit = {}) {
    TrackerPage {
        KitSectionHeader("Cache", "Real on-disk sizes for this app's actual cache mechanisms — not an estimate.")
        CacheSection(CacheTags.MAPLIBRE, "Native map (MapLibre)", "Vector/raster tiles cached by the main map screen.",
            sizes.mapLibre, "Clear native map cache", onClearMapLibre)
        CacheSection(CacheTags.WEBVIEW, "WebView maps (Terrain, Galaxy)",
            "Terrain's map/satellite tiles are fetched over the network and land here; the Galaxy view is fully bundled and barely touches this. Android caches this per-app, not per-screen, so it can't be split further than this.",
            sizes.webView, "Clear WebView cache", onClearWebView)
        CacheSection(CacheTags.APP, "App cache directory",
            "Everything under this app's general cache dir (includes the WebView cache above, plus anything else cached there). Same directory the OS itself may purge under low storage.",
            sizes.appCache, "Clear app cache directory", onClearApp)
        below()
    }
}

@Composable
private fun CacheSection(tag: String, title: String, caption: String, bytes: Long, clearLabel: String, onClear: () -> Unit) {
    val p = LocalKitPalette.current
    KitSectionHeader(title, caption)
    KitCard {
        Text(CacheFormat.size(bytes), Modifier.testTag(CacheTags.value(tag)), color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = onClear, modifier = Modifier.testTag(CacheTags.clear(tag))) { Text(clearLabel) }
    }
}

object UpdateTags {
    const val STATUS = "update:status"
    const val CHECK = "update:check"
    const val ALLOW = "update:allow"
}

/** [facts] are the installed build and where updates come from, one "label: value" line each. */
@Composable
fun UpdatePage(facts: List<Pair<String, String>>, status: String, onCheck: () -> Unit, onAllow: () -> Unit) {
    val p = LocalKitPalette.current
    TrackerPage {
        KitSectionHeader("App update", "")
        KitCard {
            for ((k, v) in facts) Text("$k:  $v", color = p.textSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        Text(status, Modifier.testTag(UpdateTags.STATUS), color = p.textPrimary, style = MaterialTheme.typography.bodyLarge)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCheck, modifier = Modifier.fillMaxWidth().testTag(UpdateTags.CHECK)) { Text("Check for updates now") }
            OutlinedButton(onClick = onAllow, modifier = Modifier.fillMaxWidth().testTag(UpdateTags.ALLOW)) { Text("Allow app installs") }
        }
        Text("Updates are signed with the shared Cloud-constellation key, so SuperApp / Nav / Comms / IDE update each other without a signature conflict. The system shows an install prompt — Android can't bypass it without root.",
            color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
    }
}
