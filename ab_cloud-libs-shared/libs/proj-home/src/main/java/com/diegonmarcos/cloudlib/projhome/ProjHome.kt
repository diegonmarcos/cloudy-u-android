package com.diegonmarcos.cloudlib.projhome

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * #1918 the banner of every main category (data/web/me-proj-emoji.json, the Linktree banner files).
 * #1937 root cause of the empty block: the banner was fetched ONLY from https://linktree.diegonmarcos.com/ at draw time (the fleet edge); with the edge down the fetch failed,
 * the Drawable stayed null and the 140dp row drew nothing. Every banner is now a BUNDLED asset (`asset`, data/web/banners/<file>), read first; the network is only a fallback
 * for an asset that is missing, and a banner that cannot be loaded at all draws a visible titled panel, never an empty block.
 */
object ProjBanners {
    const val HEIGHT_DP = 140

    data class Entry(val url: String, val asset: String)

    fun parse(json: String): Map<String, Entry> = runCatching {
        val b = org.json.JSONObject(json).getJSONObject("banners")
        b.keys().asSequence().associateWith { b.getJSONObject(it).let { o -> Entry(o.optString("url"), o.optString("asset")) } }
    }.getOrDefault(emptyMap())

    fun entries(ctx: android.content.Context): Map<String, Entry> = runCatching {
        parse(ctx.assets.open("me-proj-emoji.json").bufferedReader().use { it.readText() })
    }.getOrDefault(emptyMap())

    /** A GIF, WebP or PNG/JPEG file: the first bytes say so; anything else (an HTML error page, an empty body) is not a banner. */
    fun looksLikeImage(b: ByteArray?): Boolean {
        if (b == null || b.size < 12) return false
        fun at(i: Int, s: String) = s.indices.all { b[i + it] == s[it].code.toByte() }
        return at(0, "GIF8") || (at(0, "RIFF") && at(8, "WEBP")) || (b[0] == 0x89.toByte() && at(1, "PNG")) || (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte())
    }

    /** The banner's bytes: the bundled asset first; only when it is missing or not an image, [fetch] (the network) for its url. Null = nothing to draw (the caller draws the panel). */
    fun bytes(entry: Entry, open: (String) -> java.io.InputStream?, fetch: (String) -> ByteArray?): ByteArray? {
        val bundled = if (entry.asset.isBlank()) null else runCatching { open(entry.asset)?.use { it.readBytes() } }.getOrNull()
        if (looksLikeImage(bundled)) return bundled
        val remote = if (entry.url.isBlank()) null else runCatching { fetch(entry.url) }.getOrNull()
        return remote?.takeIf { looksLikeImage(it) }
    }

    fun decode(bytes: ByteArray): android.graphics.drawable.Drawable? = runCatching {
        android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)))
    }.getOrNull()
}

/** #1937 the declared tile icon of every Proj page (`tile_icon` in build.json ui.sections proj): the project's own app icon or a distinct vector, bundled as a drawable. */
/** #1937 the declared tile icon of every Proj page (`tile_icon` in a build.json ui.sections page tree): the project's own app icon or a distinct vector, bundled as a drawable of this module. */
object ProjTileIcons {
    /** Cloud Me keeps the Proj pages in its Lnktree section (#2048). */
    const val SECTION = "lnktree"

    /** page id -> declared drawable name, over the pages of the section [section] of [sections] (a ui.sections array). */
    fun parse(sections: org.json.JSONArray, section: String = SECTION): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun walk(a: org.json.JSONArray?) { for (i in 0 until (a?.length() ?: 0)) { val o = a!!.optJSONObject(i) ?: continue
            o.optString("tile_icon").takeIf { it.isNotBlank() }?.let { out[o.optString("id")] = it }; walk(o.optJSONArray("pages")) } }
        for (i in 0 until sections.length()) sections.optJSONObject(i)?.takeIf { it.optString("id") == section }?.let { walk(it.optJSONArray("pages")) }
        return out
    }

    /** The tile's text: the label without its leading emoji (the emoji stays on the top-nav chips and the area headings). */
    fun plainLabel(label: String): String = Regex("^[^\\p{L}\\p{N}]+").replace(label, "").trim().ifEmpty { label }
}

/**
 * #1937 ROOT CAUSE of the Home banners covering the page: a CENTER_CROP image covers its 140dp box and so draws past it, over the group headers and the project tiles.
 * The banner is drawn in Compose (no View): the canvas clips to its own bounds, then the drawable is scaled to cover the box and centred (center-crop).
 */
fun drawBannerCropped(canvas: android.graphics.Canvas, d: android.graphics.drawable.Drawable, width: Int, height: Int) {
    val iw = d.intrinsicWidth.coerceAtLeast(1); val ih = d.intrinsicHeight.coerceAtLeast(1)
    val scale = maxOf(width.toFloat() / iw, height.toFloat() / ih)
    val dw = iw * scale; val dh = ih * scale
    canvas.save(); canvas.clipRect(0, 0, width, height)
    try {
        canvas.translate((width - dw) / 2f, (height - dh) / 2f)
        d.setBounds(0, 0, dw.toInt(), dh.toInt()); d.draw(canvas)
    } finally { canvas.restore() }
}

/** Where a banner is read and decoded: IO in the app; a render test provides the composition's own context, so no state is produced off its thread (#1937 a Robolectric run hit 'recordModificationsOf and applyChanges concurrently'). */
val LocalBannerLoadContext = androidx.compose.runtime.staticCompositionLocalOf<kotlin.coroutines.CoroutineContext> { kotlinx.coroutines.Dispatchers.IO }

/** How a banner is fetched when it has no bundled asset (the network fallback of [ProjBanners.bytes]); a render test provides one that never touches the network. */
val LocalBannerFetch = androidx.compose.runtime.staticCompositionLocalOf<(String) -> ByteArray?> {
    { u -> (java.net.URL(u).openConnection() as java.net.URLConnection).apply { connectTimeout = 8000; readTimeout = 15000 }.getInputStream().use { it.readBytes() } }
}

/** The banner of [title] at [height]; with [panel] off (#2320 Cloud C3's console list) nothing at all is drawn until, and unless, the image loads. */
@Composable
fun ProjBannerImage(entry: ProjBanners.Entry, title: String, tag: String, height: Dp = ProjBanners.HEIGHT_DP.dp, panel: Boolean = true) {
    val ctx = LocalContext.current
    val loadCtx = LocalBannerLoadContext.current
    val fetch = LocalBannerFetch.current
    val drawable = androidx.compose.runtime.produceState<android.graphics.drawable.Drawable?>(null, entry) {
        value = kotlinx.coroutines.withContext(loadCtx) {
            ProjBanners.bytes(entry, { ctx.assets.open(it) }, fetch)?.let { ProjBanners.decode(it) }
        }
    }.value
    if (drawable == null) {
        if (!panel) return
        // loading, or nothing could be loaded: a visible titled panel of the banner's size, never an empty block
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxWidth().height(height).testTag(tag).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        return
    }
    // a drawable that animates (AnimatedImageDrawable) asks its callback to redraw and to schedule its next frame: a state tick redraws the canvas
    val tick = androidx.compose.runtime.remember(drawable) { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(drawable) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        drawable.callback = object : android.graphics.drawable.Drawable.Callback {
            override fun invalidateDrawable(who: android.graphics.drawable.Drawable) { tick.intValue++ }
            override fun scheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable, whenMs: Long) { handler.postAtTime(what, who, whenMs) }
            override fun unscheduleDrawable(who: android.graphics.drawable.Drawable, what: Runnable) { handler.removeCallbacks(what, who) }
        }
        (drawable as? android.graphics.drawable.AnimatedImageDrawable)?.start()
        onDispose { (drawable as? android.graphics.drawable.AnimatedImageDrawable)?.stop(); drawable.callback = null; handler.removeCallbacksAndMessages(drawable) }
    }
    androidx.compose.foundation.Canvas(
        modifier = Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(12.dp)).testTag(tag)
            .semantics { contentDescription = "banner:$title" },
    ) {
        tick.intValue
        drawBannerCropped(drawContext.canvas.nativeCanvas, drawable, size.width.toInt(), size.height.toInt())
    }
}

object ProjHomeTags {
    fun banner(id: String) = "me:projhome:banner:$id"
    const val GRID = "me:projhome:grid"
    fun header(id: String) = "me:projhome:group:$id"
    fun tile(id: String) = "me:projhome:tile:$id"
    fun icon(id: String) = "me:projhome:icon:$id"
    fun row(id: String) = "me:projhome:row:$id"
    fun service(id: String) = "me:projhome:service:$id"
}

/** One project tile of the page: the page id it opens and its label; [services] (#2219) are the small icons drawn after it. */
data class ProjHomeLeaf(val id: String, val label: String, val services: List<ProjHomeLeaf> = emptyList())

/** One group of the page (a main category): [bannerKey] names its entry in me-proj-emoji.json (Cloud Me's ids, pj-*), whatever prefix the host's page ids carry. */
data class ProjHomeGroup(val id: String, val label: String, val leaves: List<ProjHomeLeaf>, val bannerKey: String = id)

object ProjHome {
    /** #1918 the groups with leaves, and the groups that are a category of their own (a banner): the Lnktree site and the area trees are neither. */
    fun visibleGroups(all: List<ProjHomeGroup>, banners: Map<String, ProjBanners.Entry>): List<ProjHomeGroup> =
        all.filter { it.leaves.isNotEmpty() || it.bannerKey in banners }
}

/** One project tile: its own icon (declared `tile_icon`, bundled) or the label's initial in a badge, then its label. */
@Composable
private fun ProjTile(leaf: ProjHomeLeaf, tileIcons: Map<String, String>, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.clickable { onOpen(leaf.id) }.padding(8.dp).testTag(ProjHomeTags.tile(leaf.id)), horizontalAlignment = Alignment.CenterHorizontally) {
        // #1937 the project's own icon (declared `tile_icon`, bundled); never the shared globe: a missing drawable draws the label's initial in a badge
        val res = tileIcons[leaf.id]?.let { ctx.resources.getIdentifier(it, "drawable", ctx.packageName) }?.takeIf { it != 0 }
        if (res != null) Image(painterResource(res), contentDescription = null, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).testTag(ProjHomeTags.icon(leaf.id)))
        else androidx.compose.foundation.layout.Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)).testTag(ProjHomeTags.icon(leaf.id)), contentAlignment = Alignment.Center) {
            Text(ProjTileIcons.plainLabel(leaf.label).take(1), fontWeight = FontWeight.Bold)
        }
        Text(ProjTileIcons.plainLabel(leaf.label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** #2219 one service of a project as a small icon (the label's initial in a badge) with its label, opening the service's page. */
@Composable
private fun ProjServiceIcon(service: ProjHomeLeaf, onOpen: (String) -> Unit) {
    Column(Modifier.clickable { onOpen(service.id) }.padding(4.dp).testTag(ProjHomeTags.service(service.id)), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.layout.Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Text(ProjTileIcons.plainLabel(service.label).take(1), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
        }
        Text(ProjTileIcons.plainLabel(service.label), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/**
 * #1914 Projects > Home: every group as a header (and its Linktree banner) and one icon tile per leaf, read from the declared page tree [groups]
 * (already filtered by [ProjHome.visibleGroups]); [tileIcons] = page id -> declared drawable name ([ProjTileIcons.parse]). A tap hands the leaf's (or a
 * leaf-less group's) page id to [onOpen]. THE page both Cloud Me (Lnktree > Projects > Home) and Cloud C3 (Projects > Docs > Home) draw.
 */
@Composable
fun ProjHomeScreen(
    groups: List<ProjHomeGroup>,
    tileIcons: Map<String, String>,
    banners: Map<String, ProjBanners.Entry>,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp), modifier = modifier.fillMaxWidth().testTag(ProjHomeTags.GRID),
        contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (g in groups) {
            item(key = "h-${g.id}", span = { GridItemSpan(maxLineSpan) }) {
                Text(g.label, Modifier.padding(top = 8.dp).testTag(ProjHomeTags.header(g.id)), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            banners[g.bannerKey]?.let { entry -> item(key = "b-${g.id}", span = { GridItemSpan(maxLineSpan) }) { ProjBannerImage(entry, ProjTileIcons.plainLabel(g.label), ProjHomeTags.banner(g.id)) } }
            if (g.leaves.isEmpty()) item(key = "t-${g.id}") { Column(Modifier.clickable { onOpen(g.id) }.padding(8.dp).testTag(ProjHomeTags.tile(g.id)), horizontalAlignment = Alignment.CenterHorizontally) { Text(ProjTileIcons.plainLabel(g.label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2) } }
            // #2219 a project that lists its services (Cloud C3) is one full-width row: its own tile first, then its services as small icons (#2270); a project without (Cloud Me) is the cell it always was
            items(g.leaves, key = { it.id }, span = { leaf -> if (leaf.services.isEmpty()) GridItemSpan(1) else GridItemSpan(maxLineSpan) }) { leaf ->
                if (leaf.services.isEmpty()) ProjTile(leaf, tileIcons, onOpen)
                else androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().testTag(ProjHomeTags.row(leaf.id)), verticalAlignment = Alignment.CenterVertically) {
                    // #2270 start-aligned: the project's own tile first, then its services
                    ProjTile(leaf, tileIcons, onOpen)
                    androidx.compose.foundation.layout.Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.Start), verticalAlignment = Alignment.CenterVertically,
                    ) { leaf.services.forEach { ProjServiceIcon(it, onOpen) } }
                }
            }
        }
    }
}
