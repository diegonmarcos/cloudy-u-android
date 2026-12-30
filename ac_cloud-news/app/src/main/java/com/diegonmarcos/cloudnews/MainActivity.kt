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
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.navbartop1.rememberSuperAppAiLauncher
import com.diegonmarcos.superapp.updater.Updater
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    private val shell = ShellState(null)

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
        mediaPlayer = MediaPlayerOverlay(this, webView) { shell.go("media") }.also { it.onClosed = { shell.media.playing = "" } }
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
        shell.feed.linked = linkedChannel(intent)
        webView.loadUrl("file:///android_asset/news.html")
        setContent { NewsShell(shell, host, demo, onAi = rememberSuperAppAiLauncher()) { ChromeWebView(webView) } }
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
            shell.feed.linked = it
            shell.go("feed")
        }
    }

    /** #2093 leaving the app starts the clock of the unread report: what arrives after this is new. */
    override fun onStop() { NewsUnreadReport.markSeen(applicationContext); super.onStop() }

    override fun onPause() { mediaPlayer?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); mediaPlayer?.onResume() }
    override fun onDestroy() { mediaPlayer?.destroy(); super.onDestroy() }
}
