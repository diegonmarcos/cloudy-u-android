package com.diegonmarcos.watchdog

import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsMenu
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.superapp.watchdog.WatchdogBridge

/**
 * A Compose host (CloudKitTheme) around a WebView showing the shipped dashboard, filled from
 * envelopes the env pushes into this app. Nothing here measures anything or reaches any host.
 *
 * #2045 the dashboard hides its chrome (the Configs menu over its top-right corner) on a downward
 * scroll and brings it back on an upward one, like every page of the fleet: the screen owns the
 * fleet's ONE chrome collapse (libs:bottomnav NavChromeScroll, the scroll policy in force), the
 * WebView's scroll is bridged to it (ChromeWebScroll, before the first load and on every
 * composition) and the menu is drawn through ChromeBarVisibility. Never setOnTouchListener /
 * setOnScrollChangeListener on the WebView: the bridge holds both slots.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        /** #2045 the test tag of the dashboard's chrome (the Configs menu), the part that hides on a downward scroll. */
        const val CONFIGS_TAG = "watchdog:configs"
    }

    private var bridge: WatchdogBridge? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fun c(id: Int) = ContextCompat.getColor(this, id)
        val palette = KitPalette.fromArgb(
            surface = c(R.color.kit_surface),
            surfaceSelected = c(R.color.kit_surface_selected),
            textPrimary = c(R.color.kit_text_primary),
            textSecondary = c(R.color.kit_text_secondary),
            accent = c(R.color.kit_accent),
            hairline = c(R.color.kit_hairline),
            tileInk = c(R.color.kit_tile_ink),
        )
        setContent {
            CloudKitTheme(palette) {
              NavChromeScroll { collapse ->
              androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().background(LocalKitPalette.current.surface),
                    factory = { ctx ->
                        CloudWeb.create(ctx, WebProfile.APP_PAGE).apply {
                            settings.useWideViewPort = false
                            settings.loadWithOverviewMode = false
                            setBackgroundColor(c(R.color.kit_surface))
                            val b = WatchdogBridge(this@MainActivity, this)
                            bridge = b
                            addJavascriptInterface(b, "AndroidWatchdog")
                            webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
                                override fun onPageFinished(v: WebView?, url: String?) {
                                    v?.let { ChromeWebScroll.inject(it) }   // #2045 the inner-scroller reporter
                                    b.renderLast()
                                }
                            }
                            // the bridge's JavaScript interface must exist BEFORE the first load
                            ChromeWebScroll.attach(this, collapse)
                            loadUrl("file:///android_asset/watchdog-app.html")
                        }
                    },
                    update = { ChromeWebScroll.attach(it, collapse) },
                )
                // #1352 Configs ▸ General / ▸ About (libs:ui-nav-bars), over the dashboard's top-right corner
                ChromeBarVisibility(Modifier.align(androidx.compose.ui.Alignment.TopEnd).testTag(CONFIGS_TAG), hidden = !collapse.firstRowVisible) {
                    FleetConfigsMenu(tint = LocalKitPalette.current.accent)
                }
              }
              }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        bridge?.renderLast()
    }
}
