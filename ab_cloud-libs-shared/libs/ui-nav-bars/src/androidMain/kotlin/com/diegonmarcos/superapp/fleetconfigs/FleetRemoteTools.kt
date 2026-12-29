package com.diegonmarcos.superapp.fleetconfigs

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import com.diegonmarcos.superapp.perms.Perms
import com.diegonmarcos.superapp.perms.PermsSettings
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * #2301 THE remote-control tooling of the fleet as one registry: what Configs > Remote Control draws, in every app. Each tool answers its
 * REAL state (a real call or a real system setting, never a proxy); a further remote tool registers itself with [register].
 * Every probe and test blocks: call them off the UI thread.
 */
public object FleetRemoteTools {
    public const val ID: String = "remote"
    public const val LABEL: String = "Remote Control"

    public const val SELF: String = "self"
    public const val OPENDIVE: String = "opendive"
    public const val ACCESSIBILITY: String = "accessibility"
    public const val SHELL: String = "shell"
    public const val ROUTES: String = "routes"

    private const val BROWSER = "com.diegonmarcos.cloudbrowser"
    private const val WEBSERVER = "com.diegonmarcos.cloudwebserver"

    /** [on] null = no switch here (the reason is in the rows). [lastUse] 0 = never or not known. */
    public class State(
        public val up: Boolean, public val status: String, public val rows: List<Pair<String, String>> = emptyList(),
        public val on: Boolean? = null, public val lastUse: Long = 0L, public val audit: List<String> = emptyList(),
    )

    /** What a test button answered; [image] is base64 when the tool returned a picture. */
    public class Answer(public val text: String, public val image: String? = null)

    public class Tool(
        public val id: String, public val title: String, public val state: (Context) -> State,
        public val setOn: ((Context, Boolean) -> Unit)? = null,
        public val tests: List<Pair<String, (Context) -> Answer>> = emptyList(),
        /** (button label, open) pairs that open where the rest is set; false = it could not be opened. */
        public val opens: List<Pair<String, (Context) -> Boolean>> = emptyList(),
    )

    private val extra = java.util.concurrent.CopyOnWriteArrayList<Tool>()

    public fun register(tool: Tool) {
        extra.removeAll { it.id == tool.id }
        extra.add(tool)
    }

    public fun all(): List<Tool> = listOf(self, openDive, accessibility, shell, routes) + extra

    public fun registerTab() {
        FleetConfigsExtensions.register(FleetConfigsTab(ID, LABEL, "devices") { dark -> FleetRemotePage(dark) })
    }

    public fun time(ms: Long): String = if (ms <= 0L) "never" else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))

    /** `at=<ms>` of an audit line. */
    public fun atOf(line: String): Long = line.substringAfter("at=", "").substringBefore(' ').toLongOrNull()?.let { if (it < 100_000_000_000L) it * 1000 else it } ?: 0L

    /** One provider call of another fleet app: its payload, or why there is none. */
    private fun ask(ctx: Context, authority: String, method: String, arg: String = "{}"): Pair<JSONObject?, String> {
        val b: Bundle = runCatching { ctx.contentResolver.call(Uri.parse("content://$authority"), method, arg, null) }.getOrNull()
            ?: return null to "no door at $authority (app not installed, or an older version)"
        val payload = runCatching { JSONObject(b.getString("payload").orEmpty()) }.getOrNull()
        return if (b.getBoolean("ok")) (payload ?: JSONObject()) to "" else null to b.getString("error").orEmpty().ifEmpty { "refused" }
    }

    private fun version(ctx: Context, pkg: String): String? = runCatching { ctx.packageManager.getPackageInfo(pkg, 0).versionName ?: "?" }.getOrNull()

    private fun launch(pkg: String): (Context) -> Boolean = { ctx ->
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
        i != null && runCatching { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    /** The status line of one unauthenticated ping of a loopback listener (401 = it answers and asks for the token), or null. */
    private fun ping(port: Int, pkg: String): String? = runCatching {
        java.net.Socket().use { s ->
            s.connect(java.net.InetSocketAddress("127.0.0.1", port), 400)
            s.soTimeout = 2000
            s.getOutputStream().write("GET /app/$pkg/api/system/ping HTTP/1.0\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
            s.getInputStream().bufferedReader().readLine()?.substringAfter(' ', "")?.ifEmpty { null }
        }
    }.getOrNull()

    // ── #2300 this app's own window, through its own `<package>.screen` door (libs:devtools, in every app) ──
    private fun own(ctx: Context, method: String, arg: JSONObject = JSONObject()): Answer {
        val (o, why) = ask(ctx, "${ctx.packageName}.screen", method, arg.put("_caller", "remote-control-test").toString())
        if (o == null) return Answer(why)
        return when {
            o.has("data") -> Answer("${o.optInt("image_width")}x${o.optInt("image_height")} ${o.optString("mime")} of ${o.optInt("width")}x${o.optInt("height")} px", o.getString("data"))
            o.has("windows") -> o.toString().let { Answer("${Regex("\"ref\":").findAll(it).count()} nodes, ${o.optString("kind")}\n${it.take(600)}") }
            else -> Answer("done: ${o.optString("action")} on ${o.optString("ref")}")
        }
    }

    private fun strings(a: org.json.JSONArray?): List<String> = a?.let { (0 until it.length()).map { i -> it.getString(i) } }.orEmpty()

    private val self = Tool(
        SELF, "Self-capture, screen description, self-actions",
        state = { ctx ->
            val (o, why) = ask(ctx, "${ctx.packageName}.screen", "status")
            val on = o?.optBoolean("enabled")
            val served = o?.optBoolean("served") == true
            val audit = strings(o?.optJSONArray("audit"))
            State(
                on == true && served, if (on == null) why else if (!on) "OFF (switched off here)" else if (!served) "OFF (this app's Debug API is off)" else "ON",
                listOf("needs" to "nothing: no adb, no Accessibility", "scope" to "this app's own windows, while on screen", "secure screens" to "not photographed; texts redacted"),
                on, audit.firstOrNull()?.let { atOf(it) } ?: 0L, audit,
            )
        },
        setOn = { ctx, on -> ask(ctx, "${ctx.packageName}.screen", "set_enabled", JSONObject().put("enabled", on).toString()) },
        tests = listOf<Pair<String, (Context) -> Answer>>(
            "Screenshot" to { own(it, "screenshot") },
            "Describe screen" to { own(it, "ui_tree") },
            "Scroll" to { own(it, "action", JSONObject().put("action", "scroll")) },
        ),
    )

    // ── #2261 OpenDive: Cloud Browser's engine ──
    private val openDive = Tool(
        OPENDIVE, "OpenDive screenshots (web pages)",
        state = { ctx ->
            val v = version(ctx, BROWSER)
            val (p, why) = if (v == null) null to "Cloud Browser is not installed" else ask(ctx, "$BROWSER.opendive", "allowed")
            val audit = strings(p?.optJSONArray("audit"))
            val on = p?.takeIf { it.has("allowed") }?.optBoolean("allowed")
            State(
                on == true, if (on == true) "ON" else if (on == false) "OFF" else why.ifEmpty { "update Cloud Browser" },
                listOf("engine" to "Cloud Browser ${v ?: "not installed"}", "captures" to "the engine's own off-screen web pages"),
                on, audit.firstOrNull()?.let { atOf(it) } ?: 0L, audit,
            )
        },
        setOn = { ctx, on -> ask(ctx, "$BROWSER.opendive", "set_allowed", JSONObject().put("allowed", on).toString()) },
        tests = listOf<Pair<String, (Context) -> Answer>>("Screenshot" to { ctx ->
            val (p, why) = ask(ctx, "$BROWSER.opendive", "screenshot")
            if (p == null) Answer(why) else Answer("page captured", p.optString("base64").ifEmpty { null })
        }),
        opens = listOf("Cloud Browser" to launch(BROWSER)),
    )

    // ── #2277 the accessibility service of Cloud C3 Webserver ──
    private val accessibility = Tool(
        ACCESSIBILITY, "Accessibility screenshots and input (whole phone)",
        state = { ctx ->
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty().split(':').any { it.startsWith("$WEBSERVER/") }
            val v = version(ctx, WEBSERVER)
            val (p, why) = if (v == null) null to "Cloud C3 Webserver is not installed" else ask(ctx, "$WEBSERVER.remotetools", "status")
            val on = p?.optBoolean("allowed")
            val audit = strings(p?.optJSONArray("audit"))
            State(
                enabled && on == true,
                if (!enabled) "DISABLED in Android settings" else if (p == null) "enabled; $why" else if (on != true) "OFF in Cloud C3 Webserver" else "ON",
                listOf(
                    "service" to if (enabled) "enabled in Android" else "not enabled", "host" to "Cloud C3 Webserver ${v ?: "not installed"}",
                    "bound" to (p?.optBoolean("connected")?.toString() ?: "unknown"), "input" to "tap, swipe, long-press, text, back, home, recents (mesh: peers.input)",
                ),
                on, p?.optLong("last_capture") ?: 0L, audit,
            )
        },
        setOn = { ctx, on -> ask(ctx, "$WEBSERVER.remotetools", "set_allowed", JSONObject().put("allowed", on).toString()) },
        tests = listOf<Pair<String, (Context) -> Answer>>("Screenshot" to { ctx ->
            val (p, why) = ask(ctx, "$WEBSERVER.remotetools", "screencap")
            if (p == null) Answer(why) else Answer("${p.optInt("image_width")}x${p.optInt("image_height")} of the whole screen", p.optString("data").ifEmpty { null })
        }),
        opens = listOf(
            // #1274 libs:perms owns every permission settings page
            "Accessibility settings" to { ctx: Context -> Perms.catalogue(ctx).byId("accessibility")?.let { PermsSettings.open(ctx, it) } == true },
            "Cloud C3 Webserver" to launch(WEBSERVER),
        ),
    )

    // ── the shell path, off by design ──
    private val shell = Tool(
        SHELL, "Shell path (adb / Shizuku)",
        state = { ctx ->
            fun flag(k: String) = runCatching { Settings.Global.getInt(ctx.contentResolver, k, 0) == 1 }.getOrDefault(false)
            val usb = flag(Settings.Global.ADB_ENABLED)
            val wifi = flag("adb_wifi_enabled")
            State(
                usb || wifi, if (usb || wifi) "ADB is ON in Android" else "OFF by design (ADB is off)",
                listOf(
                    "USB debugging" to if (usb) "on" else "off", "Wireless debugging" to if (wifi) "on" else "off",
                    "would add" to "system logcat, grants, force-stop, any key event, screenshots without Accessibility",
                    "switch" to "none here: ADB stays off (owner decision)",
                ),
            )
        },
    )

    // ── which route answers ──
    private val routes = Tool(
        ROUTES, "Remote routes",
        state = { ctx ->
            val v = version(ctx, WEBSERVER)
            val (door, why) = if (v == null) null to "not installed" else ask(ctx, "$WEBSERVER.remotetools", "status")
            val gateway = ping(38080, ctx.packageName)
            State(
                door != null, if (door != null) "Cloud C3 Webserver answers" else "Cloud C3 Webserver: $why",
                listOf(
                    "mesh tools" to "peers.app_screenshot, peers.app_ui_tree, peers.app_action (Cloud C3 Webserver ${v ?: "not installed"}; its mesh listener is not probed from here)",
                    "SuperApp gateway :38080" to if (gateway == null) "not answering (not needed by the mesh tools)" else "answers $gateway",
                ),
            )
        },
    )
}
