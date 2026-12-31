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
private const val PAGE = "heritage"

/** The published tree through the page cache of the sibling sites ([LnktreeResolver.serve]): the stored copy at once, [stale] refetches an old one; no copy = one [get], stored. */
internal fun heritageRead(url: String, cfg: LnktreeCacheConfig, store: LnktreeCacheStore, get: (String) -> Fetched?, stale: (String) -> Unit): String {
    LnktreeResolver.serve(PAGE, url, cfg, store, get, { if (store.get(PAGE, url) != null) stale(it) }, url)?.let { return it.body.readText() }
    val r = get(url) ?: error("unreachable")
    check(r.status == 200) { "HTTP ${r.status}" }
    val text = r.bytes().decodeToString()
    store.put(PAGE, url, r)
    return text
}

/**
 * #2467 the phone side of [HeritageScreen]. [url] (data/ui/pers/heritage.json) is the published heritage.data.json, on the same site and
 * in the same page cache and prefetch as the sibling Profiles pages. The last copy read, the phone's edits and an imported file are kept in this app's own store and nowhere else.
 */
@Composable
fun HeritagePage(url: String, modifier: Modifier = Modifier, get: (String) -> Fetched? = LnktreeCache::fetch) {
    val ctx = LocalContext.current
    val source = remember(url) {
        HeritageSource(
            cached = { ProfileStore.load(ctx, ProfileStore.HERITAGE, PUBLISHED)?.toString() },
            fetch = {
                withContext(Dispatchers.IO) {
                    heritageRead(url, LnktreeCache.config, LnktreeCache.store(ctx), get) { LnktreeCache.ttlBackground(ctx, LnktreeCache.store(ctx), PAGE, it, url) }
                }
            },
            keep = { ProfileStore.save(ctx, ProfileStore.HERITAGE, org.json.JSONObject(it), PUBLISHED) },
        )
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
