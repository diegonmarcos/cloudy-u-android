package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.NavContext
import com.diegonmarcos.superapp.bottomnav.navContext
import com.diegonmarcos.superapp.themebg.ThemeColors
import kotlinx.coroutines.launch

/** #2484 the build kinds Source offers. [web] builds run on any architecture. */
public enum class FleetBuildKind(public val id: String, public val label: String, public val web: Boolean) {
    BinApk("bin-apk", "Bin-Apk", false),
    HtmlWasm("html-wasm", "Html-Wasm", true),
    HtmlJs("html-js", "Html-Js", true),
    BinDeb("bin-deb", "Bin-Deb", false),
}

public enum class FleetArch(public val label: String) {
    X86("X86"),
    Arm("Arm");

    public companion object {
        /** From an Android ABI or a Debian arch in a file name; null when neither names one. */
        public fun of(text: String): FleetArch? = when {
            text.contains("arm") || text.contains("aarch64") -> Arm
            text.contains("x86") || text.contains("amd64") -> X86
            else -> null
        }
    }
}

public enum class FleetOs(public val label: String) { Android("Android"), Linux("Linux"), Browser("Browser") }

/** The platform the app is running on, detected at run time. */
public data class FleetHost(val os: FleetOs, val arch: FleetArch?) {
    val label: String get() = if (os == FleetOs.Browser) "Browser Wasm" else os.label + " " + (arch?.label ?: "unknown arch")
}

/** One (kind, architecture) choice; web kinds carry no architecture. */
public data class FleetBuildOption(val kind: FleetBuildKind, val arch: FleetArch?) {
    val label: String get() = kind.label + (arch?.let { " " + it.label } ?: "")
    public companion object {
        public val ALL: List<FleetBuildOption> = FleetBuildKind.entries.flatMap { k ->
            if (k.web) listOf(FleetBuildOption(k, null)) else FleetArch.entries.map { FleetBuildOption(k, it) }
        }
    }
}

/**
 * A published asset of this app in its release; [sha] is the source commit of its `.source` sidecar ("" until read, or when it could not be),
 * [sidecar] whether the release carries that sidecar.
 */
public data class FleetPublished(val name: String, val url: String, val date: String, val sha: String = "", val version: String = "", val sidecar: Boolean = false)

/** The pref value that selecting [o] keeps: a web build's choice, null (the installed APK) for the native one. */
public fun buildPref(o: FleetBuildOption, published: FleetPublished): String? =
    if (o.kind.web) FleetWebChoice(o.kind, published.url, published.date + " " + published.sha.take(12)).store() else null

/** Why [o] cannot run on [host] at all, or null when it can. */
public fun incompatibleReason(host: FleetHost, o: FleetBuildOption): String? {
    if (o.kind.web) return null
    val os = if (o.kind == FleetBuildKind.BinApk) FleetOs.Android else FleetOs.Linux
    return when {
        host.os != os -> (if (os == FleetOs.Android) "An APK is an Android package" else "A .deb is a Linux package") + "; this is " + host.label + "."
        host.arch != o.arch -> "Built for " + o.arch?.label + "; this device is " + (host.arch?.label ?: "unknown") + "."
        else -> null
    }
}

/**
 * Why [o] cannot be selected, or null when it can: it must run on [host], be published, and, for a web build inside an installed
 * app, have the embedded web shell ([webShell]).
 */
public fun unavailableReason(host: FleetHost, o: FleetBuildOption, published: FleetPublished?, webShell: Boolean = false): String? =
    incompatibleReason(host, o)
        ?: if (published == null) "Not published in this app's release."
        else if (o.kind.web && host.os != FleetOs.Browser && !webShell) "Published; running it inside the app needs the embedded web shell, not in this build."
        else null

/** How far the reading of the release has got: the asset list, then each sidecar's commit, then the version each commit declares. */
public enum class FleetRead { Listed, Commits, Versions }

/** The Source commit row: the commit, else why there is none (never "not published" for a sidecar the release carries). */
public fun commitLabel(p: FleetPublished, read: FleetRead): String = when {
    p.sha.isNotEmpty() -> p.sha.take(12)
    !p.sidecar -> "no .source sidecar"
    read == FleetRead.Listed -> "reading…"
    else -> "could not read .source"
}

/** The Version row: what the asset's commit declares, else why it is unknown. */
public fun versionLabel(p: FleetPublished, read: FleetRead): String = when {
    p.version.isNotEmpty() -> p.version
    read != FleetRead.Versions -> "reading…"
    p.sha.isEmpty() -> "unknown without the commit"
    else -> "could not read build.json"
}

/**
 * Fills [found] with each asset's commit ([commitOf], its sidecar, tried twice) and the version that commit declares ([get] of its
 * build.json, one request per commit; the installed build's own version when the commit is the installed one). [onRead] sees each stage.
 */
public suspend fun readSources(
    decl: FleetConfigsDecl,
    found: Map<FleetBuildOption, FleetPublished>,
    commitOf: suspend (String) -> String?,
    get: suspend (String) -> String,
    onRead: (Map<FleetBuildOption, FleetPublished>, FleetRead) -> Unit,
) {
    onRead(found, FleetRead.Listed)
    val commits = found.mapValues { (_, p) -> if (!p.sidecar) p else p.copy(sha = (commitOf(p.url) ?: commitOf(p.url)).orEmpty()) }
    onRead(commits, FleetRead.Commits)
    val versions = commits.values.map { it.sha }.filter { it.isNotEmpty() }.distinct().associateWith { sha ->
        if (decl.sha.length >= 7 && sha.startsWith(decl.sha) && decl.version.isNotBlank()) decl.version else runCatching {
            jsonObject(get("https://raw.githubusercontent.com/${decl.update.repo}/$sha/${decl.update.appDir}/build.json"))
                .optJSONObject("android")?.optString("version_name").orEmpty()
        }.getOrDefault("")
    }
    onRead(commits.mapValues { (_, p) -> p.copy(version = versions[p.sha].orEmpty()) }, FleetRead.Versions)
}

/** The web build Launch opens: the published one when its commit is known, else the one launched before (offline), else what is listed. */
public fun launchChoice(o: FleetBuildOption, published: FleetPublished?, saved: FleetWebChoice?): FleetWebChoice? {
    val listed = published?.let { FleetWebChoice.of(buildPref(o, it)) }
    return if (published != null && published.sha.isNotEmpty()) listed else saved ?: listed
}

/**
 * The published assets of this app among the release's assets (a GitHub release object's JSON): the APKs by the declared names (and by
 * `<stem>-<arch>.apk`), the web zips and .deb files by the name stem of the APK. The release tag is shared by many apps, so the stem match is exact up to the suffix.
 */
public fun publishedBuilds(releaseJson: String, update: UpdateDecl): Map<FleetBuildOption, FleetPublished> {
    val assets = jsonObject(releaseJson).optJSONArray("assets") ?: return emptyMap()
    val apks = update.assets.entries.associate { (abi, name) -> name to (FleetArch.of(abi) ?: FleetArch.of(name) ?: FleetArch.Arm) }
    val stem = apks.entries.firstOrNull { it.value == FleetArch.Arm }?.key?.removeSuffix(".apk") ?: apks.keys.firstOrNull()?.removeSuffix(".apk") ?: return emptyMap()
    val debName = Regex(Regex.escape(stem) + "([-_][0-9][^-_]*)?[-_](arm64|aarch64|amd64|x86_64)\\.deb", RegexOption.IGNORE_CASE)
    val abiName = Regex(Regex.escape(stem) + "[-_](x86_64|arm64-v8a|arm64|aarch64)\\.apk", RegexOption.IGNORE_CASE)
    val names = assets.indices.mapNotNull { assets.optJSONObject(it)?.optString("name") }.toSet()
    val out = LinkedHashMap<FleetBuildOption, FleetPublished>()
    for (i in assets.indices) {
        val a = assets.optJSONObject(i) ?: continue
        val name = a.optString("name")
        val undeclared = abiName.matchEntire(name)?.let { FleetBuildOption(FleetBuildKind.BinApk, FleetArch.of(it.groupValues[1].lowercase())) }
        // an architecture the app declares keeps its declared asset
        if (name !in apks && undeclared != null && undeclared.arch in apks.values) continue
        val option = when {
            name in apks -> FleetBuildOption(FleetBuildKind.BinApk, apks[name])
            undeclared != null -> undeclared
            name.equals("$stem.wasm.zip", ignoreCase = true) -> FleetBuildOption(FleetBuildKind.HtmlWasm, null)
            name.equals("$stem.html.zip", ignoreCase = true) || name.equals("$stem.js.zip", ignoreCase = true) -> FleetBuildOption(FleetBuildKind.HtmlJs, null)
            debName.matches(name) -> FleetBuildOption(FleetBuildKind.BinDeb, FleetArch.of(name.lowercase().removePrefix(stem.lowercase())))
            else -> null
        } ?: continue
        out[option] = FleetPublished(name, a.optString("browser_download_url"), a.optString("updated_at").take(10), sidecar = platformSidecarUrl(name) in names)
    }
    return out
}

/** #2499 what an app adds to Settings > Source (Cloud Keyboard: its Update page); registered once, at process start. */
public object FleetSourceExtensions {
    public class Action(public val id: String, public val label: String, public val open: (NavContext) -> Unit)

    public var actions: List<Action> = emptyList()
}

public object FleetSourceTags {
    public const val PAGE: String = "fleetsource_page"
    public const val PLATFORM: String = "fleetsource_platform"
    public const val REFRESH: String = "fleetsource_refresh"
    public const val SHELL: String = "fleetsource_shell"
    public const val SHELL_BACK: String = "fleetsource_shell_back"
    public fun app(id: String): String = "fleetsource_app_" + id
    public fun launch(o: FleetBuildOption): String = option(o) + "_launch"
    public fun live(o: FleetBuildOption): String = option(o) + "_live"
    public fun use(o: FleetBuildOption): String = option(o) + "_use"
    public fun option(o: FleetBuildOption): String = "fleetsource_" + o.kind.id + (o.arch?.let { "_" + it.label.lowercase() } ?: "")
}

/**
 * #2484 Settings > Source: the platform, then every build kind with what is published and whether it can be selected here. #2497 a
 * published web build launches from here: downloaded once into app storage, rendered in the embedded web shell from those files.
 */
@Composable
public fun FleetSourcePage(
    decl: FleetConfigsDecl,
    c: ThemeColors,
    host: FleetHost = FleetHost(platformOs(), platformSupportedAbis().firstNotNullOfOrNull { FleetArch.of(it) }),
    dark: Boolean = true,
    get: suspend (String) -> String = { platformHttpGet(it) },
    commitOf: suspend (String) -> String? = { platformReleaseCommit(it) },
    probe: suspend (String) -> FleetReply = { platformProbe(it) },
) {
    var published by remember { mutableStateOf<Map<FleetBuildOption, FleetPublished>?>(null) }
    var read by remember { mutableStateOf(FleetRead.Listed) }
    var failed by remember { mutableStateOf(emptyMap<FleetBuildOption, String>()) }
    var seen by remember { mutableStateOf(emptyMap<FleetBuildOption, FleetSeen>()) }
    var reading by remember { mutableStateOf(true) }
    var live by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var launched by remember { mutableStateOf<FleetWebChoice?>(null) }
    val ctx = navContext()
    val page = livePage(decl.update)
    LaunchedEffect(decl, reload) {
        reading = true
        failed = emptyMap()
        published = null
        seen = seenOf(platformUiPref(ctx, FleetPrefKeys.SOURCE))
        if (page.isNotEmpty()) launch { live = runCatching { probe(page).code in 200..299 }.getOrDefault(false) }
        // a browser page cannot fetch release downloads (no CORS header): it reads the release over the REST API
        val checked = if (host.os != FleetOs.Browser) checkBuilds(decl.update, decl.version, platformNowMillis(), probe) else runCatching {
            publishedBuilds(get("https://api.github.com/repos/${decl.update.repo}/releases/tags/${decl.update.tag}"), decl.update)
        }.fold(
            { found -> FleetChecked(FleetBuildOption.ALL.associateWith { FleetSeen(found[it], platformNowMillis()) }, emptyMap()) },
            { e -> FleetChecked(emptyMap(), FleetBuildOption.ALL.associateWith { e.message ?: e::class.simpleName.orEmpty() }) },
        )
        failed = checked.failed
        reading = false
        val found = checked.seen.entries.mapNotNull { (o, s) -> s.published?.let { o to it } }.toMap()
        // the probes already read each commit; a browser reads the sidecars here
        val commits: suspend (String) -> String? =
            if (host.os == FleetOs.Browser) commitOf else { url -> found.values.firstOrNull { it.url == url }?.sha }
        readSources(decl, found, commits, get) { p, r ->
            published = p
            read = r
            seen = seen + checked.seen.mapValues { (o, s) -> s.copy(published = p[o]) }
            platformSetUiPref(ctx, FleetPrefKeys.SOURCE, storeSeen(seen))
        }
    }
    val chosen = FleetWebChoice.of(fleetPref(FleetPrefKeys.BUILD))
    val shell = platformWebShellAvailable()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(FleetSourceTags.PAGE).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionCard("This platform", sectionIcon("storage"), c, Modifier.testTag(FleetSourceTags.PLATFORM), state = host.label) {
            KeyValue("Installed build", decl.sha.ifBlank { "local" } + if (decl.version.isNotBlank()) "  ·  " + decl.version else "", c)
            KeyValue("Release", decl.update.repo + " @ " + decl.update.tag, c)
            if (failed.isNotEmpty()) Body("Could not check ${failed.size} of ${FleetBuildOption.ALL.size} builds: " + failed.values.first(), c)
            else if (reading) Body("Reading the release…", c)
            ActionButton("Refresh", c, FleetSourceTags.REFRESH) { reload++ }
            FleetSourceExtensions.actions.forEach { a -> ActionButton(a.label, c, FleetSourceTags.app(a.id)) { a.open(ctx) } }
        }
        FleetBuildOption.ALL.forEach { o ->
            val last = seen[o]
            // until this reading's commit and version land, the row shows the last good ones
            val p = published?.get(o) ?: last?.published
            val why = failed[o]
            val reason = unavailableReason(host, o, p, shell)
            val selected = if (o.kind.web) chosen?.kind == o.kind else chosen == null && incompatibleReason(host, o) == null
            val saved = if (o.kind.web) FleetWebChoice.of(fleetPref(FleetPrefKeys.launched(o.kind))) else null
            val launch = if (o.kind.web && host.os == FleetOs.Android && shell) launchChoice(o, p, saved) else null
            val webLive = o.kind.web && live
            val state = rowState(last, why != null, reason, launch != null, webLive)
            SectionCard(o.label, sectionIcon("storage"), c, Modifier.testTag(FleetSourceTags.option(o)), state = state) {
                if (p != null) {
                    KeyValue("Published", p.date.ifBlank { "date unknown" }, c)
                    KeyValue("Source commit", commitLabel(p, read), c)
                    KeyValue("Asset", p.name, c)
                    KeyValue("Version", versionLabel(p, read), c)
                } else if (last != null) Text("Not published.", color = c.inkDim, fontSize = 12.sp)
                else if (launch != null) KeyValue("Saved copy", launch.stamp, c)
                if (why != null) {
                    if (last != null) KeyValue("Last checked", ageLabel(platformNowMillis() - last.at), c)
                    Body("Could not check: " + why, c)
                }
                if (reason != null && (p != null || incompatibleReason(host, o) != null)) Body(reason, c)
                if (webLive) ActionButton("Open live page", c, FleetSourceTags.live(o)) { open(ctx, page) }
                if (launch != null) ActionButton("Launch", c, FleetSourceTags.launch(o)) {
                    FleetPrefs.set(ctx, FleetPrefKeys.launched(o.kind), launch.store())
                    launched = launch
                }
                // only an installed app switches: a browser page already is the web build
                if (host.os == FleetOs.Android) {
                    if (selected) Text("Selected", color = c.accent, fontSize = 12.sp)
                    else if (reason == null && p != null) ActionButton("Use this build", c, FleetSourceTags.use(o)) { FleetPrefs.set(ctx, FleetPrefKeys.BUILD, buildPref(o, p)) }
                }
            }
        }
    }
    launched?.let { choice ->
        FleetFullScreen(choice.kind.label, FleetSourceTags.SHELL, FleetSourceTags.SHELL_BACK, dark, onDismiss = { launched = null }) { _ ->
            Box(Modifier.fillMaxSize()) { platformWebShell(choice) }
        }
    }
}
