package com.diegonmarcos.cloudc3.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.PlatformTarget
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.fleet.platform.fleetPage
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.NavChromeScroll
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** The declared addresses the pages name (build.json: the `surfaces` of the page agi_healing_morpheus). */
data class Surfaces(val daguUrl: String, val pacaUrl: String, val pacaDirect: String, val authHost: String, val superappPackage: String)

/** The four pages of Morpheus; their declared page ids are "agi_morpheus_" + the name in lower case. */
enum class MorpheusTab(val label: String) {
    WORKFLOWS("Workflows"), HEALTH("Health"), FLEET("Fleet"), BOARDS("Boards");

    val page: String get() = "agi_morpheus_" + name.lowercase()
}

/** What the web view was last told to show; [seq] so that choosing a tab again loads it again. */
data class WebLoad(val seq: Int, val url: String? = null, val html: String? = null)

/** The screen's state: the chosen tab, the page of the web view, and the notice that replaces it (the web view is then hidden). */
class MorpheusState(val current: MorpheusTab, val surfaces: Surfaces) {
    var load by mutableStateOf(WebLoad(0))
        private set
    var notice by mutableStateOf<String?>(null)
        private set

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
            MorpheusTab.BOARDS ->
                "Paca is MESH-ONLY. There is no public edge certificate for " +
                    "${surfaces.pacaUrl.substringAfter("://").substringBefore('/')} — it measures 000 from the public edge " +
                    "while the service is perfectly healthy on ${surfaces.pacaDirect}.\n\n" +
                    "So this is almost certainly THIS PHONE being off the WireGuard " +
                    "mesh, and is NOT evidence that Paca is down. Connect the mesh " +
                    "and reopen the tab."
            MorpheusTab.WORKFLOWS ->
                "Dagu sits behind Authelia forward_auth. An unauthenticated " +
                    "request is answered with a redirect to ${surfaces.authHost}, " +
                    "which is the edge working. A hard failure like this one is " +
                    "usually no route rather than Dagu being down."
            else -> "The page did not load."
        }
        showNotice("COULD NOT LOAD\n\n$reason\n\n$where")
    }
}

/**
 * One Morpheus page. [host] builds the web view of the platform, [probeRegistry] reads the probe dataset (null = not served) and [openFleet]
 * answers the SuperApp's launch, or null where it cannot be opened.
 */
@Composable
fun MorpheusScreen(
    tab: MorpheusTab,
    surfaces: Surfaces,
    probeRegistry: () -> String?,
    openFleet: () -> (() -> Unit)?,
    host: (MorpheusState, BottomNavCollapse, Int) -> WebHost,
) {
    val platform = LocalAppPlatform.current
    val p = LocalKitPalette.current
    val state = remember(tab) { MorpheusState(tab, surfaces) }
    val browser = platform.target == PlatformTarget.BROWSER

    fun select() {
        when (tab) {
            // The Dagu web UI: the real workflow list, with the real Start
            // button. The SAME surface Cloud/C3/Observability already reads
            // through DaguClient — no second client, no second truth.
            MorpheusTab.WORKFLOWS -> state.loadUrl(state.surfaces.daguUrl)
            MorpheusTab.HEALTH -> showHealthRegistry(state, probeRegistry(), browser)
            MorpheusTab.FLEET -> showFleet(state, browser, openFleet)
            // Paca, rendered inline. It has no board API to wrap.
            MorpheusTab.BOARDS -> state.loadUrl(state.surfaces.pacaUrl)
        }
    }
    LaunchedEffect(state) { select() }
    NavChromeScroll { collapse ->
        val surface = p.surface.toArgb()
        val web = remember(collapse, state) { host(state, collapse, surface) }
        Column(Modifier.fillMaxSize().background(p.surface).fleetPage(tab.page)) {
            // Dagu and Paca refuse to be framed when their sign-in answers: a browser gets the page's own address as well.
            val url = state.load.url
            if (browser && state.notice == null && url != null) {
                Button(onClick = { platform.actions.openUrl(url) }) { Text("Open $url in a new tab") }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                HostedWebView(web, Modifier.fillMaxSize())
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
