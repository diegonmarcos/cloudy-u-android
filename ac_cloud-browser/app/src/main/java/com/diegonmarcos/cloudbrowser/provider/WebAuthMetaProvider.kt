package com.diegonmarcos.cloudbrowser.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Binder
import android.os.Process
import java.io.File

/**
 * #2174 The fleet's read of WHEN this browser's sign-ins were made and when they end (contract: [WebAuthMeta]). Metadata only: the statement it runs never
 * names a value column. Exported behind the signature permission, re-checked here; no insert, update or delete. A store that cannot be read answers one row
 * whose note is the exact reason, never an empty list that looks like "nothing signed in".
 */
class WebAuthMetaProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val ctx = context ?: return null
        val granted = ctx.checkCallingPermission(WebAuthMeta.PERMISSION) == PackageManager.PERMISSION_GRANTED
        if (!WebAuthMeta.allowed(Binder.getCallingUid(), Process.myUid(), granted)) throw SecurityException("${WebAuthMeta.PERMISSION} required")
        val out = MatrixCursor(WebAuthMeta.COLUMNS)
        if (uri.lastPathSegment != WebAuthMeta.PATH_COOKIES) return out
        val token = Binder.clearCallingIdentity()
        try {
            runCatching { android.webkit.CookieManager.getInstance().flush() }
            val files = WebAuthMeta.cookieFiles(File(ctx.dataDir, "app_webview"))
            if (files.isEmpty()) { note(out, "no WebView cookie file yet: nothing has been signed in to in this browser"); return out }
            for (f in files) {
                try {
                    SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                        db.rawQuery(WebAuthMeta.SQL, null).use { c ->
                            while (c.moveToNext()) out.addRow(arrayOf<Any>(c.getString(0).orEmpty(), c.getString(1).orEmpty(), WebAuthMeta.chromeMs(c.getLong(2)),
                                WebAuthMeta.chromeMs(c.getLong(3)), WebAuthMeta.chromeMs(c.getLong(4)), c.getInt(5), ""))
                        }
                    }
                } catch (e: Exception) { note(out, "the cookie store could not be opened (${e.javaClass.simpleName})") }
            }
        } finally { Binder.restoreCallingIdentity(token) }
        return out
    }

    private fun note(out: MatrixCursor, reason: String) { out.addRow(arrayOf<Any>("", "", 0L, 0L, 0L, 0, reason)) }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
