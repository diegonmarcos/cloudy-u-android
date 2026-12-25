package com.diegonmarcos.cloudwebserver

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import org.json.JSONObject
import java.io.File

/**
 * #2383 the Webserver's own read of the Cloud Store's version and queue state, served on the mesh (`/ipc/<webserver>/store/state`)
 * without the SuperApp's debug gateway and without waking the Store (it is in mesh.no_wake). Versions come from PackageManager;
 * the queue is what each Store host last reported (libs:appstore StoreMirror, `put`), dated. Signature permission, re-checked here.
 *   put   arg = the queue state as JSON
 *   state → {"store":{package, version, versionCode}, "reported": {<host package>: {at, state}}}
 *   meta  arg = a package → {package, version, versionCode}: what the gateway answers for a no_wake app
 */
class StoreMirrorDoor : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        val granted = Binder.getCallingUid() == Process.myUid() ||
            ctx.checkPermission(PERMISSION, Binder.getCallingPid(), Binder.getCallingUid()) == PackageManager.PERMISSION_GRANTED
        if (!granted) return fail("caller lacks $PERMISSION")
        return when (method) {
            "put" -> {
                val host = callingPackage ?: return fail("unknown caller")
                if (host !in HOSTS) return fail("$host is not a Store host")
                val state = runCatching { JSONObject(arg.orEmpty()) }.getOrNull() ?: return fail("state is not JSON")
                put(ctx, host, state)
                ok(JSONObject())
            }
            "state" -> ok(JSONObject().put("store", version(ctx, STORE) ?: JSONObject.NULL).put("reported", read(ctx)))
            "meta" -> version(ctx, arg.orEmpty())?.let(::ok) ?: fail("$arg is not installed")
            else -> fail("unknown method $method")
        }
    }

    private fun file(ctx: Context) = File(ctx.filesDir, "store-mirror.json")

    @Synchronized
    private fun read(ctx: Context): JSONObject = runCatching { JSONObject(file(ctx).readText()) }.getOrDefault(JSONObject())

    @Synchronized
    private fun put(ctx: Context, host: String, state: JSONObject) {
        val all = read(ctx).put(host, JSONObject().put("at", System.currentTimeMillis()).put("state", state))
        val tmp = File(ctx.filesDir, "store-mirror.tmp")
        tmp.writeText(all.toString())
        tmp.renameTo(file(ctx))
    }

    private fun version(ctx: Context, pkg: String): JSONObject? = runCatching {
        val i = ctx.packageManager.getPackageInfo(pkg, 0)
        @Suppress("DEPRECATION")
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) i.longVersionCode else i.versionCode.toLong()
        JSONObject().put("package", pkg).put("version", i.versionName).put("versionCode", code)
    }.getOrNull()

    private fun ok(o: JSONObject) = Bundle().apply { putBoolean("ok", true); putString("mime", "application/json"); putString("payload", o.toString()) }
    private fun fail(why: String) = Bundle().apply { putBoolean("ok", false); putString("error", why) }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

    private companion object {
        const val PERMISSION = "com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"
        const val STORE = "com.diegonmarcos.cloudstore"
        val HOSTS = setOf(STORE, "com.diegonmarcos.superapp")
    }
}
