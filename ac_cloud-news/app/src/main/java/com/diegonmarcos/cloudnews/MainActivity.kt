package com.diegonmarcos.cloudnews

import com.diegonmarcos.cloudlib.web.CloudChromeClient
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.WebProfile
import android.os.Bundle
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop1.rememberSuperAppAiLauncher
import com.diegonmarcos.superapp.updater.Updater
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Cloud News: the shared nav pattern (#1164) around the Compose tabs of commonMain; the news.html WebView underneath holds the player. The first row (Profile top-right opens Cloud
 * Account), the bottom nav and the page background are the shared libs'; the sections are build.json::ui (Media, Events, News,
 * Saved, Configs).
 */
class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private var mediaPlayer: MediaPlayerOverlay? = null
    private lateinit var host: AndroidNewsHost
    private lateinit var demo: DemoHost
    private val media = MediaState()
    private val events = EventsState()
    private val feed = FeedState()
    private var expandPlayer: () -> Unit = {}
    private var openFeed: () -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        webView = CloudWeb.create(this, WebProfile.APP_PAGE)
        // Without this the entire UI is a black box: the whole app is one
        // WebView, so a JS error or a diagnostic console.log went nowhere and
        // the devtools logcat endpoint could only ever show the Kotlin side.
        // Anything the page logs now lands in logcat under "NewsWeb", which
        // means /api/diagnostics/logcat can see it from another machine.
        webView.webChromeClient = object : CloudChromeClient(this) {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                val where = "${m.sourceId()?.substringAfterLast('/') ?: "?"}:${m.lineNumber()}"
                val line = "[$where] ${m.message()}"
                when (m.messageLevel()) {
                    ConsoleMessage.MessageLevel.ERROR -> Log.e("NewsWeb", line)
                    ConsoleMessage.MessageLevel.WARNING -> Log.w("NewsWeb", line)
                    else -> Log.i("NewsWeb", line)
                }
                return true
            }
        }
        // SECURITY: attaching a JavascriptInterface is only safe because this
        // WebView loads a LOCAL asset we ship (file:///android_asset/news.html)
        // and never navigates to remote content. Any remote page loaded here
        // would gain the same Java-callable surface as our own UI. Article
        // links are therefore handed to the system browser via
        // NewsBridge.openExternal(), never opened in this WebView.
        val bridge = NewsBridge(this)
        webView.addJavascriptInterface(bridge, "NewsBridge")
        // the Media tab: its own fetch door and the in-app YouTube player (same local-asset-only rule as above)
        mediaPlayer = MediaPlayerOverlay(this, webView) { expandPlayer() }.also { it.onClosed = { media.playing = "" } }
        val mediaBridge = MediaBridge(this) { mediaPlayer }
        webView.addJavascriptInterface(mediaBridge, "MediaBridge")
        host = AndroidNewsHost(this, bridge, mediaBridge, { mediaPlayer }, pageStore()) { webView.evaluateJavascript("loadSavedList()", null) }
        demo = DemoHost(host)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val p = mediaPlayer
                if (p != null && p.inFullscreen()) p.leaveFullscreen() else { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
            }
        })
        // the scroll bridge must exist BEFORE the first load (a JavaScript interface added later only reaches later pages); the shell sets its target
        com.diegonmarcos.superapp.bottomnav.ChromeWebScroll.attach(webView, null)
        // #2093 a row tap of the SuperApp's Inboxes board (`extapp:cloud-news#page:channel/<id>`) opens that channel of the feed
        feed.linked = linkedChannel(intent)
        webView.loadUrl("file:///android_asset/news.html")
        setContent { NewsShell() }
        Updater.start(this)
    }

    private fun pageStore() = object : PageStore {
        override suspend fun ready() = withContext(Dispatchers.Main) {
            while (!suspendCoroutine { done -> webView.evaluateJavascript("typeof openLinkedChannel") { done.resume(it == "\"function\"") } }) delay(50)
        }

        override suspend fun get(key: String): String? = withContext(Dispatchers.Main) {
            suspendCoroutine { done ->
                webView.evaluateJavascript("localStorage.getItem(${org.json.JSONObject.quote(key)})") { v ->
                    done.resume(org.json.JSONTokener(v ?: "null").nextValue() as? String)
                }
            }
        }
    }

    private fun linkedChannel(intent: android.content.Intent?): String? =
        com.diegonmarcos.superapp.devtools.PageLink.consume(intent)?.takeIf { it.kind == "channel" }?.seg(0)?.takeIf { it.isNotBlank() }

    /** #2093 the app is already up: the News tab opens on the channel the tap named. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        linkedChannel(intent)?.let {
            feed.linked = it
            openFeed()
        }
    }

    /** #2093 leaving the app starts the clock of the unread report: what arrives after this is new. */
    override fun onStop() { NewsUnreadReport.markSeen(applicationContext); super.onStop() }

    override fun onPause() { mediaPlayer?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); mediaPlayer?.onResume() }
    override fun onDestroy() { mediaPlayer?.destroy(); super.onDestroy() }

    @Composable
    private fun NewsShell() {
        var section by remember { mutableStateOf(NAV.default()?.id ?: "feed") }
        val scope = rememberCoroutineScope()
        var configsPage by remember { mutableStateOf("media") }
        // theme, pictures and the sources on offer, re-read on every tab and after Configs changes one
        var pageLook by remember { mutableStateOf<PageLook?>(null) }
        var lookVersion by remember { mutableIntStateOf(0) }
        val systemDark = isSystemInDarkTheme()
        LaunchedEffect(section) {
            // what the engine holds may have changed since the last tab
            demo.forget()
            if (section != "media" && media.playing.isNotEmpty()) host.playerMode(true, media.slot)
            if (section == "media" && media.playing.isNotEmpty()) host.playerMode(false, media.slot)
        }
        LaunchedEffect(section, lookVersion, systemDark) {
            val prefs = demo.stored(EventsKeys.SOURCES)
            pageLook = PageLook(
                dark = PageStorage.dark(demo.stored(PageStorage.THEME), systemDark),
                images = PageStorage.images(demo.stored(PageStorage.IMAGES)),
                youtube = sourceOffered(parseSourceDecls(demo.sourceDecl()), prefs, "media", "youtube"),
            )
        }
        val go: (String) -> Unit = { section = it }
        // #1470 Configs: Media | Events | News | Apify are the app's own groups, General | Perms | About the fleet's shared pages.
        val pickConfigs: (String) -> Unit = { configsPage = it }
        expandPlayer = { go("media") }
        openFeed = { go("feed") }
        val current = NAV.section(section)
        NavBarTopFirstRowScaffold(
            title = current?.label ?: getString(R.string.app_name),
            // The title island lists the five sections (each a single page), so a pick switches the page's tab.
            // #1483 under the open Configs its pages (the page's own groups + the fleet tail), so the dropdown lists each and a pick lands on it
            hierarchy = NAV.bottomSections().flatMap { s ->
                if (s.id == section && s.id == "configs")
                    titleHierarchy(s.copy(pages = com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(s.pages)), configsPage)
                else listOf(HierarchyEntry(s.id, s.label, 0, s.id, selected = s.id == section))
            },
            // #1483 every declared section (bar and off-bar) is a peer in the title dropdown: a user reaches every page from it
            sections = NAV.sections,
            onNavigate = { e -> if (e.depth > 0 && e.sectionId == "configs") pickConfigs(e.id) else go(e.sectionId) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { go("configs") },
            onAi = rememberSuperAppAiLauncher(),
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
        ) {
            TopBarDrawer { close ->
                NAV.bottomSections().forEach { sec ->
                    Text(
                        sec.label,
                        Modifier.fillMaxWidth().clickable { go(sec.id); close() }.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                }
            }
            NavBarBottomHost(
                entries = NAV.islandEntries(),
                selectedId = section,
                onSelect = { go(it.id) },
            ) {
                // #1470 Configs is Media | Events | News | Apify (the page's own groups) then General | Perms | About (the fleet's shared pages, libs:ui-nav-bars, drawn over the page).
                val configsOpen = section == "configs"
                Column(Modifier.fillMaxSize()) {
                    if (configsOpen) {
                        NavBarTopSecondRow(
                            // #1630 {own tabs} | Agents, Perms, Logcat, X-Ray App, About
                            pages = com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(current?.pages.orEmpty()), selectedId = configsPage,
                            onSelect = { pickConfigs(it.id) }, dark = true, underTopChrome = false,
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        ChromeWebView(webView)
                        val look = pageLook
                        // every tab but Media reads through [DemoHost]; Media always reads YouTube itself
                        if (look != null && section != "media") Column(Modifier.fillMaxSize()) {
                            if (demo.on) DemoBanner(dark = look.dark) { scope.launch { demo.setMode("off") } }
                            when (section) {
                                "feed" -> key(demo.generation) { FeedScreen(demo, feed, dark = look.dark, images = look.images, Modifier.testTag("news:feed")) }
                                "saved" -> key(demo.generation) { SavedScreen(demo, dark = look.dark, images = look.images, Modifier.testTag("news:saved")) }
                                "events" -> key(demo.generation) { EventsScreen(demo, events, dark = look.dark, images = look.images, Modifier.testTag("news:events")) }
                                else -> ConfigsScreen(demo, configsPage, dark = look.dark, onLook = { lookVersion++ }, Modifier.testTag("news:configs"))
                            }
                        }
                        if (section == "media" && look != null) MediaScreen(host, media, dark = look.dark, images = look.images, offered = look.youtube, Modifier.testTag("news:media"))
                        if (configsOpen && isFleetConfigsPage(configsPage)) {
                            Box(Modifier.fillMaxSize().background(ThemeBackground.colors(true).top).testTag("news:configs:page:$configsPage")) {
                                FleetConfigsPageBody(configsPage, onAppConfigs = { pickConfigs("news") })
                            }
                        }
                    }
                }
            }
        }
    }

    private data class PageLook(val dark: Boolean, val images: Boolean, val youtube: Boolean)

    companion object {
        /** build.json::ui as baked into BuildConfig: the bottom nav's items (Media, Events, News, Saved, Configs) and their sections. */
        val NAV: NavDecl by lazy {
            NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION)
        }
    }
}
