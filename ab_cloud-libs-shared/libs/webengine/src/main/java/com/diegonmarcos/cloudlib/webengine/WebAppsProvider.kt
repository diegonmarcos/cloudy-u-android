package com.diegonmarcos.cloudlib.webengine

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process

/**
 * #2359 the door to the web apps held in this app: `call()` only. Android does NOT apply a provider's permission to call(), so the caller
 * is checked here: this app itself, or a holder of the fleet's signature permission.
 */
class WebAppsProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = requireNotNull(context)
        if (Binder.getCallingUid() != Process.myUid() && ctx.checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED)
            throw SecurityException("web apps: the caller does not hold $PERMISSION")
        val app = arg?.takeIf { it == "*" || it.matches(Regex("[a-z0-9][a-z0-9-]*")) } ?: "*"
        when (method) {
            "status" -> Unit
            "measure", "update", "clear_cache", "clear_data" -> {
                require(method == "measure" || method == "update" || app != "*") { "$method needs one app" }
                WebAppsRuntime.run(ctx, method, app)
            }
            else -> throw IllegalArgumentException("web apps: unknown method $method")
        }
        return Bundle().apply { putString("json", WebAppsRuntime.status(ctx)) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val PERMISSION = "com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"
    }
}
