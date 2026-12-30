package com.diegonmarcos.cloudnews

import android.os.Bundle
import android.view.View
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.superapp.bottomnav.FleetChrome
import com.diegonmarcos.superapp.navbartop1.rememberSuperAppAiLauncher
import com.diegonmarcos.superapp.updater.Updater

/**
 * Cloud News: the shared nav pattern (#1164) around the Compose tabs of commonMain ([NewsShell]). The first row (Profile top-right opens Cloud
 * Account), the bottom nav and the page background are the shared libs'; the sections are build.json::ui (Media, Events, News,
 * Saved, Configs).
 */
class MainActivity : AppCompatActivity() {
    private var mediaPlayer: MediaPlayerOverlay? = null
    private lateinit var host: AndroidNewsHost
    private lateinit var demo: DemoHost
    private val shell = ShellState(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FleetChrome.apply(this)
        val bridge = NewsBridge(this)
        // the box under the tabs: the in-app player sits over it
        val anchor = View(this)
        mediaPlayer = MediaPlayerOverlay(this, anchor) { shell.go("media") }.also { it.onClosed = { shell.media.playing = "" } }
        val mediaBridge = MediaBridge(this)
        val choices = ChoiceStore(getSharedPreferences(ChoiceStore.STORE, MODE_PRIVATE), { openMigrationPage(this) }) { reportMigration(this, it) }
        host = AndroidNewsHost(this, bridge, mediaBridge, { mediaPlayer }, choices)
        demo = DemoHost(host)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val p = mediaPlayer
                if (p != null && p.inFullscreen()) p.leaveFullscreen() else { isEnabled = false; onBackPressedDispatcher.onBackPressed(); isEnabled = true }
            }
        })
        // #2093 a row tap of the SuperApp's Inboxes board (`extapp:cloud-news#page:channel/<id>`) opens that channel of the feed
        shell.feed.linked = linkedChannel(intent)
        setContent {
            NewsShell(shell, host, demo, onAi = rememberSuperAppAiLauncher()) { AndroidView(factory = { anchor }, modifier = Modifier.fillMaxSize()) }
        }
        Updater.start(this)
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
