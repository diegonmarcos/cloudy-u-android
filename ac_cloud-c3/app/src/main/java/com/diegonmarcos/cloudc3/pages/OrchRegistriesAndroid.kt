package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.GitHubFeedLoad
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/* #2207 stage B: the Android half of OrchRegistries.kt (the model and the two screens, shared with the wasm page): the live source over GitHubFeedLoad, the anonymous GHCR client, and the fragment. Moved unchanged. */

/** The live source: GitHubFeed for releases, an anonymous GHCR client for packages. */
class OrchRegistriesLive(private val ctx: android.content.Context, private val owner: String = "diegonmarcos") : OrchRegistries.Source {
    override suspend fun releases(repo: String) = GitHubFeedLoad.releases(ctx, owner, repo)
    override suspend fun ghcr(pkg: OrchRegistries.Pkg) = GhcrClient.row(pkg)
}

/** Anonymous GHCR reads. No credential of any kind: the token endpoint hands a pull token for a public package and nothing usable for a private one. */
object GhcrClient {
    private const val HOST = "https://ghcr.io"
    private val cache = HashMap<String, Pair<Long, OrchRegistries.GhcrRow>>()
    private const val TTL = 900_000L

    suspend fun row(p: OrchRegistries.Pkg): OrchRegistries.GhcrRow {
        val key = "${p.owner}/${p.name}"
        cache[key]?.let { if (com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() - it.first < TTL) return it.second }
        val r = withContext(Dispatchers.IO) { runCatching { read(p) }.getOrElse { OrchRegistries.GhcrRow(p.name, emptyList(), "private", "-") } }
        cache[key] = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() to r
        return r
    }

    private fun get(url: String, bearer: String? = null, accept: String? = null): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 5_000; c.readTimeout = 5_000
            c.setRequestProperty("User-Agent", "Cloud-C3")
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
            if (accept != null) c.setRequestProperty("Accept", accept)
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally { c.disconnect() }
    }

    private fun read(p: OrchRegistries.Pkg): OrchRegistries.GhcrRow {
        val priv = OrchRegistries.GhcrRow(p.name, emptyList(), "private", "-")
        val scope = "repository:${p.owner}/${p.name}:pull"
        val token = get("$HOST/token?service=ghcr.io&scope=$scope")?.let { JSONObject(it).optString("token") }.orEmpty()
        if (token.isBlank()) return priv
        val list = get("$HOST/v2/${p.owner}/${p.name}/tags/list?n=100", token) ?: return priv
        val arr = JSONObject(list).optJSONArray("tags") ?: return priv
        val tags = (0 until arr.length()).map { arr.getString(it) }
        val newest = if ("latest" in tags) "latest" else tags.lastOrNull()
        return OrchRegistries.GhcrRow(p.name, tags, "public", newest?.let { created(p, it, token) } ?: "-")
    }

    /** The image config's `created` of [tag]: manifest (first platform of an index), then its config blob. Best effort; "-" when any step is refused. */
    private fun created(p: OrchRegistries.Pkg, tag: String, token: String): String = runCatching {
        val accept = "application/vnd.oci.image.index.v1+json,application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json,application/vnd.docker.distribution.manifest.list.v2+json"
        val base = "$HOST/v2/${p.owner}/${p.name}"
        var m = JSONObject(get("$base/manifests/$tag", token, accept) ?: return "-")
        m.optJSONArray("manifests")?.let { m = JSONObject(get("$base/manifests/${it.getJSONObject(0).getString("digest")}", token, accept) ?: return "-") }
        val cfg = m.getJSONObject("config").getString("digest")
        val c = JSONObject(get("$base/blobs/$cfg", token) ?: return "-")
        c.optString("created").take(10).ifBlank { "-" }
    }.getOrDefault("-")
}

/** The Stores > GH Releases / GHCR page: the live source over the declared repos and packages. */
class OrchRegistryFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val src = remember { OrchRegistriesLive(requireContext().applicationContext) }
        if (arguments?.getString(ARG_KIND) == KIND_GHCR) OrchGhcrScreen(OrchRegistries.packages(ContainersSource.current().entries.map { it.image }, Declarations.containerProjects.repos.filter { it.role == "repo" }.map { it.name }), src)
        else OrchReleasesScreen(Declarations.containerProjects.repos.map { it.name }, src)
    }

    companion object {
        private const val ARG_KIND = "kind"
        const val KIND_RELEASES = "releases"
        const val KIND_GHCR = "ghcr"
        fun newInstance(kind: String) = OrchRegistryFragment().apply { arguments = Bundle().apply { putString(ARG_KIND, kind) } }
    }
}
