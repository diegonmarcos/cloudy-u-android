package com.diegonmarcos.superapp.appstore

import android.content.Context
import android.os.Build
import android.util.Log
import com.diegonmarcos.superapp.updater.Fleet
import com.diegonmarcos.superapp.updater.cache.ApkCache
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * #2149 P4 Cloud Store REPORTS its per-app install state to the c3 API, so Cloud C3's Stores factory floor shows real phone stages instead of "not reported"
 * and the two apps show the same truth (both use [PhoneStoreReport]). Per app: Fetch = this app's own update check ([StoreChecks]), Download = the engine's
 * progress with size or the cached APK, Install = PackageInstaller's real result ([ApkCache.installerResult]) or the install note, Verify = installed
 * versionCode == built versionCode.
 *
 * Mesh first with NO bearer (the API trusts the WireGuard source), then the public c3-pvt route with the fleet bearer ([FeedViewer.fleetBearer], the only leg
 * that gets one); the bases, the path and the model-to-host table are the served dataset `appstore-report` ([DATASET]), never baked in the
 * APK. Nothing is reported while the dataset is not served on this device. A report goes out on a change (debounced), after the periodic fleet pass and as a
 * heartbeat ([PhoneStoreReport.HEARTBEAT_S]); an unchanged report inside the heartbeat is not re-sent. After each accepted report the answer is read back
 * and compared with what was sent ([PhoneStoreReport.parity]): [lastParity] is empty when both sides hold the same truth.
 */
object StorePhoneReporter {
    private const val TAG = "Store/Report"
    const val DATASET = "appstore-report"
    /** Changes arriving within this window go out as ONE report. */
    private const val DEBOUNCE_S = 5L

    class Base(val url: String, val bearer: Boolean)
    class Decl(val path: String, val bases: List<Base>, val connectMs: Int, val readMs: Int, val hosts: Map<String, List<String>>)

    /** Pure: the dataset text. `path` holds `{host}`. */
    fun parseDecl(text: String): Decl {
        val o = JSONObject(text)
        val a = o.getJSONArray("bases")
        val h = o.optJSONObject("hosts")
        val hosts = LinkedHashMap<String, List<String>>()
        if (h != null) for (k in h.keys()) hosts[k] = h.getJSONArray(k).let { arr -> (0 until arr.length()).map { arr.getString(it) } }
        return Decl(o.optString("path", "/stores/phone/{host}/state"),
            (0 until a.length()).map { a.getJSONObject(it).let { b -> Base(b.getString("url").trimEnd('/'), b.optBoolean("bearer")) } },
            o.optInt("connect_ms", 3000), o.optInt("read_ms", 15000), hosts)
    }

    /** Pure: the host id this phone reports as: the declared host whose model prefix matches, else the model as a slug (the API takes any `[a-z0-9-]` id). */
    fun hostFor(model: String, hosts: Map<String, List<String>>): String =
        PhoneStoreReport.hostOf(model, hosts) ?: model.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "android" }

    /** Pure: whether a report goes out now: it changed, or the heartbeat is due. [key] is the report without its time. */
    fun due(key: String, lastKey: String, lastSentMs: Long, nowMs: Long, heartbeatS: Long): Boolean = key != lastKey || nowMs - lastSentMs >= heartbeatS * 1000

    @Volatile var lastStatus: String = "never reported"
    @Volatile var lastParity: List<String>? = null
    @Volatile var lastReport: PhoneStoreReport.Report? = null
    @Volatile private var lastKey = ""
    @Volatile private var lastSentMs = 0L
    @Volatile private var pending = false
    @Volatile private var started = false

    private val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "store-phone-report").apply { isDaemon = true } }

    /** Arm the reporter in this process: on every job change, on PackageInstaller's results, and as a heartbeat. Idempotent. */
    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        StoreJobs.addObserver { request(app) }
        PhoneStoreReport.onInstallerResult = { c, _ -> request((c as android.content.Context).applicationContext, refresh = false) }
        exec.scheduleWithFixedDelay({ runCatching { send(app, refresh = true) } }, 30, PhoneStoreReport.HEARTBEAT_S, TimeUnit.SECONDS)
    }

    /** After the periodic fleet pass: its checks are fresh, report them now. */
    fun afterPass(ctx: Context) { start(ctx); request(ctx.applicationContext) }

    /** Ask for a report: coalesced, sent after the declared debounce. */
    fun request(ctx: Context, refresh: Boolean = false) {
        if (pending) return
        pending = true
        val app = ctx.applicationContext
        exec.schedule({ pending = false; runCatching { send(app, refresh) }.onFailure { lastStatus = "report failed: ${it.javaClass.simpleName}: ${it.message}"; Log.w(TAG, lastStatus) } }, DEBOUNCE_S, TimeUnit.SECONDS)
    }

    private fun decl(ctx: Context): Decl? = com.diegonmarcos.superapp.fleetdata.FleetData.get(ctx, DATASET) { parseDecl(it) }

    // ── collect ─────────────────────────────────────────────────────────

    private fun pkgs(app: Fleet.App) = listOfNotNull(app.pkg, app.altId)

    private fun installed(ctx: Context, app: Fleet.App): Pair<Long, String?>? = pkgs(app).firstNotNullOfOrNull { p ->
        runCatching {
            @Suppress("DEPRECATION") val pi = ctx.packageManager.getPackageInfo(p, 0)
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()) to pi.versionName
        }.getOrNull()
    }

    private fun phase(p: JobBoard.Phase) = when (p) {
        JobBoard.Phase.QUEUED -> PhoneStoreReport.Job.QUEUED
        JobBoard.Phase.DOWNLOADING -> PhoneStoreReport.Job.DOWNLOADING
        JobBoard.Phase.VERIFYING -> PhoneStoreReport.Job.VERIFYING
        JobBoard.Phase.INSTALLING -> PhoneStoreReport.Job.INSTALLING
        JobBoard.Phase.DONE -> PhoneStoreReport.Job.DONE
        JobBoard.Phase.FAILED -> PhoneStoreReport.Job.FAILED
        JobBoard.Phase.PAUSED -> PhoneStoreReport.Job.QUEUED   // #2337 the report has no paused word: still waiting
    }

    /** One app's inputs, read from the real sources. [refresh] runs the (TTL-gated) update check when none is stored; otherwise only the last answer is read. */
    internal fun inputs(ctx: Context, app: Fleet.App, refresh: Boolean): PhoneStoreReport.Inputs {
        var failure: String? = null
        val remote: Fleet.State? = try { if (refresh) StoreChecks.status(ctx, app, false) else StoreChecks.gate.peek(app.id) } catch (t: Throwable) { failure = t.message ?: t.javaClass.simpleName; null }
        val checking = StoreChecks.gate.running(app.id)
        val kind = when {
            failure != null -> PhoneStoreReport.Remote.ERROR
            remote is Fleet.State.Installed -> PhoneStoreReport.Remote.INSTALLED
            remote is Fleet.State.UpdateAvailable -> PhoneStoreReport.Remote.UPDATE_AVAILABLE
            remote is Fleet.State.Missing -> PhoneStoreReport.Remote.MISSING
            remote is Fleet.State.Blocked -> PhoneStoreReport.Remote.BLOCKED
            remote is Fleet.State.Error -> PhoneStoreReport.Remote.ERROR
            checking -> PhoneStoreReport.Remote.CHECKING
            else -> PhoneStoreReport.Remote.UNCHECKED
        }
        val detail = failure ?: (remote as? Fleet.State.Error)?.message
        val vname = (remote as? Fleet.State.Installed)?.versionName ?: (remote as? Fleet.State.UpdateAvailable)?.versionName
        val sha = (remote as? Fleet.State.Installed)?.sha12 ?: (remote as? Fleet.State.UpdateAvailable)?.remoteDigest12
        val inst = installed(ctx, app)
        val cached = runCatching { StoreStages.actionableFor(ctx, app, remote) }.getOrNull()
        val row = StoreJobs.board.row(app.pkg)
        val eng = StoreEngine.peek(app.id)?.takeIf { it.state.active }
        val note = ApkCache.noteOf(ctx, app.pkg)
        val res = ApkCache.installerResultOf(ctx, app.pkg)
        val job = when {
            row != null -> phase(row.phase)
            eng != null -> PhoneStoreReport.Job.DOWNLOADING
            else -> PhoneStoreReport.Job.NONE
        }
        val jobStage = when {
            row?.phase == JobBoard.Phase.INSTALLING -> "installing"
            row?.phase == JobBoard.Phase.FAILED -> if (note?.stage == ApkCache.STAGE_INSTALL) "installing" else "downloading"
            row != null || eng != null -> "downloading"
            else -> ""
        }
        return PhoneStoreReport.Inputs(
            id = app.id, name = app.label, pkg = app.pkg,
            remote = kind, remoteDetail = detail, checkedAt = StoreChecks.gate.stamp(app.id)?.div(1000),
            remoteVersionName = vname, remoteSha12 = sha, remoteBytes = remote?.bytes ?: 0L,
            installedCode = inst?.first, installedName = inst?.second,
            cachedCode = cached?.record?.versionCode, jobCode = eng?.versionCode, cachedBytes = cached?.bytes ?: 0L, cachedAt = cached?.modifiedAt?.div(1000),
            partialBytes = runCatching { StoreStages.partialBytes(ctx, app) }.getOrDefault(0L),
            job = job, jobBytes = eng?.bytes ?: row?.bytes ?: 0L, jobTotal = (eng?.total ?: row?.total ?: 0L).coerceAtLeast(0L),
            jobPercent = eng?.let { if (it.total > 0) (it.bytes * 100 / it.total).toInt() else -1 } ?: row?.percent ?: -1,
            jobReason = row?.reason.orEmpty(), jobStage = jobStage,
            downloadNote = note?.takeIf { it.stage == ApkCache.STAGE_DOWNLOAD }?.message, downloadNoteAt = note?.takeIf { it.stage == ApkCache.STAGE_DOWNLOAD }?.at?.div(1000),
            installNote = note?.takeIf { it.stage == ApkCache.STAGE_INSTALL }?.message, installNoteAt = note?.takeIf { it.stage == ApkCache.STAGE_INSTALL }?.at?.div(1000),
            installerResult = res?.let { PhoneStoreReport.InstallerResult(it.second, it.third, it.first) },
        )
    }

    /** The whole report of this phone now. */
    internal fun build(ctx: Context, decl: Decl, refresh: Boolean): PhoneStoreReport.Report {
        val fleet = Fleet.parse(BuildConfig.CONSTELLATION_FLEET_B64)
        val apps = fleet.map { PhoneStoreReport.derive(inputs(ctx, it, refresh)) }
        val model = Build.MODEL.orEmpty()
        val checking = fleet.any { StoreChecks.gate.running(it.id) }
        return PhoneStoreReport.Report(hostFor(model, decl.hosts), model, System.currentTimeMillis() / 1000, PhoneStoreReport.HEARTBEAT_S,
            PhoneStoreReport.checkOf(apps, checking), apps, reporterVersion = com.diegonmarcos.superapp.updater.BuildConfig.GIT_SHORT_SHA)
    }

    // ── send ────────────────────────────────────────────────────────────

    @Synchronized
    private fun send(ctx: Context, refresh: Boolean) {
        val d = decl(ctx) ?: run { lastStatus = "not reported: the dataset $DATASET is not served on this device yet"; return }
        val report = build(ctx, d, refresh)
        lastReport = report
        val key = PhoneStoreReport.toJson(report.copy(generatedAt = 0))
        val now = System.currentTimeMillis()
        if (!due(key, lastKey, lastSentMs, now, PhoneStoreReport.HEARTBEAT_S)) return
        val body = PhoneStoreReport.toJson(report)
        val path = d.path.replace("{host}", report.host)
        var failure: Exception? = null
        for (b in d.bases) {
            try {
                val bearer = if (b.bearer) runCatching { FeedViewer.fleetBearer() }.getOrDefault("").trim() else ""
                if (b.bearer && bearer.isEmpty()) throw IOException("no fleet bearer on this device")
                val code = http("POST", b.url + path, bearer, body, d.connectMs, d.readMs).first
                if (code !in 200..299) throw IOException("HTTP $code")
                lastKey = key; lastSentMs = now
                lastStatus = "reported ${report.apps.size} apps as ${report.host} via ${hostOf(b.url)}"
                Log.i(TAG, lastStatus)
                // read it back: both sides must hold the same truth
                val back = runCatching { http("GET", b.url + path, bearer, null, d.connectMs, d.readMs) }.getOrNull()
                val remote = back?.takeIf { it.first in 200..299 }?.second?.let { PhoneStoreReport.parse(it) }
                lastParity = if (remote == null) null else PhoneStoreReport.parity(report, remote)
                lastParity?.takeIf { it.isNotEmpty() }?.let { Log.w(TAG, "parity: ${it.take(5).joinToString("; ")}") }
                return
            } catch (e: Exception) {
                val tagged = IOException("${hostOf(b.url)}: ${e.javaClass.simpleName}: ${e.message.orEmpty()}")
                if (failure == null) failure = tagged else failure.addSuppressed(tagged)
            }
        }
        lastStatus = "report failed: ${failure?.message ?: "no base declared in $DATASET"}"
        Log.w(TAG, lastStatus)
    }

    private fun hostOf(url: String) = runCatching { URL(url).host }.getOrDefault(url)

    private fun http(method: String, url: String, bearer: String, body: String?, connectMs: Int, readMs: Int): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.instanceFollowRedirects = false; c.connectTimeout = connectMs; c.readTimeout = readMs
            c.setRequestProperty("Accept", "application/json")
            if (bearer.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return code to text.take(200_000)
        } finally { c.disconnect() }
    }

    /** The debug API's view ([StoreDebugApi] `store/report`): what was last built and sent, the status line and the parity result. */
    fun json(): JSONObject = JSONObject().put("ok", true).put("last_line", lastStatus)
        .put("host", lastReport?.host ?: JSONObject.NULL).put("apps", lastReport?.apps?.size ?: 0)
        .put("parity", lastParity?.let { p -> org.json.JSONArray(p) } ?: JSONObject.NULL)
        .put("sentAt", if (lastSentMs > 0) lastSentMs / 1000 else JSONObject.NULL)
}
