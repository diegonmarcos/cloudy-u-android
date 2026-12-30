package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** #2484 the embedded web shell: the published zip, downloaded once per publication, served to the fleet's web view from app storage. */
internal object FleetWebView {
    const val AVAILABLE: Boolean = true

    /** Unpacks [zip] into [dir]; an entry that would land outside it is refused. Returns the directory holding index.html. */
    fun unpack(zip: InputStream, dir: File): File {
        val root = dir.canonicalPath + File.separator
        ZipInputStream(zip).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val f = File(dir, e.name)
                require(f.canonicalPath.startsWith(root)) { "entry outside the build: " + e.name }
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) } }
            }
        }
        return dir.walkTopDown().firstOrNull { it.name == "index.html" }?.parentFile ?: error("no index.html in the published build")
    }

    private fun download(url: String): Pair<InputStream, () -> Unit> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "cloud-fleet-configs")
        if (c.responseCode !in 200..299) { val code = c.responseCode; c.disconnect(); error("HTTP $code") }
        return c.inputStream to { c.disconnect() }
    }

    /**
     * The unpacked directory of [choice] under [home]: [open]ed once per publication. When a newer one cannot be fetched, the copy of
     * the same kind already there is served.
     */
    fun fetch(home: File, choice: FleetWebChoice, open: (String) -> Pair<InputStream, () -> Unit> = ::download): File {
        val prefix = choice.kind.id + "-"
        val dir = File(home, prefix + Integer.toHexString(choice.store().hashCode()))
        val done = File(dir, ".done")
        if (done.isFile) return File(done.readText())
        dir.deleteRecursively()
        dir.mkdirs()
        val page = runCatching {
            val (stream, close) = open(choice.url)
            try { unpack(stream, dir) } finally { close() }
        }.getOrElse { e ->
            dir.deleteRecursively()
            val older = home.listFiles()?.firstOrNull { it.name.startsWith(prefix) && File(it, ".done").isFile } ?: throw e
            return File(File(older, ".done").readText())
        }
        done.writeText(page.path)
        // one publication per kind: the one just fetched replaces the older ones
        home.listFiles()?.filter { it != dir && it.name.startsWith(prefix) }?.forEach { it.deleteRecursively() }
        return page
    }

    @Composable
    fun Page(choice: FleetWebChoice) {
        val ctx = LocalContext.current
        val page by produceState<Result<File>?>(null, choice) { value = withContext(Dispatchers.IO) { runCatching { fetch(File(ctx.filesDir, "webshell"), choice) } } }
        val result = page
        if (result == null) Text("Downloading the published build…", color = Color.Gray)
        else result.fold(
            { dir ->
                AndroidView(
                    factory = { c ->
                        val loader = WebViewAssetLoader.Builder().addPathHandler("/shell/", WebViewAssetLoader.InternalStoragePathHandler(c, dir)).build()
                        CloudWeb.create(c, WebProfile.APP_PAGE).apply {
                            webViewClient = CloudWebClient(WebProfile.APP_PAGE, loader)
                            loadUrl("https://" + CloudWeb.ASSET_HOST + "/shell/index.html")
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { it.destroy() },
                )
            },
            { Text("The build could not be loaded: " + (it.message ?: it::class.simpleName), color = Color.Gray) },
        )
    }
}
