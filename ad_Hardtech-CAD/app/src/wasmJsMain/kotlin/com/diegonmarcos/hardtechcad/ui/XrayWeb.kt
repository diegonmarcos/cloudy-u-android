package com.diegonmarcos.hardtechcad.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.hardtechcad.CadDiag
import com.diegonmarcos.superapp.uikit.KitCard
import com.diegonmarcos.superapp.uikit.KitSectionHeader
import com.diegonmarcos.superapp.uikit.KitSettingsRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.delay

@JsFun("() => navigator.userAgent")
private external fun jsAgent(): String

@JsFun("(t) => { navigator.clipboard && navigator.clipboard.writeText(t); }")
private external fun jsCopy(text: String)

/**
 * #2490 Configs > X-Ray App in a browser: the same viewer page with no model, what that page measured (window.cadDiag: WebGL context kinds,
 * three.js module, frames, errors), the viewer sessions of this page, and a copy of it all. The phone's page also probes EGL and the APK's assets.
 */
@Composable
fun CadWebXrayPage(dark: Boolean = true) {
    val p = LocalKitPalette.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val live = remember(tick) { CadDiag.snapshot() }
    val js = live.filter { it.js.isNotEmpty() }.maxByOrNull { it.jsAt }?.js.orEmpty()
    val report = "Browser: ${jsAgent()}\nViewer page: $js\n" + live.joinToString("\n") { "${it.id}: ${it.state} ${it.error}\n" + it.events.joinToString("\n") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp).testTag("cad_xray_web"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        KitCard {
            KitSectionHeader("Browser", jsAgent())
            Text("Copy report", color = p.accent, modifier = Modifier.clickable { jsCopy(report) }.padding(vertical = 8.dp))
        }
        KitCard {
            KitSectionHeader("Viewer page: window.cadDiag()", js.ifEmpty { "No viewer page has answered yet (it loads below; give it a few seconds)." })
        }
        KitCard { ViewerProbe(Modifier.fillMaxWidth().height(160.dp)) }
        KitCard {
            KitSectionHeader("Viewer sessions of this page", if (live.isEmpty()) "none yet" else "${live.size}")
            live.forEach { r -> KitSettingsRow(title = "${r.id}: ${r.state}", subtitle = (listOf(r.error).filter { it.isNotEmpty() } + r.events.takeLast(12)).joinToString("\n")) }
        }
    }
}
