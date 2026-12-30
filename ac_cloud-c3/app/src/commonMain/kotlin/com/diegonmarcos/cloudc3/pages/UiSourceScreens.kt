package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.UiSource
import com.diegonmarcos.cloudc3.UiSourceDecl
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitSegmented
import com.diegonmarcos.superapp.uikit.LocalKitPalette

private val options = UiSource.entries.map { it.id to it.label }

/** #2472 the native strip over a non-APK source: back to Configs, and the one switch that works (the page's own pills are inert). */
@Composable
fun UiSourceStrip(source: UiSource, onConfigs: () -> Unit, onSelect: (UiSource) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag("source:strip"), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onConfigs, modifier = Modifier.testTag("source:configs")) { Text("< Configs", color = LocalKitPalette.current.accent) }
        KitSegmented(options, source.id, { onSelect(UiSource.of(it)) }, Modifier.weight(1f), tag = "source:strip:pick")
    }
}

/** The html-wasm source while this APK bundles no wasm build: the declared state and its reason. */
@Composable
fun UiSourceNoWasm(why: String) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().padding(16.dp).testTag("source:no-wasm")) {
        Text("No wasm build in this APK", color = p.textPrimary)
        Text(why, color = p.textSecondary, fontSize = KitDensity.caption)
    }
}

/** Configs > Source. [assetSha] is the sha256 of the bundled page as read now, null when it cannot be read. [notOnWeb] is set by the web build: the reason the other sources cannot be chosen there. */
@Composable
fun UiSourcePage(decl: UiSourceDecl, source: UiSource, assetSha: String?, notOnWeb: String? = null, onSelect: (UiSource) -> Unit) {
    val p = LocalKitPalette.current
    @Composable
    fun line(name: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(name, color = p.textSecondary, fontSize = KitDensity.caption)
        Text(value, color = p.textPrimary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 12.dp))
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(KitDensity.medium)) {
        KitSegmented(options, source.id, { onSelect(UiSource.of(it)) }, tag = "source:pick")
        KitCard {
            line(UiSource.APK.label, if (notOnWeb == null) "native screens" else "native screens, needs the phone")
            line(UiSource.WASM.label, if (notOnWeb != null) "this page" else if (decl.wasmBuilt) "bundled" else "no wasm build")
            line("Declaration", if (decl.version > 0) "fetched, version ${decl.version}" else "not fetched")
            line(
                UiSource.JS.label,
                when {
                    notOnWeb != null -> "needs the phone"
                    assetSha == null -> "page missing from this APK"
                    decl.version == 0 -> "bundled"
                    assetSha == decl.sha256 -> "bundled, matches its declaration"
                    else -> "page differs from its declaration"
                },
            )
        }
        KitCard {
            line("Active source", source.label)
            line("sha256", (assetSha ?: decl.sha256.takeIf { notOnWeb != null })?.take(12)?.ifBlank { null } ?: "-")
            line("Origin", "local asset origin only")
            line("File access", "off")
            line("Network from the page", "blocked")
            line("Bridge to the C3 API", "none")
        }
        notOnWeb?.let { Text(it, color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.testTag("source:web-why")) }
        if (notOnWeb == null && source != UiSource.APK) TextButton(onClick = { onSelect(source) }, modifier = Modifier.testTag("source:open")) { Text("Open ${source.label}", color = p.accent) }
    }
}
