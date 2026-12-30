package com.diegonmarcos.watchdog

import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.watchdog.WatchdogBridge

/**
 * A Compose host around a WebView showing the shipped dashboard (#2294 the screen is [AppRoot], src/commonMain, the same root the web build
 * calls; the WebView itself is built here, [platformDashboardHost]), filled from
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
        const val CONFIGS_TAG = DASHBOARD_CONFIGS_TAG
    }

    internal var bridge: WatchdogBridge? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the dashboard keeps no key/value store of its own, so the platform's are in memory
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ MemoryKvStore() }, { MemoryKvStore() }))
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
    }

    override fun onResume() {
        super.onResume()
        bridge?.renderLast()
    }
}

/** #2294 the Android twin: the app's own WebView over the packed dashboard asset, with its bridge and the chrome's scroll hooks. */
@SuppressLint("SetJavaScriptEnabled")
internal actual fun platformDashboardHost(ctx: FleetContext, collapse: BottomNavCollapse, surfaceArgb: Int): WebHost = object : WebHost {
    override fun create(context: Any): Any = CloudWeb.create(context as Context, WebProfile.APP_PAGE).apply {
        val activity = ctx as MainActivity
        settings.useWideViewPort = false
        settings.loadWithOverviewMode = false
        setBackgroundColor(surfaceArgb)
        val b = WatchdogBridge(activity, this)
        activity.bridge = b
        addJavascriptInterface(b, "AndroidWatchdog")
        webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
            override fun onPageFinished(v: WebView?, url: String?) {
                v?.let { ChromeWebScroll.inject(it) }   // #2045 the inner-scroller reporter
                b.renderLast()
            }
        }
        // the bridge's JavaScript interface must exist BEFORE the first load
        ChromeWebScroll.attach(this, collapse)
        loadUrl("file:///android_asset/$DASHBOARD_ASSET")
    }

    override fun update(view: Any) { ChromeWebScroll.attach(view as WebView, collapse) }
}
