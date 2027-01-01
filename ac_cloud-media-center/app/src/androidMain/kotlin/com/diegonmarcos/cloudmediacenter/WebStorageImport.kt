package com.diegonmarcos.cloudmediacenter

import android.app.Activity
import android.webkit.WebView
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.cloudmediacenter.store.WEB_DIR
import com.diegonmarcos.cloudmediacenter.store.legacyFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Once, on the first start after the update from the Tauri app: reads that webview's localStorage (same app, same origin, an empty
 * page, nothing fetched) and writes it as files. A file that already exists is never overwritten.
 */
object WebStorageImport {
    private const val ORIGIN = "http://tauri.localhost/"
    private const val WAIT_MS = 5_000L

    private fun marker(activity: Activity) = File(activity.filesDir, "$WEB_DIR/.imported")

    fun needed(activity: Activity): Boolean = !marker(activity).exists()

    fun run(activity: Activity, done: () -> Unit) {
        val web = CloudWeb.create(activity, WebProfile.APP_PAGE)
        var over = false
        fun finish() {
            if (over) return
            over = true
            web.destroy()
            done()
        }
        web.webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                view.evaluateJavascript("JSON.stringify(Object.assign({}, localStorage))") { result ->
                    // the answer is the string, JSON-encoded once more
                    val dump = runCatching { Json.parseToJsonElement(result).jsonPrimitive.content }.getOrNull()
                    if (dump != null && runCatching { write(activity, legacyFiles(dump)) }.isSuccess) {
                        marker(activity).apply { parentFile?.mkdirs() }.writeText("1")
                    }
                    finish()
                }
            }
        }
        // a webview that never answers must not hold the app; without the marker the next start tries again
        web.postDelayed({ finish() }, WAIT_MS)
        web.loadDataWithBaseURL(ORIGIN, "<!doctype html>", "text/html", "utf-8", null)
    }

    private fun write(activity: Activity, files: Map<String, String>) = files.forEach { (path, text) ->
        val file = File(activity.filesDir, path)
        if (!file.exists()) file.apply { parentFile?.mkdirs() }.writeText(text)
    }
}
