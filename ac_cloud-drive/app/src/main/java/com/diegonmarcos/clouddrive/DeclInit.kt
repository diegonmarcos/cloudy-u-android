package com.diegonmarcos.clouddrive

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * #1562 gives [Declarations] the application context before anything reads a declaration. A ContentProvider's onCreate runs in every process
 * of the app before Application.onCreate and before any Activity, Service or Worker, so the served declarations (cold-start seed + Cloud Store's
 * dataset) are readable from every entry point without each one having to remember to initialise. It serves nothing.
 */
class DeclInit : ContentProvider() {
    override fun onCreate(): Boolean { Declarations.appContext = context?.applicationContext; return true }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
