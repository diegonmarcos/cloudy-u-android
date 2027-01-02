package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.vcard.VCardView
import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.vcard.ids
import com.diegonmarcos.superapp.vcard.vcardDeclaration
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import com.diegonmarcos.superapp.updater.Updater
import org.json.JSONArray
import org.json.JSONObject

/**
 * Renders one page's list of blocks. Thirteen block kinds cover every page in
 * the app that is not a library surface:
 *
 *   section_title  a heading between blocks
 *   note           a paragraph — used for honest empty states
 *   stats          label/value rows in a card
 *   cards          a card per item, with optional icon, body, meta rows,
 *                  progress — the shape Projects > Health > Gym renders a
 *                  whole training programme with, one item per movement
 *   link_grid      a four-column icon grid of navigation targets
 *   image_grid     a three-column photo grid, loaded from URLs
 *   bullets        a card of rows, each an optional bold `label` and its `text` (Achieves)
 *   quote          a quotation with its `by` line
 *   table          `columns` and `rows` ({cells, group?}) with an optional `link` row (the NomadMania table)
 *   link           one tappable row: `label` and `url`
 *   qr_links       a QR card per `items[].link` (a me-links.json entry id): the code, the address, Open, Copy, Download
 *   about          version, commit, build time and the update control
 *   permissions    the runtime permissions from build.json, requestable inline
 *   ledger         the owner's typed records and derived reports (Buro, LLC): see [LedgerBlock]
 *   profile_record a schema-driven record with status chips and PDF export (Profile > Health, DD): see [ProfileRecordBlock]
 *
 * Adding a page means adding JSON, not Kotlin. An unrecognised kind renders
 * its `title` and nothing else, so a typo shows up as a stub on the phone
 * rather than as a missing block nobody notices.
 *
 * 2026-10-16 owner decision: all apps must be Compose. Every block is a composable over the
 * me_* palette; a card or tile that declares a `target` goes through [LocalMeTarget].
 */
@Composable
fun StackScreen(stack: JSONArray, modifier: Modifier = Modifier) {
    // #1367 keyed to the page's stack: a page switch opens the new page at its top, not at the old page's offset.
    val scroll = remember(stack) { ScrollState(0) }
    StackColumn(modifier.fillMaxSize().verticalScroll(scroll)) {
        var any = false
        for (i in 0 until stack.length()) {
            val block = stack.optJSONObject(i) ?: continue
            any = true
            Block(block)
        }
        if (!any) NoteCard("Nothing here yet", "")
    }
}

/** The blocks above a page's fragment, at their own height. */
@Composable
internal fun StackHead(blocks: List<JSONObject>) {
    StackColumn(Modifier.fillMaxWidth()) { blocks.forEach { Block(it) } }
}

@Composable
private fun Block(o: JSONObject) {
    // The blocks the web page draws too are commonMain (StackBlocks.kt); the drawables of their icons come from this app's resources.
    val ctx = LocalContext.current
    val shared = remember(o) { parseJson(o.toString()) as kotlinx.serialization.json.JsonObject }
    val icons: @Composable (String) -> androidx.compose.ui.graphics.painter.Painter? = { name -> iconRes(ctx, name)?.let { painterResource(it) } }
    if (o.optString("kind") in SHARED_BLOCK_KINDS) {
        androidx.compose.runtime.CompositionLocalProvider(LocalBlockIcons provides icons) { SharedBlock(shared) }
        return
    }
    when (o.optString("kind")) {
        "image_grid" -> {
            Titles(shared)
            ImageGrid(o.optJSONArray("images") ?: JSONArray())
        }
        // #2035 Websites: a QR card per declared me-links entry (code, address, Open, Copy, Download): see [QrLinksBlock]
        "qr_links" -> {
            Titles(shared)
            QrLinksBlock(o)
        }
        "vcard" -> VCardBlock(o.optString("id"))
        "about" -> AboutCard(o)
        "permissions" -> PermissionsCard(shared)
        // Per section: one row, two rows or the side menu (persisted in nav_modes, part of the backup).
        "nav_modes" -> {
            Titles(shared)
            com.diegonmarcos.superapp.navbartop2.NavModeConfigCard(Sections.all().map { it.nav })
        }
        "ledger" -> LedgerBlock(o)
        "profile_record" -> ProfileRecordBlock(o)
        // `fragment` is consumed by SectionScreen when it is a page's
        // only block; reaching here means it was mixed into a longer
        // stack, which this renderer has no container for.
        "fragment" -> Unit
        else -> o.optString("title").takeIf { it.isNotBlank() }?.let { Heading(it) }
    }
}

/** #2514 the two-sided VCard [id]: public values from libs:vcard's declaration, private ones from the served dataset (read again when a sync ends). */
@Composable
private fun VCardBlock(id: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val synced = CloudMeApiData.version
    androidx.compose.runtime.LaunchedEffect(Unit) { CloudMeApiData.sync(ctx) }
    val data = remember(synced) { CloudMeApiData.text(ctx, CloudMeApiData.PERSONAL_VCARD).ifBlank { null } }
    val card = remember(data) { vcardDeclaration(ctx).let { VCards.parse(it, data) + VCards.ids(it, data) }.firstOrNull { it.id == id } } ?: return
    val missing = if (card.identity == null) "Phone, address and birthday are" else "The phone is"
    VCardView(card, notice = if (data == null) "$missing not synced yet: from your account." else null)
}

/** A square photo grid, three across — the shape a picture feed has. Coil
 *  loads and caches each cell; the app already declares INTERNET and the
 *  URLs are the public CDN the web profile uses, so nothing new is
 *  exposed. A cell that fails to load stays the placeholder colour rather
 *  than collapsing the grid. */
@Composable
private fun ImageGrid(images: JSONArray) {
    val urls = (0 until images.length()).map { images.optString(it) }.filter { it.isNotBlank() }
    Column(Modifier.fillMaxWidth()) {
        urls.chunked(PHOTO_COLUMNS).forEach { rowUrls ->
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                rowUrls.forEach { RemoteImage(it, Modifier.weight(1f)) }
                repeat(PHOTO_COLUMNS - rowUrls.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun RemoteImage(url: String, modifier: Modifier) {
    val ctx = LocalContext.current
    val bitmap: ImageBitmap? by produceState<ImageBitmap?>(null, url) {
        value = runCatching {
            val result = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).allowHardware(false).build())
            (result.drawable as? BitmapDrawable)?.bitmap?.asImageBitmap()
        }.getOrNull()
    }
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(colorResource(R.color.me_surface))
            .border(1.dp, colorResource(R.color.me_outline), RoundedCornerShape(14.dp)),
    ) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun AboutCard(o: JSONObject) {
    val ctx = LocalContext.current
    MeCard {
        CardTitle(o.optString("title").ifBlank { ctx.getString(R.string.app_name) })
        // one line per fact, divided; long values ellipsize instead of pushing the label off the card
        listOf("Version" to versionName(ctx), "Commit" to BuildConfig.GIT_SHORT_SHA, "Built" to BuildConfig.BUILD_TIMESTAMP, "Package" to ctx.packageName)
            .forEachIndexed { i, (k, v) ->
                if (i > 0) androidx.compose.material3.HorizontalDivider(color = colorResource(R.color.me_outline), thickness = 1.dp)
                KeyValueRow(k, v, Modifier.padding(bottom = 8.dp))
            }
        com.diegonmarcos.superapp.uikit.KitTonalButton(onClick = { Updater.checkNow(ctx) },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("me:about:check-updates")) { Text("Check for updates") }
    }
}

@Composable
private fun PermissionsCard(o: kotlinx.serialization.json.JsonObject) {
    // The page's own heading, then PermissionsList's summary and group cards; the one launcher lives in MainActivity.
    Titles(o)
    PermissionsList()
}

// ── small helpers ────────────────────────────────────────────────
// MeCard, Heading, CardTitle, Dim, NoteCard and unmark are commonMain (MeCards.kt); KeyValueRow and the block renderers are StackBlocks.kt.

private fun versionName(ctx: Context): String = runCatching {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "—"
}.getOrDefault("—")

private fun iconRes(ctx: Context, name: String): Int? {
    if (name.isBlank()) return null
    @Suppress("DiscouragedApi")
    val id = ctx.resources.getIdentifier(name, "drawable", ctx.packageName)
    return if (id == 0) null else id
}

private const val PHOTO_COLUMNS = 3
