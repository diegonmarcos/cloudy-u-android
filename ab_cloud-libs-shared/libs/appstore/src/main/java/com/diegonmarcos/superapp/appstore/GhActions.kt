package com.diegonmarcos.superapp.appstore

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * #2131 THE ONE READER of this repo's GitHub Actions / commits / tree for the Store: the About card's two build figures, and the
 * Cloud page's second row (Repos, Commits, Actions). Everything the screens say is computed here from GitHub's own timestamps and
 * states, so a test can hand it a recorded response and pin the numbers; nothing is estimated and no state is a proxy for another.
 *
 * AUTH. The repo is public, so these reads are the anonymous GitHub API (the same public leg [FeedViewer] falls back to), made
 * conditional with ETags: an unchanged answer is a 304 and does not spend the anonymous quota, which is what lets the Actions view
 * refresh on its own. No token is added or hardcoded here. #2140 P6 the fleet git-proxy is tried FIRST for the one list it can carry whole (the first
 * page of the commit list, see [proxyRoute]); everything else, and any proxy failure, is GitHub, and [routeLine] says which leg answered. A quota refusal is reported as such by [FeedViewer.explain], never as empty.
 * #2140 WITH A CREDENTIAL: the host hands in the scoped GitHub read token Cloud Account filed for it ([githubToken], read per request, never
 * logged, sent only over https to api.github.com): the reads then spend the authenticated quota and the job logs are served. Without
 * one nothing changes (anonymous, 60 requests an hour, logs refused). [quotaLine] says which, from GitHub's own rate-limit headers.
 *
 * THE TWO FIGURES (About):
 *  - Build time  = for each BUILD job of the last SUCCESSFUL run: completed_at minus started_at (the runner was executing it);
 *                  summed over the build jobs (an x86_64 and an arm64 build run side by side and both count).
 *  - Queued time = for the same jobs: started_at minus created_at (the job existed and was waiting for a runner); summed likewise.
 * A BUILD job is one whose name starts with "Build"; a run with none such falls back to its jobs that are not reusable-workflow
 * children ("caller / job"), then to all of them. A skipped job has no run time and is left out. The run's date is the latest
 * completed_at over all its jobs (the run's own end), shown in the phone's time zone.
 */
object GhActions {
    const val REPO = "diegonmarcos/cloudy-u-android"
    const val WEB = "https://github.com/$REPO"
    private const val API = "https://api.github.com/repos/$REPO"

    // ── model ────────────────────────────────────────────────────────────────

    class Step(val number: Int, val name: String, val status: String, val conclusion: String?, val startedAt: Long?, val completedAt: Long?)

    class Job(
        val id: Long, val name: String, val status: String, val conclusion: String?,
        val createdAt: Long?, val startedAt: Long?, val completedAt: Long?, val runner: String?, val url: String, val steps: List<Step>,
    )

    class Run(
        val id: Long, val number: Long, val name: String, val title: String, val status: String, val conclusion: String?,
        val event: String, val sha: String, val path: String, val createdAt: Long?, val startedAt: Long?, val updatedAt: Long?, val url: String,
    )

    /** The two figures of one successful run, plus where they came from. Seconds. */
    class BuildTimes(val runId: Long, val runNumber: Long, val completedAt: Long, val buildSeconds: Long, val queuedSeconds: Long, val buildJobs: Int, val url: String)

    /** What the About card can say about an app's last successful Ship run. */
    sealed class AboutBuild {
        /** The app has no Ship workflow to read (no module dir in its repo link, or GitHub has no such workflow file). */
        object NoWorkflow : AboutBuild()
        /** The workflow exists and has never ended in success. */
        object NoSuccess : AboutBuild()
        /** A successful run exists but none of its jobs carries both a start and an end. */
        class NoTimes(val run: Run) : AboutBuild()
        class Ok(val times: BuildTimes) : AboutBuild()
    }

    // ── time and text ────────────────────────────────────────────────────────

    /** An ISO-8601 instant ("2026-12-14T06:54:33Z") as epoch seconds; null when absent or malformed. */
    fun parseTime(s: String?): Long? =
        if (s.isNullOrBlank() || s == "null") null else runCatching { Instant.parse(s).epochSecond }.getOrNull()

    /** "40s", "12m 40s", "31m 05s", "1h 02m 05s"; "—" for null or negative. */
    fun duration(seconds: Long?): String = when {
        seconds == null || seconds < 0 -> "—"
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${(seconds % 60).toString().padStart(2, '0')}s"
        else -> "${seconds / 3600}h ${(seconds % 3600 / 60).toString().padStart(2, '0')}m ${(seconds % 60).toString().padStart(2, '0')}s"
    }

    /** "16 Dec 2026 01:23" in [tz] (the phone's zone by default). */
    fun dateTime(epochSeconds: Long, tz: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("d MMM yyyy HH:mm", Locale.ENGLISH).also { it.timeZone = tz }.format(Date(epochSeconds * 1000))

    /** "12 s ago", "5 min ago", "3 h ago", "2 d ago"; the clock is [now] so a test pins it. */
    fun ago(now: Long, t: Long?): String {
        if (t == null) return "—"
        val s = (now - t).coerceAtLeast(0)
        return when {
            s < 60 -> "$s s ago"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> "${s / 3600} h ago"
            else -> "${s / 86400} d ago"
        }
    }

    // ── the two figures ──────────────────────────────────────────────────────

    /** The jobs that built the app (see the class note). */
    fun buildJobs(jobs: List<Job>): List<Job> {
        val ran = jobs.filter { it.conclusion != "skipped" }
        val named = ran.filter { it.name.startsWith("Build", ignoreCase = true) }
        return named.ifEmpty { ran.filter { " / " !in it.name }.ifEmpty { ran } }
    }

    /** Build time and Queued time of [run] from its [jobs]; null when no build job has both a start and an end. */
    fun buildTimes(run: Run, jobs: List<Job>): BuildTimes? {
        val timed = buildJobs(jobs).filter { it.startedAt != null && it.completedAt != null }
        if (timed.isEmpty()) return null
        val build = timed.sumOf { (it.completedAt!! - it.startedAt!!).coerceAtLeast(0) }
        val queued = timed.sumOf { j -> if (j.createdAt == null) 0L else (j.startedAt!! - j.createdAt).coerceAtLeast(0) }
        val end = jobs.mapNotNull { it.completedAt }.maxOrNull() ?: run.updatedAt ?: return null
        return BuildTimes(run.id, run.number, end, build, queued, timed.size, run.url)
    }

    /** The first successful, finished run of [runs] (GitHub lists newest first), else null. */
    fun lastSuccessful(runs: List<Run>): Run? = runs.firstOrNull { it.status == "completed" && it.conclusion == "success" }

    /** "Build 12m 40s · Queued 31m 05s — last successful build 16 Dec 2026 01:23 (run #882)". */
    fun aboutLine(t: BuildTimes, tz: TimeZone = TimeZone.getDefault()): String =
        "Build ${duration(t.buildSeconds)} · Queued ${duration(t.queuedSeconds)} — last successful build ${dateTime(t.completedAt, tz)} (run #${t.runNumber})"

    /** The one About sentence for any [AboutBuild]; a missing success is said explicitly, never a blank. */
    fun aboutText(b: AboutBuild, tz: TimeZone = TimeZone.getDefault()): String = when (b) {
        AboutBuild.NoWorkflow -> "No Ship workflow found for this app"
        AboutBuild.NoSuccess -> "No successful Ship run yet"
        is AboutBuild.NoTimes -> "Last successful run #${b.run.number} has no timed build job"
        is AboutBuild.Ok -> aboutLine(b.times, tz)
    }

    /** The module dir of an app from its repo link ("…/tree/main/ac_cloud-store" gives "ac_cloud-store"). */
    fun moduleDir(repoUrl: String): String? =
        Regex("""/tree/[^/]+/([^/?#]+)""").find(repoUrl)?.groupValues?.get(1)

    /**
     * The app's Ship workflow file: the module dir without its sort prefix, lower-cased ("ac_cloud-store" gives "ship-cloud-store.yml").
     * Two families do not follow that rule: every lib of ab_cloud-libs-shared ships through the one Cloud Libs workflow, and a_solutions/<tool>
     * ships as ship-<tool>.yml (the module dir "a_solutions" is only the folder that holds them).
     */
    fun shipWorkflow(repoUrl: String): String? {
        val path = Regex("""/tree/[^/]+/([^?#]+)""").find(repoUrl)?.groupValues?.get(1).orEmpty()
        if (path == "ab_cloud-libs-shared" || path.startsWith("ab_cloud-libs-shared/")) return "ship-cloud-libs.yml"
        val dir = if (path.startsWith("a_solutions/")) path.substringAfter('/').substringBefore('/') else moduleDir(repoUrl).orEmpty()
        val name = dir.substringAfter('_', "").lowercase()
        return if (name.isEmpty()) null else "ship-$name.yml"
    }

    // ── queue and progress ───────────────────────────────────────────────────

    /** Queued runs oldest first: the order GitHub hands runners out in; position is index + 1. */
    fun queueOrder(queued: List<Run>): List<Run> = queued.sortedBy { it.createdAt ?: Long.MAX_VALUE }

    /** "step 7/33 · Build APK" for a running job: finished steps over all steps, and the step now running. */
    fun progress(job: Job): String {
        val total = job.steps.size
        if (total == 0) return job.status
        val done = job.steps.count { it.status == "completed" }
        val cur = job.steps.firstOrNull { it.status == "in_progress" }
        return "step ${(done + if (cur != null) 1 else 0).coerceAtMost(total)}/$total" + (cur?.let { " · ${it.name}" } ?: "")
    }

    /** The latest run per workflow file out of [runs] (newest first), keyed by the file name ("ship-cloud-store.yml"). */
    fun latestByWorkflow(runs: List<Run>): Map<String, Run> {
        val out = LinkedHashMap<String, Run>()
        for (r in runs) out.putIfAbsent(r.path.substringAfterLast('/'), r)
        return out
    }

    /** #2141 the Builds feed's status classes. */
    enum class BuildStatus(val label: String) { ALL("All"), SUCCESS("Success"), FAILED("Error"), RUNNING("Running"), QUEUED("Queued") }

    fun buildStatusOf(r: Run): BuildStatus = when {
        r.status == "in_progress" -> BuildStatus.RUNNING
        r.status == "queued" || r.status == "waiting" || r.status == "pending" -> BuildStatus.QUEUED
        r.conclusion == "success" -> BuildStatus.SUCCESS
        r.conclusion == "failure" || r.conclusion == "timed_out" || r.conclusion == "startup_failure" || r.conclusion == "cancelled" -> BuildStatus.FAILED
        else -> BuildStatus.ALL
    }

    /**
     * The builds feed: [runs] newest first, narrowed by status, workflow file (null = every workflow) and a date floor ([sinceEpoch], 0 = no floor).
     * A "cancelled" run is an Error (it built nothing), a run still going is Running, one waiting for a runner is Queued.
     */
    fun filterBuilds(runs: List<Run>, status: BuildStatus, workflow: String?, sinceEpoch: Long): List<Run> =
        runs.filter { r ->
            (status == BuildStatus.ALL || buildStatusOf(r) == status) &&
                (workflow == null || r.path.substringAfterLast('/') == workflow) &&
                (sinceEpoch <= 0 || (r.createdAt ?: 0L) >= sinceEpoch)
        }.sortedByDescending { it.createdAt ?: 0L }

    /** The latest SUCCESSFUL run per workflow file out of [runs] (newest first). */
    fun lastSuccessByWorkflow(runs: List<Run>): Map<String, Run> {
        val out = LinkedHashMap<String, Run>()
        for (r in runs) if (r.status == "completed" && r.conclusion == "success") out.putIfAbsent(r.path.substringAfterLast('/'), r)
        return out
    }

    private val ERROR_LINE = Regex("""##\[error\]|\bFAILURE\b|\bFAILED\b|^e: |\berror:|Exception\b|What went wrong|Execution failed|\bERROR\b""")
    private val STAMP = Regex("""^\d{4}-\d\d-\d\dT[\d:.]+Z\s?""")

    /** The last [max] error lines of a job log, runner timestamps stripped, in log order. Streams, so a huge log costs no memory. */
    fun errorLines(lines: Sequence<String>, max: Int = 12): List<String> {
        val ring = ArrayDeque<String>()
        for (raw in lines) {
            val l = STAMP.replace(raw, "").trimEnd()
            if (l.isNotBlank() && ERROR_LINE.containsMatchIn(l)) { ring.addLast(l.take(300)); if (ring.size > max) ring.removeFirst() }
        }
        return ring.toList()
    }

    /** The first failed step of [job] (the one its log's error lines belong to), else null. */
    fun failedStep(job: Job): Step? = job.steps.firstOrNull { it.conclusion == "failure" }

    // ── JSON → model ─────────────────────────────────────────────────────────

    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)
    private fun JSONObject.nstr(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }

    fun parseRun(o: JSONObject) = Run(
        o.optLong("id"), o.optLong("run_number"), o.str("name"), o.str("display_title"), o.str("status"), o.nstr("conclusion"),
        o.str("event"), o.str("head_sha"), o.str("path"), parseTime(o.nstr("created_at")), parseTime(o.nstr("run_started_at")),
        parseTime(o.nstr("updated_at")), o.str("html_url"),
    )

    fun parseRuns(body: String): List<Run> {
        val a = JSONObject(body).optJSONArray("workflow_runs") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::parseRun) }
    }

    fun parseJobs(body: String): List<Job> {
        val a = JSONObject(body).optJSONArray("jobs") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val sa = o.optJSONArray("steps") ?: JSONArray()
            val steps = (0 until sa.length()).mapNotNull { k ->
                sa.optJSONObject(k)?.let { s ->
                    Step(s.optInt("number"), s.str("name"), s.str("status"), s.nstr("conclusion"),
                        parseTime(s.nstr("started_at")), parseTime(s.nstr("completed_at")))
                }
            }
            Job(o.optLong("id"), o.str("name"), o.str("status"), o.nstr("conclusion"), parseTime(o.nstr("created_at")),
                parseTime(o.nstr("started_at")), parseTime(o.nstr("completed_at")), o.nstr("runner_name"), o.str("html_url"), steps)
        }
    }

    class Commit(val sha: String, val author: String, val date: Long?, val title: String, val message: String, val url: String)
    class FileStat(val name: String, val status: String, val additions: Int, val deletions: Int)
    class CommitDetail(val commit: Commit, val additions: Int, val deletions: Int, val total: Int, val files: List<FileStat>)

    fun parseCommit(o: JSONObject): Commit {
        val c = o.optJSONObject("commit") ?: JSONObject()
        val msg = c.str("message")
        val who = c.optJSONObject("author")
        return Commit(o.str("sha"), who?.str("name").orEmpty(), parseTime(who?.nstr("date")), msg.lineSequence().firstOrNull().orEmpty(), msg, o.str("html_url"))
    }

    fun parseCommits(body: String): List<Commit> {
        val a = JSONArray(body)
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::parseCommit) }
    }

    fun parseCommitDetail(body: String): CommitDetail {
        val o = JSONObject(body)
        val st = o.optJSONObject("stats")
        val fa = o.optJSONArray("files") ?: JSONArray()
        val files = (0 until fa.length()).mapNotNull { i ->
            fa.optJSONObject(i)?.let { FileStat(it.str("filename"), it.str("status"), it.optInt("additions"), it.optInt("deletions")) }
        }
        return CommitDetail(parseCommit(o), st?.optInt("additions") ?: files.sumOf { it.additions },
            st?.optInt("deletions") ?: files.sumOf { it.deletions }, st?.optInt("total") ?: files.sumOf { it.additions + it.deletions }, files)
    }

    class TreeEntry(val name: String, val path: String, val dir: Boolean, val size: Long, val url: String)

    /** A directory listing, folders first then files, each by name. */
    fun parseTree(body: String): List<TreeEntry> {
        val a = JSONArray(body)
        return (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { TreeEntry(it.str("name"), it.str("path"), it.str("type") == "dir", it.optLong("size"), it.str("html_url")) }
        }.sortedWith(compareBy<TreeEntry> { !it.dir }.thenBy { it.name.lowercase() })
    }

    /** A file's preview: [text] is null for a binary or an oversized file, and [note] says which. */
    class FilePreview(val name: String, val path: String, val size: Long, val text: String?, val truncated: Boolean, val note: String?, val url: String)

    const val PREVIEW_BYTES = 64 * 1024

    fun parseFile(body: String): FilePreview {
        val o = JSONObject(body)
        val size = o.optLong("size")
        val base = FilePreview(o.str("name"), o.str("path"), size, null, false, null, o.str("html_url"))
        if (o.str("encoding") != "base64" || o.str("content").isEmpty())
            return if (size == 0L) FilePreview(base.name, base.path, 0, "", false, null, base.url)
            else FilePreview(base.name, base.path, size, null, false, "Too large for the contents API (over 1 MB): open it on GitHub", base.url)
        val bytes = Base64.getMimeDecoder().decode(o.str("content"))
        if (bytes.take(8000).any { it == 0.toByte() }) return FilePreview(base.name, base.path, size, null, false, "Binary file, no preview", base.url)
        val cut = bytes.size > PREVIEW_BYTES
        val text = String(bytes, 0, minOf(bytes.size, PREVIEW_BYTES), Charsets.UTF_8)
        return FilePreview(base.name, base.path, size, text, cut, null, base.url)
    }

    // ── network ──────────────────────────────────────────────────────────────

    /** #2140 the scoped GitHub read token, from the host (Cloud Account's app credential). Blank = anonymous. */
    @Volatile var githubToken: () -> String = { "" }
    @Volatile private var lastLimit: Int? = null
    @Volatile private var lastRemaining: Int? = null
    @Volatile private var lastAuthed = false

    private fun authorize(c: HttpURLConnection) {
        lastAuthed = false
        val t = runCatching { githubToken() }.getOrDefault("")
        if (t.isNotBlank() && c.url.protocol == "https" && c.url.host == "api.github.com") { c.setRequestProperty("Authorization", "Bearer $t"); lastAuthed = true }
    }

    private fun noteQuota(c: HttpURLConnection) {
        c.getHeaderField("X-RateLimit-Limit")?.toIntOrNull()?.let { lastLimit = it }
        c.getHeaderField("X-RateLimit-Remaining")?.toIntOrNull()?.let { lastRemaining = it }
    }

    /** What the last read spent: authenticated or anonymous, and GitHub's own remaining / limit when it said. */
    fun quotaLine(): String = (if (lastAuthed) "authenticated" else "anonymous") + (if (lastLimit != null) ", ${lastRemaining ?: "?"} of $lastLimit requests left" else "")

    /** The clock (epoch seconds); a test pins it. */
    @Volatile var clock: () -> Long = { System.currentTimeMillis() / 1000 }

    /** A value and the time (epoch seconds) its OLDEST ingredient was confirmed by GitHub: what a view prints as "as of HH:MM". */
    class Stamped<T>(val value: T, val at: Long)

    /** [reading] with cacheOnly asked for a url that has never been fetched on this device. */
    class NotCached(val url: String) : IOException("not cached yet: $url")

    private class Read(val cacheOnly: Boolean) { var oldest: Long? = null; fun saw(t: Long) { oldest = minOf(oldest ?: t, t) } }
    private val current = ThreadLocal<Read?>()

    /**
     * #2141 Run [f] (one or many [get]s) and stamp the result. [cacheOnly] answers every read from the persistent [RemoteCache] and never
     * touches the network (throws [NotCached] when a read was never made): the instant first paint of a view. Otherwise reads go out
     * conditionally and the stamp is the oldest confirmation among them.
     */
    fun <T> reading(cacheOnly: Boolean, f: () -> T): Stamped<T> {
        val r = Read(cacheOnly); val prev = current.get(); current.set(r)
        try { val v = f(); return Stamped(v, r.oldest ?: clock()) } finally { current.set(prev) }
    }

    /** A quota refusal remembered until GitHub's own reset time, so a view that keeps refreshing does not hammer a closed door. */
    private class Blocked(val until: Long, val authed: Boolean, val error: SourceResolver.HttpStatus, val host: String)
    @Volatile private var blocked: Blocked? = null
    private fun hasToken() = runCatching { githubToken() }.getOrDefault("").isNotBlank()

    /** Forget the remembered quota refusal (a new credential, the refresh button). */
    fun clearBlock() { blocked = null }

    /**
     * One GET of [url] on the GitHub API, conditional on the persisted ETag ([RemoteCache]); a 304 answers from the cache and moves its
     * fetch time. Throws [SourceResolver.HttpStatus] / [IOException]; whatever failed, the previous answer stays cached for the views.
     */
    fun get(url: String): String {
        val rd = current.get()
        val prev = RemoteCache.get(url)
        if (rd?.cacheOnly == true) { prev ?: throw NotCached(url); rd.saw(prev.fetchedAt); return prev.body }
        // #2140 P6 the fleet git-proxy first (before the quota gate: a closed GitHub door is no reason not to ask it), GitHub on any miss
        viaProxy(url)?.let { body -> val now = clock(); RemoteCache.put(url, null, body, now); rd?.saw(now); return body }
        // #2141 a quota refusal closes only the host that refused (the API's is no reason to refuse raw.githubusercontent.com)
        blocked?.let { b ->
            if (b.host != URL(url).host) return@let
            if (clock() < b.until && b.authed == hasToken()) throw b.error
            blocked = null
        }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = true; c.connectTimeout = 10_000; c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            authorize(c)
            if (prev?.etag != null) c.setRequestProperty("If-None-Match", prev.etag)
            val code = c.responseCode
            noteQuota(c)
            val now = clock()
            if (code == 304 && prev != null) { RemoteCache.touch(url, now); rd?.saw(now); return prev.body }
            if (code !in 200..299) throw failure(c, code, url)
            val body = c.inputStream.bufferedReader().use { it.readText() }
            RemoteCache.put(url, c.getHeaderField("ETag"), body, now)
            rd?.saw(now)
            return body
        } finally { c.disconnect() }
    }

    private fun failure(c: HttpURLConnection, code: Int, url: String): SourceResolver.HttpStatus {
        val why = runCatching { JSONObject(c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()).optString("message") }.getOrNull()?.takeIf { it.isNotEmpty() }
        val quota = code == 429 || code == 403 && (c.getHeaderField("Retry-After") != null || c.getHeaderField("X-RateLimit-Remaining") == "0")
        val e = SourceResolver.HttpStatus(code, url, if (why == null) "HTTP $code from $url" else "HTTP $code from $url — $why", quota,
            c.getHeaderField("X-RateLimit-Reset")?.toLongOrNull())
        if (quota && e.resetEpoch != null && e.resetEpoch > clock()) blocked = Blocked(e.resetEpoch, lastAuthed, e, URL(url).host)
        return e
    }

    /** The error lines of one job's log, streamed; throws when GitHub will not serve the log to this reader (it needs a token). */
    fun jobLogErrors(jobId: Long, max: Int = 12): List<String> {
        logErrorsViaProxy(jobId, max)?.let { return it }
        val c = URL("$API/actions/jobs/$jobId/logs").openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = true; c.connectTimeout = 10_000; c.readTimeout = 30_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            authorize(c)
            val code = c.responseCode
            noteQuota(c)
            if (code !in 200..299) throw failure(c, code, "$API/actions/jobs/$jobId/logs")
            return c.inputStream.bufferedReader().useLines { errorLines(it, max) }
        } finally { c.disconnect() }
    }

    /** The failure annotations of one job (public): the lines the workflow itself raised as errors. */
    fun jobAnnotations(jobId: Long): List<String> {
        val a = JSONArray(get("$API/check-runs/$jobId/annotations?per_page=30"))
        return (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.takeIf { it.optString("annotation_level") == "failure" }?.let {
                val at = it.optString("path").takeIf { p -> p.isNotEmpty() && p != ".github" }?.let { p -> "$p:${it.optInt("start_line")} " }.orEmpty()
                at + it.optString("message").lineSequence().firstOrNull().orEmpty()
            }
        }
    }

    fun jobs(runId: Long): List<Job> = parseJobs(get("$API/actions/runs/$runId/jobs?per_page=100"))

    /** Runs in [status] ("queued" or "in_progress"), newest first, across every workflow. */
    fun runsByStatus(status: String): List<Run> = parseRuns(get("$API/actions/runs?status=$status&per_page=100"))

    /** The latest runs of every workflow, [page] of 100, newest first. */
    fun recentRuns(page: Int = 1): List<Run> = parseRuns(get("$API/actions/runs?per_page=100&page=$page"))

    /** [page] of one workflow file's runs (newest first), [perPage] each; the Builds "Load more" of a filtered list. */
    fun workflowRunsPage(file: String, page: Int, perPage: Int = 50): List<Run> = parseRuns(get("$API/actions/workflows/$file/runs?per_page=$perPage&page=$page"))

    /** [known] followed by the runs of [page] it does not hold yet (by id): what a "Load more" appends, newest first stays. */
    fun appendPage(known: List<Run>, page: List<Run>): List<Run> {
        val have = known.mapTo(HashSet()) { it.id }
        return known + page.filter { have.add(it.id) }
    }

    /** The newest [count] runs of one workflow file. */
    fun workflowRuns(file: String, count: Int = 1): List<Run> = parseRuns(get("$API/actions/workflows/$file/runs?per_page=$count"))

    /** The latest run and the latest successful run of ONE Ship workflow on main; [ok] is null when none ever succeeded, [latest] null when it never ran. */
    class ShipRuns(val latest: Run?, val ok: Run?)

    fun shipLatestUrl(file: String) = "$API/actions/workflows/$file/runs?branch=main&per_page=1"
    fun shipOkUrl(file: String) = "$API/actions/workflows/$file/runs?branch=main&status=success&per_page=1"

    /**
     * #2141 an app's own Ship status, independent of every other workflow's noise (the repo-wide list is only the last runs of all workflows).
     * Latest = ?per_page=1; last successful = ?status=success&per_page=1, skipped (one request less) when the latest run is itself a success.
     */
    fun shipRuns(file: String): ShipRuns {
        val latest = parseRuns(get(shipLatestUrl(file))).firstOrNull() ?: return ShipRuns(null, null)
        if (latest.status == "completed" && latest.conclusion == "success") return ShipRuns(latest, latest)
        return ShipRuns(latest, parseRuns(get(shipOkUrl(file))).firstOrNull())
    }

    // ── #2140 P6 the fleet git-proxy: the leg tried FIRST for the lists it has routes for ─────────────────────────────────────────

    /**
     * The fleet git-proxy's repo root (git-proxy-api: GET /git/repos/{owner}/{repo}/commits and /runs, per_page 1..50, the fleet bearer), from the host:
     * [FeedViewer.proxyRepoBase], i.e. the `proxy` url the feed declaration already carries (no host is named in this file; the declaration is the one
     * place the fleet's endpoints live). Blank = the declaration names no proxy for this repo. A test points it at a fake.
     */
    @Volatile var proxyBase: () -> String = { "" }
    /** The proxy's own page-size ceiling (runtime.feeds.max_per_page): a bigger page cannot be served by it. */
    const val PROXY_MAX_PER_PAGE = 50
    /** The fleet bearer, from the host (the same one the feeds send, [FeedViewer.fleetBearer]); read per request, sent ONLY to [proxyBase], never to GitHub. */
    @Volatile var proxyBearer: () -> String = { FeedViewer.fleetBearer() }

    /**
     * Why the proxy cannot carry a read (null = it can). Routes it HAS: the first page of the commit list with no path filter; the runs list with
     * its status / workflow / branch / page filters (page sizes up to 100 are two proxy pages of 50); the jobs of a run; the contents of a path
     * (the Files tree and a file's preview); a job's log. Routes it has NOT: commit detail and check-run annotations. A read answered by GitHub
     * says so here instead of pretending to be proxied.
     */
    fun proxyRoute(kind: String, path: String? = null, page: Int = 1, perPage: Int = 30): String? = when {
        kind == "runs" -> if (perPage in 1..PROXY_MAX_PER_PAGE || perPage % PROXY_MAX_PER_PAGE == 0 && perPage > 0) null
            else "the git-proxy serves runs in pages of at most $PROXY_MAX_PER_PAGE rows"
        kind == "jobs" || kind == "logs" || kind == "contents" -> null
        kind != "commits" -> "the git-proxy has no $kind route"
        !path.isNullOrEmpty() -> "the git-proxy does not filter commits by path"
        page != 1 -> "the git-proxy has no page parameter for commits"
        perPage !in 1..PROXY_MAX_PER_PAGE -> "the git-proxy serves at most $PROXY_MAX_PER_PAGE rows"
        else -> null
    }

    /** The proxy's commits answer ({repo, commits:[{sha,message,author,date,html_url}]}) in GitHub's own list shape, so one parser ([parseCommits]) and one cache entry serve both legs. */
    fun proxyCommitsAsGithub(body: String): String {
        val a = JSONObject(body).optJSONArray("commits") ?: throw IOException("the git-proxy answered without its commits list")
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val c = a.optJSONObject(i) ?: continue
            out.put(JSONObject().put("sha", c.str("sha")).put("html_url", c.str("html_url"))
                .put("commit", JSONObject().put("message", c.str("message")).put("author", JSONObject().put("name", c.str("author")).put("date", c.str("date")))))
        }
        return out.toString()
    }

    /** Which leg answered the last commit list, and why the proxy was passed over; "" before any read. Never carries the bearer. */
    @Volatile var lastCommitsLeg: String = ""
    private val legs = ConcurrentHashMap<String, String>()
    private fun leg(kind: String, text: String) { legs[kind] = text; if (kind == "commits") lastCommitsLeg = text }
    /** Which leg answered the last read of [kind] (commits, runs, jobs, contents, logs): "fleet git-proxy" or "GitHub (why)"; "" before any read. */
    fun routeLine(kind: String = "commits"): String = if (kind == "commits") lastCommitsLeg else legs[kind].orEmpty()

    /** The proxy's repo root and the fleet bearer, or null (with the leg line of [kind] saying why GitHub is asked directly). The bearer is read here and nowhere else. */
    private fun proxyEndpoint(kind: String): Pair<String, String>? {
        val bearer = runCatching { proxyBearer() }.getOrDefault("").trim()
        if (bearer.isEmpty()) { leg(kind, "GitHub (not signed in to the fleet, so the git-proxy was not asked)"); return null }
        val base = runCatching { proxyBase() }.getOrDefault("").trim().trimEnd('/')
        if (base.isEmpty() || !base.endsWith("/$REPO")) { leg(kind, "GitHub (the feed declaration names no git-proxy for this repo)"); return null }
        return base to bearer
    }

    private fun proxyGet(url: String, bearer: String): String =
        SourceResolver.getBody(url, mapOf("Authorization" to "Bearer $bearer")) ?: throw SourceResolver.HttpStatus(404, url, "HTTP 404 from $url")

    internal fun commitsViaProxy(perPage: Int): String? {
        val (base, bearer) = proxyEndpoint("commits") ?: return null
        val url = "$base/commits?per_page=$perPage"
        val rd = current.get()
        if (rd?.cacheOnly == true) return null   // the cache holds the answer under GitHub's url (written below), so a cache-only read goes to [get]
        return try {
            val body = proxyCommitsAsGithub(proxyGet(url, bearer))
            val now = clock()
            RemoteCache.put(githubCommitsUrl(perPage, 1, null), null, body, now); rd?.saw(now)
            leg("commits", "fleet git-proxy")
            body
        } catch (e: Exception) {
            leg("commits", "GitHub (fleet git-proxy failed: ${FeedViewer.explain(e).take(160)})")
            null
        }
    }

    /** One GitHub API read, mapped onto the proxy: the kind, the proxy urls (relative to the repo root) and how to turn the answers into GitHub's own body. */
    internal class ProxyPlan(val kind: String, val paths: List<String>, val toGithub: (List<String>) -> String)

    private fun qs(url: String): Map<String, String> = url.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate {
        java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
    }
    private fun q(v: String) = java.net.URLEncoder.encode(v, "UTF-8")

    /** GitHub's runs list from the proxy's page(s): the proxy's `started_at` is GitHub's `run_started_at`. */
    internal fun proxyRunsAsGithub(bodies: List<String>): String {
        val out = JSONArray()
        for (b in bodies) {
            val a = JSONObject(b).optJSONArray("runs") ?: throw IOException("the git-proxy answered without its runs list")
            for (i in 0 until a.length()) {
                val r = a.optJSONObject(i) ?: continue
                if (r.has("started_at")) r.put("run_started_at", r.get("started_at"))
                out.put(r)
            }
        }
        return JSONObject().put("total_count", out.length()).put("workflow_runs", out).toString()
    }

    /** GitHub's contents body from the proxy's: a directory is GitHub's array of entries, a file the object itself (parseTree / parseFile read the same keys). */
    internal fun proxyContentsAsGithub(body: String): String {
        val o = JSONObject(body)
        if (o.optString("type") != "dir") return body
        return (o.optJSONArray("entries") ?: JSONArray()).toString()
    }

    /** The proxy route for a GitHub API url this reader builds, or a [String] reason when it has none. */
    internal fun proxyPlan(url: String): Any {
        val root = "$API/"
        if (!url.startsWith(root)) return "not a read of $REPO"
        val rest = url.removePrefix(root); val path = rest.substringBefore('?'); val p = qs(rest)
        val runsOf = Regex("^actions/(?:workflows/([^/]+)/)?runs$").matchEntire(path)
        val jobsOf = Regex("^actions/runs/([0-9]+)/jobs$").matchEntire(path)
        return when {
            runsOf != null -> {
                val per = p["per_page"]?.toIntOrNull() ?: 30; val page = p["page"]?.toIntOrNull() ?: 1
                proxyRoute("runs", null, page, per)?.let { return it }
                val step = minOf(per, PROXY_MAX_PER_PAGE); val k = per / step
                val f = buildString {
                    runsOf.groupValues[1].takeIf { it.isNotEmpty() }?.let { append("&workflow=").append(q(java.net.URLDecoder.decode(it, "UTF-8"))) }
                    p["branch"]?.let { append("&branch=").append(q(it)) }
                    p["status"]?.let { append("&status=").append(q(it)) }
                }
                ProxyPlan("runs", (0 until k).map { i -> "runs?per_page=$step&page=${(page - 1) * k + i + 1}$f" }, ::proxyRunsAsGithub)
            }
            jobsOf != null -> ProxyPlan("jobs", listOf("runs/${jobsOf.groupValues[1]}/jobs")) { it.single() }
            path.startsWith("contents") -> {
                val sub = path.removePrefix("contents").trimStart('/').split('/').filter { it.isNotEmpty() }.joinToString("/") { java.net.URLDecoder.decode(it, "UTF-8") }
                ProxyPlan("contents", listOf("contents?path=${q(sub)}" + (p["ref"]?.let { "&ref=${q(it)}" } ?: "")), { proxyContentsAsGithub(it.single()) })
            }
            else -> "the git-proxy has no route for ${path.substringBefore('/')}"
        }
    }

    /** The GitHub-shaped answer to [url] from the git-proxy, or null (the leg line of its kind says why GitHub is asked instead). Never throws: the proxy is an optimisation. */
    private fun viaProxy(url: String): String? {
        val plan = proxyPlan(url)
        if (plan !is ProxyPlan) {
            val kind = Regex("^actions/(?:workflows/[^/]+/)?runs$").let { if (it.matches(url.removePrefix("$API/").substringBefore('?'))) "runs" else "other" }
            if (kind != "other") leg(kind, "GitHub ($plan)")
            return null
        }
        val (base, bearer) = proxyEndpoint(plan.kind) ?: return null
        return try {
            val body = plan.toGithub(plan.paths.map { proxyGet("$base/$it", bearer) })
            leg(plan.kind, "fleet git-proxy")
            body
        } catch (e: Exception) {
            leg(plan.kind, "GitHub (fleet git-proxy failed: ${FeedViewer.explain(e).take(160)})")
            null
        }
    }

    /** The error lines of one job's log from the git-proxy's log route (the tail it keeps, scrubbed of secrets), or null when the proxy cannot serve it. */
    private fun logErrorsViaProxy(jobId: Long, max: Int): List<String>? {
        val (base, bearer) = proxyEndpoint("logs") ?: return null
        val url = "$base/jobs/$jobId/logs"
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.instanceFollowRedirects = true; c.connectTimeout = 10_000; c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer $bearer")
            val code = c.responseCode
            if (code !in 200..299) throw SourceResolver.HttpStatus(code, url, "HTTP $code from $url")
            val lines = c.inputStream.bufferedReader().useLines { errorLines(it, max) }
            leg("logs", "fleet git-proxy")
            lines
        } catch (e: Exception) {
            leg("logs", "GitHub (fleet git-proxy failed: ${FeedViewer.explain(e).take(160)})")
            null
        } finally { c.disconnect() }
    }

    private fun githubCommitsUrl(perPage: Int, page: Int, path: String?) =
        "$API/commits?per_page=$perPage&page=$page" + if (path.isNullOrEmpty()) "" else "&path=" + java.net.URLEncoder.encode(path, "UTF-8")

    /** The commit list: the fleet git-proxy first where it has the route ([proxyRoute]), GitHub otherwise and on any proxy failure (the proxy is an optimisation, never a dependency). */
    fun commits(path: String?, page: Int, perPage: Int = 30): List<Commit> {
        val why = proxyRoute("commits", path, page, perPage)
        if (why != null) { lastCommitsLeg = "GitHub ($why)"; return parseCommits(get(githubCommitsUrl(perPage, page, path))) }
        commitsViaProxy(perPage)?.let { return parseCommits(it) }
        return parseCommits(get(githubCommitsUrl(perPage, page, path)))
    }

    fun commitDetail(sha: String): CommitDetail = parseCommitDetail(get("$API/commits/$sha"))

    private fun enc(path: String) = path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    fun tree(path: String): List<TreeEntry> = parseTree(get("$API/contents/${enc(path)}?ref=main"))

    fun file(path: String): FilePreview = parseFile(get("$API/contents/${enc(path)}?ref=main"))

    private val aboutCache = ConcurrentHashMap<String, Pair<Long, AboutBuild>>()
    private const val ABOUT_TTL_S = 600L

    /** The About card's answer for a Ship workflow: its last successful run's two figures. Cached ten minutes; an error is not cached. */
    fun aboutBuild(file: String, now: Long = System.currentTimeMillis() / 1000): AboutBuild {
        aboutCache[file]?.takeIf { now - it.first < ABOUT_TTL_S }?.let { return it.second }
        val runs = try { parseRuns(get("$API/actions/workflows/$file/runs?status=success&per_page=5")) }
        catch (e: SourceResolver.HttpStatus) { if (e.code == 404) return AboutBuild.NoWorkflow else throw e }
        val run = lastSuccessful(runs)
        val result = if (run == null) AboutBuild.NoSuccess
        else buildTimes(run, jobs(run.id))?.let { AboutBuild.Ok(it) } ?: AboutBuild.NoTimes(run)
        aboutCache[file] = now to result
        return result
    }
}
