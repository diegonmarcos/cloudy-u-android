package com.diegonmarcos.superapp.screen

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.diegonmarcos.superapp.logexport.LogExportContract
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * #2300 the three operations every app answers about ITSELF, with no adb and no AccessibilityService: a screenshot, the semantic tree of
 * what it shows, and an action on one of its own nodes. Every call writes one audit line. Callable from any thread except while
 * blocking the UI thread on it; an in-app caller (Remote Control) uses a background thread.
 */
object ScreenApi {
    private const val TAG = "ScreenAudit"
    const val AUDIT_FILE = "screen-audit.log"
    private const val AUDIT_MAX = 64 * 1024
    private const val PREFS = "screen_control"
    private const val ENABLED = "enabled"

    class Result(val ok: Boolean, val json: String, val error: String = "")

    private fun fail(why: String) = Result(false, "{\"ok\":false,\"error\":${LogExportContract.jsonString(why)}}", why)

    /** This app's own on/off switch (Configs > Remote Control). On unless switched off. */
    fun enabled(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, on).apply()
    }

    fun run(ctx: Context, method: String, args: Map<String, String>, caller: String): Result {
        val result = if (!enabled(ctx)) fail(ScreenGate.refusal(true, false, method)!!) else runCatching {
            when (method) {
                ScreenGate.SCREENSHOT -> screenshot(ctx, args)
                ScreenGate.UI_TREE -> tree(ctx, args)
                ScreenGate.ACTION -> action(ctx, args)
                else -> fail("unknown method $method")
            }
        }.getOrElse { fail("$method failed: ${it.javaClass.simpleName}: ${it.message.orEmpty().take(160)}") }
        audit(ctx, caller, if (method == ScreenGate.ACTION) "$method:${args["action"].orEmpty()}" else method, result)
        return result
    }

    private fun audit(ctx: Context, caller: String, op: String, r: Result) {
        val line = ScreenGate.auditLine(System.currentTimeMillis(), caller, op, r.ok, r.json.length)
        Log.i(TAG, line)
        runCatching {
            val f = File(ctx.filesDir, AUDIT_FILE)
            if (f.length() > AUDIT_MAX) f.writeText(f.readText().takeLast(AUDIT_MAX / 2).substringAfter('\n'))
            f.appendText(line + "\n")
        }
    }

    /** The newest audit lines, newest first. */
    fun auditTail(ctx: Context, n: Int): List<String> =
        runCatching { File(ctx.filesDir, AUDIT_FILE).readLines().takeLast(n).reversed() }.getOrDefault(emptyList())

    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val out = AtomicReference<kotlin.Result<T>>()
        val done = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { out.set(runCatching(block)); done.countDown() }
        check(done.await(8, TimeUnit.SECONDS)) { "the app's UI thread did not answer in 8 s" }
        return out.get().getOrThrow()
    }

    private fun screenshot(ctx: Context, a: Map<String, String>): Result {
        val secure = onMain { ScreenWindows.visibleRoots().map { ScreenWindows.secure(it) } }
        if (secure.isEmpty()) return fail(ScreenGate.notOnScreen(ctx.packageName))
        if (secure.any { it }) return fail("this screen is marked secure (FLAG_SECURE): the app does not photograph it; ui_tree gives its layout with texts redacted")
        val scale = (a["scale"]?.toDoubleOrNull() ?: 0.5).coerceIn(0.1, 1.0)
        val quality = (a["quality"]?.toDoubleOrNull()?.toInt() ?: 70).coerceIn(10, 100)
        val shot = ScreenCapture.take(scale, quality, a["format"] == "png", onMain = { onMain(it) }) ?: return fail("no window could be copied")
        return Result(true, "{\"ok\":true,\"mime\":\"${shot.mime}\",\"width\":${shot.width},\"height\":${shot.height}," +
            "\"image_width\":${shot.imageWidth},\"image_height\":${shot.imageHeight},\"quality\":${shot.quality},\"data\":\"${shot.data}\"}")
    }

    private fun tree(ctx: Context, a: Map<String, String>): Result = onMain {
        val roots = ScreenWindows.visibleRoots()
        if (roots.isEmpty()) return@onMain fail(ScreenGate.notOnScreen(ctx.packageName))
        var max = (a["max_nodes"]?.toIntOrNull() ?: UiTree.MAX_NODES).coerceIn(1, UiTree.MAX_NODES)
        var json: String
        do {
            val s = ScreenWindows.read(roots, max)
            json = "{\"ok\":true,\"package\":${LogExportContract.jsonString(ctx.packageName)},\"kind\":\"${s.kind}\",\"secure\":${s.secure}," +
                "\"truncated\":${s.truncated},\"windows\":[${s.windows.joinToString(",") { UiTree.toJson(it) }}]}"
            max /= 2
        } while (json.length > ScreenCapture.MAX_BASE64 && max >= 50)
        Result(true, json)
    }

    private fun action(ctx: Context, a: Map<String, String>): Result {
        val (command, why) = UiTree.command(a)
        if (command == null) return fail(why)
        return onMain {
            val roots = ScreenWindows.visibleRoots()
            if (roots.isEmpty()) return@onMain fail(ScreenGate.notOnScreen(ctx.packageName))
            val screen = ScreenWindows.read(roots, UiTree.MAX_NODES)
            val o = UiTree.dispatch(screen.windows, command,
                { node, c -> screen.handles[node.ref]?.let { ScreenWindows.perform(it, node, c) } ?: false },
                { ScreenWindows.back(roots) })
            if (o.ok) Result(true, "{\"ok\":true,\"action\":\"${command.action}\",\"ref\":${LogExportContract.jsonString(o.ref)}}") else fail(o.error)
        }
    }
}
