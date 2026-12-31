package com.diegonmarcos.cloudnews

import android.app.Activity
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.util.Base64
import android.webkit.WebSettings
import org.json.JSONObject
import java.io.File

/** The Media tab's native half: the declaration, the policed fetch door ([MediaFetcher] is the policy) and the optional key. */
class MediaBridge(private val act: Activity) {
    private val declJson: String by lazy { String(Base64.decode(BuildConfig.MEDIA_B64, Base64.DEFAULT), Charsets.UTF_8) }
    private val keys: EncryptedKeyStore by lazy { EncryptedKeyStore(act) }
    private val fetcher: MediaFetcher by lazy {
        MediaFetcher(JSONObject(declJson), File(act.cacheDir, "media"), { keys }, ::autoAllowed, pageUserAgent = WebSettings.getDefaultUserAgent(act))
    }

    /** data/media.json, verbatim. */
    fun config(): String = declJson

    /** A fetch, answered in place (call it off the main thread). */
    internal fun fetchNow(url: String, mode: String): JSONObject = fetcher.fetch(url, mode)

    /** Whether a YouTube Data API key is stored (it never crosses back). */
    fun hasKey(): String = JSONObject().put("has", runCatching { !keys.get(MediaFetcher.KEY_ID).isNullOrBlank() }.getOrDefault(false)).toString()

    /** Stores (blank clears) the optional YouTube Data API key, encrypted. */
    fun setKey(value: String): String {
        val v = value.trim()
        if (v.any { it.isWhitespace() }) return JSONObject().put("ok", false).put("error", "a key has no spaces").toString()
        return try { keys.set(MediaFetcher.KEY_ID, v); JSONObject().put("ok", true).toString() }
        catch (e: Exception) { JSONObject().put("ok", false).put("error", e.message ?: "the private store is not available").toString() }
    }

    /** The automatic-refresh gate (data/media.json feed.auto_refresh, the rule of the News updater): unmetered network, and charging when asked. */
    private fun autoAllowed(): Boolean {
        val a = JSONObject(declJson).optJSONObject("feed")?.optJSONObject("auto_refresh")
        if (a?.optBoolean("require_unmetered_network", true) != false) {
            val cm = act.getSystemService(ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return false
        }
        if (a?.optBoolean("require_charging", false) == true) {
            if (act.getSystemService(BatteryManager::class.java)?.isCharging != true) return false
        }
        return true
    }
}
