package com.diegonmarcos.superapp.screen

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import com.diegonmarcos.superapp.devtools.AppDebugServer
import com.diegonmarcos.superapp.logexport.LogExportContract
import org.json.JSONObject

/**
 * #2300 every fleet app's screen door, merged from libs:devtools so no app writes any wiring.
 *  - `content://<package>.screen` call(screenshot|ui_tree|action, JSON args) -> {ok, mime, payload, error}: the shape Cloud C3
 *    Webserver's bridge already speaks, so its mesh tools reach it with no SuperApp gateway in between.
 *  - the same operations on the debug API (`/api/screen/<op>`), for siblings over the fleet IPC door.
 */
class ScreenProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return false
        (app as? Application)?.let { ScreenWindows.track(it) }
        AppDebugServer.route("screen", listOf(
            AppDebugServer.Op(ScreenGate.SCREENSHOT, "scale=0.1..1&quality=10..100&format=jpeg|png", "#2300 this app's own visible window as a base64 image"),
            AppDebugServer.Op(ScreenGate.UI_TREE, "max_nodes=n", "#2300 the semantic UI tree of the current screen"),
            AppDebugServer.Op(ScreenGate.ACTION, "action=${UiTree.ACTIONS.joinToString("|")}&ref|tag|text|desc|role&nth&value&direction",
                "#2300 act on one of this app's own nodes"),
        )) { op, q -> if (op in ScreenGate.METHODS) ScreenApi.run(app, op, args(q["_body"], q), "debug-api").json else null }
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        val granted = Binder.getCallingUid() == Process.myUid() ||
            ctx.checkPermission(LogExportContract.PERMISSION, Binder.getCallingPid(), Binder.getCallingUid()) == PackageManager.PERMISSION_GRANTED
        // #2301 the app's own Remote Control page (no lib compiles against devtools for it): its switch and audit, own uid only
        if (Binder.getCallingUid() == Process.myUid() && (method == STATUS || method == SET_ENABLED)) {
            if (method == SET_ENABLED) ScreenApi.setEnabled(ctx, args(arg, emptyMap())["enabled"] != "false")
            val o = JSONObject().put("enabled", ScreenApi.enabled(ctx)).put("served", AppDebugServer.isRunning())
                .put("audit", org.json.JSONArray(ScreenApi.auditTail(ctx, 20)))
            return reply(true, o.toString(), "")
        }
        ScreenGate.refusal(granted, AppDebugServer.isRunning(), method)?.let { return reply(false, "", it) }
        val a = args(arg, emptyMap())
        val caller = listOfNotNull(a["_caller"], callingPackage).joinToString(":").ifEmpty { "uid-${Binder.getCallingUid()}" }
        val r = ScreenApi.run(ctx.applicationContext, method, a, caller)
        return reply(r.ok, if (r.ok) r.json else "", r.error)
    }

    /** A JSON body's members as strings, over the query. */
    private fun args(body: String?, query: Map<String, String>): Map<String, String> {
        val o = runCatching { JSONObject(body.orEmpty()) }.getOrNull() ?: return query
        return query + o.keys().asSequence().associateWith { o.get(it).toString() }
    }

    private companion object {
        const val STATUS = "status"
        const val SET_ENABLED = "set_enabled"
    }

    private fun reply(ok: Boolean, payload: String, error: String) = Bundle().apply {
        putBoolean(LogExportContract.KEY_OK, ok)
        putString(LogExportContract.KEY_MIME, LogExportContract.MIME_JSON)
        putString(LogExportContract.KEY_PAYLOAD, payload)
        putString(LogExportContract.KEY_ERROR, error)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
