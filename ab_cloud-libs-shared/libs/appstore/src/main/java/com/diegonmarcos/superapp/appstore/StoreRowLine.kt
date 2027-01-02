package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.updater.FleetIdentity

/**
 * #2049 THE status line of a fleet row, in this order and nothing else:
 *
 *     {queue status} {Installed / Not installed / Update available} {HH:mm dd-MM-yy} {version} {size}
 *
 * queue status = the row's own job ("queued", "downloading 42%", "installing", "done", "failed: reason"), absent when idle;
 * the date is the installed build's (or, not installed, the published asset's); the version is the installed APK's own
 * versionName without its "(sha-…)" suffix, else the declared one; the size is the real published/installed byte count.
 *
 * Rule 16 (moved, never lost): the fields the row used to carry and no longer does (declared version and code, the APK's
 * build code, the sha and the next-update marker "silent"/"prompts") are [moved], the detail view's line. [parity] proves it.
 * Pure: the JVM test drives every branch.
 */
object StoreRowLine {

    /** The row's install state, with the words the row shows (string resources, passed in by the host). */
    enum class Install { INSTALLED, NOT_INSTALLED, UPDATE_AVAILABLE }

    /** What the device (or the release probe) knows about the build the row describes. */
    data class Build(
        val installedName: String? = null,
        val installedCode: Long = 0L,
        /** PackageInfo.lastUpdateTime of the installed package, 0 when not installed. */
        val installedAtMs: Long = 0L,
        /** Last-Modified of the published asset, 0 when not probed or not said. */
        val publishedAtMs: Long = 0L,
    )

    /** Every stage id that is the row's job running or waiting (StoreStages / the download engine). */
    private val RUNNING = setOf("queued", "downloading", "installing", "paused", "verifying")

    /**
     * The queue status: the stage while a job runs or waits, then a stage that stopped (failed + its text), then the job
     * board's own word for this row (done / failed + reason), then an APK waiting in the cache (its stage text). Null when idle.
     */
    fun queue(stageId: String?, stageText: String?, failedAt: String?, cached: Boolean, board: JobBoard.Row?): String? = when {
        stageId != null && stageId in RUNNING && !stageText.isNullOrBlank() -> stageText
        failedAt != null -> "failed" + (stageText?.takeIf { it.isNotBlank() }?.let { ": ${it.removePrefix("failed").removePrefix(":").trim()}" } ?: "")
        board != null -> board.text()
        cached && !stageText.isNullOrBlank() -> stageText
        else -> null
    }

    /** "HH:mm dd-MM-yy" in the device zone, or null for an unknown time. */
    fun stamp(ms: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String? =
        if (ms <= 0L) null else java.text.SimpleDateFormat("HH:mm dd-MM-yy", java.util.Locale.US).apply { timeZone = zone }.format(java.util.Date(ms))

    /**
     * When the build was made: a fleet versionCode is the source commit's minute (BuildAge), so an installed build reads its
     * own time; a code outside that range (an upstream fork's) falls back to when the package landed. Not installed: the
     * published asset's Last-Modified.
     */
    fun builtAtMs(b: Build): Long =
        com.diegonmarcos.superapp.updater.BuildAge.builtAtMs(b.installedCode)?.takeIf { b.installedCode > 0L }
            ?: b.installedAtMs.takeIf { it > 0L } ?: b.publishedAtMs

    /** The version shown: the installed APK's own name without the sha suffix, else the declared one, else the honest marker. */
    fun version(installedName: String?, declaredName: String?): String {
        val n = installedName?.substringBefore(" (sha-")?.trim()?.takeIf { it.isNotEmpty() && it != "—" }
            ?: declaredName?.trim()?.takeIf { it.isNotEmpty() }
        return if (n == null) FleetIdentity.NO_VERSION else "v" + n.removePrefix("v")
    }

    /** The size alone ("49.2 MB"), or the honest marker. */
    fun size(bytes: Long): String = if (bytes > 0L) FleetIdentity.human(bytes) else FleetIdentity.NO_SIZE

    /** The running download's own line: "44% · 8.3/18.8 MB · 169 kB/s · 2 min". Unknown parts are left out. */
    fun progress(percent: Int, bytes: Long, total: Long, bytesPerSec: Long, etaSec: Long): String {
        val done = com.diegonmarcos.superapp.appstore.dl.DlText.size(bytes)
        val all = if (total > 0) com.diegonmarcos.superapp.appstore.dl.DlText.size(total) else ""
        val sizes = when {
            all.isEmpty() -> done
            done.substringAfter(' ') == all.substringAfter(' ') -> done.substringBefore(' ') + "/" + all
            else -> "$done/$all"
        }
        return listOf(if (percent >= 0) "$percent%" else "", sizes,
            if (bytesPerSec > 0) com.diegonmarcos.superapp.appstore.dl.DlText.size(bytesPerSec) + "/s" else "",
            com.diegonmarcos.superapp.appstore.dl.DlText.eta(etaSec).removeSuffix(" left")).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    /** The whole row line. [installWord] is the resolved label of [Install]. */
    fun row(queue: String?, installWord: String, atMs: Long, version: String, bytes: Long): String =
        listOfNotNull(queue?.takeIf { it.isNotBlank() }, installWord, stamp(atMs), version, size(bytes))
            .joinToString(FleetIdentity.SEP)

    /**
     * The detail view's line of the fields the row no longer carries: the declared version and code, the installed APK's
     * build code, the sha and the next-update marker (silent / prompts). Labelled, so nothing reads as something else.
     */
    fun moved(declaredName: String?, declaredCode: Long, buildCode: Long, sha12: String?, marker: String): String =
        listOfNotNull(
            "declared " + (declaredName?.takeIf { it.isNotBlank() }?.let { "v$it" } ?: FleetIdentity.NO_VERSION),
            if (declaredCode > 0L) "declared code $declaredCode" else null,
            if (buildCode > 0L) "apk build $buildCode" else null,
            FleetIdentity.sha(sha12),
            marker.removePrefix(" · ").trim().takeIf { it.isNotEmpty() }?.let { "next update $it" },
        ).joinToString(FleetIdentity.SEP)

    /**
     * Rule 16 field parity: every field of the previous row line ([old], split on its separators) must be in the new row or
     * in the detail line. Returns the fields that were lost (empty = parity holds).
     */
    fun parity(old: String, row: String, detail: String): List<String> {
        val have = (row + "\n" + detail).lowercase()
        return fields(old).filter { f -> !have.contains(f.lowercase()) }
    }

    /** The atomic fields of a row line: split on the separators, the brackets and the commas the old version text used. */
    fun fields(line: String): List<String> =
        line.split(FleetIdentity.SEP, " · ", "(", ")", ", ")
            .map { it.trim().removePrefix("size ").trim() }
            .filter { it.isNotEmpty() }
}
