package com.diegonmarcos.cgomniverse.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cgomniverse.Framing
import com.diegonmarcos.cgomniverse.GalaxyList
import com.diegonmarcos.cgomniverse.GalaxyWorld
import com.diegonmarcos.cgomniverse.LinkStatus
import com.diegonmarcos.cgomniverse.ModelRef
import com.diegonmarcos.cgomniverse.Store
import com.diegonmarcos.cgomniverse.World
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.coroutines.delay

/** A page of the web in the space left to it (libs:platform draws the iframe). */
@Composable
private fun Frame(address: String, modifier: Modifier) {
    val host = remember(address) {
        object : WebHost {
            override val url: String = address
            override fun create(context: Any): Any = error("a browser draws the iframe of url")
        }
    }
    HostedWebView(host, modifier)
}

/**
 * github.com sends no CORS header on a raw file's redirect or on its commit feed: a browser reads the same public data from the raw host
 * and from the API.
 */
internal actual fun readable(url: String): String {
    val path = url.removePrefix("https://github.com/")
    if (path == url) return url
    return when {
        path.endsWith("/commits/main.atom") -> "https://api.github.com/repos/" + path.removeSuffix(".atom").removeSuffix("/main") + "/main"
        "/raw/main/" in path -> "https://raw.githubusercontent.com/" + path.replaceFirst("/raw/main/", "/main/")
        else -> url
    }
}

private const val FRAMING_CACHE = "framing"

/** The two framing headers as "x-frame-options\ncsp": empty unless the site lets a page read them (CORS with them exposed). */
@JsFun("(u) => fetch(u, { method: 'HEAD', credentials: 'omit' }).then(r => (r.headers.get('x-frame-options') || '') + '\\n' + (r.headers.get('content-security-policy') || '')).catch(() => '\\n')")
private external fun jsFramingHeaders(url: String): Promise<JsString>

/** The world this browser tab was last left for, kept across the Back that returns (sessionStorage). */
@JsFun("() => sessionStorage.getItem('omniverse.left') || ''")
private external fun jsLeftFor(): String

@JsFun("(id) => { if (id) sessionStorage.setItem('omniverse.left', id); else sessionStorage.removeItem('omniverse.left'); }")
private external fun jsMarkLeft(id: String)

/** The same tab goes to [url]; Back comes back to Galaxy (#galaxy, the saved tabs). */
@JsFun("(url) => { history.replaceState(null, '', '#galaxy'); location.assign(url); }")
private external fun jsLeave(url: String)

/** A world whose site refuses the frame: says so and takes this tab there; after Back it waits for the button. */
@Composable
private fun Unframable(w: World, modifier: Modifier) {
    val p = LocalKitPalette.current
    val returned = remember(w.id) { jsLeftFor() == w.id }
    fun leave() { jsMarkLeft(w.id); jsLeave(Store.launchUrl(w)) }
    LaunchedEffect(w.id) {
        if (!returned) {
            delay(2000)   // time to read the notice
            leave()
        }
    }
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("This site can't be shown inside Omniverse; opening it in this tab. Use Back to return.",
            style = MaterialTheme.typography.bodyMedium, color = p.textPrimary)
        TextButton(onClick = ::leave) { Text("Open in this tab", color = p.accent) }
    }
}

/**
 * One world in a browser: its own frame under a bar with reload and the Store's link verdict with its Wayback copy.
 * Desktop mode, page diagnostics, graphics stats and the pinned offline copy act on the page from outside it, which only the phone can do.
 */
@Composable
internal actual fun PlatformWorldView(w: World, modifier: Modifier) {
    val p = LocalKitPalette.current
    var wayback by remember(w.id) { mutableStateOf(false) }
    var generation by remember(w.id) { mutableIntStateOf(0) }
    val own = LocalGalaxyHost.current.world?.group == GalaxyList.GALAXYS
    val cache = LocalAppPlatform.current.kv(FRAMING_CACHE)
    var refused by remember(w.id) { mutableStateOf(cache.getString(w.url) != null) }
    LaunchedEffect(w.id) {
        if (jsLeftFor() != w.id) jsMarkLeft("")
        if (!own && !refused && w.url.startsWith("https://")) {
            val (xfo, csp) = jsFramingHeaders(w.url).await<JsString>().toString().split('\n', limit = 2)
            if (Framing.refuses(xfo, csp)) {
                cache.putString(w.url, "1")
                refused = true
            }
        }
    }
    Column(modifier.background(Color.Black).testTag(Tags.WORLD)) {
        Row(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(w.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(w.url.substringAfter("://").substringBefore('/'), style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1)
            }
            if (w.status != LinkStatus.ONLINE) StatusBadge(w)
            // the archived copy, in the same frame
            if (w.status == LinkStatus.OFFLINE && w.wayback.isNotEmpty()) IconButton(onClick = { wayback = !wayback }, modifier = Modifier.testTag(Tags.WORLD_OFFLINE_WAYBACK)) {
                Icon(Icons.Filled.History, fleetString("open_wayback"), tint = if (wayback) p.accent else p.textPrimary)
            }
            IconButton(onClick = { generation++ }, modifier = Modifier.testTag(Tags.WORLD_RELOAD)) {
                Icon(Icons.Filled.Refresh, fleetString("world_reload"), tint = p.textPrimary)
            }
        }
        Text(
            "Desktop mode, diagnostics, graphics stats and the pinned offline copy need the phone.",
            style = MaterialTheme.typography.labelSmall, color = p.textSecondary, modifier = Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 14.dp, vertical = 4.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!wayback && Framing.unframable(w, own, refused)) Unframable(w, Modifier.fillMaxSize())
            else key(w.id, generation, wayback) { Frame(if (wayback) w.wayback else Store.launchUrl(w), Modifier.fillMaxSize().testTag(Tags.WORLD_WEB)) }
        }
    }
}

/** A browser holds no copy of its own: the release zips send no CORS header and a page cannot read another site's files. */
@Composable
internal actual fun PlatformWorldOffline(galaxy: GalaxyWorld) {
    Text(fleetString("galaxy_offline_phone"), style = MaterialTheme.typography.labelSmall, color = LocalKitPalette.current.textSecondary,
        modifier = Modifier.testTag(Tags.galaxyOffline(galaxy.id)))
}

/** The page has no fleet data provider: the declared list is read. */
@Composable
internal actual fun rememberFleetDataset(name: String): suspend () -> String? = remember {
    val none: suspend () -> String? = { null }
    none
}

/** The same viewer page as the phone's, taking its model from the address. */
@Composable
internal actual fun PlatformModelStage(w: World, m: ModelRef, modifier: Modifier, onGone: () -> Unit) {
    val address = remember(w.id, m) { jsAbsolute("assets/model/index.html?glb=" + enc(m.glb) + "&sha256=" + enc(m.sha256) + "&size=" + m.size + "&name=" + enc(w.name)) }
    Frame(address, modifier)
}

@JsFun("(s) => encodeURIComponent(s)")
private external fun enc(s: String): String

@Composable
internal actual fun PlatformModelPhoto(m: ModelRef, modifier: Modifier) {
    val p = LocalKitPalette.current
    val image = webImage(m.photo.takeIf { it.startsWith("https://") })
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(p.surface), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize().testTag(Tags.MODEL_PHOTO), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.ViewInAr, null, tint = p.textSecondary, modifier = Modifier.size(36.dp))
    }
}
