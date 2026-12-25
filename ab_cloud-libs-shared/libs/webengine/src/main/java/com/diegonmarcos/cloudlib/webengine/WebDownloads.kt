package com.diegonmarcos.cloudlib.webengine

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebView

/** #2359 downloads for a host without its own queue (Cloud Browser keeps its download manager): the system DownloadManager, to Downloads. */
object WebDownloads {
    fun attach(wv: WebView, profile: String? = null) {
        val ctx = wv.context.applicationContext
        wv.setDownloadListener { url, ua, disposition, mime, _ ->
            val cookies = if (profile != null && NamedProfiles.supported()) NamedProfiles.cookies(profile) else CookieManager.getInstance()
            enqueue(ctx, url, ua, disposition, mime, cookies.getCookie(url))
        }
    }

    /** False for a url the system downloader cannot fetch (blob:, data:). */
    fun enqueue(ctx: Context, url: String, ua: String?, disposition: String?, mime: String?, cookie: String?): Boolean = runCatching {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val name = URLUtil.guessFileName(url, disposition, mime)
        val r = DownloadManager.Request(Uri.parse(url)).setTitle(name).setMimeType(mime)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        if (!ua.isNullOrBlank()) r.addRequestHeader("User-Agent", ua)
        if (!cookie.isNullOrBlank()) r.addRequestHeader("Cookie", cookie)
        (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
        true
    }.getOrDefault(false)
}
