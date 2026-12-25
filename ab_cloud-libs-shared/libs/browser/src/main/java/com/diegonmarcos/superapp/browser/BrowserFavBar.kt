package com.diegonmarcos.superapp.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * #2372 one entry of the icon bar under the URL bar; [icon] = where its favicon is, blank = the site's own. #2402 a DROPDOWN entry
 * has no [url]: it lists its declared [items], or the entries the app supplies for [menu] ("weby", "cloudy"), and its chip wears
 * the glyph [glyph] names.
 */
data class FavBarItem(val title: String, val url: String, val icon: String = "", val glyph: String = "", val items: List<FavBarItem> = emptyList(), val menu: String = "") {
    val isDropdown: Boolean get() = items.isNotEmpty() || menu.isNotEmpty()
    /** What Remove and Move know an entry by. */
    val key: String get() = url.ifEmpty { "menu:$title" }
}

/** #2402 one row of a dropdown: a header, a page to open ([url]) or something the app does ([run]). */
class FavMenuEntry(val title: String, val url: String? = null, val header: Boolean = false, val run: (() -> Unit)? = null)

/** #2372 the bar's list: declared by the app (build.json::ui.browser.favourites_bar), then the user's own once edited. Pure. */
object FavBarRules {
    private fun web(url: String) = url.startsWith("https://") || url.startsWith("http://")

    fun parse(a: JSONArray?): List<FavBarItem> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
        val o = a!!.optJSONObject(i) ?: return@mapNotNull null
        val url = o.optString("url").trim()
        val title = o.optString("title").trim()
        val item = FavBarItem(title.ifEmpty { url }, if (web(url)) url else "", o.optString("icon").trim(), o.optString("glyph").trim(),
            parse(o.optJSONArray("items")), o.optString("menu").trim())
        item.takeIf { web(url) || (title.isNotEmpty() && it.isDropdown) }
    }.distinctBy { it.key }

    fun toJson(items: List<FavBarItem>): JSONArray = JSONArray().also { a ->
        items.forEach {
            a.put(JSONObject().put("title", it.title).put("url", it.url).put("icon", it.icon).put("glyph", it.glyph).put("menu", it.menu)
                .put("items", toJson(it.items)))
        }
    }

    fun add(items: List<FavBarItem>, title: String, url: String): List<FavBarItem> =
        if (!web(url) || items.any { it.url == url }) items else items + FavBarItem(title.trim().ifEmpty { url }, url)

    fun remove(items: List<FavBarItem>, key: String): List<FavBarItem> = items.filterNot { it.key == key }

    fun reorder(items: List<FavBarItem>, keys: List<String>): List<FavBarItem> {
        val by = items.associateBy { it.key }
        return keys.mapNotNull { by[it] } + items.filterNot { it.key in keys }
    }

    /**
     * The bar to show: the declaration until the user edits; then their list, plus every declared entry they have never been
     * offered ([seen]), so a newly declared one arrives and a removed one stays removed.
     */
    fun merge(stored: List<FavBarItem>?, seen: Set<String>, declared: List<FavBarItem>): List<FavBarItem> {
        if (stored == null) return declared
        val byKey = declared.associateBy { it.key }
        // a kept declared entry takes today's declaration (its dropdown contents, its glyph)
        val kept = stored.map { byKey[it.key] ?: it }
        return kept + declared.filter { d -> d.key !in seen && kept.none { it.key == d.key } }
    }

    /** Where [item]'s real favicon can be: the declared address first, then the site's own. */
    fun iconCandidates(item: FavBarItem): List<String> {
        val origin = runCatching { URI(item.url).let { "${it.scheme}://${it.rawAuthority}" } }.getOrNull()
        return listOfNotNull(item.icon.ifEmpty { null }, origin?.let { "$it/apple-touch-icon.png" }, origin?.let { "$it/favicon.ico" })
            .filter { it.startsWith("https://") }.distinct()
    }
}

/** The user's edits, kept with the tabs; until the first edit the declaration is what shows. */
class FavBarStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("tabs", Context.MODE_PRIVATE)

    fun items(declared: List<FavBarItem>): List<FavBarItem> {
        val stored = sp.getString(KEY, null)?.let { raw -> runCatching { FavBarRules.parse(JSONArray(raw)) }.getOrNull() }
        return FavBarRules.merge(stored, sp.getStringSet(SEEN, emptySet()).orEmpty(), declared)
    }

    /** [declared] = what was on offer when the user edited: only later additions are appended. */
    fun save(items: List<FavBarItem>, declared: List<FavBarItem>) = sp.edit().putString(KEY, FavBarRules.toJson(items).toString())
        .putStringSet(SEEN, declared.map { it.key }.toSet()).apply()

    private companion object { const val KEY = "fav_bar_v2"; const val SEEN = "fav_bar_seen" }
}

/** Fetch [item]'s favicon into [file] (the favicon cache the tab strip reads). Blocking; false = none of the candidates decoded. */
fun fetchFavicon(item: FavBarItem, file: File): Boolean = FavBarRules.iconCandidates(item).any { url ->
    runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000; c.readTimeout = 8000
            if (c.responseCode != 200) return@runCatching false
            val bytes = c.inputStream.use { it.readBytes() }
            val icon = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching false
            file.parentFile?.mkdirs()
            file.outputStream().use { Bitmap.createScaledBitmap(icon, 48, 48, true).compress(Bitmap.CompressFormat.PNG, 90, it) }
        } finally { c.disconnect() }
    }.getOrDefault(false)
}

/** The dropdown chips' glyphs, by the declared name (24 x 24 Material paths): what is inside, not "a folder". */
object FavGlyphs {
    private val paths = mapOf(
        "search" to "M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z",
        "grid" to "M4 8h4V4H4v4zm6 12h4v-4h-4v4zm-6 0h4v-4H4v4zm0-6h4v-4H4v4zm6 0h4v-4h-4v4zm6-10v4h4V4h-4zm-6 4h4V4h-4v4zm6 6h4v-4h-4v4zm0 6h4v-4h-4v4z",
        "cloud" to "M19.35 10.04C18.67 6.59 15.64 4 12 4 9.11 4 6.6 5.64 5.35 8.04 2.34 8.36 0 10.91 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96z",
    )

    fun has(name: String): Boolean = name in paths

    fun vector(name: String): ImageVector = ImageVector.Builder("fav:$name", 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(paths.getValue(name)).toNodes(), fill = SolidColor(Color.Black)).build()
}

/** #2372 the favourites icon bar: round chips, favicon only, no close; tap opens, long-press offers the chip's menu. #2402 a dropdown chip lists its pages. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserFavBar(
    items: List<FavBarItem>,
    /** The cached favicon's path, null = not cached (the chip shows the title's letter). */
    iconPath: (FavBarItem) -> String?,
    onOpen: (FavBarItem) -> Unit,
    onLongPress: (FavBarItem) -> Unit,
    movingKey: String? = null,
    onMoved: (List<String>) -> Unit = {},
    /** The entries the app supplies for a dropdown's `menu` name. */
    menuOf: (String) -> List<FavMenuEntry> = { emptyList() },
) {
    val p = LocalKitPalette.current
    val move = rememberRowMove(items.map { it.key }, movingKey, onMoved) { _, _ -> true }
    var open by remember { mutableStateOf<String?>(null) }
    Row(
        Modifier.fillMaxWidth().height(StripStyle.BAR_DP.dp).background(StripStyle.favBar(p)).then(move.row)
            .horizontalScroll(rememberScrollState(), enabled = movingKey == null).padding(horizontal = 8.dp).testTag("browser:favbar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { i, item ->
            key(item.key) {
                Box {
                    Box(
                        move.item(i).padding(end = 10.dp).size(StripStyle.CHIP_DP.dp).clip(StripStyle.chipShape)
                            .border(1.dp, p.hairline, StripStyle.chipShape)
                            .combinedClickable(
                                onClick = {
                                    if (movingKey != null) onMoved(items.map { it.key })
                                    else if (item.isDropdown) open = item.key else onOpen(item)
                                },
                                onLongClick = if (movingKey == null) ({ onLongPress(item) }) else null,
                            )
                            .semantics { contentDescription = item.title }
                            .testTag("browser:favbar:chip"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (item.isDropdown && FavGlyphs.has(item.glyph)) Icon(remember(item.glyph) { FavGlyphs.vector(item.glyph) }, null, Modifier.size(18.dp), tint = p.textPrimary)
                        else FavIcon(item, iconPath)
                    }
                    if (open == item.key) DropdownMenu(expanded = true, onDismissRequest = { open = null }, modifier = Modifier.testTag("browser:favbar:menu")) {
                        val entries = remember(item) { item.items.map { FavMenuEntry(it.title, it.url) } + (if (item.menu.isEmpty()) emptyList<FavMenuEntry>() else menuOf(item.menu)) }
                        entries.forEach { e ->
                            if (e.header) Text(e.title, color = p.textSecondary, style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                            else {
                                val url = e.url
                                val lead: (@Composable () -> Unit)? = if (url == null) null else {
                                    { Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { FavIcon(FavBarItem(e.title, url), iconPath) } }
                                }
                                DropdownMenuItem(
                                    text = { Text(e.title, maxLines = 1) },
                                    leadingIcon = lead,
                                    onClick = {
                                        open = null
                                        val run = e.run
                                        if (run != null) run() else if (url != null) onOpen(FavBarItem(e.title, url))
                                    },
                                    modifier = Modifier.testTag("browser:favbar:entry"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A page's favicon, else the title's letter. */
@Composable
private fun FavIcon(item: FavBarItem, iconPath: (FavBarItem) -> String?) {
    val path = iconPath(item)
    val bmp = remember(path) { path?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() } }
    if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(18.dp), contentScale = ContentScale.Fit)
    else Text(BrowserFavourites.letter(item.title, item.url), color = LocalKitPalette.current.textPrimary, style = MaterialTheme.typography.labelLarge)
}
