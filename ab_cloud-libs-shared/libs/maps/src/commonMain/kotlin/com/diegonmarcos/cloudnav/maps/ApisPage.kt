package com.diegonmarcos.cloudnav.maps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

// Configs > APIs: basemap, search, reverse-geocoder and POI pickers, drawn by the APK and by the web build.

/** One pinnable basemap: its style key, its name and how it is drawn. */
data class BasemapChoice(val key: String, val label: String, val kind: String)

object BasemapChoices {
    fun kind(hybrid: Boolean, vector: Boolean): String = when {
        hybrid -> "Hybrid — imagery + English vector overlay"
        vector -> "Vector — English labels, on-device"
        else -> "Raster — fixed tile images"
    }

    /** The declared styles of build.json::ui.map_styles, in its `order`; empty when it does not parse. */
    fun parse(json: String): List<BasemapChoice> = runCatching {
        val root = Json.parseToJsonElement(json) as JsonObject
        (root["order"] as JsonArray).mapNotNull { entry ->
            val key = (entry as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val style = root[key] as? JsonObject ?: return@mapNotNull null
            val hybrid = (style["hybrid"] as? JsonPrimitive)?.booleanOrNull == true
            val label = (style["label"] as? JsonPrimitive)?.contentOrNull ?: key
            BasemapChoice(key, label, kind(hybrid, "vector_style_url" in style))
        }
    }.getOrDefault(emptyList())
}

/** What is chosen now: a pinned style or null for Auto, and the family Auto draws. */
data class BasemapPick(val pinned: String?, val preferVector: Boolean)

class ApisActions(
    val onAuto: (vector: Boolean) -> Unit,
    val onPin: (styleKey: String) -> Unit,
    val onProvider: (kind: String, id: String) -> Unit,
    val onKey: (providerId: String, key: String) -> Unit,
    /** The platform's tick on a tapped row. */
    val onTap: () -> Unit = {},
)

private val SECTIONS = listOf(
    Triple("search", "Search (geocoder)",
        "Backs the search bar across Routes / Navigation / Places — turns 'Berlin', a street, a restaurant, anything into coordinates."),
    Triple("reverse", "Reverse geocoder", "Resolves a GPS point into city + neighborhood. Fires once per Stop event."),
    Triple("poi", "POI / Places", "Resolves an amenity (restaurant, shop, café) and backs the Places category islands (Overpass)."),
)

/** [active] maps a provider kind to the chosen id; [keyOf] is the stored API key of a provider. */
@Composable
fun ApisPage(
    styles: List<BasemapChoice>,
    pick: BasemapPick,
    providers: List<MapsProvider>,
    active: Map<String, String>,
    keyOf: (String) -> String,
    actions: ApisActions,
) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxSize().background(p.surface).verticalScroll(rememberScrollState()).padding(16.dp)) {
        Heading("Basemap")
        Caption("Auto keeps each screen's own look (Navigation dark, Places satellite, Routes light…), " +
            "just swapping vector/raster/hybrid rendering. Pinning a specific map below overrides that everywhere.")
        PickRow("Auto — Vector (recommended)", "Each screen's default, rendered as English-labelled vector/hybrid",
            pick.pinned == null && pick.preferVector, actions.onTap) { actions.onAuto(true) }
        Gap(6)
        PickRow("Auto — Raster", "Each screen's default, rendered as fixed local-language tile images",
            pick.pinned == null && !pick.preferVector, actions.onTap) { actions.onAuto(false) }
        Gap(14)
        for (style in styles) {
            PickRow(style.label, style.kind, pick.pinned == style.key, actions.onTap) { actions.onPin(style.key) }
            Gap(6)
        }
        for ((kind, title, caption) in SECTIONS) {
            Gap(20)
            Heading(title)
            Caption(caption)
            for (provider in providers.filter { kind in it.kinds }) {
                ProviderRow(provider, active[kind] == provider.id, keyOf, actions) { actions.onProvider(kind, provider.id) }
                Gap(6)
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, color = LocalKitPalette.current.textPrimary, style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun Caption(text: String) {
    Text(text, color = LocalKitPalette.current.textSecondary, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(bottom = 12.dp))
}

@Composable
private fun Gap(size: Int) { Spacer(Modifier.height(size.dp)) }

@Composable
private fun Tile(tag: String, selected: Boolean, onTap: () -> Unit, onPick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalKitPalette.current
    Column(
        Modifier.testTag(tag).fillMaxWidth().background(if (selected) p.surfaceSelected else p.surface)
            .clickable { onTap(); onPick() }.padding(12.dp),
        content = content,
    )
}

@Composable
private fun PickRow(label: String, sub: String, selected: Boolean, onTap: () -> Unit, onPick: () -> Unit) {
    val p = LocalKitPalette.current
    Tile("maps:config:pick:$label", selected, onTap, onPick) {
        Text((if (selected) "● " else "○ ") + label, color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
        Text(sub, color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ProviderRow(provider: MapsProvider, selected: Boolean, keyOf: (String) -> String, actions: ApisActions, onPick: () -> Unit) {
    val p = LocalKitPalette.current
    Tile("maps:config:provider:${provider.id}", selected, actions.onTap, onPick) {
        Text(
            (if (selected) "● " else "○ ") + provider.label + "   [" + hostShort(provider.host) + "]   " + provider.freeTier,
            color = p.textPrimary, style = MaterialTheme.typography.titleMedium,
        )
        if (provider.requiresApiKey) {
            var key by remember(provider.id) { mutableStateOf(keyOf(provider.id)) }
            val has = key.isNotEmpty()
            Text(if (has) "API key ✓" else "Needs API key ↓",
                color = if (has) p.accent else p.warn, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp))
            OutlinedTextField(
                value = key,
                onValueChange = { key = it; actions.onKey(provider.id, it) },
                placeholder = { Text("API key for ${provider.label}") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("maps:config:key:${provider.id}"),
            )
        }
    }
}

private fun hostShort(host: String): String = when (host) {
    "free-noauth" -> "FREE · no account"
    "free-account" -> "FREE · account"
    "paid" -> "PAID"
    "self" -> "SELF-HOSTED"
    else -> host.uppercase()
}
