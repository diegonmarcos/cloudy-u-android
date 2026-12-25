package com.diegonmarcos.cloudstore

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle

/**
 * #2327 Hands the GH_TOKEN_REPO typed in Configs > General > Fleet access to Cloud C3, which reads the private ticket index from api.github.com with it when neither
 * git-proxy route answers. Behind the fleet's signature permission AND pinned to that one caller; no query surface; the value is never logged.
 */
class FleetTokenProvider : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD || callingPackage != CALLER) return null
        return Bundle().apply { putString(KEY, GhTokenRepo(context ?: return null).token) }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val METHOD = "gh_token_repo"
        const val KEY = "token"
        const val CALLER = "com.diegonmarcos.cloudc3"
    }
}
