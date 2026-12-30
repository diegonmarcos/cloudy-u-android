package com.diegonmarcos.morpheus

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.PlatformTarget
import com.diegonmarcos.fleet.platform.fleetContext
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsScreen
import com.diegonmarcos.superapp.navbartop1.HierarchyEntry
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** #2045 the test tag of the tab row (the screen's nav chrome), the part that hides on a downward scroll of a web tab. */
internal const val TABS_TAG = "morpheus:tabs"

/** The tabs; the build.json::ui page ids are their names in lower case. */
internal enum class Tab(val label: String, val icon: String) {
    WORKFLOWS("Workflows", "account_tree"), HEALTH("Health", "monitor_heart"), FLEET("Fleet", "dns"), BOARDS("Boards", "table_chart")
}

/** What the web view was last told to show; [seq] so that choosing a tab again loads it again. */
internal data class WebLoad(val seq: Int, val url: String? = null, val html: String? = null)

/** The screen's state: the chosen tab, the page of the web view, and the notice that replaces it (the web view is then hidden). */
internal class MorpheusState(initial: Tab, val surfaces: Surfaces = platformSurfaces()) {
    var current by mutableStateOf(initial)
        private set
    var load by mutableStateOf(WebLoad(0))
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    fun choose(t: Tab) { current = t }
    fun loadUrl(url: String) { notice = null; load = WebLoad(load.seq + 1, url = url) }
    fun showHtml(html: String) { notice = null; load = WebLoad(load.seq + 1, html = html) }
    fun showNotice(text: String) { notice = text }


    /**
     * A page that would not load says so, and says what it means for THIS
     * target. Blank is the one thing it must never be — a white rectangle
     * where a board should be reads as "the board is gone".
     */
    fun showUnreachable(reason: String) {
        val where = when (current) {
            Tab.BOARDS ->
                "Paca is MESH-ONLY. There is no public edge certificate for " +
                    "${surfaces.pacaUrl.substringAfter("://").substringBefore('/')} — it measures 000 from the public edge " +
                    "while the service is perfectly healthy on ${surfaces.pacaDirect}.\n\n" +
                    "So this is almost certainly THIS PHONE being off the WireGuard " +
                    "mesh, and is NOT evidence that Paca is down. Connect the mesh " +
                    "and reopen the tab."
            Tab.WORKFLOWS ->
                "Dagu sits behind Authelia forward_auth. An unauthenticated " +
                    "request is answered with a redirect to ${surfaces.authHost}, " +
                    "which is the edge working. A hard failure like this one is " +
                    "usually no route rather than Dagu being down."
            else -> "The page did not load."
        }
        showNotice("COULD NOT LOAD\n\n$reason\n\n$where")
    }
}

@Composable
internal fun MorpheusScreen(start: String?) {
    val platform = LocalAppPlatform.current
    val ctx = fleetContext()
    val p = LocalKitPalette.current
    val state = remember { MorpheusState(Tab.entries.firstOrNull { it.name.equals(start, ignoreCase = true) } ?: Tab.WORKFLOWS) }
    val browser = platform.target == PlatformTarget.BROWSER

    fun select(t: Tab) {
        state.choose(t)
        when (t) {
            // The Dagu web UI: the real workflow list, with the real Start
            // button. The SAME surface Cloud/C3/Observability already reads
            // through DaguClient — no second client, no second truth.
            Tab.WORKFLOWS -> state.loadUrl(state.surfaces.daguUrl)
            Tab.HEALTH -> showHealthRegistry(state, platformProbeRegistry(ctx), browser)
            Tab.FLEET -> showFleet(state, browser) { platformOpenFleetPanel(ctx) }
            // Paca, rendered inline. It has no board API to wrap.
            Tab.BOARDS -> state.loadUrl(state.surfaces.pacaUrl)
        }
    }
    LaunchedEffect(Unit) { select(state.current) }
    // #2045 the tab row hides on a downward scroll of the page and comes back on an upward one, like the nav chrome of every page
    // of the fleet: the screen owns the fleet's ONE chrome collapse (NavChromeScroll, the scroll policy in force), the WebView's
    // scroll is bridged to it (libs:bottomnav ChromeWebScroll, before the first load and on every composition) and the row is
    // drawn through ChromeBarVisibility. Never setOnTouchListener / setOnScrollChangeListener on the WebView: the bridge holds both.
    // #2484 the fleet's first row (Url | Home AI Settings): Home is the icon grid of the pages, Settings draws its parents inline
    var configs by remember { mutableStateOf(false) }
    NavBarTopFirstRowScaffold(
        title = state.current.label,
        hierarchy = listOf(state.current.name.lowercase().let { HierarchyEntry(it, state.current.label, 0, it, selected = true) }),
        sections = Tab.entries.map { NavSection(it.name.lowercase(), it.label, it.icon) },
        onNavigate = { e -> Tab.entries.firstOrNull { it.name.equals(e.sectionId, ignoreCase = true) }?.let(::select) },
        onAccount = rememberAccountLauncher(),
        onConfigs = { configs = true },
        modifier = Modifier.background(p.surface).windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)),
    ) {
    NavChromeScroll { collapse ->
        val surface = p.surface.toArgb()
        val host = remember(collapse) { platformMorpheusHost(ctx, state, collapse, surface) }
        Column(Modifier.fillMaxSize().background(p.surface).fleetPage(state.current.name.lowercase())) {
            ChromeBarVisibility(Modifier.testTag(TABS_TAG), hidden = !collapse.firstRowVisible) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Tab.entries.forEach { t ->
                        Button(
                            onClick = { select(t) },
                            shape = RectangleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = p.surfaceSelected, contentColor = p.accent,
                            ),
                        ) { Text(t.label) }
                    }
                }
            }
            // Dagu and Paca refuse to be framed when their sign-in answers: a browser gets the page's own address as well.
            val url = state.load.url
            if (browser && state.notice == null && url != null) {
                Button(onClick = { platform.actions.openUrl(url) }) { Text("Open $url in a new tab") }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                HostedWebView(host, Modifier.fillMaxSize())
                // Scrollable, because these notices are long on purpose: an
                // explanation that is cut off at the fold explains nothing.
                state.notice?.let { text ->
                    Column(Modifier.fillMaxSize().background(p.surface).verticalScroll(rememberScrollState())) {
                        Text(
                            text,
                            color = p.textPrimary,
                            fontSize = 15.sp,
                            // one declared line pitch for both engines, a whole 47 px at the parity density (the phone's own for this size)
                            lineHeight = 17.9.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                        )
                    }
                }
            }
        }
    }
    }
    // Settings > Apps Configs: this app has no page of its own, so it is the shared Configs, drawn inline under Settings
    if (configs) FleetConfigsScreen(FleetConfigsPage.General, dark = true, onDismiss = { configs = false }, onAppConfigs = { configs = false })
}

/**
 * The probe registry — WHAT "HEALTHY" IS DECLARED TO MEAN.
 *
 * Declarations, and it says so at the top. This app does not run probes
 * and does not display live results: those are produced by the
 * cloud-health-*.sh family, scheduled by Dagu, and published to ntfy. A
 * tile here coloured green would be a colour with nothing behind it, which
 * is precisely the failure this whole product is trying to stop.
 *
 * The registry is the one shipped in the CLI (da_morpheus/data/probes.json),
 * served at runtime (tier 2, fleet/morpheus-probes) from the private repo, so the public repo holds no copy.
 */
private fun showHealthRegistry(state: MorpheusState, raw: String?, browser: Boolean) {
    if (raw == null) {
        state.showNotice(
            if (browser) {
                "PROBE REGISTRY NOT AVAILABLE IN A BROWSER\n\n" +
                    "The registry (fleet/morpheus-probes) names internal hosts, so it is served only to the phone by Cloud Account. " +
                    "This page shows nothing rather than an empty list that would read as 'no probes are declared'."
            } else {
                "PROBE REGISTRY NOT SERVED YET\n\n" +
                    "Cloud Account has not delivered the registry (fleet/morpheus-probes) to this phone yet, so " +
                    "this page shows nothing rather than an empty list that would read as " +
                    "'no probes are declared'. Open Cloud Account once with the fleet bearer granted, then retry."
            },
        )
        return
    }

    val html = try {
        registryHtml(raw)
    } catch (t: IllegalArgumentException) {
        state.showNotice(
            "PROBE REGISTRY IS NOT VALID JSON\n\n${t.message}\n\n" +
                "Showing nothing rather than a partial list that would look complete."
        )
        return
    }
    state.showHtml(html)
}

/** The registry page of the dataset [raw]; throws IllegalArgumentException when it is not that JSON. */
internal fun registryHtml(raw: String): String {
    val html = StringBuilder(HEAD)
    html.append("<p class=b>DECLARATIONS ONLY. Nothing on this page was measured. ")
    html.append("The probes run in Dagu and report to ntfy; this is the inventory of ")
    html.append("what is declared, not a status board.</p>")
    val doc = Json.parseToJsonElement(raw).jsonObject

    html.append("<h2>Endpoint probes</h2>")
    html.append("<p class=n>Measured by the <code>c3-morpheus</code> CLI ")
    html.append("(<code>c3-morpheus probe</code>). Three results, never two: ")
    html.append("up, down, and <b>unavailable</b> — could not measure. ")
    html.append("A probe that cannot run is neither healthy nor failing.</p>")
    val eps = doc.objects("endpoint_probes")
    for (p in eps) {
        html.append("<div class=r><b>${esc(p.str("name"))}</b> ")
        html.append("<span class=t>${esc(p.str("reach"))}</span><br>")
        html.append("<code>${esc(p.str("url"))}</code><br>")
        html.append("<span class=n>${esc(p.str("description"))}</span><br>")
        html.append("<span class=n>ntfy: ${esc(p.str("topic"))}</span></div>")
    }

    html.append("<h2>Script probes</h2>")
    html.append("<p class=n>Owned by cloud-infra, scheduled by Dagu. ")
    html.append("Morpheus declares and validates them; it does not reimplement ")
    html.append("them, and v1 cannot trigger them — see below.</p>")
    val sps = doc.objects("script_probes")
    for (p in sps) {
        html.append("<div class=r><b>${esc(p.str("name"))}</b><br>")
        html.append("<span class=n>${esc(p.str("description"))}</span><br>")
        html.append("<span class=n>dag: ${esc(p.str("dag"))} &middot; ")
        html.append("ntfy: ${esc(p.str("topic"))}</span>")
        val defect = p.str("known_defect")
        if (defect.isNotBlank()) {
            html.append("<div class=d>KNOWN DEFECT — ${esc(defect)}</div>")
        }
        html.append("</div>")
    }
    html.append("<h2>Not wired</h2>")
    html.append("<div class=r>This app cannot START a probe or a workflow. ")
    html.append("Triggering is a privileged capability and the authenticated path ")
    html.append("is being built once, in <code>libs/ops</code>: Dagu ")
    html.append("<code>POST /api/v1/dags/{name}/start</code> with a fresh ")
    html.append("client_credentials token per run, plus a server-side GHA dispatch ")
    html.append("proxy. A second client here would be a second thing to keep in sync ")
    html.append("with Authelia. Until it lands, use the Start button in the ")
    html.append("Workflows tab, which is Dagu's own.</div>")
    html.append("</body></html>")
    return html.toString()
}

private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().map { it.jsonObject }

private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

/**
 * The fleet control panel. The SuperApp already owns it — a Constellation
 * page managing ~57 apps — so this hands off to it rather than shipping a
 * second updater that would fight the first over package ids.
 *
 * When the SuperApp is not installed this says exactly that. It does not
 * silently do nothing, and it does not pretend a fleet panel exists here.
 */
private fun showFleet(state: MorpheusState, browser: Boolean, open: () -> (() -> Unit)?) {
    if (browser) {
        state.showNotice(
            "FLEET PANEL NOT AVAILABLE IN A BROWSER\n\n" +
                "The fleet control panel is the SuperApp's Constellation page on the phone, which manages the whole app " +
                "fleet and its updates. Morpheus deliberately does not ship a second fleet updater.",
        )
        return
    }
    val launch = open()
    if (launch == null) {
        state.showNotice(
            "FLEET PANEL NOT AVAILABLE ON THIS DEVICE\n\n" +
                "The fleet control panel is the SuperApp's Constellation page " +
                "(${state.surfaces.superappPackage}), which manages the whole app " +
                "fleet and its updates. It is not installed here, so there is " +
                "nothing to open.\n\n" +
                "Morpheus deliberately does not ship a second fleet updater: two " +
                "updaters keyed on the same package ids would fight each other."
        )
        return
    }
    state.showNotice(
        "Opening the fleet panel in the SuperApp (Constellation).\n\n" +
            "Morpheus does not ship its own — the SuperApp already manages the " +
            "fleet, and a second updater would fight it."
    )
    launch()
}

private fun esc(s: String) = s
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private const val HEAD = """<!doctype html><html><head><meta name=viewport
content="width=device-width,initial-scale=1"><style>
body{background:#0b0e14;color:#c8d4e0;font:15px/1.5 -apple-system,sans-serif;padding:16px;margin:0}
h2{color:#78c8ff;font-size:16px;margin:24px 0 8px}
code{color:#8fd6a0;font-size:13px;word-break:break-all}
.r{border-left:3px solid #2a3a4a;padding:8px 12px;margin:8px 0;background:#101520}
.n{color:#7f8c9a;font-size:13px}
.t{color:#ffb44a;font-size:12px;text-transform:uppercase}
.b{background:#1a1408;border-left:3px solid #ffb44a;padding:10px 12px;font-size:14px}
.d{background:#2a1010;border-left:3px solid #ff6b6b;color:#ffb0b0;padding:8px 10px;margin-top:8px;font-size:13px}
</style></head><body>"""
