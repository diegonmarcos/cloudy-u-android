package com.diegonmarcos.cloudwebserver

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #2301 what every app's Configs > Remote Control asks about the accessibility tool (#2277): its state, its switch, a test screenshot and
 * its audit lines. Exported behind the fleet's signature permission; call() re-checks. It answers through [A11yBridge], so the routing and
 * the switch are the ones the mesh tools use. A test capture writes one audit line (caller, time, tool; never the image).
 */
class RemoteToolsDoor : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        val granted = Binder.getCallingUid() == Process.myUid() ||
            ctx.checkPermission(PERMISSION, Binder.getCallingPid(), Binder.getCallingUid()) == PackageManager.PERMISSION_GRANTED
        if (!granted) return reply(JSONObject().put("ok", false).put("error", "caller lacks $PERMISSION"))
        val caller = callingPackage ?: "uid-${Binder.getCallingUid()}"
        // the service's screenshot is asked for on the caller's behalf: drop the binder identity only after the check above
        fun bridge(op: String, a: JSONObject) = JSONObject(A11yBridge.call(ctx, op, a.toString()))
        return reply(when (method) {
            "status" -> bridge("status", JSONObject()).put("ok", true).put("last_capture", A11yBridge.lastCapture(ctx)).put("audit", JSONArray(tail()))
            "set_allowed" -> {
                A11yBridge.setAllowed(ctx, runCatching { JSONObject(arg.orEmpty()).getBoolean("allowed") }.getOrDefault(true))
                JSONObject().put("ok", true).put("allowed", A11yBridge.allowed(ctx))
            }
            "screencap" -> bridge("screencap", JSONObject().put("scale", 0.3).put("quality", 60).put("format", "jpeg")).also {
                val line = "at=${System.currentTimeMillis()} caller=$caller op=screencap via=test ok=${it.optBoolean("ok")}"
                bridge("audit", JSONObject().put("line", line))
            }
            else -> JSONObject().put("ok", false).put("error", "unknown method $method")
        })
    }

    private fun tail(): List<String> =
        runCatching { File(context!!.filesDir, "agent-access.log").readLines().takeLast(20).reversed() }.getOrDefault(emptyList())

    private fun reply(o: JSONObject) = Bundle().apply {
        putBoolean("ok", o.optBoolean("ok")); putString("mime", "application/json"); putString("payload", o.toString()); putString("error", o.optString("error"))
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

    private companion object { const val PERMISSION = "com.diegonmarcos.cloud.permission.CONSTELLATION_DATA" }
}
