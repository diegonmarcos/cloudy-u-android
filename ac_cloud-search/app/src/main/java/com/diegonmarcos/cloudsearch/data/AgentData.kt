package com.diegonmarcos.cloudsearch.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import com.diegonmarcos.cloudsearch.BuildConfig
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.agents.AgentsConfig
import com.diegonmarcos.cloudsearch.core.agents.Ipc
import com.diegonmarcos.cloudsearch.core.agents.MailBody
import com.diegonmarcos.cloudsearch.core.agents.MailHeader
import com.diegonmarcos.cloudsearch.core.agents.MailSource
import com.diegonmarcos.cloudsearch.core.agents.PageText
import java.io.File

/**
 * The phone's halves of the stores and the agents' two doors. Everything the owner types or an agent produces stays on this
 * phone: the profile and templates in preferences, runs and reports in files under filesDir.
 */
class SharedKv(private val p: SharedPreferences) : Kv {
    override val all: Map<String, Any?> get() = p.all
    override fun getString(key: String, fallback: String?): String? = p.getString(key, fallback)
    override fun getBoolean(key: String, fallback: Boolean): Boolean = p.getBoolean(key, fallback)
    override fun getInt(key: String, fallback: Int): Int = p.getInt(key, fallback)
    override fun getFloat(key: String, fallback: Float): Float = p.getFloat(key, fallback)
    override fun contains(key: String): Boolean = p.contains(key)
    override fun edit(set: Map<String, Any>, remove: Collection<String>) {
        val e = p.edit()
        remove.forEach { e.remove(it) }
        for ((k, v) in set) when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Long -> e.putLong(k, v)
            is Float -> e.putFloat(k, v)
        }
        e.apply()
    }
}

/** The app's preferences on [p], dark by the declared default. */
fun Prefs(p: SharedPreferences, cfg: SearchConfig): Prefs = Prefs(SharedKv(p), cfg, BuildConfig.DARK_DEFAULT)

/** A JSON text file under filesDir, read and written whole. */
class JsonFile(private val file: File) : TextFile {
    @Synchronized override fun read(): String = runCatching { file.readText() }.getOrDefault("")
    @Synchronized override fun write(text: String) { file.parentFile?.mkdirs(); file.writeText(text) }
}

/**
 * Cloud Mail's read-only agent door. A refusal (the permission not granted, Cloud Mail not installed) is
 * said in words and stops the run; nothing here can change a message.
 */
class MailDoor(private val ctx: Context, private val mail: AgentsConfig.MailEngine, private val mailPackage: String) : MailSource {
    private fun query(uri: String): android.database.Cursor? = try {
        ctx.contentResolver.query(Uri.parse(uri), null, null, null, null)
    } catch (e: SecurityException) {
        throw IllegalStateException("Cloud Mail refused the read: this app is not signed with the constellation key, or the permission is not granted")
    } catch (e: IllegalArgumentException) {
        throw IllegalStateException("Cloud Mail refused the question: ${e.message}")
    }

    override fun messages(from: String, subject: String, sinceMs: Long, limit: Int): List<MailHeader> {
        val c = query(Ipc.messagesUri(mail, mailPackage, from, subject, sinceMs, limit))
            ?: throw IllegalStateException("Cloud Mail is not installed or does not offer the agent door yet")
        c.use {
            Ipc.missingColumn(it.columnNames.toList(), mail.messageColumns)?.let { col -> throw IllegalStateException("Cloud Mail's answer has no $col column") }
            fun s(name: String) = it.getString(it.getColumnIndexOrThrow(name)).orEmpty()
            val out = ArrayList<MailHeader>()
            while (it.moveToNext()) {
                out += MailHeader(
                    s("id"), s("account_id"), s("subject"), s("from_name"), s("from_email"), s("received_at"),
                    it.getLong(it.getColumnIndexOrThrow("sort_key")), it.getInt(it.getColumnIndexOrThrow("seen")) != 0,
                )
            }
            return out
        }
    }

    override fun body(accountId: String, id: String): MailBody? {
        val c = query(Ipc.bodyUri(mail, mailPackage, accountId, id)) ?: return null
        c.use {
            if (!it.moveToFirst()) return null
            return MailBody(
                it.getString(it.getColumnIndexOrThrow("text")).orEmpty(), it.getString(it.getColumnIndexOrThrow("html")).orEmpty(),
                it.getInt(it.getColumnIndexOrThrow("truncated")) != 0,
            )
        }
    }
}

/**
 * Cloud Browser's agent door: [text] is one read-only GET done by the browser, [open] shows a page to the
 * person (optionally in a named tab group). Neither fills, clicks or submits anything.
 */
class BrowserDoor(private val ctx: Context, private val b: AgentsConfig.BrowserEngine, private val browserPackage: String) : PageDoor {
    override fun text(url: String, maxChars: Int): PageText {
        val extras = Bundle()
        for ((k, v) in Ipc.fetchExtras(b, url, maxChars)) if (v is Int) extras.putInt(k, v) else extras.putString(k, v.toString())
        val r = try {
            ctx.contentResolver.call(Uri.parse("content://" + Ipc.authority(browserPackage, b.authoritySuffix)), b.fetchMethod, null, extras)
        } catch (e: SecurityException) {
            return PageText(false, url, "", "", false, "Cloud Browser refused: this app is not signed with the constellation key")
        } catch (e: Exception) {
            return PageText(false, url, "", "", false, "Cloud Browser is not reachable (${e.javaClass.simpleName})")
        } ?: return PageText(false, url, "", "", false, "Cloud Browser does not offer the agent door yet")
        return PageText(
            r.getBoolean("ok"), url, r.getString("title").orEmpty(), r.getString("text").orEmpty(), r.getBoolean("truncated"), r.getString("error").orEmpty(),
        )
    }

    /** Show [url] in Cloud Browser, in tab group [group] when given; the system browser if Cloud Browser lacks the door. */
    override fun open(url: String, group: String) {
        val i = Intent(b.openAction).setPackage(browserPackage).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        for ((k, v) in Ipc.openExtras(b, url, group)) i.putExtra(k, v)
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            Browser.open(ctx, url)
        }
    }
}

/** Opens an installed fleet app by package. */
object Launch {
    fun app(ctx: Context, pkg: String): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(i) }.isSuccess
    }
}
