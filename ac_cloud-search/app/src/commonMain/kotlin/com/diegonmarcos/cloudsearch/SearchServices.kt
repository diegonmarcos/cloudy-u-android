package com.diegonmarcos.cloudsearch

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.SearchEngine
import com.diegonmarcos.cloudsearch.data.AgentService
import com.diegonmarcos.cloudsearch.data.FleetCalls
import com.diegonmarcos.cloudsearch.data.ModelCatalog
import com.diegonmarcos.cloudsearch.data.Prefs
import com.diegonmarcos.cloudsearch.data.SavedStore
import com.diegonmarcos.cloudsearch.kg.KgHost
import com.diegonmarcos.cloudsearch.ui.SearchState

/** Whether the AI-key owner engine holds a key for a provider, and why not. No key is in it. */
data class KeyStatus(val present: Boolean, val why: String)

/**
 * #2502 what the shared screens ask of the app and of the platform it runs on. The APK answers from BuildConfig, resources,
 * PackageManager and the fleet's content providers (data/Services); the browser from the same declarations baked into the page,
 * fetch and local storage (wasmJsMain/SearchWebHost).
 */
interface SearchServices {
    val cfg: SearchConfig
    val engine: SearchEngine
    val fleet: FleetCalls
    /** The API, Cloud, Me and Phone pages' readers. */
    val kg: KgHost
    val saved: SavedStore
    val prefs: Prefs
    /** The chat behind the AI pages, one per shell state. */
    fun newAssistant(): Assistant
    val models: ModelCatalog
    /** The Agents tab; null when the app declares no agents. */
    val agents: AgentService?

    /** Runs [block], whose network calls block, off the main thread (phone) or by replaying it as the answers arrive (browser). */
    suspend fun <T> io(block: () -> T): T
    fun now(): Long
    fun open(url: String)
    /** Whether a fleet app is installed; null where nothing can know (a browser). */
    fun installed(pkg: String): Boolean?
    /** Starts an installed fleet app; false when it cannot. */
    fun launch(pkg: String): Boolean
    /** Blocking: call inside [io]. */
    fun keyStatus(provider: String): KeyStatus
    fun openKeySettings(provider: String): Boolean

    /** res/values/strings.xml by name, formatted when arguments are given. */
    fun text(name: String, vararg args: Any): String
    /** res/values/colors.xml by name; null when there is none. */
    fun color(name: String): Color?
    /** res/drawable by name. */
    @Composable fun painter(name: String): Painter

    /** A UTC instant as a medium date, and as a medium date with a short time. */
    fun day(ms: Long): String
    fun stamp(ms: Long): String
    /** Two decimals with grouped thousands. */
    fun grouped2(v: Double): String

    /** The Search tab's page: the phone's kept WebView, a frame in a browser. */
    @Composable fun WebSearch(state: SearchState)
    /** What the platform keeps for [WebSearch] as long as the shell's state lives. */
    fun newWebPane(): Any?
}

/** build.json::sample_pages with the generated Fetching and SelfHosted pages, as JSON text. */
expect fun samplePagesDocument(): String
/** The fleet's apps (id, label, package), as JSON text. */
expect fun fleetAppsDocument(): String
expect val GIT_SHORT_SHA: String
