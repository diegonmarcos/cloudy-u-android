package com.diegonmarcos.cloudc3.pages

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.BuildConfig
import com.diegonmarcos.cloudc3.agents.DASHBOARD_ASSET
import com.diegonmarcos.cloudc3.agents.MorpheusScreen
import com.diegonmarcos.cloudc3.agents.MorpheusState
import com.diegonmarcos.cloudc3.agents.MorpheusTab
import com.diegonmarcos.cloudc3.agents.Surfaces
import com.diegonmarcos.cloudc3.agents.WatchdogScreen
import com.diegonmarcos.cloudc3.agents.WatchtowerScreen
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.fleet.platform.AndroidAppPlatform
import com.diegonmarcos.fleet.platform.AndroidStores
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.MapDocs
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.ChromeWebScroll
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.watchdog.WatchdogBridge
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * #2495 AGI > Apps > Self Healing > Morpheus | Watchdog | WatchTower: the three former apps' screens (commonMain, cloudc3.agents) inside
 * Cloud C3, with their Android halves here: the web views, the probe dataset, the SuperApp launch and the watchdog bridge.
 */

/** The dataset of the Morpheus probe registry: fleet/infra (tier 2), served by Cloud Account, never an APK asset. */
private const val PROBES_DATASET = "fleet/morpheus-probes"

/** WatchTower's cache: the name and keys the app used. */
private const val WATCHTOWER_PREFS = "watchtower_cache"
private const val WATCHTOWER_UA = "Diego-WatchTower/1.0 (+https://diegonmarcos.com)"

/** The block [key] declared on the Self Healing page [page] (build.json ui.sections[agi]). */
private fun declared(page: String, key: String): JsonObject = ProjectsNav.attrs(page)!!.getValue(key).jsonObject

private fun morpheusSurfaces(): Surfaces = declared("agi_healing_morpheus", "surfaces").let { d ->
    fun s(k: String) = d.getValue(k).jsonPrimitive.content
    Surfaces(s("dagu_url"), s("paca_url"), s("paca_direct"), BuildConfig.AUTH_HOST, s("superapp_package"))
}

/** A page of the three agents: the fleet platform its screens read, on this activity. */
abstract class AgentFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    protected fun WithPlatform(content: @Composable (AppCompatActivity) -> Unit) {
        val activity = requireActivity() as AppCompatActivity
        val platform = remember {
            val cache = SharedPreferencesStore(activity.getSharedPreferences(WATCHTOWER_PREFS, Context.MODE_PRIVATE))
            AndroidAppPlatform(activity, MapDocs(emptyMap()), AndroidStores({ cache }, { MemoryKvStore() }), userAgent = WATCHTOWER_UA)
                .also { FleetPlatform.install(it) }
        }
        CompositionLocalProvider(LocalAppPlatform provides platform) { content(activity) }
    }
}

class WatchtowerFragment : AgentFragment() {
    @Composable
    override fun Content() = WithPlatform { WatchtowerScreen(declared("agi_healing_watchtower", "analytics").toString()) }
}

class MorpheusFragment : AgentFragment() {
    private var web: WebView? = null
    private var canGoBack by mutableStateOf(false)

    @Composable
    override fun Content() = WithPlatform { activity ->
        val tab = remember { MorpheusTab.valueOf(requireArguments().getString(ARG_TAB)!!) }
        val surfaces = remember { morpheusSurfaces() }
        MorpheusScreen(
            tab = tab,
            surfaces = surfaces,
            probeRegistry = { com.diegonmarcos.superapp.fleetdata.FleetData.get(activity, PROBES_DATASET) { it } },
            openFleet = {
                val intent: Intent? = activity.packageManager.getLaunchIntentForPackage(surfaces.superappPackage)
                intent?.let { { activity.startActivity(it) } }
            },
            host = { state, collapse, argb -> host(activity, state, collapse, argb) },
        )
        // Back walks the web view's history first, as the app did.
        BackHandler(enabled = canGoBack && web?.visibility == View.VISIBLE) { web?.goBack() }
        DisposableEffect(Unit) { onDispose { web = null } }
    }

    private fun host(activity: AppCompatActivity, state: MorpheusState, collapse: BottomNavCollapse, argb: Int): WebHost = object : WebHost {
        private var loaded = 0

        override fun create(context: Any): Any = CloudWeb.create(context as Context, WebProfile.APP_PAGE).apply {   // Dagu and Paca: fleet SPAs
            setBackgroundColor(argb)
            webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
                /** #2045 the inner-scroller reporter, in every loaded page (Dagu and Paca scroll containers). */
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.let { ChromeWebScroll.inject(it) }
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    canGoBack = view?.canGoBack() == true
                }

                override fun onRecovered(dead: WebView, fresh: WebView?) {
                    if (fresh != null) { if (web === dead) web = fresh; ChromeWebScroll.attach(fresh, collapse) }
                }

                override fun onReceivedError(view: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                    // Main-frame failures only: a sub-resource that 404s is not the page being unreachable.
                    if (req?.isForMainFrame != true) return
                    state.showUnreachable(err?.description?.toString() ?: "no answer")
                }
            }
            web = this
            // the bridge's JavaScript interface must exist BEFORE the first load
            ChromeWebScroll.attach(this, collapse)
        }

        override fun update(view: Any) {
            val w = web ?: view as WebView
            ChromeWebScroll.attach(w, collapse)
            w.visibility = if (state.notice == null) View.VISIBLE else View.GONE
            val next = state.load
            if (next.seq == loaded) return
            loaded = next.seq
            next.url?.let { w.loadUrl(it) }
            next.html?.let { w.loadDataWithBaseURL(null, it, "text/html", "utf-8", null) }
        }
    }

    companion object {
        private const val ARG_TAB = "morpheus_tab"
        fun newInstance(tab: MorpheusTab) = MorpheusFragment().apply { arguments = Bundle().apply { putString(ARG_TAB, tab.name) } }
    }
}

class WatchdogFragment : AgentFragment() {
    private var bridge: WatchdogBridge? = null

    override fun onResume() {
        super.onResume()
        bridge?.renderLast()
    }

    @Composable
    override fun Content() = WithPlatform { activity -> WatchdogScreen { collapse, argb -> host(activity, collapse, argb) } }

    @SuppressLint("SetJavaScriptEnabled")
    private fun host(activity: AppCompatActivity, collapse: BottomNavCollapse, argb: Int): WebHost = object : WebHost {
        override fun create(context: Any): Any = CloudWeb.create(context as Context, WebProfile.APP_PAGE).apply {
            settings.useWideViewPort = false
            settings.loadWithOverviewMode = false
            setBackgroundColor(argb)
            val b = WatchdogBridge(activity, this)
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
            loadUrl("file:///android_asset/$DASHBOARD_ASSET")
        }

        override fun update(view: Any) { ChromeWebScroll.attach(view as WebView, collapse) }
    }
}

/** The fragment of a Self Healing subpage [pageId], or null when the id is not one of the three agents'. */
internal fun agentFragment(pageId: String): Fragment? = when (pageId) {
    "agi_healing_system" -> SelfHealingFragment.newInstance()
    "agi_healing_watchdog" -> WatchdogFragment()
    "agi_healing_watchtower" -> WatchtowerFragment()
    else -> MorpheusTab.entries.firstOrNull { it.page == pageId }?.let { MorpheusFragment.newInstance(it) }
}
