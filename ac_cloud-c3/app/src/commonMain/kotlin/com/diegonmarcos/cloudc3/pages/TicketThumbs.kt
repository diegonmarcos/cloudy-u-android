package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/** The assets of a row that get a thumbnail: its images and html mocks (the row carries them once its asset list is read). */
fun thumbPaths(meta: Map<String, String>): List<String> = meta["assets"].orEmpty().split('\n').filter { StoresTickets.isImage(it) || StoresTickets.isHtml(it) }

/** #2274 the thumbnails of a ticket's assets (images and html mocks), read through git-proxy like the rest; a tap shows one full screen. */
@Composable
fun TicketThumbs(paths: List<String>, reads: Map<String, StoresBoard.Read>, load: (List<String>) -> Unit) {
    LaunchedEffect(paths) { load(paths.map { StoresTickets.assetKey(it) }) }
    var full by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().testTag("stores_ticket_thumbs")) {
        paths.forEach { path ->
            val read = reads[StoresTickets.assetKey(path)]
            Text(path.substringAfterLast('/'), color = LocalKitPalette.current.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(top = KitStoreRow.tight))
            AssetView(path, read, Modifier.fillMaxWidth().height(180.dp).border(1.dp, LocalKitPalette.current.hairline)) { full = path }
        }
    }
    full?.let { path ->
        Dialog(onDismissRequest = { full = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            AssetView(path, reads[StoresTickets.assetKey(path)], Modifier.fillMaxSize(), tapsOnTop = false) { full = null }
        }
    }
}

@Composable
private fun AssetView(path: String, read: StoresBoard.Read?, modifier: Modifier, tapsOnTop: Boolean = true, onTap: () -> Unit) {
    val p = LocalKitPalette.current
    val bytes = remember(read?.body) { StoresTickets.decodeBytes(read?.body) }
    val bitmap = remember(bytes) { if (bytes == null || !StoresTickets.isImage(path)) null else platformAssetImage(bytes) }
    Box(modifier) {
        when {
            bitmap != null -> Image(bitmap, path, Modifier.fillMaxSize().clickable(onClick = onTap), contentScale = ContentScale.Fit)
            bytes != null && StoresTickets.isHtml(path) && platformDrawsHtml -> {
                platformHtmlMock(bytes.decodeToString(), Modifier.fillMaxSize())
                if (tapsOnTop) Box(Modifier.matchParentSize().clickable(onClick = onTap))
            }
            else -> Text(
                when {
                    read == null -> "reading..."
                    read.body == null -> "not read: ${read.error ?: "no answer"}"
                    bytes != null && StoresTickets.isHtml(path) -> "an HTML mock is not drawn in this browser: use its link above"
                    else -> "no preview (too large for inline content): use its link above"
                },
                color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.padding(KitStoreRow.gap),
            )
        }
    }
}
