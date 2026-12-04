package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudlib.web.CloudWeb
import com.diegonmarcos.cloudlib.web.CloudWebClient
import com.diegonmarcos.cloudlib.web.WebProfile
import com.diegonmarcos.superapp.jsoncanvas.CanvasLabels
import com.diegonmarcos.superapp.jsoncanvas.CanvasParser
import com.diegonmarcos.superapp.jsoncanvas.CanvasResult
import com.diegonmarcos.superapp.jsoncanvas.JsonCanvasView
import com.diegonmarcos.superapp.jsoncanvas.MarkdownLiteView
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * #2047 Projects > a project > README: the Cloud Me Proj README viewer (#1932, #1961) in Cloud C3. The entry is Cloud Me's own page file
 * (ac_cloud-me/data/ui/proj/<group>/<leaf>.json: url, repo, views), carried into this app's nav by data/gen_projects_nav.py, so both apps
 * open the same README of the same repo. The rules are Cloud Me's RepoViews, to the letter (ReadmeViewsTest holds them against that file):
 * the four views README.html | GH Repo Page | README.canvas | README.md (plus the entry's Site when its url is not its GitHub page) are
 * DERIVED from the one repo URL (raw.githubusercontent.com/<owner>/<repo>/main/<dir>/README.*), README.html first. A fetch that fails
 * prints the URL, the HTTP status or exception and what it means, with Retry; never a blank pane. The canvas and Markdown renderers are
 * libs:json-canvas (the ones Cloud Me draws with), the two web views libs:web-core.
 */
object ReadmeViews {
    const val GH = "gh"; const val MD = "md"; const val HTML = "html"; const val CANVAS = "canvas"; const val SITE = "site"

    data class View(val id: String, val file: String?)

    /** Cloud Me's #1961 tab order: README.html first and the default, then GH Repo Page, README.canvas, README.md, the Site. */
    val VIEWS = listOf(View(HTML, "README.html"), View(GH, null), View(CANVAS, "README.canvas"), View(MD, "README.md"), View(SITE, null))
    val IDS: List<String> = VIEWS.map { it.id }

    data class Ref(val owner: String, val repo: String, val dir: String = "", val branch: String = "main") {
        private fun path(file: String) = if (dir.isEmpty()) file else "$dir/$file"
        fun rawUrl(file: String) = "https://raw.githubusercontent.com/$owner/$repo/$branch/${path(file)}"
        fun baseUrl() = "https://raw.githubusercontent.com/$owner/$repo/$branch/" + if (dir.isEmpty()) "" else "$dir/"
        fun githubBlobUrl(file: String) = "https://github.com/$owner/$repo/blob/$branch/${path(file)}"
        fun githubUrl() = "https://github.com/$owner/$repo" + if (dir.isEmpty()) "" else "/tree/$branch/$dir"
    }

    private val GH_URL = Regex("^https://github\\.com/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)(?:/tree/([A-Za-z0-9._-]+)/(.+?))?/?$")

    fun parse(url: String): Ref? = GH_URL.matchEntire(url)?.let { m -> Ref(m.groupValues[1], m.groupValues[2], m.groupValues[4]) }

    /** The views an entry declares, in the order of [VIEWS], restricted to the known ids. */
    fun declared(views: List<String>): List<String> = IDS.filter { it in views }

    fun fileOf(view: String): String? = VIEWS.firstOrNull { it.id == view }?.file

    /** The entry of a project: its repo (the `repo` key, else the url when that is a GitHub page), its own url, the views. Null = no repo entry. */
    data class Entry(val ref: Ref, val url: String, val views: List<String>)

    fun entry(url: String, repo: String, views: List<String>): Entry? {
        val ref = parse(repo.ifEmpty { url }) ?: return null
        val v = declared(views).ifEmpty { listOf(HTML, GH, CANVAS, MD) }
        return Entry(ref, url, v)
    }

    /** Why a fetch gave no text. */
    data class Failure(val url: String, val status: Int?, val error: String?)

    fun meaning(f: Failure): String = when (f.status) {
        null -> "network: the phone did not reach GitHub"
        404 -> "not found: the repo has no such file on main, or it is private (Cloud C3 reads public files only)"
        401, 403 -> "refused: the repo is private or GitHub rate-limited this phone"
        in 500..599 -> "GitHub server error"
        else -> "unexpected HTTP status"
    }
}

object ReadmeTags {
    const val SELECTOR = "c3:readme:selector"
    fun chip(id: String) = "c3:readme:chip:$id"
    const val ERROR = "c3:readme:error"
    const val NONE = "c3:readme:none"
}

/** One project's README page; [ARG_PAGE] is its nav page id (the readme fields are that page's declaration). */
class ReadmeFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val page = remember { arguments?.getString(ARG_PAGE).orEmpty() }
        val attrs = remember(page) { ProjectsNav.attrs(page) }
        val readme = attrs?.let { ProjectsNav.obj(it, "readme") }
        val entry = readme?.let { ReadmeViews.entry(ProjectsNav.str(it, "url"), ProjectsNav.str(it, "repo"), ProjectsNav.strs(it, "views")) }
        if (entry == null) {
            Text(stringResource(R.string.readme_none, ProjectsNav.str(attrs, "project")), color = LocalKitPalette.current.textSecondary,
                modifier = Modifier.padding(16.dp).testTag(ReadmeTags.NONE))
            return
        }
        ReadmeViewer(entry)
    }

    companion object {
        private const val ARG_PAGE = "readme_page"
        fun newInstance(page: String) = ReadmeFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page) } }
    }
}

@Composable
fun ReadmeViewer(entry: ReadmeViews.Entry, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var view by remember(entry) { mutableStateOf(entry.views.first()) }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(ReadmeTags.SELECTOR),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (v in entry.views) FilterChip(selected = view == v, onClick = { view = v }, label = { Text(viewLabel(v), maxLines = 1) }, modifier = Modifier.testTag(ReadmeTags.chip(v)))
        }
        val body = Modifier.weight(1f).fillMaxWidth()
        when (view) {
            ReadmeViews.GH -> WebPageView(entry.ref.githubUrl(), body)
            ReadmeViews.SITE -> WebPageView(entry.url, body)
            else -> ReadmeFileView(ctx, entry.ref, view, body)
        }
    }
}

@Composable
private fun viewLabel(id: String) = when (id) {
    ReadmeViews.GH -> stringResource(R.string.readme_view_gh)
    ReadmeViews.MD -> stringResource(R.string.readme_view_md)
    ReadmeViews.HTML -> stringResource(R.string.readme_view_html)
    ReadmeViews.SITE -> stringResource(R.string.readme_view_site)
    else -> stringResource(R.string.readme_view_canvas)
}

private sealed class Fetched {
    data class Ok(val text: String) : Fetched()
    data class Fail(val f: ReadmeViews.Failure) : Fetched()
}

/** A public file from raw.githubusercontent.com. BLOCKS: call on IO. */
private fun fetch(url: String): Fetched = runCatching {
    val c = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 20_000; setRequestProperty("Accept", "text/plain"); setRequestProperty("User-Agent", "cloud-c3")
    }
    try {
        val code = c.responseCode
        if (code == 200) Fetched.Ok(c.inputStream.bufferedReader().use { it.readText() }) else Fetched.Fail(ReadmeViews.Failure(url, code, null))
    } finally { c.disconnect() }
}.getOrElse { Fetched.Fail(ReadmeViews.Failure(url, null, "${it.javaClass.simpleName}: ${it.message.orEmpty().take(160)}")) }

private fun open(ctx: Context, url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

@Composable
private fun ReadmeFileView(ctx: Context, ref: ReadmeViews.Ref, view: String, modifier: Modifier) {
    val file = ReadmeViews.fileOf(view) ?: return
    var attempt by remember(ref, view) { mutableIntStateOf(0) }
    val result by produceState<Fetched?>(null, ref, view, attempt) { value = null; value = withContext(Dispatchers.IO) { fetch(ref.rawUrl(file)) } }
    val p = LocalKitPalette.current
    when (val r = result) {
        null -> Text(stringResource(R.string.readme_loading, ref.rawUrl(file)), color = p.textSecondary, modifier = modifier.padding(16.dp))
        is Fetched.Fail -> Failure(r.f, file, null, modifier) { attempt++ }
        is Fetched.Ok -> when (view) {
            ReadmeViews.MD -> Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp)) { MarkdownLiteView(r.text) }
            ReadmeViews.HTML -> HtmlView(r.text, ref, modifier)
            else -> when (val parsed = remember(r.text) { CanvasParser.parse(r.text) }) {
                is CanvasResult.Ok -> JsonCanvasView(parsed.canvas, modifier, CanvasLabels(
                    fit = stringResource(R.string.readme_canvas_fit), open = stringResource(R.string.readme_canvas_open), close = stringResource(R.string.readme_canvas_close),
                    file = stringResource(R.string.readme_canvas_file), link = stringResource(R.string.readme_canvas_link), group = stringResource(R.string.readme_canvas_group),
                    empty = stringResource(R.string.readme_canvas_empty),
                )) { target -> open(ctx, if (target.startsWith("http")) target else ref.githubBlobUrl(target)) }
                is CanvasResult.Err -> Failure(null, file, "${ref.rawUrl(file)}: ${parsed.error.message}", modifier) { attempt++ }
            }
        }
    }
}

@Composable
private fun Failure(f: ReadmeViews.Failure?, file: String, parseError: String?, modifier: Modifier, onRetry: () -> Unit) {
    val p = LocalKitPalette.current
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp).testTag(ReadmeTags.ERROR), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.readme_failed, file), color = p.textPrimary)
        if (parseError != null) Text(stringResource(R.string.readme_bad_canvas, parseError), color = p.textSecondary)
        if (f != null) {
            Text(stringResource(R.string.readme_detail_url, f.url), color = p.textSecondary)
            Text(if (f.status != null) stringResource(R.string.readme_detail_status, f.status) else stringResource(R.string.readme_detail_error, f.error.orEmpty()), color = p.textSecondary)
            Text(ReadmeViews.meaning(f), color = p.textSecondary)
        }
        Button(onClick = onRetry) { Text(stringResource(R.string.readme_retry)) }
    }
}

/** README.html: the fetched text against the repo's raw base URL; foreign markup, so UNTRUSTED_HTML (no JS), links leave for the browser. */
@Composable
private fun HtmlView(html: String, ref: ReadmeViews.Ref, modifier: Modifier) {
    val ctx = LocalContext.current
    val collapse = com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse.current
    AndroidView(
        modifier = modifier,
        update = { com.diegonmarcos.superapp.bottomnav.ChromeWebScroll.attach(it, collapse) },
        factory = { c ->
            CloudWeb.create(c, WebProfile.UNTRUSTED_HTML).apply {
                CloudWeb.remoteImages(this, true)
                setBackgroundColor(0xFFFFFFFF.toInt())
                webViewClient = object : CloudWebClient(WebProfile.UNTRUSTED_HTML) {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                        request?.url?.toString()?.let { open(ctx, it) }
                        return true
                    }
                }
                com.diegonmarcos.superapp.bottomnav.ChromeWebScroll.attach(this, collapse)
                loadDataWithBaseURL(ref.baseUrl(), html, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}

/** GH Repo Page and the entry's Site: the page itself, APP_PAGE like Cloud Me's WebPage; a link off the page's host opens the browser. */
@Composable
private fun WebPageView(url: String, modifier: Modifier) {
    val ctx = LocalContext.current
    val collapse = com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse.current
    val host = remember(url) { runCatching { Uri.parse(url).host }.getOrNull().orEmpty() }
    AndroidView(
        modifier = modifier,
        update = { com.diegonmarcos.superapp.bottomnav.ChromeWebScroll.attach(it, collapse) },
        factory = { c ->
            CloudWeb.create(c, WebProfile.APP_PAGE).apply {
                webViewClient = object : CloudWebClient(WebProfile.APP_PAGE) {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                        val u = request?.url ?: return false
                        if (u.scheme == "https" && u.host == host) return false
                        open(ctx, u.toString()); return true
                    }
                }
                com.diegonmarcos.superapp.bottomnav.ChromeWebScroll.attach(this, collapse)
                loadUrl(url)
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}
