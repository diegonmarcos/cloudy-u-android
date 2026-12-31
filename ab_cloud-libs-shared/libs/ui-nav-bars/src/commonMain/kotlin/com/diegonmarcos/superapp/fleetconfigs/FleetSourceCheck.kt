package com.diegonmarcos.superapp.fleetconfigs

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/*
 * Settings > Source asks for each variant's own two small files (`<asset>.source`, `<asset>.sha256`) instead of the release JSON
 * (hundreds of assets, which timed out on the phone). Only two 404s say an asset is missing; anything else is "could not check".
 */

/** One answer: the HTTP [code], the [commit] of a `.source` sidecar and the Last-Modified header. */
public data class FleetReply(val code: Int, val commit: String = "", val modified: String = "")

/** A good answer about one variant, taken at [at] (epoch ms): the published asset, null when the release does not have it. */
public data class FleetSeen(val published: FleetPublished?, val at: Long)

/** What one reading of the release learned: the variants answered, and why each other one could not be. */
public data class FleetChecked(val seen: Map<FleetBuildOption, FleetSeen>, val failed: Map<FleetBuildOption, String>)

/** The app's live web page, "" when it has none. */
public fun livePage(update: UpdateDecl): String =
    if (update.webSlug.isBlank()) "" else "https://diegonmarcos.github.io/cloud-web/apps/${update.webSlug}/"

/** The asset names [o] can have; a .deb carries its version in the name, so the app's declared [version] is the one asked for. */
public fun assetNames(update: UpdateDecl, version: String, o: FleetBuildOption): List<String> {
    val apks = update.assets.entries.associate { (abi, name) -> name to (FleetArch.of(abi) ?: FleetArch.of(name) ?: FleetArch.Arm) }
    val stem = apks.entries.firstOrNull { it.value == FleetArch.Arm }?.key?.removeSuffix(".apk") ?: apks.keys.firstOrNull()?.removeSuffix(".apk") ?: return emptyList()
    val arches = if (o.arch == FleetArch.X86) listOf("x86_64", "amd64") else listOf("arm64", "aarch64")
    return when (o.kind) {
        FleetBuildKind.BinApk -> apks.filterValues { it == o.arch }.keys.toList().ifEmpty {
            (if (o.arch == FleetArch.X86) listOf("x86_64") else listOf("arm64-v8a", "arm64", "aarch64")).map { "$stem-$it.apk" }
        }
        FleetBuildKind.HtmlWasm -> listOf(update.wasm.ifBlank { "$stem.wasm.zip" })
        FleetBuildKind.HtmlJs -> if (update.js.isNotBlank()) listOf(update.js) else listOf("$stem.html.zip", "$stem.js.zip")
        FleetBuildKind.BinDeb -> arches.flatMap { a ->
            listOfNotNull(version.takeIf { it.isNotBlank() }?.let { "${stem}_${it}_$a.deb" }, "${stem}_$a.deb", "$stem-$a.deb")
        }
    }
}

/** An HTTP date ("Thu, 31 Dec 2026 06:20:17 GMT") as 2026-12-31; "" when it is none. */
public fun httpDay(text: String): String {
    val p = text.split(' ')
    val month = "JanFebMarAprMayJunJulAugSepOctNovDec".indexOf(p.getOrNull(2).orEmpty().ifEmpty { "?" })
    return if (p.size < 4 || month < 0) "" else p[3] + "-" + (month / 3 + 1).toString().padStart(2, '0') + "-" + p[1].padStart(2, '0')
}

/** Asks twice; returns only an answer that says something (found or 404), else throws why. */
private suspend fun answer(url: String, probe: suspend (String) -> FleetReply): FleetReply {
    var why: Throwable? = null
    repeat(2) {
        try {
            val r = probe(url)
            if (r.code in 200..299 || r.code == 404) return r
            why = IllegalStateException("HTTP ${r.code}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            why = e
        }
    }
    throw why ?: IllegalStateException("no answer")
}

private suspend fun find(update: UpdateDecl, names: List<String>, probe: suspend (String) -> FleetReply): FleetPublished? {
    for (name in names) {
        val url = "https://github.com/${update.repo}/releases/download/${update.tag}/$name"
        val source = answer(platformSidecarUrl(url), probe)
        if (source.code != 404) return FleetPublished(name, url, httpDay(source.modified), sha = source.commit, sidecar = true)
        val sum = answer("$url.sha256", probe)
        if (sum.code != 404) return FleetPublished(name, url, httpDay(sum.modified))
    }
    return null
}

/** Every variant of the app asked for at once. */
public suspend fun checkBuilds(update: UpdateDecl, version: String, now: Long, probe: suspend (String) -> FleetReply): FleetChecked = coroutineScope {
    val answers = FleetBuildOption.ALL.map { o ->
        async {
            val names = assetNames(update, version, o)
            o to try {
                Result.success(find(update, names, probe))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }
    }.awaitAll()
    FleetChecked(
        answers.filter { it.second.isSuccess }.associate { it.first to FleetSeen(it.second.getOrNull(), now) },
        answers.mapNotNull { (o, r) -> r.exceptionOrNull()?.let { o to (it.message ?: it::class.simpleName.orEmpty()) } }.toMap(),
    )
}

/** The last good answers as the pref keeps them: one line a variant. */
public fun storeSeen(seen: Map<FleetBuildOption, FleetSeen>): String = seen.entries.joinToString("\n") { (o, s) ->
    val p = s.published
    (listOf(o.label, s.at.toString()) + if (p == null) emptyList() else listOf(p.name, p.url, p.date, p.sha, p.version, p.sidecar.toString()))
        .joinToString("\t")
}

public fun seenOf(text: String?): Map<FleetBuildOption, FleetSeen> = text.orEmpty().split('\n').mapNotNull { line ->
    val f = line.split('\t')
    val o = FleetBuildOption.ALL.firstOrNull { it.label == f[0] } ?: return@mapNotNull null
    val at = f.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
    o to FleetSeen(if (f.size < 8) null else FleetPublished(f[2], f[3], f[4], f[5], f[6], f[7] == "true"), at)
}.toMap()

public fun ageLabel(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 1440 -> "${min / 60} h ago"
        else -> "${min / 1440} d ago"
    }
}

/**
 * A row's state word: [seen] its last good answer, [failed] that this reading got none, [reason] why it cannot be selected,
 * [launchable] a saved web copy opens, [live] its web page answers. "Unavailable" only when the release was read and lacks it.
 */
public fun rowState(seen: FleetSeen?, failed: Boolean, reason: String?, launchable: Boolean, live: Boolean): String = when {
    seen?.published != null && reason == null -> "Running"
    live -> "Available"
    seen?.published != null -> "Published"
    launchable -> "Saved copy"
    seen != null -> "Unavailable"
    failed -> "Could not check"
    else -> "Checking…"
}
