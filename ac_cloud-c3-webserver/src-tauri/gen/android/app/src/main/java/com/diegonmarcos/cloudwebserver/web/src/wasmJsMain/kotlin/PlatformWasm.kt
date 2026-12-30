package com.diegonmarcos.cloudwebserver

import com.diegonmarcos.cloudwebserver.json.parseJson
import com.diegonmarcos.fleet.platform.AppDocs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

// #2490 the browser side of Platform.kt. The servers answer on the phone's loopback only and stay there (no mesh or web exposure for this
// page), so the browser answers from the declared documents the build carries and says so for everything live.

private const val NEEDS_PHONE = "live data needs the phone"

/** The routes whose answer is a declaration of build.json (web.docs), not a probe. */
private val DECLARED = mapOf(Api.SUBPAGES to "subpages", Api.LINKS to "links")

internal var webDocuments: AppDocs? = null

actual fun apiCall(method: String, path: String, body: String?, origin: String): Api.Reply {
    val doc = if (method == "GET") DECLARED[path]?.let { webDocuments?.document(it) } else null
    return if (doc != null) Api.Reply.Ok(parseJson(doc)) else Api.Reply.Err("$NEEDS_PHONE ($path is answered by the server there)")
}

actual val ioDispatcher: CoroutineDispatcher get() = Dispatchers.Default

private fun jsResolve(base: String, href: String): String = js("{ try { return new URL(href, base).toString(); } catch (e) { return href; } }")

private fun jsDecode(s: String): String = js("{ try { return decodeURIComponent(s.replace(/\\+/g, ' ')); } catch (e) { return s; } }")

private fun jsDateParts(ms: Double): String = js("{ const d = new Date(ms); return [d.getFullYear(), d.getMonth() + 1, d.getDate(), d.getHours(), d.getMinutes(), d.getSeconds()].join(' '); }")

private fun jsNow(): Double = js("Date.now()")

actual fun resolveUrl(base: String, href: String): String = jsResolve(base, href.trim())

private val URI = Regex("^(?:([A-Za-z][A-Za-z0-9+.-]*):)?(?://(?:([^/?#@]*)@)?(\\[[^\\]]*]|[^/?#:]*)(?::(\\d+))?)?([^?#]*)(?:\\?([^#]*))?(?:#(.*))?$")

actual fun parseUri(url: String): UriParts? = URI.find(url)?.destructured?.let { (scheme, user, host, port, path, query, fragment) ->
    UriParts(scheme.ifEmpty { null }, user.ifEmpty { null }, host.ifEmpty { null }, port.toIntOrNull() ?: -1, path, query.ifEmpty { null }, fragment.ifEmpty { null })
}

actual fun buildUri(parts: UriParts): String? = with(parts) {
    (scheme?.let { "$it:" } ?: "") + (host?.let { "//" + (userInfo?.let { u -> "$u@" } ?: "") + it + (if (port > 0) ":$port" else "") } ?: "") +
        (path ?: "") + (query?.let { "?$it" } ?: "") + (fragment?.let { "#$it" } ?: "")
}

actual fun urlDecode(text: String): String = jsDecode(text)

actual fun formatTime(pattern: String, ms: Long): String {
    val p = jsDateParts(ms.toDouble()).split(' ').map { it.padStart(2, '0') }
    return pattern.replace("yyyy", p[0]).replace("MM", p[1]).replace("dd", p[2]).replace("HH", p[3]).replace("mm", p[4]).replace("ss", p[5])
}

actual fun nowMs(): Long = jsNow().toLong()
