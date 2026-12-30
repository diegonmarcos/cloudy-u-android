package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.navContext
import com.diegonmarcos.superapp.themebg.ThemeColors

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

/** A published asset of this app in its release; [sha] is the source commit of its `.source` sidecar ("" = none published). */
public data class FleetPublished(val name: String, val url: String, val date: String, val sha: String = "", val version: String = "")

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

/**
 * The published assets of this app among the release's assets (a GitHub release object's JSON): the APKs by the declared names, the web
 * zips and .deb files by the name stem of the APK. The release tag is shared by many apps, so the stem match is exact up to the suffix.
 */
public fun publishedBuilds(releaseJson: String, update: UpdateDecl): Map<FleetBuildOption, FleetPublished> {
    val assets = jsonObject(releaseJson).optJSONArray("assets") ?: return emptyMap()
    val apks = update.assets.entries.associate { (abi, name) -> name to (FleetArch.of(abi) ?: FleetArch.of(name) ?: FleetArch.Arm) }
    val stem = apks.entries.firstOrNull { it.value == FleetArch.Arm }?.key?.removeSuffix(".apk") ?: apks.keys.firstOrNull()?.removeSuffix(".apk") ?: return emptyMap()
    val debName = Regex(Regex.escape(stem) + "([-_][0-9][^-_]*)?[-_](arm64|aarch64|amd64|x86_64)\\.deb", RegexOption.IGNORE_CASE)
    val out = LinkedHashMap<FleetBuildOption, FleetPublished>()
    for (i in assets.indices) {
        val a = assets.optJSONObject(i) ?: continue
        val name = a.optString("name")
        val option = when {
            name in apks -> FleetBuildOption(FleetBuildKind.BinApk, apks[name])
            name.equals("$stem.wasm.zip", ignoreCase = true) -> FleetBuildOption(FleetBuildKind.HtmlWasm, null)
            name.equals("$stem.js.zip", ignoreCase = true) -> FleetBuildOption(FleetBuildKind.HtmlJs, null)
            debName.matches(name) -> FleetBuildOption(FleetBuildKind.BinDeb, FleetArch.of(name.lowercase().removePrefix(stem.lowercase())))
            else -> null
        } ?: continue
        out[option] = FleetPublished(name, a.optString("browser_download_url"), a.optString("updated_at").take(10))
    }
    return out
}

public object FleetSourceTags {
    public const val PAGE: String = "fleetsource_page"
    public const val PLATFORM: String = "fleetsource_platform"
    public fun use(o: FleetBuildOption): String = option(o) + "_use"
    public fun option(o: FleetBuildOption): String = "fleetsource_" + o.kind.id + (o.arch?.let { "_" + it.label.lowercase() } ?: "")
}

/** #2484 Settings > Source: the platform, then every build kind with what is published and whether it can be selected here. */
@Composable
public fun FleetSourcePage(decl: FleetConfigsDecl, c: ThemeColors, host: FleetHost = FleetHost(platformOs(), platformSupportedAbis().firstNotNullOfOrNull { FleetArch.of(it) })) {
    var published by remember { mutableStateOf<Map<FleetBuildOption, FleetPublished>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(decl) {
        runCatching {
            publishedBuilds(platformHttpGet("https://api.github.com/repos/${decl.update.repo}/releases/tags/${decl.update.tag}"), decl.update)
        }.fold(
            { found ->
                published = found
                // the sidecar's commit, one request per published asset of this app
                published = found.mapValues { (_, p) -> p.copy(sha = platformReleaseCommit(p.url).orEmpty()) }
                // the version that commit declares, one request per distinct commit
                val versions = published.orEmpty().values.map { it.sha }.filter { it.isNotEmpty() }.distinct().associateWith { sha ->
                    runCatching {
                        jsonObject(platformHttpGet("https://raw.githubusercontent.com/${decl.update.repo}/$sha/${decl.update.appDir}/build.json"))
                            .optJSONObject("android")?.optString("version_name").orEmpty()
                    }.getOrDefault("")
                }
                published = published?.mapValues { (_, p) -> p.copy(version = versions[p.sha].orEmpty()) }
            },
            { e -> error = "Could not read the release: " + (e.message ?: e::class.simpleName) },
        )
    }
    val ctx = navContext()
    val chosen = FleetWebChoice.of(fleetPref(FleetPrefKeys.BUILD))
    val shell = platformWebShellAvailable()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(FleetSourceTags.PAGE).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionCard("This platform", sectionIcon("storage"), c, Modifier.testTag(FleetSourceTags.PLATFORM), state = host.label) {
            KeyValue("Installed build", decl.sha.ifBlank { "local" } + if (decl.version.isNotBlank()) "  ·  " + decl.version else "", c)
            KeyValue("Release", decl.update.repo + " @ " + decl.update.tag, c)
            if (error.isNotEmpty()) Body(error, c)
            else if (published == null) Body("Reading the release…", c)
        }
        FleetBuildOption.ALL.forEach { o ->
            val p = published?.get(o)
            val reason = unavailableReason(host, o, p, shell)
            val selected = if (o.kind.web) chosen?.kind == o.kind else chosen == null && incompatibleReason(host, o) == null
            SectionCard(o.label, sectionIcon("storage"), c, Modifier.testTag(FleetSourceTags.option(o)), state = if (reason == null) "Running" else "Unavailable") {
                if (p != null) {
                    KeyValue("Published", p.date.ifBlank { "date unknown" }, c)
                    KeyValue("Source commit", p.sha.ifBlank { "not published" }.take(12), c)
                    KeyValue("Asset", p.name, c)
                    KeyValue("Version", p.version.ifBlank { "not declared" }, c)
                } else if (published != null) Text("Not published.", color = c.inkDim, fontSize = 12.sp)
                if (reason != null && (p != null || incompatibleReason(host, o) != null)) Body(reason, c)
                // only an installed app switches: a browser page already is the web build
                if (host.os == FleetOs.Android) {
                    if (selected) Text("Selected", color = c.accent, fontSize = 12.sp)
                    else if (reason == null && p != null) ActionButton("Use this build", c, FleetSourceTags.use(o)) { FleetPrefs.set(ctx, FleetPrefKeys.BUILD, buildPref(o, p)) }
                }
            }
        }
    }
}
