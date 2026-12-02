package com.diegonmarcos.cloudme

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/**
 * #2035 where a link tapped inside an embedded page goes. A WebView loads http(s) and nothing else: handed `mailto:`, `tel:`, `sms:`,
 * `whatsapp:`, `tg:`, `viber:`, `market:` or `intent:` it fails the main frame with net::ERR_UNKNOWN_URL_SCHEME, which is what every such
 * link of the app did (no client of the app overrode the navigation; wa.me and t.me are https pages that then navigate to `whatsapp:` and
 * `tg:`). Every WebView client of the app asks [override] before a navigation:
 *
 *  - a web URL stays in the WebView;
 *  - an https link of a declared app host (build.json::ui.external_links.app_hosts: wa.me, t.me, ...) is offered to the app that owns it
 *    (never to a browser: FLAG_ACTIVITY_REQUIRE_NON_BROWSER); with no such app it loads in the WebView as before;
 *  - any other scheme is handed to Android (ACTION_SENDTO for the mail and message schemes, ACTION_VIEW for the rest);
 *  - an `intent:` URI is parsed with Intent.parseUri and made safe first: BROWSABLE only, no component, no selector, no clip data, no flag
 *    but NEW_TASK (so no URI permission grant), never a file: or content: payload. With no app for it, its fallback URL (http(s) only) is
 *    loaded in the WebView, else the store page of the package it names is offered;
 *  - with no app at all the page shows [ExternalLinkNotice]: what happened and a Copy action. The WebView never loads the link.
 *
 * The rules are pure and unit-tested (ExternalLinks2035Test: one test per scheme). A URL is never logged whole: it may hold a phone number.
 */
object ExternalLinks {
    /** build.json::ui.external_links. [appHosts]: the https hosts whose links belong to an installed app (lower case, a subdomain matches). */
    data class Config(val appHosts: List<String>) {
        companion object {
            fun parse(o: JSONObject?): Config {
                val a = o?.optJSONArray("app_hosts") ?: return Config(emptyList())
                return Config((0 until a.length()).map { a.optString(it).trim().lowercase() }.filter { it.isNotBlank() })
            }
        }
    }

    val baked: Config by lazy {
        runCatching { Config.parse(JSONObject(String(Base64.decode(BuildConfig.UI_EXTERNAL_LINKS_B64, Base64.DEFAULT)))) }.getOrDefault(Config(emptyList()))
    }

    /** What the WebView itself navigates to. file: and content: stay with the WebView's own settings (both are off for a remote page). */
    private val WEB = setOf("http", "https", "about", "data", "blob", "javascript", "file", "content")
    private val SENDTO = setOf("mailto", "sms", "smsto", "mms", "mmsto")
    /** Schemes of the platform's own apps: tried a second time without CATEGORY_BROWSABLE, which not every mail or dialer app declares. */
    private val PLATFORM = SENDTO + setOf("tel", "geo", "market")
    /** The extra of an `intent:` URI that names the page to show when no app takes it (Chrome's name first). */
    val FALLBACK_EXTRAS = listOf("browser_fallback_url", "fallback_url")
    private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    enum class Kind { WEB, APP_HOST, INTENT, EXTERNAL }

    /** The lower-case scheme of [url], "" when it has none. */
    fun scheme(url: String): String {
        val i = url.indexOf(':')
        if (i <= 0) return ""
        val s = url.substring(0, i)
        return if (s[0].isLetter() && s.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }) s.lowercase() else ""
    }

    fun isAppHost(url: String, cfg: Config): Boolean {
        val h = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase() ?: return false
        return cfg.appHosts.any { h == it || h.endsWith(".$it") }
    }

    fun classify(url: String?, cfg: Config = baked): Kind {
        val s = scheme(url ?: return Kind.WEB)
        return when {
            s.isEmpty() -> Kind.WEB
            s == "intent" -> Kind.INTENT
            s == "http" || s == "https" -> if (isAppHost(url, cfg)) Kind.APP_HOST else Kind.WEB
            s in WEB -> Kind.WEB
            else -> Kind.EXTERNAL
        }
    }

    /** The intent of a plain scheme link. No component and no flag but NEW_TASK. */
    fun plainIntent(url: String, browsable: Boolean = true): Intent =
        Intent(if (scheme(url) in SENDTO) Intent.ACTION_SENDTO else Intent.ACTION_VIEW, Uri.parse(url)).apply {
            if (browsable) addCategory(Intent.CATEGORY_BROWSABLE)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

    /** The https link of an app host, for the app that owns it only (a browser is refused: the WebView is the browser here). API 30+. */
    fun appHostIntent(url: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER
    }

    fun marketIntent(pkg: String): Intent = plainIntent("market://details?id=$pkg")

    /** An `intent:` URI taken apart: the safe [intent] (null when it cannot be parsed or carries a file: / content: payload), its http(s) [fallback] and the [pkg] it names. */
    class Parsed(val intent: Intent?, val fallback: String?, val pkg: String?)

    fun parseIntentUri(url: String): Parsed {
        val i = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return Parsed(null, null, null)
        val fallback = FALLBACK_EXTRAS.firstNotNullOfOrNull { k -> runCatching { i.getStringExtra(k) }.getOrNull() }?.takeIf { scheme(it) == "https" || scheme(it) == "http" }
        FALLBACK_EXTRAS.forEach { i.removeExtra(it) }
        val pkg = i.`package`?.takeIf { PACKAGE.matches(it) }
        val payload = i.data?.scheme?.lowercase()
        if (payload == "file" || payload == "content" || payload == "javascript") return Parsed(null, fallback, pkg)
        i.addCategory(Intent.CATEGORY_BROWSABLE)
        i.component = null
        i.selector = null
        i.clipData = null
        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        return Parsed(i, fallback, pkg)
    }

    sealed class Outcome {
        /** Not ours: the WebView navigates. */
        object Web : Outcome()
        /** An app took it. */
        object Launched : Outcome()
        /** No app took an `intent:` URI: its fallback page is loaded in the WebView. */
        data class Fallback(val url: String) : Outcome()
        /** No app on the phone opens it. */
        data class Unhandled(val url: String) : Outcome()
    }

    /** Starts [Intent]s on [ctx]; false when no activity takes one (or the system refuses it). */
    fun starter(ctx: Context): (Intent) -> Boolean = { i -> runCatching { ctx.startActivity(i) }.isSuccess }

    /** Decides [url] and starts what it decides through [launch] (true = an activity took the intent). Pure but for [launch]. */
    fun handle(url: String?, cfg: Config = baked, sdk: Int = Build.VERSION.SDK_INT, launch: (Intent) -> Boolean): Outcome {
        url ?: return Outcome.Web
        val out = when (classify(url, cfg)) {
            Kind.WEB -> Outcome.Web
            Kind.APP_HOST -> if (sdk >= Build.VERSION_CODES.R && launch(appHostIntent(url))) Outcome.Launched else Outcome.Web
            Kind.EXTERNAL -> when {
                launch(plainIntent(url)) -> Outcome.Launched
                scheme(url) in PLATFORM && launch(plainIntent(url, browsable = false)) -> Outcome.Launched
                else -> Outcome.Unhandled(url)
            }
            Kind.INTENT -> {
                val p = parseIntentUri(url)
                when {
                    p.intent != null && launch(p.intent) -> Outcome.Launched
                    p.fallback != null -> Outcome.Fallback(p.fallback)
                    p.pkg != null && launch(marketIntent(p.pkg)) -> Outcome.Launched
                    else -> Outcome.Unhandled(url)
                }
            }
        }
        if (out != Outcome.Web) runCatching { android.util.Log.i("CloudMeWeb", "EXT_LINK scheme=${scheme(url)} outcome=${out::class.java.simpleName}") }
        return out
    }

    /**
     * WebViewClient.shouldOverrideUrlLoading for every WebView of the app: true = the WebView must NOT load [url].
     * [onUnhandled] gets the link no app opens (the page shows it with Copy).
     */
    fun override(view: WebView?, url: String?, cfg: Config = baked, launch: ((Intent) -> Boolean)? = null, onUnhandled: (String) -> Unit): Boolean {
        val start: (Intent) -> Boolean = launch ?: view?.context?.let { starter(it) } ?: { _ -> false }
        return when (val o = handle(url, cfg, launch = start)) {
            Outcome.Web -> false
            Outcome.Launched -> true
            is Outcome.Fallback -> { view?.loadUrl(o.url); true }
            is Outcome.Unhandled -> { onUnhandled(o.url); true }
        }
    }

    /** A WebView nobody looks at (the cache harvest pass): a link that is not a web page is dropped, and no app is ever started. */
    fun blockInBackground(url: String?, cfg: Config = baked): Boolean = classify(url, cfg).let { it == Kind.EXTERNAL || it == Kind.INTENT }

    /** What Copy puts on the clipboard for a link no app opened: the address inside an `intent:` URI when it has one, else the link. */
    fun copyText(url: String): String =
        if (scheme(url) == "intent") runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME).dataString }.getOrNull()?.takeIf { it.isNotBlank() } ?: url else url

    fun copy(ctx: Context, text: String): Boolean = runCatching {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
    }.isSuccess
}

/** #2035 the message of a link no app on the phone opens: what happened, the link, Copy and Close. Drawn over the page, which stays as it was. */
@Composable
internal fun ExternalLinkNotice(url: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val text = remember(url) { ExternalLinks.copyText(url) }
    var copied by remember(url) { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.padding(12.dp).fillMaxWidth().clip(shape).background(Color(0xFF1F1830)).border(1.dp, Color(0xFF322A44), shape).padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 4.dp).testTag("me:web:noapp"),
    ) {
        Text(stringResource(R.string.ext_link_no_app), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(text, color = Color(0xFFB8B3C7), fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, end = 8.dp).testTag("me:web:noapp:url"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { copied = ExternalLinks.copy(ctx, text) }, modifier = Modifier.testTag("me:web:noapp:copy")) {
                Text(stringResource(if (copied) R.string.ext_link_copied else R.string.ext_link_copy))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("me:web:noapp:close")) { Text(stringResource(R.string.ext_link_close)) }
        }
    }
}
