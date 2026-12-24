package com.diegonmarcos.cloudbrowser.webagent

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import org.json.JSONObject

/**
 * #2261 the IPC door of one WebView engine, the headless browser's pattern (#1498 HeadlessProvider): exported, gated on
 * CONSTELLATION_DATA in the manifest, and [call] re-checks the caller. `content://<package>.<engine>`, method = one of
 * build.json::ui.domains.webview.methods, arg = a JSON object. Every reply is {ok, mime, payload, error}. Cloud SI calls it directly;
 * Cloud-Webserver serves it on the mesh as /ipc/browser/<engine>/<method>.
 */
abstract class WebAgentProvider(private val engine: String) : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        val granted = ctx.checkPermission(PERMISSION, Binder.getCallingPid(), Binder.getCallingUid()) == PackageManager.PERMISSION_GRANTED ||
            Binder.getCallingUid() == Process.myUid()
        if (!granted) return reply(JSONObject().put("ok", false).put("error", "caller lacks $PERMISSION"))
        val args = runCatching { JSONObject(arg?.takeIf { it.isNotBlank() } ?: "{}") }.getOrNull()
            ?: return reply(JSONObject().put("ok", false).put("error", "the argument is not a JSON object"))
        // #2301 Configs > Remote Control of every app: the engine's own switch, last use and audit (caller, time, tool; never content)
        val prefs = ctx.getSharedPreferences("web_agent_$engine", android.content.Context.MODE_PRIVATE)
        fun log() = prefs.getString("audit", "").orEmpty().lines().filter { it.isNotEmpty() }
        if (method == "set_allowed") prefs.edit().putBoolean("allowed", args.optBoolean("allowed", true)).apply()
        val allowed = prefs.getBoolean("allowed", true)
        if (method == "allowed" || method == "set_allowed") {
            return reply(JSONObject().put("ok", true).put("allowed", allowed).put("audit", org.json.JSONArray(log())))
        }
        if (!allowed) return reply(JSONObject().put("ok", false).put("error", "this engine is switched off (Configs > Remote Control)"))
        val line = "at=${System.currentTimeMillis()} caller=${callingPackage ?: Binder.getCallingUid()} op=$engine:${method.filter { it.isLetter() || it == '_' }.take(40)}"
        prefs.edit().putString("audit", (listOf(line) + log()).take(20).joinToString("\n")).apply()
        return reply(WebAgentRuntime.get(ctx).call(engine, method, args))
    }

    private fun reply(o: JSONObject) = Bundle().apply {
        putBoolean("ok", o.optBoolean("ok")); putString("mime", "application/json"); putString("payload", o.toString()); putString("error", o.optString("error"))
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

    companion object { const val PERMISSION = "com.diegonmarcos.cloud.permission.CONSTELLATION_DATA" }
}

class OpenDiveProvider : WebAgentProvider("opendive")
class WebBrainProvider : WebAgentProvider("webbrain")
