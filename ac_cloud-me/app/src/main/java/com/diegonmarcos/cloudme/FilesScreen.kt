package com.diegonmarcos.cloudme

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

/**
 * Buro > Wallet: the wallet records as what they actually are — folders and
 * files, browsed in place.
 *
 * The tree under data/files/ ships verbatim as assets, so this needs no
 * manifest: AssetManager.list() enumerates a directory, and a path it returns
 * nothing for is a file. That is the whole reason the source of truth is a
 * directory rather than one blob — Cloud Wallet flattens it into wallet.json
 * to draw its 3D cards, and this shows the same records unflattened.
 *
 * Ordering is alphabetical, which is the only order a directory can promise;
 * the block's optional `order` puts the folders a human names first (Pay, IDs,
 * Vcards, Events) ahead of it, and `labels` gives them their capitalisation.
 *
 * 2026-10-16 owner decision: all apps must be Compose. The browsed path is saved state and Back
 * climbs the tree before it leaves the section.
 *
 * #2490 the tree itself is shared code (FilesView); this gives it the assets and the system's Back.
 */
@Composable
fun FilesScreen(block: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val decl = remember(block) { FilesDecl.of(parseJson(block.toString()) as JsonObject) }
    val source = remember { AssetFiles(ctx.applicationContext) }
    /** Path below the declared root; "" is the root itself. */
    var path by rememberSaveable { mutableStateOf("") }

    // Registered after the shell's own handler, so it wins while there is somewhere to go up to —
    // Back inside a tree should climb it, not leave the section.
    BackHandler(enabled = path.isNotEmpty()) { path = FilesDecl.parent(path) }

    FilesView(decl, source, path, { path = it }, modifier)
}

private class AssetFiles(private val ctx: Context) : FileSource {
    // #2529 libs:wallet's sample images merge into the same asset folder `wallet/`: they are not records
    override fun list(path: String): List<String> = runCatching { ctx.assets.list(path) }.getOrNull()?.filterNot { it.endsWith(".webp") || it == "NOTICE.md" }.orEmpty()
    override fun text(path: String): String = CloudMeApiData.text(ctx, path)
}
