package com.diegonmarcos.cloudme

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val FILE = "heritage.data.json"
private const val PUBLISHED = "published"

/**
 * #2467 the phone side of [HeritageScreen]. [url] (data/ui/pers/heritage.json) is the folder of the private repo holding
 * heritage.data.json, read at start the way the repo viewers read a private file ([RepoFetch]). The last copy read, the
 * phone's edits and an imported file are kept in this app's own store and nowhere else.
 */
@Composable
fun HeritagePage(url: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val source = remember(url) {
        RepoViews.parse(url)?.let { ref ->
            HeritageSource(
                cached = { ProfileStore.load(ctx, ProfileStore.HERITAGE, PUBLISHED)?.toString() },
                fetch = {
                    withContext(Dispatchers.IO) {
                        when (val r = RepoFetch.fetch(ctx, ref, FILE)) {
                            is RepoFetch.Result.Ok -> r.text
                            is RepoFetch.Result.Fail -> error("${RepoViews.kind(r.failure)} ${r.failure.status ?: r.failure.error.orEmpty()}")
                        }
                    }
                },
                keep = { ProfileStore.save(ctx, ProfileStore.HERITAGE, org.json.JSONObject(it), PUBLISHED) },
            )
        }
    }
    var incoming by remember { mutableStateOf<HeritageIncoming?>(null) }
    var toEditor by rememberSaveable { mutableStateOf(false) }
    var outgoing by rememberSaveable { mutableStateOf("") }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) incoming = HeritageIncoming(runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull(), toEditor)
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(outgoing) } }
    }
    HeritageScreen(
        stored = { ProfileStore.load(ctx, ProfileStore.HERITAGE)?.toString() },
        save = { ProfileStore.save(ctx, ProfileStore.HERITAGE, org.json.JSONObject(it)) },
        pick = { toEditor = it; open.launch(arrayOf("application/json", "text/plain", "*/*")) },
        export = { outgoing = it; create.launch("family-tree.json") },
        incoming = incoming,
        modifier = modifier,
        source = source,
    )
}
