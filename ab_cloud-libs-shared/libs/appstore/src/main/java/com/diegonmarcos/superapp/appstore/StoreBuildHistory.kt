package com.diegonmarcos.superapp.appstore

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2141 THE PER-APP BUILD HISTORY, as the Store reads it. The log is written by a workflow of the PUBLIC data repo (cloudy_db_infra-ops-obsv_configs-sync,
 * its own GITHUB_TOKEN; nothing pushes in) and read from raw.githubusercontent.com with NO credential, through the same persistent [RemoteCache] with
 * ETag as every remote view ([GhActions.get]: a 304 spends nothing, a failed read keeps the last answer).
 *
 *   build-history/v1/index.json                 per app: latest run, counts, generated_at, the read cursor; and workflows: file -> app id
 *   build-history/v1/apps/<app_id>/<yyyy>.jsonl one line per completed run attempt (see [Entry])
 *
 * The app of a row is NOT guessed here: the row's repo link gives its Ship workflow file by the one rule the About card already uses
 * ([GhActions.shipWorkflow]) and the index says which app that workflow's runs were filed under. A year file is read when the entries already
 * loaded are all on screen and the user asks for more ("load more"), newest year first.
 */
object BuildHistory {
    const val BASE = "https://raw.githubusercontent.com/diegonmarcos/cloudy_db_infra-ops-obsv_configs-sync/main/build-history/v1"
    const val PAGE = 10

    /** Where the log is read from; only a test points it elsewhere. */
    @Volatile var base: String = BASE

    fun indexUrl() = "$base/index.json"
    fun fileUrl(app: String, year: String) = "$base/apps/$app/$year.jsonl"

    class Job(val name: String, val conclusion: String?, val durationS: Long?)
    class Asset(val name: String, val size: Long, val sha256: String?)

    /** One completed run attempt, every field of the line. */
    class Entry(
        val app: String, val workflow: String, val runId: Long, val runAttempt: Int, val runNumber: Long, val event: String, val headSha: String,
        val actor: String?, val createdAt: Long?, val startedAt: Long?, val completedAt: Long?, val durationS: Long?, val conclusion: String?,
        val htmlUrl: String, val jobs: List<Job>, val releaseTag: String?, val versionName: String?, val versionCode: Long?, val assets: List<Asset>,
    )

    class AppIndex(val years: List<String>, val total: Int, val latestRunId: Long?)
    class Index(val generatedAt: String, val workflows: Map<String, String>, val apps: Map<String, AppIndex>)

    /** What the page shows for one app: [entries] newest first (those of the [loadedYears] newest year files); [yearsTotal] says if older files remain. */
    class Log(val app: String?, val entries: List<Entry>, val loadedYears: Int, val yearsTotal: Int, val total: Int, val generatedAt: String) {
        val moreYears: Boolean get() = loadedYears < yearsTotal
    }

    private fun JSONObject.nstr(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }
    private fun JSONObject.nlong(k: String): Long? = if (isNull(k) || !has(k)) null else optLong(k)

    fun parseIndex(body: String): Index {
        val o = JSONObject(body)
        val w = o.optJSONObject("workflows") ?: JSONObject()
        val a = o.optJSONObject("apps") ?: JSONObject()
        return Index(
            o.optString("generated_at"),
            w.keys().asSequence().associateWith { w.getString(it) },
            a.keys().asSequence().associateWith { k ->
                val e = a.getJSONObject(k)
                val ys = e.optJSONArray("years") ?: JSONArray()
                AppIndex((0 until ys.length()).map { ys.getString(it) }.sortedDescending(), e.optJSONObject("counts")?.optInt("total") ?: 0,
                    e.optJSONObject("latest")?.nlong("run_id"))
            },
        )
    }

    fun parseEntry(o: JSONObject): Entry {
        val ja = o.optJSONArray("jobs") ?: JSONArray()
        val aa = o.optJSONArray("assets") ?: JSONArray()
        return Entry(
            o.optString("app"), o.optString("workflow"), o.optLong("run_id"), o.optInt("run_attempt", 1), o.optLong("run_number"), o.optString("event"),
            o.optString("head_sha"), o.nstr("actor"), GhActions.parseTime(o.nstr("created_at")), GhActions.parseTime(o.nstr("started_at")),
            GhActions.parseTime(o.nstr("completed_at")), o.nlong("duration_s"), o.nstr("conclusion"), o.optString("html_url"),
            (0 until ja.length()).mapNotNull { ja.optJSONObject(it)?.let { j -> Job(j.optString("name"), j.nstr("conclusion"), j.nlong("duration_s")) } },
            o.nstr("release_tag"), o.nstr("version_name"), o.nlong("version_code"),
            (0 until aa.length()).mapNotNull { aa.optJSONObject(it)?.let { x -> Asset(x.optString("name"), x.optLong("size"), x.nstr("sha256")) } },
        )
    }

    /** A year file: one JSON object a line. A line that does not parse is skipped, never fatal; the count of skipped lines is [skipped]. */
    class Lines(val entries: List<Entry>, val skipped: Int)

    fun parseLines(body: String): Lines {
        var bad = 0
        val out = ArrayList<Entry>()
        for (l in body.lineSequence()) {
            if (l.isBlank()) continue
            runCatching { parseEntry(JSONObject(l)) }.fold({ out.add(it) }, { bad++ })
        }
        return Lines(out, bad)
    }

    /** Newest first by the start of the attempt, then run id and attempt: the order the page draws. A repeated (run id, attempt) is one entry. */
    fun newestFirst(entries: List<Entry>): List<Entry> =
        entries.distinctBy { it.runId to it.runAttempt }
            .sortedWith(compareByDescending<Entry> { it.startedAt ?: it.createdAt ?: 0L }.thenByDescending { it.runId }.thenByDescending { it.runAttempt })

    /** The app id the index filed [repoUrl]'s Ship workflow under (the wasm page of an app shares its app); null when the row has no Ship workflow or the index has no such workflow. */
    fun appOf(index: Index, repoUrl: String): String? {
        val wf = GhActions.shipWorkflow(repoUrl) ?: return null
        return index.workflows[wf]
    }

    /**
     * Read the history of the app behind [repoUrl]: the index, then the [years] newest year files. Every read goes through [GhActions.get] (so inside
     * [GhActions.reading] it is the cached answer or the conditional live one). Returns a [Log] with a null app when the row has no history to read.
     */
    fun read(repoUrl: String, years: Int): Log {
        val idx = parseIndex(GhActions.get(indexUrl()))
        val app = appOf(idx, repoUrl) ?: return Log(null, emptyList(), 0, 0, 0, idx.generatedAt)
        val ai = idx.apps[app] ?: return Log(app, emptyList(), 0, 0, 0, idx.generatedAt)
        val take = ai.years.take(years.coerceAtLeast(1))
        val entries = take.flatMap { parseLines(GhActions.get(fileUrl(app, it))).entries }
        return Log(app, newestFirst(entries), take.size, ai.years.size, ai.total, idx.generatedAt)
    }

    // ── the words the page uses ──────────────────────────────────────────────

    fun conclusionLabel(c: String?): String = when (c) {
        "success" -> "Success"
        "failure" -> "Failed"
        "cancelled" -> "Cancelled"
        "timed_out" -> "Timed out"
        "startup_failure" -> "Startup failure"
        "skipped" -> "Skipped"
        null -> "—"
        else -> c.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    /** The version of a build as the page says it: the declared version and code when the log has them, else the release tag, else the commit. */
    fun versionText(e: Entry): String = when {
        e.versionName != null -> e.versionName + (e.versionCode?.let { " · code $it" } ?: "")
        e.releaseTag != null -> "release ${e.releaseTag}"
        else -> "commit ${e.headSha.take(7)}"
    }

    /** "17 Dec 2026 18:09 · run #924" (attempt only when it is a rerun). */
    fun whenText(e: Entry, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String =
        (e.startedAt ?: e.createdAt)?.let { GhActions.dateTime(it, tz) }.orEmpty().ifEmpty { "—" } +
            " · run #${e.runNumber}" + if (e.runAttempt > 1) " attempt ${e.runAttempt}" else ""

    /** "Success · 34m 54s · 0.1.30305294 (sha-a585c6ed) · code 33305294". */
    fun summaryText(e: Entry): String = "${conclusionLabel(e.conclusion)} · ${GhActions.duration(e.durationS)} · ${versionText(e)}"

    fun jobText(j: Job): String = "${conclusionLabel(j.conclusion)} · ${GhActions.duration(j.durationS)}"

    /** How many entries a "load more" tap puts on screen after [shown]. */
    fun nextShown(shown: Int): Int = shown + PAGE
}
