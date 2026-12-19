package com.diegonmarcos.cloudc3.pages

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** #2207 stage B: the Android half of [PrivateData] (the GitHub fetch, the encrypted token, the side-loaded and cached copies). The declaration types and parsers are in PrivateData.kt, shared with the wasm page. */
object PrivateDataLoad {
    /** The raw bytes of [src] from the private repo (GitHub contents API, raw media type); throws with a one-line reason. */
    fun fetch(src: PrivateData.Source, token: String): String {
        val url = URL("https://api.github.com/repos/${src.owner}/${src.repo}/contents/${src.path}?ref=${src.ref}")
        val c = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github.raw")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("User-Agent", "cloud-c3")
        }
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    private const val PREFS = "c3_private"
    private const val KEY_TOKEN = "github_token"

    private fun prefs(ctx: Context) = SafeEncryptedPrefs.prefs(ctx.applicationContext, PREFS)
    fun hasToken(ctx: Context): Boolean = runCatching { !prefs(ctx).getString(KEY_TOKEN, "").isNullOrBlank() }.getOrDefault(false)
    fun saveToken(ctx: Context, token: String) { prefs(ctx).edit().putString(KEY_TOKEN, token.trim()).apply() }

    private fun cacheFile(ctx: Context, src: PrivateData.Source) = File(ctx.filesDir, "private/${src.id}.json")
    private fun sideFile(ctx: Context, src: PrivateData.Source) = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "private/${src.id}.json")

    /** Live > side-loaded > cached. BLOCKS: call on IO. Returns the identities and where they came from, or throws the reason none could be read. */
    fun load(ctx: Context, src: PrivateData.Source, fetcher: (PrivateData.Source, String) -> String = ::fetch): PrivateData.Loaded {
        val token = runCatching { prefs(ctx).getString(KEY_TOKEN, "").orEmpty() }.getOrDefault("")
        var why = "no GitHub token on this phone"
        if (token.isNotBlank()) {
            try {
                val body = fetcher(src, token)
                cacheFile(ctx, src).apply { parentFile?.mkdirs() }.writeText(body)
                return PrivateData.Loaded(PrivateData.parseIdentities(body), PrivateData.From.REPO)
            } catch (e: Exception) { why = "${e.javaClass.simpleName}: ${e.message.orEmpty().lineSequence().first()}" }
        }
        sideFile(ctx, src).takeIf { it.isFile }?.let { return PrivateData.Loaded(PrivateData.parseIdentities(it.readText()), PrivateData.From.SIDELOADED) }
        cacheFile(ctx, src).takeIf { it.isFile }?.let { return PrivateData.Loaded(PrivateData.parseIdentities(it.readText()), PrivateData.From.CACHE) }
        error(why)
    }
}
}

/** What the Public page observes: the identities, where they came from, or why they are absent. */
class PrivateIdentitiesState {
    var items by mutableStateOf<List<PrivateData.Identity>>(emptyList())
    var note by mutableStateOf<String?>(null)
    var needsToken by mutableStateOf(false)

    suspend fun refresh(ctx: Context, src: PrivateData.Source?) {
        if (src == null) { note = "no private source is declared (build.json ui.private_sources)"; return }
        withContext(Dispatchers.IO) {
            runCatching { PrivateDataLoad.load(ctx, src) }
                .onSuccess { items = it.identities; note = "${it.identities.size} from the ${it.from.text}"; needsToken = !PrivateDataLoad.hasToken(ctx) }
                .onFailure { note = "unavailable: ${it.message.orEmpty()}"; needsToken = !PrivateDataLoad.hasToken(ctx) }
        }
    }
}
