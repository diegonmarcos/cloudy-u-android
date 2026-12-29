package com.diegonmarcos.superapp.fleetxray.tests

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/** One clickable navigation node of a screen: [key] is stable across screens, [ref] names it on this one only. */
public data class WalkNode(val ref: String, val key: String, val selected: Boolean)

public data class WalkScreen(val tabs: List<WalkNode>, val back: String?, val nodes: Int)

public data class WalkReport(val pages: Int, val failures: List<String>)

/**
 * #2300 Run Tests walks every page reachable by tabs (bottom bar, strips, the Configs switcher), through the app's own screen door:
 * it describes and screenshots each. Only tabs are clicked, which navigate and change nothing. A page reached only by a list row, a
 * drawer or a menu is not walked.
 */
public object PageWalk {
    private const val MAX_PAGES = 80
    private const val SETTLE_MS = 700L

    public suspend fun walk(
        read: suspend () -> WalkScreen?, click: suspend (String) -> Boolean, capture: suspend (String) -> String?,
        settle: suspend () -> Unit = {},
    ): WalkReport {
        var screen = read() ?: return WalkReport(0, listOf("this app's window could not be read"))
        // Run Tests sits on a Configs screen drawn over the app: leave it first
        screen.back?.let { click(it); settle(); screen = read() ?: return WalkReport(0, listOf("nothing on screen after Back")) }
        val failures = ArrayList<String>()
        // every tab ever seen, with the tabs that were selected where it was seen: tapping those again brings it back on screen
        val path = LinkedHashMap<String, List<String>>()
        val queue = ArrayDeque<String>()
        fun discover(s: WalkScreen) {
            val selected = s.tabs.filter { it.selected }.map { it.key }
            s.tabs.filter { it.key !in path }.forEach { path[it.key] = selected - it.key; queue.addLast(it.key) }
        }
        discover(screen)
        var pages = 0
        while (queue.isNotEmpty() && pages < MAX_PAGES) {
            val key = queue.removeFirst()
            pages++
            var why: String? = if (screen.tabs.any { it.key == key }) null else "not on screen"
            for (step in (if (why == null) emptyList() else path.getValue(key)) + key) {
                val node = screen.tabs.firstOrNull { it.key == step } ?: continue
                why = null
                if (node.selected) continue
                if (!click(node.ref)) { why = "the tap was refused"; break }
                settle()
                val after = read()
                if (after == null || after.nodes == 0) { why = "nothing on screen"; break }
                screen = after
            }
            if (why == null && screen.tabs.none { it.key == key }) why = "not on screen"
            if (why != null) { failures += "$key: $why"; continue }
            discover(screen)
            capture(key)?.let { failures += "$key: $it" }
        }
        return WalkReport(pages, failures)
    }

    /** The screen as the walk reads it, from the ui_tree answer of this app's own screen door. */
    internal fun parse(json: String): WalkScreen {
        val tabs = ArrayList<WalkNode>()
        var back: String? = null
        var count = 0
        fun visit(n: JSONObject) {
            count++
            if (n.optString("tag") == "fleetcfg_back") back = n.optString("ref")
            if (n.optString("role") == "Tab") {
                val key = listOf("tag", "desc", "text").map { n.optString(it) }.firstOrNull { it.isNotEmpty() }
                val state = n.optJSONArray("state")
                if (key != null) tabs += WalkNode(n.optString("ref"), key, (0 until (state?.length() ?: 0)).any { state!!.optString(it) == "selected" })
            }
            val kids: JSONArray = n.optJSONArray("children") ?: return
            for (i in 0 until kids.length()) kids.optJSONObject(i)?.let { visit(it) }
        }
        val windows = JSONObject(json).optJSONArray("windows")
        for (i in 0 until (windows?.length() ?: 0)) windows!!.optJSONObject(i)?.let { visit(it) }
        return WalkScreen(tabs, back, count)
    }

    /** (payload, "") or (null, why) from the `<package>.screen` provider (libs:devtools, in every app). */
    private fun ask(ctx: Context, method: String, arg: JSONObject): Pair<String?, String> {
        val b = runCatching { ctx.contentResolver.call(Uri.parse("content://${ctx.packageName}.screen"), method, arg.put("_caller", "run-tests").toString(), null) }
            .getOrNull() ?: return null to "this app has no screen door"
        return if (b.getBoolean("ok")) b.getString("payload").orEmpty() to "" else null to b.getString("error").orEmpty().ifEmpty { "refused" }
    }

    internal val test: XrayTest = XrayTest("pages.walk", "Walk every page reachable by tabs, describe and screenshot each", 180_000L) { ctx ->
        val first = ask(ctx, "ui_tree", JSONObject())
        if (first.first == null) throw XraySkip(first.second)
        var secure = 0
        val report = walk(
            read = { ask(ctx, "ui_tree", JSONObject()).first?.let { parse(it) } },
            click = { ref -> ask(ctx, "action", JSONObject().put("action", "click").put("ref", ref)).first != null },
            capture = {
                val (shot, why) = ask(ctx, "screenshot", JSONObject().put("scale", "0.25"))
                // a secure screen is not photographed by design; its description above is the check
                if (shot == null && "FLAG_SECURE" in why) secure++
                if (shot != null || "FLAG_SECURE" in why) null else why
            },
            settle = { delay(SETTLE_MS) },
        )
        when {
            report.failures.isNotEmpty() -> "${report.pages} pages, ${report.failures.size} failed: " + report.failures.take(8).joinToString("; ")
            report.pages == 0 -> throw XraySkip("no tab on screen")
            else -> null
        }
    }
}
