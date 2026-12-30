package com.diegonmarcos.cgomniverse.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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

@Composable
internal actual fun rememberBrowser(): (String) -> Unit {
    val actions = LocalAppPlatform.current.actions
    return { url -> actions.openUrl(url) }
}

/**
 * One world in a browser: its own frame under a bar with reload, VR and open-in-a-tab, and the Store's link verdict with its Wayback copy.
 * Desktop mode, page diagnostics, graphics stats and the pinned offline copy act on the page from outside it, which only the phone can do.
 */
@Composable
internal actual fun PlatformWorldView(w: World, modifier: Modifier) {
    val p = LocalKitPalette.current
    val openInBrowser = rememberBrowser()
    var generation by remember(w.id) { mutableIntStateOf(0) }
    Column(modifier.background(Color.Black).testTag(Tags.WORLD)) {
        Row(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(w.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(w.url.substringAfter("://").substringBefore('/'), style = MaterialTheme.typography.labelSmall, color = p.textSecondary, maxLines = 1)
            }
            if (w.status != LinkStatus.ONLINE) StatusBadge(w)
            if (w.vr) IconButton(onClick = { openInBrowser(w.url) }, modifier = Modifier.testTag(Tags.WORLD_VR)) {
                Icon(Icons.Filled.ViewInAr, fleetString("world_xr_browser"), tint = p.accent)
            }
            if (w.status == LinkStatus.OFFLINE && w.wayback.isNotEmpty()) IconButton(onClick = { openInBrowser(w.wayback) }, modifier = Modifier.testTag(Tags.WORLD_OFFLINE_WAYBACK)) {
                Icon(Icons.Filled.History, fleetString("open_wayback"), tint = p.textPrimary)
            }
            IconButton(onClick = { generation++ }, modifier = Modifier.testTag(Tags.WORLD_RELOAD)) {
                Icon(Icons.Filled.Refresh, fleetString("world_reload"), tint = p.textPrimary)
            }
            IconButton(onClick = { openInBrowser(w.url) }, modifier = Modifier.testTag(Tags.WORLD_BROWSER)) {
                Icon(Icons.Filled.OpenInBrowser, fleetString("open_browser"), tint = p.textPrimary)
            }
        }
        Text(
            "A site that refuses to be framed stays blank here: open it in a tab. Desktop mode, diagnostics, graphics stats and the pinned offline copy need the phone.",
            style = MaterialTheme.typography.labelSmall, color = p.textSecondary, modifier = Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 14.dp, vertical = 4.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(w.id, generation) { Frame(Store.launchUrl(w), Modifier.fillMaxSize().testTag(Tags.WORLD_WEB)) }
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
