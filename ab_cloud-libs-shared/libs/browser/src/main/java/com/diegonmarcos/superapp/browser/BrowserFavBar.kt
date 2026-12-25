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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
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

/** #2372 one favourite of the icon bar under the URL bar; [icon] = where its favicon is, blank = the site's own, [FavBarRules.ICON_FROM_PAGE] = never fetched. */
data class FavBarItem(val title: String, val url: String, val icon: String = "")

/** #2372 the bar's list: declared by the app (build.json::ui.browser.favourites_bar), then the user's own once edited. Pure. */
object FavBarRules {
    /** The declared `icon` of a favourite the app must not request by itself: its favicon is the one a visit to the page leaves in the cache. */
    const val ICON_FROM_PAGE = "page"

    private fun web(url: String) = url.startsWith("https://") || url.startsWith("http://")

    fun parse(a: JSONArray?): List<FavBarItem> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
        val o = a!!.optJSONObject(i) ?: return@mapNotNull null
        val url = o.optString("url").trim()
        if (!web(url)) null else FavBarItem(o.optString("title").trim().ifEmpty { url }, url, o.optString("icon").trim())
    }.distinctBy { it.url }

    fun toJson(items: List<FavBarItem>): JSONArray = JSONArray().also { a ->
        items.forEach { a.put(JSONObject().put("title", it.title).put("url", it.url).put("icon", it.icon)) }
    }

    fun add(items: List<FavBarItem>, title: String, url: String): List<FavBarItem> =
        if (!web(url) || items.any { it.url == url }) items else items + FavBarItem(title.trim().ifEmpty { url }, url)

    fun remove(items: List<FavBarItem>, url: String): List<FavBarItem> = items.filterNot { it.url == url }

    fun reorder(items: List<FavBarItem>, urls: List<String>): List<FavBarItem> {
        val by = items.associateBy { it.url }
        return urls.mapNotNull { by[it] } + items.filterNot { it.url in urls }
    }

    /** Where [item]'s real favicon can be: the declared address first, then the site's own. */
    fun iconCandidates(item: FavBarItem): List<String> {
        if (item.icon == ICON_FROM_PAGE) return emptyList()
        val origin = runCatching { URI(item.url).let { "${it.scheme}://${it.rawAuthority}" } }.getOrNull()
        return listOfNotNull(item.icon.ifEmpty { null }, origin?.let { "$it/apple-touch-icon.png" }, origin?.let { "$it/favicon.ico" })
            .filter { it.startsWith("https://") }.distinct()
    }
}

/** The user's edits, kept with the tabs; until the first edit the declaration is what shows. */
class FavBarStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("tabs", Context.MODE_PRIVATE)

    fun items(declared: List<FavBarItem>): List<FavBarItem> =
        sp.getString(KEY, null)?.let { raw -> runCatching { FavBarRules.parse(JSONArray(raw)) }.getOrNull() } ?: declared

    fun save(items: List<FavBarItem>) = sp.edit().putString(KEY, FavBarRules.toJson(items).toString()).apply()

    private companion object { const val KEY = "fav_bar" }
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

/** #2372 the favourites icon bar: round chips, favicon only, no close; tap opens, long-press offers the chip's menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserFavBar(
    items: List<FavBarItem>,
    /** The cached favicon's path, null = not cached (the chip shows the title's letter). */
    iconPath: (FavBarItem) -> String?,
    onOpen: (FavBarItem) -> Unit,
    onLongPress: (FavBarItem) -> Unit,
    movingUrl: String? = null,
    onMoved: (List<String>) -> Unit = {},
) {
    val p = LocalKitPalette.current
    val move = rememberRowMove(items.map { it.url }, movingUrl, onMoved) { _, _ -> true }
    Row(
        Modifier.fillMaxWidth().height(StripStyle.BAR_DP.dp).background(StripStyle.favBar(p)).then(move.row)
            .horizontalScroll(rememberScrollState(), enabled = movingUrl == null).padding(horizontal = 8.dp).testTag("browser:favbar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { i, item ->
            key(item.url) {
                val path = iconPath(item)
                val bmp = remember(path) { path?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() } }
                Box(
                    move.item(i).padding(end = 10.dp).size(StripStyle.CHIP_DP.dp).clip(StripStyle.chipShape)
                        .border(1.dp, p.hairline, StripStyle.chipShape)
                        .combinedClickable(
                            onClick = { if (movingUrl == null) onOpen(item) else onMoved(items.map { it.url }) },
                            onLongClick = if (movingUrl == null) ({ onLongPress(item) }) else null,
                        )
                        .semantics { contentDescription = item.title }
                        .testTag("browser:favbar:chip"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(18.dp), contentScale = ContentScale.Fit)
                    else Text(BrowserFavourites.letter(item.title, item.url), color = p.textPrimary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
