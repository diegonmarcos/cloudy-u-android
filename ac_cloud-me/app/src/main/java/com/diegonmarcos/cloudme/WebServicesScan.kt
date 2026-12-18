package com.diegonmarcos.cloudme

import android.accounts.AccountManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.diegonmarcos.cloudaccount.hub.AuthMethod
import com.diegonmarcos.cloudaccount.hub.Providers
import com.diegonmarcos.superapp.settings.AccountVault
import java.io.File

/**
 * #2174 The Android half of Connect > Web Services: reads every store this phone really lets Cloud Me read, METADATA ONLY (see [WebServices]). It names no value
 * column, calls no token getter (no getAuthToken, peekAuthToken, getPassword, getUserData) and writes nothing to a log: the only thing it keeps is the ledger, a
 * list of the same metadata rows. The stores:
 *  1 Cloud Me's own WebView cookie store (this app's `app_webview`);
 *  2 Cloud Browser's WebView cookie store, over its signature-guarded `webauth` door (the browser reads its own file and answers metadata);
 *  3 Android accounts (AccountManager), the ones Android makes visible to Cloud Me;
 *  4 Credential Manager / passkeys, which Android does not let an app list (a row says so);
 *  5 the OAuth grants fleet apps recorded in the vault (provider, kind, expiry: no value);
 *  6 Chrome, Samsung Internet, Firefox, Brave and Edge: each a row, installed or not, with the exact reason its store cannot be read.
 */
object WebServicesScan {
    private const val PREFS = "web_services_ledger"
    private const val KEY = "rows"
    const val OWN = "Cloud Me WebView"
    const val BROWSER_SRC = "Cloud Browser"
    const val ACCOUNTS_SRC = "Android accounts"
    const val PASSKEY_SRC = "Credential Manager"
    const val GRANTS_SRC = "Fleet OAuth grants"
    private const val BROWSER_PKG = "com.diegonmarcos.cloudbrowser"
    private const val DOOR = "content://$BROWSER_PKG.webauth/cookies"

    /** The rows held from earlier scans, for the first frame (expired ones included). */
    fun cached(ctx: Context): List<WebServices.Row> = WebServices.decode(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty())

    /** One full scan, merged with the ledger and written back to it. Blocking: off the main thread. */
    fun scan(ctx: Context, now: Long = System.currentTimeMillis()): List<WebServices.Row> {
        val found = ArrayList<WebServices.Row>()
        val readable = HashSet<String>()
        fun add(source: String, r: Result) { found += r.rows; if (r.ok) readable += source }
        add(OWN, ownStore(ctx, now))
        add(BROWSER_SRC, cloudBrowser(ctx, now))
        add(ACCOUNTS_SRC, accounts(ctx))
        found += WebServices.unreadable(PASSKEY_SRC, "—", WebServices.PASSKEY, WebServices.PASSKEY_REASON)
        add(GRANTS_SRC, grants(ctx, now))
        for (b in WebServices.BROWSERS) found += WebServices.browserRow(b, install(ctx, b.pkg))
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val out = WebServices.merge(WebServices.decode(prefs.getString(KEY, "").orEmpty()), found, readable, now)
        prefs.edit().putString(KEY, WebServices.encode(out)).apply()
        return out
    }

    /** A store's rows, and whether the store was READ (an empty answer still counts: the ledger may then mark what is gone). */
    data class Result(val rows: List<WebServices.Row>, val ok: Boolean)

    private fun result(source: String, kind: String, cookies: List<WebServices.Cookie>, now: Long): Result {
        val rows = WebServices.fromCookies(source, cookies, now)
        return Result(rows.ifEmpty { listOf(WebServices.none(source, kind, "its cookie store was read: no session or auth cookie in it")) }, true)
    }

    private fun failed(source: String, kind: String, reason: String) = Result(listOf(WebServices.unreadable(source, "—", kind, reason)), false)

    // ── 1 this app's own WebView ─────────────────────────────────────────

    private fun ownStore(ctx: Context, now: Long): Result {
        runCatching { android.webkit.CookieManager.getInstance().flush() }
        val files = File(ctx.dataDir, "app_webview").walkTopDown().maxDepth(5).filter { it.isFile && it.name == "Cookies" }.take(8).toList()
        if (files.isEmpty()) return Result(listOf(WebServices.none(OWN, WebServices.STORE, "no WebView cookie file yet: nothing has been signed in to inside Cloud Me")), true)
        val cookies = ArrayList<WebServices.Cookie>()
        for (f in files) try {
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(WebServices.SQL, null).use { c ->
                    while (c.moveToNext()) cookies += WebServices.Cookie(c.getString(0).orEmpty(), c.getString(1).orEmpty(), WebServices.chromeMs(c.getLong(2)),
                        WebServices.chromeMs(c.getLong(3)), WebServices.chromeMs(c.getLong(4)), c.getInt(5) != 0)
                }
            }
        } catch (e: Exception) { return failed(OWN, WebServices.STORE, "Cloud Me's cookie file could not be opened (${e.javaClass.simpleName})") }
        return result(OWN, WebServices.STORE, cookies, now)
    }

    // ── 2 Cloud Browser over its door ────────────────────────────────────

    private fun cloudBrowser(ctx: Context, now: Long): Result {
        if (install(ctx, BROWSER_PKG) == null) return failed(BROWSER_SRC, WebServices.STORE, "Cloud Browser is not installed on this phone")
        if (ctx.packageManager.resolveContentProvider("$BROWSER_PKG.webauth", 0) == null)
            return failed(BROWSER_SRC, WebServices.STORE, "the installed Cloud Browser has no web sign-in door yet (update Cloud Browser from the Store)")
        val cookies = ArrayList<WebServices.Cookie>()
        try {
            val c = ctx.contentResolver.query(Uri.parse(DOOR), null, null, null, null) ?: return failed(BROWSER_SRC, WebServices.STORE, "Cloud Browser did not answer its web sign-in door")
            c.use {
                val iHost = it.getColumnIndex("host"); val iName = it.getColumnIndex("name"); val iCreated = it.getColumnIndex("created")
                val iLast = it.getColumnIndex("last_used"); val iExp = it.getColumnIndex("expires"); val iPers = it.getColumnIndex("persistent"); val iNote = it.getColumnIndex("note")
                if (minOf(iHost, iName, iCreated, iLast, iExp, iPers, iNote) < 0) return failed(BROWSER_SRC, WebServices.STORE, "Cloud Browser's web sign-in door answered an unknown shape")
                while (it.moveToNext()) {
                    val note = it.getString(iNote).orEmpty()
                    if (note.isNotEmpty()) return if (note.startsWith("no WebView cookie file")) Result(listOf(WebServices.none(BROWSER_SRC, WebServices.STORE, note)), true)
                    else failed(BROWSER_SRC, WebServices.STORE, note)
                    cookies += WebServices.Cookie(it.getString(iHost).orEmpty(), it.getString(iName).orEmpty(), it.getLong(iCreated), it.getLong(iLast), it.getLong(iExp), it.getInt(iPers) != 0)
                }
            }
        } catch (e: SecurityException) {
            return failed(BROWSER_SRC, WebServices.STORE, "Cloud Browser refused Cloud Me at its web sign-in door (the constellation signature permission is not held: both apps must carry the fleet signature)")
        } catch (e: Exception) { return failed(BROWSER_SRC, WebServices.STORE, "Cloud Browser's door failed (${e.javaClass.simpleName})") }
        return result(BROWSER_SRC, WebServices.STORE, cookies, now)
    }

    // ── 3 Android accounts ───────────────────────────────────────────────

    private fun accounts(ctx: Context): Result = try {
        val list = AccountManager.get(ctx).accounts.map { it.type to it.name }
        if (list.isEmpty()) Result(listOf(WebServices.unreadable(ACCOUNTS_SRC, "—", WebServices.ACCOUNT, WebServices.ACCOUNTS_HIDDEN)), false)
        else Result(WebServices.fromAccounts(ACCOUNTS_SRC, list), true)
    } catch (e: Exception) { failed(ACCOUNTS_SRC, WebServices.ACCOUNT, "AccountManager refused the read (${e.javaClass.simpleName})") }

    // ── 5 the OAuth grants fleet apps recorded ───────────────────────────

    private fun grants(ctx: Context, now: Long): Result = try {
        val gs = Providers.secrets(AccountVault(ctx).connections()).values.flatten().filter { it.method == AuthMethod.WEB_OAUTH }
            .map { WebServices.Grant(Providers.byId(it.provider).label, it.name.contains("refresh", ignoreCase = true), it.expiresAt?.toEpochMilli()) }
        val rows = WebServices.fromGrants(GRANTS_SRC, gs, now)
        Result(rows.ifEmpty { listOf(WebServices.none(GRANTS_SRC, WebServices.OAUTH, "the vault was read: no OAuth grant recorded by a fleet app")) }, true)
    } catch (e: Exception) { failed(GRANTS_SRC, WebServices.OAUTH, "the vault could not be read (${e.javaClass.simpleName})") }

    // ── 6 the other browsers ─────────────────────────────────────────────

    private fun install(ctx: Context, pkg: String): WebServices.Install? = runCatching {
        val pi = ctx.packageManager.getPackageInfo(pkg, 0)
        WebServices.Install(pi.versionName.orEmpty().ifBlank { "?" }, (pi.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0)
    }.getOrNull()
}
