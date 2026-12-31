package com.diegonmarcos.cgomniverse.ui

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cgomniverse.GalaxyList
import com.diegonmarcos.cgomniverse.GalaxyWorld
import com.diegonmarcos.cgomniverse.R
import com.diegonmarcos.cgomniverse.World
import com.diegonmarcos.cgomniverse.WorldBundles
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.PinnedSites
import com.diegonmarcos.cloudlib.web.SiteMirrorRunner
import com.diegonmarcos.superapp.uikit.KitButton
import com.diegonmarcos.superapp.uikit.KitOutlinedButton
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The reserved asset host: a held bundle is answered inside the WebView from the app's storage, a secure context, no server, no port. */
private val LOCAL_HOST: String by lazy { Uri.parse(CloudWeb.assetUrl("")).host.orEmpty() }

private fun bundles(ctx: Context) = WorldBundles(Pinned.root(ctx))

/** A held bundle as [WorldView] loads it. */
internal class LocalWorld(private val id: String, private val store: WorldBundles) {
    val url: String = Uri.parse(CloudWeb.assetUrl("")).buildUpon().path("/$id/").build().toString()

    fun intercept(req: WebResourceRequest): WebResourceResponse? {
        if (req.url.host != LOCAL_HOST) return null
        val f = store.file(Uri.decode(req.url.encodedPath.orEmpty()))
            ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        return WebResourceResponse(WorldBundles.mime(f.name), "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), f.inputStream())
    }

    /** The other world a link of this bundle points at, else null. */
    fun siblingOf(host: String?, path: String?): String? =
        if (host != LOCAL_HOST) null else path.orEmpty().trim('/').substringBefore('/').takeIf { it.isNotEmpty() && it != id }
}

/** #2501 a galaxy tab: our bundle from the device, a site's offline copy, or (a Store world the list does not name) the web view as before. */
@Composable
internal fun GalaxyWorldView(w: World, host: GalaxyHost, modifier: Modifier) {
    val g = host.world
    when {
        g == null -> WorldView(w, modifier)
        g.isBundle -> BundleWorld(w, g, host, modifier)
        g.source == GalaxyList.ORIGIN -> OriginWorld(w, g, modifier)
        else -> WorldView(w, modifier)
    }
}

@Composable
private fun BundleWorld(w: World, g: GalaxyWorld, host: GalaxyHost, modifier: Modifier) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val store = remember { bundles(ctx) }
    var sha by remember(w.id) { mutableStateOf(store.held(w.id)) }
    var failed by remember(w.id) { mutableStateOf<String?>(null) }
    var attempt by remember(w.id) { mutableIntStateOf(0) }
    // the held copy renders at once; the published sha256 is compared behind it and a newer bundle replaces it
    LaunchedEffect(w.id, attempt) {
        failed = null
        val r = withContext(Dispatchers.IO) { store.update(g.id, g.bundle, g.sha256) }
        if (r is WorldBundles.Update.Failed) failed = r.why
        sha = store.held(w.id)
    }
    val held = sha
    if (held != null) key(w.id, held) { WorldView(w, modifier, local = LocalWorld(w.id, store), openWorld = host.openWorld) }
    else Box(modifier.testTag(Tags.galaxyOffline(w.id)), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(w.name, style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            val why = failed
            if (why == null) {
                LinearProgressIndicator(color = p.accent)
                Text(stringResource(R.string.galaxy_working), color = p.textSecondary)
            } else {
                Text(stringResource(R.string.galaxy_bundle_failed, why), color = p.textSecondary)
                KitButton(onClick = { attempt++ }) { Text(stringResource(R.string.galaxy_retry)) }
            }
        }
    }
}

/** The offline copies of sites: downloaded from their own origin into the app's private storage (web-core SiteCache), never republished. */
internal object OfflineCopy {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("worlds", Context.MODE_PRIVATE)
    fun complete(ctx: Context, id: String): Boolean = prefs(ctx).getBoolean("offline.$id", false)

    /** Downloads (or, once held, refreshes) the whole site; false when another download is running. */
    fun download(ctx: Context, g: GalaxyWorld): Boolean {
        val app = ctx.applicationContext
        val runner = SiteMirrorRunner.of(app)
        if (runner.state.running) return false
        // #2510 the download pre-fills the world's own record: the one store
        val cache = Pinned.store(app).cache(g.id)
        val done = {
            val s = runner.state
            if (s.host == PinnedSites.keyOf(g.url) && s.files > 0 && s.message != "stopped" && !s.message.startsWith("failed"))
                prefs(app).edit().putBoolean("offline.${g.id}", true).apply()
        }
        if (complete(app, g.id)) runner.refresh(PinnedSites.keyOf(g.url), cache = cache, onFinished = done)
        else runner.download(g.url, userTap = true, cache = cache, intercept = { Pinned.intercept(app, g.id, it, false) }, onFinished = done)
        return true
    }
}

/** A copy an earlier build downloaded is moved into the one store. */
private fun adopt(ctx: Context, g: GalaxyWorld) = Pinned.store(ctx).adopt(g.id, File(ctx.applicationContext.filesDir, "site-cache-v2"), g.url)

@Composable
private fun OriginWorld(w: World, g: GalaxyWorld, modifier: Modifier) {
    val ctx = LocalContext.current
    // first open: what the world loads is recorded, and on unmetered Wi-Fi the whole site is downloaded once
    val copy = remember(w.id) { adopt(ctx, g); OfflineCopy.complete(ctx, g.id) }
    LaunchedEffect(w.id) { if (!copy && SiteMirrorRunner.of(ctx).env().wifi) OfflineCopy.download(ctx, g) }
    WorldView(w, modifier)
}

/** The list row's line about the copy on this device, with the download / refresh action. */
@Composable
internal fun WorldOfflineRow(g: GalaxyWorld) {
    val ctx = LocalContext.current
    val p = LocalKitPalette.current
    val scope = rememberCoroutineScope()
    var line by remember(g.id) { mutableStateOf("") }
    var action by remember(g.id) { mutableIntStateOf(R.string.galaxy_download) }
    var failed by remember(g.id) { mutableStateOf<String?>(null) }
    var working by remember(g.id) { mutableStateOf(false) }
    var tick by remember(g.id) { mutableIntStateOf(0) }
    val store = remember { bundles(ctx) }
    LaunchedEffect(g.id, tick) {
        while (true) {
            val running = SiteMirrorRunner.of(ctx).state.let { it.running && it.host == PinnedSites.keyOf(g.url) }
            val (text, label) = withContext(Dispatchers.IO) {
                if (g.isBundle) {
                    val sha = store.held(g.id)
                    if (sha == null) ctx.getString(R.string.galaxy_bundle_none) to R.string.galaxy_download
                    else ctx.getString(R.string.galaxy_bundle_held, (store.bytes(g.id) shr 20).toInt(), sha.take(8)) to R.string.galaxy_update_check
                } else {
                    adopt(ctx, g)
                    val files = Pinned.store(ctx)
                    val st = files.cache(g.id).stats(PinnedSites.keyOf(g.url))
                    val mb = (files.bytes(g.id) shr 20).toInt()
                    when {
                        running -> ctx.getString(R.string.galaxy_copy_running, st.files, mb) to R.string.galaxy_download
                        OfflineCopy.complete(ctx, g.id) -> ctx.getString(R.string.galaxy_copy_held, st.files, mb) to R.string.galaxy_refresh_copy
                        st.files > 0 -> ctx.getString(R.string.galaxy_copy_partial, st.files, mb) to R.string.galaxy_download
                        else -> ctx.getString(R.string.galaxy_copy_none) to R.string.galaxy_download
                    }
                }
            }
            line = text; action = label
            if (!running) break
            delay(1_000)
        }
    }
    Column(Modifier.testTag(Tags.galaxyOffline(g.id))) {
        Text(failed?.let { stringResource(R.string.galaxy_bundle_failed, it) } ?: line, style = MaterialTheme.typography.labelSmall, color = p.textSecondary)
        KitOutlinedButton(onClick = {
            if (working) return@KitOutlinedButton
            failed = null
            if (g.isBundle) {
                working = true
                line = ctx.getString(R.string.galaxy_working)
                scope.launch {
                    val r = withContext(Dispatchers.IO) { store.update(g.id, g.bundle, g.sha256) }
                    if (r is WorldBundles.Update.Failed) failed = r.why
                    working = false; tick++
                }
            } else {
                if (!OfflineCopy.download(ctx, g)) failed = ctx.getString(R.string.galaxy_copy_busy)
                tick++
            }
        }) { Text(stringResource(action)) }
    }
}
