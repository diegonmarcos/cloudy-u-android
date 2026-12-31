package com.diegonmarcos.capitalfinterm

import androidx.compose.runtime.Composable
import com.diegonmarcos.capitalfinterm.ui.fin.FinFontSet
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.KvStore

/* What the shared screens ask of the platform they run on. */

/** A data file the APK packs as an asset; on the web, one of the page's documents. */
expect fun platformAssetText(ctx: FleetContext, name: String): String

/** The last central-bank refresh saved on this device, null when there is none. */
expect fun platformCbCached(ctx: FleetContext): String?

/** Fetches the central-bank series from their sources; throws when none answers. */
expect suspend fun platformCbRefresh(ctx: FleetContext, decl: CbDecl): CbSnapshot

/** What the page says when a refresh fails. */
expect fun platformCbFailNote(decl: CbDecl): String

/** The provider keys' store. */
expect fun platformSecretBox(ctx: FleetContext): SecretBox

/** The holdings list. */
expect fun platformHoldings(ctx: FleetContext): KvStore

/** A cache threads may share (the web has one thread). */
expect fun <K : Any, V : Any> platformCache(): MutableMap<K, V>

/** The terminal's fonts. */
expect fun platformFinFonts(): FinFontSet

/** Runs [tasks] on at most [threads] threads (the web has one) and returns when they are done; with [waitMs] above 0, after that long at most. */
expect suspend fun platformParallel(threads: Int, waitMs: Long, tasks: List<suspend () -> Unit>)

/** Blocks the calling thread for [ms] (request pacing). */
expect fun platformSleep(ms: Long)

/** Runs [block] with no other thread inside a block of the same [lock] (the web has one thread). */
expect fun platformLocked(lock: Any, block: () -> Unit)

/** The app's GET with no credential, answers bounded to [maxBytes]. */
expect fun platformHttp(maxBytes: Int): Http

/** The IANA id of the zone the device is in ("Europe/Madrid"). */
expect fun platformZoneId(): String

/** A GET of the private mesh: plain http is allowed to [hosts] only (WireGuard encrypts the hop). */
expect fun platformMeshHttp(connectMs: Int, readMs: Int, hosts: Set<String>): Http

/** The version the About page prints (the APK's versionName). */
expect fun platformVersionName(ctx: FleetContext): String

/** Opens [url] outside the app (a browser; on the web a new tab). */
expect fun platformOpenUrl(ctx: FleetContext, url: String)

/** Puts [text] on the clipboard; false when the platform refuses. */
expect fun platformCopy(ctx: FleetContext, label: String, text: String): Boolean

/** Hands a text file to the platform's share sheet. */
expect fun platformShare(ctx: FleetContext, name: String, text: String)

/** The context that outlives a screen, for objects kept for the process. */
expect fun platformAppContext(ctx: FleetContext): FleetContext

/** True when the system asks for no motion. */
expect fun platformReduceMotion(ctx: FleetContext): Boolean

/** True while the screen is in front (the panels refresh only then). */
@Composable
expect fun platformResumed(): Boolean

/** The system Back, while [enabled]; a browser has no system Back the page can take. */
@Composable
expect fun platformBack(enabled: Boolean, onBack: () -> Unit)

/** True once [platformFinFonts] can read its files. */
@Composable
expect fun platformFontsReady(): Boolean
