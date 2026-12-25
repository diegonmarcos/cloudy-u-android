package com.mattermost.rnbeta

import android.content.Context
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** The server's REST API with the WebView's own session: its cookies and its CSRF token. Blocking: never on the UI thread. */
object Api {
    fun cookie(server: String): String = runCatching { CookieManager.getInstance().getCookie(server) }.getOrNull().orEmpty()

    fun signedIn(server: String): Boolean = "MMAUTHTOKEN=" in cookie(server)

    private fun open(server: String, method: String, path: String): HttpURLConnection {
        val c = URL(server + "/api/v4" + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 10_000
        c.readTimeout = 30_000
        val cookie = cookie(server)
        c.setRequestProperty("Cookie", cookie)
        c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
        Regex("(?:^|; )MMCSRF=([^;]*)").find(cookie)?.let { c.setRequestProperty("X-CSRF-Token", it.groupValues[1]) }
        return c
    }

    private fun answer(c: HttpURLConnection): String {
        try {
            val code = c.responseCode
            if (code !in 200..299) throw java.io.IOException("${c.requestMethod} ${c.url.path}: $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun call(server: String, method: String, path: String, body: String? = null): String {
        val c = open(server, method, path)
        if (body != null) {
            c.setRequestProperty("Content-Type", "application/json")
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        return answer(c)
    }

    /** One file into [channelId]; the answer is the server's file_infos. */
    fun upload(server: String, channelId: String, name: String, data: InputStream): String {
        val boundary = "c3" + System.nanoTime()
        val c = open(server, "POST", "/files")
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        c.doOutput = true
        c.setChunkedStreamingMode(64 * 1024)
        c.outputStream.use { out ->
            val safe = name.replace("\"", "_").replace("\r", " ").replace("\n", " ")
            out.write(("--$boundary\r\nContent-Disposition: form-data; name=\"channel_id\"\r\n\r\n$channelId\r\n--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"files\"; filename=\"$safe\"\r\nContent-Type: application/octet-stream\r\n\r\n").toByteArray())
            data.use { it.copyTo(out) }
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        return answer(c)
    }

    fun prefs(ctx: Context) = ctx.getSharedPreferences("chat_shell", Context.MODE_PRIVATE)

    /** The declared servers (and what Fleet Setup pushed, #1804) with the user's edits and additions. */
    fun servers(ctx: Context): List<Server> {
        val declared = listOf(Server(BuildConfig.SERVER_ID, BuildConfig.SERVER_NAME, BuildConfig.MESH_URL, BuildConfig.PUBLIC_URL))
        val pushed = ShellRules.serverUrl(ctx.getSharedPreferences("chat_setup", Context.MODE_PRIVATE).getString("server_url", null))
            ?.takeIf { url -> declared.none { it.has(url) } }?.let { Server(it.substringAfter("://"), it.substringAfter("://"), public = it) }
        return Server.merge(declared + listOfNotNull(pushed), Server.list(prefs(ctx).getString("servers_json", null)), prefs(ctx).getStringSet("removed", emptySet()).orEmpty())
    }

    fun current(ctx: Context): Server = servers(ctx).let { all -> all.firstOrNull { it.id == prefs(ctx).getString("server", null) } ?: all.first() }

    fun save(ctx: Context, server: Server) {
        val saved = Server.list(prefs(ctx).getString("servers_json", null)).filter { it.id != server.id } + server
        val removed = prefs(ctx).getStringSet("removed", emptySet()).orEmpty() - server.id
        prefs(ctx).edit().putString("servers_json", JSONArray(saved.map { it.json() }).toString()).putStringSet("removed", removed).apply()
    }

    fun remove(ctx: Context, id: String) {
        val saved = Server.list(prefs(ctx).getString("servers_json", null)).filter { it.id != id }
        val removed = prefs(ctx).getStringSet("removed", emptySet()).orEmpty() + id
        prefs(ctx).edit().putString("servers_json", JSONArray(saved.map { it.json() }).toString()).putStringSet("removed", removed).remove("server").apply()
    }

    /** The URL in use: the last route that answered, else the first one declared. */
    fun server(ctx: Context): String = current(ctx).let { s -> prefs(ctx).getString("url", null)?.takeIf { it in s.urls() } ?: s.urls().first() }

    /** One real request to [url]: how long the server took, or why it did not answer. */
    fun ping(url: String, timeoutMs: Int): Probe {
        val started = System.nanoTime()
        return try {
            val c = open(url, "GET", "/system/ping")
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            val version = c.getHeaderField("X-Version-Id").orEmpty().split('.').take(3).joinToString(".")
            val body = answer(c)
            val ok = JSONObject(body).optString("status") == "OK"
            Probe(ok, (System.nanoTime() - started) / 1_000_000, version, if (ok) "" else "status is not OK")
        } catch (e: Exception) {
            Probe(false, (System.nanoTime() - started) / 1_000_000, "", "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    data class Probe(val ok: Boolean, val ms: Long, val version: String, val error: String)

    /** #2405 the first of [server]'s routes that answers (mesh first), remembered; null when none does. Blocking. */
    fun resolve(ctx: Context, server: Server = current(ctx)): String? {
        val url = server.urls().firstOrNull { ping(it, if (it == server.mesh) MESH_TIMEOUT_MS else PUBLIC_TIMEOUT_MS).ok }
        if (url != null && server.id == current(ctx).id) prefs(ctx).edit().putString("url", url).apply()
        return url
    }

    private const val MESH_TIMEOUT_MS = 3_000
    private const val PUBLIC_TIMEOUT_MS = 10_000
}
