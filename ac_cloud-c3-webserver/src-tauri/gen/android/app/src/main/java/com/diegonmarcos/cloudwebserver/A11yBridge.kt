package com.diegonmarcos.cloudwebserver

import android.content.Context
import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * #2277 the door the Rust core calls by name (core/src/bridge.rs a11y_call; kept in proguard-rules.pro): `(op, json) -> json`.
 * The routing and the audit line are the core's (server/src/a11y.rs); this only answers them on the phone.
 */
object A11yBridge {
    private const val PREFS = "agent_access"
    private const val KEY_ALLOWED = "allowed"
    private const val KEY_LAST_CAPTURE = "last_capture"
    private const val AUDIT_MAX_BYTES = 256_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The app's own switch (Configs > Server > Agent access). On by default: enabling the service in Android is the consent. */
    fun allowed(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ALLOWED, true)

    fun setAllowed(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ALLOWED, on).apply()
        C3AccessibilityService.indicate(ctx)
    }

    /** Epoch ms of the last screenshot served, 0 = never. */
    fun lastCapture(ctx: Context): Long = prefs(ctx).getLong(KEY_LAST_CAPTURE, 0)

    @JvmStatic
    fun call(ctx: Context, op: String, args: String): String = runCatching { answer(ctx.applicationContext, op, JSONObject(args)) }
        .getOrElse { C3AccessibilityService.failed("${it.javaClass.simpleName}: ${it.message}") }.toString()

    private fun answer(ctx: Context, op: String, a: JSONObject): JSONObject {
        val service = C3AccessibilityService.instance
        if (op == "status") {
            return JSONObject().put("supported", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R).put("connected", service != null).put("allowed", allowed(ctx))
        }
        if (op == "audit") {
            audit(ctx, a.getString("line"))
            return JSONObject().put("ok", true)
        }
        if (service == null || !allowed(ctx)) return C3AccessibilityService.failed("the accessibility service is off")
        if (op == "screencap") {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return C3AccessibilityService.failed("screenshots need Android 11")
            val shot = service.screenshot(a.getDouble("scale"), a.getInt("quality"), a.getString("format") == "png")
            if (shot.optBoolean("ok")) prefs(ctx).edit().putLong(KEY_LAST_CAPTURE, System.currentTimeMillis()).apply()
            return shot
        }
        return when (a.optString("kind")) {
            "global" -> service.global(a.getString("name"))
            "text" -> service.type(a.getString("text"))
            "stroke" -> {
                val from = a.getJSONArray("from")
                val to = a.getJSONArray("to")
                service.stroke(from.getDouble(0).toFloat(), from.getDouble(1).toFloat(), to.getDouble(0).toFloat(), to.getDouble(1).toFloat(), a.getLong("ms"))
            }
            else -> C3AccessibilityService.failed("unknown request")
        }
    }

    /** One line per capture / gesture: in this app's logcat (peers.logcat) and in files/agent-access.log (one previous file kept). */
    private fun audit(ctx: Context, line: String) {
        Log.i("c3-a11y-audit", line)
        runCatching {
            val log = File(ctx.filesDir, "agent-access.log")
            if (log.length() > AUDIT_MAX_BYTES) log.renameTo(File(ctx.filesDir, "agent-access.log.1"))
            log.appendText(line + "\n")
        }
    }
}
