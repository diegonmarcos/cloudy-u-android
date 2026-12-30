package com.diegonmarcos.morpheus

import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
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

/**
 * Cloud-Morpheus, v1.
 *
 * THE SPLIT: c3-watchdog keeps what is running ALIVE (reactive, one machine).
 * c3-morpheus decides what RUNS (intentional, the whole fleet). This app is
 * morpheus's face on a phone: the workflows, the probe registry, the fleet and
 * the PM board, in one shell.
 *
 * #2294 the screen is [AppRoot] (src/commonMain, the same root the web build calls); the WebView, the probe dataset and the fleet panel
 * are the Android twins below.
 *
 * WHY IT IS MOSTLY WEBVIEWS, AND WHY THAT IS NOT A COP-OUT.
 * Dagu and Paca are real, live, authenticated surfaces that already draw
 * themselves. Paca in particular has NO board API — /api/health, /api/v1/boards
 * and /api/boards all 404 and every route 302s to auth.diegonmarcos.com behind
 * Authelia forward_auth — so the board IS the Paca app, and the SuperApp
 * already reached the same conclusion and renders it inline. Reimplementing
 * either would be inventing a second truth. ac_c3-watchdog is a WebView for
 * the same reason.
 *
 * NO DEAD BUTTONS. Every tab either shows a real surface or states, on screen,
 * exactly what is not wired and why. A page that fails to load says so instead
 * of going blank — which matters most for Boards, because Paca is MESH-ONLY
 * (there is no public edge certificate for paca.diegonmarcos.com) and a phone
 * off the mesh would otherwise show an empty white rectangle that reads like an
 * outage.
 */
class MainActivity : AppCompatActivity() {

    internal var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the app keeps no key/value store of its own, so the platform's are in memory
        val platform = AndroidAppPlatform(this, MapDocs(emptyMap()), AndroidStores({ MemoryKvStore() }, { MemoryKvStore() }))
        FleetPlatform.install(platform)
        setContent { AppRoot(platform, null) }
    }

    private val PROBES_DATASET = "fleet/morpheus-probes"

    // #1566 the registry names internal hosts, so it is a fleet/infra (tier 2) dataset served by Cloud Account from the private repo,
    // never an APK asset: read through the fleet data client (last-known-good copy offline). Null = not served yet.
    internal fun probeRegistry(): String? = com.diegonmarcos.superapp.fleetdata.FleetData.get(this, PROBES_DATASET) { it }

    /** The SuperApp's launch, or null when it is not installed here. */
    internal fun fleetPanel(): (() -> Unit)? {
        val intent: Intent = packageManager.getLaunchIntentForPackage(BuildConfig.SUPERAPP_PACKAGE) ?: return null
        return { startActivity(intent) }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val w = web
        if (w != null && w.visibility == View.VISIBLE && w.canGoBack()) w.goBack()
        else super.onBackPressed()
    }
}

internal actual fun platformSurfaces(): Surfaces =
    Surfaces(BuildConfig.DAGU_URL, BuildConfig.PACA_URL, BuildConfig.PACA_DIRECT, BuildConfig.AUTH_HOST, BuildConfig.SUPERAPP_PACKAGE)

internal actual fun platformProbeRegistry(ctx: FleetContext): String? = (ctx as? MainActivity)?.probeRegistry()

internal actual fun platformOpenFleetPanel(ctx: FleetContext): (() -> Unit)? = (ctx as? MainActivity)?.fleetPanel()

/** #2294 the Android twin: the app's own WebView for Dagu, Paca and the registry page, with the chrome's scroll hooks. */
internal actual fun platformMorpheusHost(ctx: FleetContext, state: MorpheusState, collapse: BottomNavCollapse, surfaceArgb: Int): WebHost = object : WebHost {
    private var loaded = 0

    override fun create(context: Any): Any = CloudWeb.create(context as Context, WebProfile.APP_PAGE).apply {   // Dagu and Paca: fleet SPAs
        val activity = ctx as MainActivity
        setBackgroundColor(surfaceArgb)
        webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
            /** #2045 the inner-scroller reporter, in every loaded page (Dagu and Paca scroll containers). */
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                view?.let { ChromeWebScroll.inject(it) }
            }

            override fun onRecovered(dead: WebView, fresh: WebView?) {
                if (fresh != null) { if (activity.web === dead) activity.web = fresh; ChromeWebScroll.attach(fresh, collapse) }
            }

            override fun onReceivedError(
                view: WebView?, req: WebResourceRequest?, err: WebResourceError?
            ) {
                // Main-frame failures only: a sub-resource that 404s is not
                // the page being unreachable, and treating it as one would
                // put a false outage over a page that rendered fine.
                if (req?.isForMainFrame != true) return
                state.showUnreachable(err?.description?.toString() ?: "no answer")
            }
        }
        activity.web = this
        // the bridge's JavaScript interface must exist BEFORE the first load
        ChromeWebScroll.attach(this, collapse)
    }

    override fun update(view: Any) {
        val w = (ctx as MainActivity).web ?: view as WebView
        ChromeWebScroll.attach(w, collapse)
        w.visibility = if (state.notice == null) View.VISIBLE else View.GONE
        val next = state.load
        if (next.seq == loaded) return
        loaded = next.seq
        next.url?.let { w.loadUrl(it) }
        next.html?.let { w.loadDataWithBaseURL(null, it, "text/html", "utf-8", null) }
    }
}
