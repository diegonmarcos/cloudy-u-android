package com.diegonmarcos.cloudcanvas

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudcanvas.enhance.AndroidEnhanceHost
import com.diegonmarcos.cloudcanvas.ui.AiConfigsPage
import com.diegonmarcos.cloudcanvas.ui.AndroidCanvas
import com.diegonmarcos.cloudcanvas.ui.AppTheme
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsActivity
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsTab

/** The launch intent's string extras as the shared start. */
fun CanvasStart.Companion.from(i: Intent?): CanvasStart = of(
    i?.getStringExtra("section")?.takeIf { it.isNotBlank() },
    i?.getStringExtra("panel")?.takeIf { it.isNotBlank() },
    i?.getStringExtra("view")?.takeIf { it.isNotBlank() },
    i?.getStringExtra("demo") == "true" || i?.getBooleanExtra("demo", false) == true,
    i?.getStringExtra("configs")?.takeIf { it.isNotBlank() },
    i?.getStringExtra("page")?.takeIf { it.isNotBlank() },
    i?.getStringExtra("tool")?.takeIf { it.isNotBlank() },
    CanvasStart.PAINTER_EXTRAS.mapNotNull { k -> i?.getStringExtra(k)?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap(),
)

/** The one Activity: edge-to-edge through the fleet's FleetChrome; the bars clear their own insets. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        // #2030 Configs > Cache & Data: the boards and paintings as a section of their own (read only when the page measures)
        runCatching { com.diegonmarcos.cloudcanvas.configs.CanvasCacheDetails.register(this) }
        // Configs > AI: an own tab of the fleet Configs strip, after General
        FleetConfigsExtensions.register(FleetConfigsTab("ai", "AI", "auto_awesome") { val ctx = LocalContext.current.applicationContext; AiConfigsPage(remember(ctx) { AndroidEnhanceHost(ctx) }) })
        val start = CanvasStart.from(intent)
        start.configs?.let { startActivity(Intent(this, FleetConfigsActivity::class.java).putExtra(FleetConfigsActivity.EXTRA_PAGE, it)) }
        setContent { AppTheme { AndroidCanvas(start) } }
    }
}
