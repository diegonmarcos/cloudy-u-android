package com.diegonmarcos.cloudnews

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.diegonmarcos.fleet.platform.ActionResult
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetCalendar
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.Promise
import kotlinx.coroutines.await
import org.jetbrains.skia.Image

@JsFun(
    "(u) => fetch(u, {credentials: 'omit'}).then(r => r.ok ? r.arrayBuffer() : new ArrayBuffer(0))" +
        ".then(b => { const d = new Uint8Array(b); let s = ''; for (let i = 0; i < d.length; i++) s += String.fromCharCode(d[i]); return btoa(s); }).catch(() => '')",
)
private external fun jsPicture(url: String): Promise<JsString>

private const val STORE = "cloud-news"

/** [BrowserDoor] over the platform's seams. */
private class PageDoor(private val platform: AppPlatform) : BrowserDoor {
    private val kv = platform.kv(STORE)
    private val secrets = platform.secure(STORE)

    override suspend fun request(url: String, method: String, bearer: String?, body: String?, session: Boolean): Pair<Int, String> {
        val reply = platform.http.send(
            FleetRequest(url, method = method, bearer = bearer, body = body, contentType = body?.let { "application/json" }, anonymous = !session),
        )
        return reply.code to reply.body
    }

    override fun read(key: String): String? = kv.getString(key)
    override fun write(key: String, value: String) { runCatching { kv.putString(key, value) } }   // a full storage only loses a cache
    override fun secret(name: String): String = secrets.getString(name).orEmpty()
    override fun setSecret(name: String, value: String) { if (value.isBlank()) secrets.remove(name) else secrets.putString(name, value) }
    override fun doc(name: String): String = platform.docs.require(name)
    override fun open(url: String) { if (platform.actions.openUrl(url) is ActionResult.Unavailable) return }
    override fun share(title: String, url: String) { platform.actions.share(url, title) }
    override fun copy(text: String) { platform.actions.copy("link", text) }
    override fun now(): Long = FleetClock.nowMs()

    @OptIn(ExperimentalEncodingApi::class)
    override suspend fun picture(url: String, minSide: Int): ImageBitmap? {
        val bytes = Base64.decode(jsPicture(url).await<JsString>().toString())
        return if (bytes.isEmpty()) null else runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
    }
}

/** The page's root: the SAME [NewsShell] the phone draws, over [BrowserHost]. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        // the shared Configs pages (General, Perms, About) draw with libs:ui-kit, which needs its theme around them
        CloudKitTheme(
            KitPalette(
                surface = Color(0xFF10151C), surfaceSelected = Color(0xFF171E28), textPrimary = Color(0xFFF2F4F7),
                textSecondary = Color(0xFF9AA5B3), accent = Color(0xFFF2F4F7), hairline = Color(0xFF1C2430), tileInk = Color(0xFF0B0F14),
            ),
        ) {
            val scope = rememberCoroutineScope()
            // loads the browser's zone database before anything reads a date
            remember { FleetCalendar.systemZone() }
            val host = remember { BrowserHost(PageDoor(platform), scope) }
            val demo = remember { DemoHost(host) }
            val shell = remember { ShellState(start) }
            NewsShell(shell, host, demo)
        }
    }
}
