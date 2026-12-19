package com.diegonmarcos.superapp.updater.report

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * #2149 P4 THE ONE MODEL of what Cloud Store reports about its per-app install state and of what Cloud C3 reads back, so the two apps cannot show
 * different truths: both link libs:updater and use these types, the JSON writer, the reader and the one-line texts below. Cloud Store builds a [Report]
 * from its real sources ([derive]: the update check, the job board, the APK cache, the PackageInstaller result, the installed versionCode) and POSTs it
 * to cloudy-c3-api (`POST /stores/phone/<host>/state`, mesh first with no bearer, the public route with the fleet bearer); Cloud C3 reads
 * `GET /stores/phone/<host>/state` ([parse]) and draws the factory floor's Fetch, Download, Install and Verify from it. [parity] compares a local report
 * with what the API holds, so a disagreement is named, never shown as two truths.
 *
 *  - Fetch    = Cloud Store's own update check of the app (the real Fetch step of a phone host).
 *  - Download = the engine's progress with size, or the cached APK, or an interrupted partial.
 *  - Install  = the real PackageInstaller result (status code and Android's message), or the install-stage note.
 *  - Verify   = installed versionCode == built versionCode (a comparison, never a claim): [verifyOf].
 * Times are unix SECONDS. A figure no source gave is null, never 0.
 */
object PhoneStoreReport {
    const val SCHEMA = 1
    const val REPORTER = "cloud-store"
    const val HEARTBEAT_S = 600L

    val FETCH = listOf("unknown", "checking", "ok", "error")
    val DOWNLOAD = listOf("none", "waiting", "queued", "downloading", "cached", "failed")
    val INSTALL = listOf("none", "ready", "installing", "handed_off", "installed", "failed")
    val VERIFY = listOf("unknown", "ok", "mismatch")

    data class Fetch(val state: String, val at: Long? = null, val detail: String? = null)
    data class Download(val state: String, val percent: Int = 0, val bytesDone: Long = 0, val bytesTotal: Long = 0, val sizeBytes: Long? = null, val at: Long? = null, val detail: String? = null)
    data class Install(val state: String, val at: Long? = null, val detail: String? = null, val resultCode: Int? = null, val result: String? = null)
    data class Verify(val state: String, val installedVersionCode: Long? = null, val builtVersionCode: Long? = null, val at: Long? = null)
    data class App(
        val id: String, val name: String, val pkg: String,
        val builtVersionCode: Long?, val builtVersionName: String?, val builtSha12: String?, val builtSizeBytes: Long?,
        val installedVersionCode: Long?, val installedVersionName: String?,
        val fetch: Fetch, val download: Download, val install: Install, val verify: Verify,
    )
    data class Check(val state: String, val at: Long? = null, val detail: String? = null, val appsChecked: Int = 0)
    /** [receivedAt], [ageS] and [stale] are set only on a report read back from the API. */
    data class Report(
        val host: String, val model: String?, val generatedAt: Long, val heartbeatS: Long, val check: Check, val apps: List<App>,
        val reporterVersion: String = "", val receivedAt: Long? = null, val ageS: Long? = null, val stale: Boolean = false,
    )

    // ── Verify: the comparison ──────────────────────────────────────────

    fun verifyOf(installed: Long?, built: Long?): String = when {
        installed == null || built == null -> "unknown"
        installed == built -> "ok"
        else -> "mismatch"
    }

    // ── derive: one app's four stages from what the phone knows ─────────

    /** What the update check ([Fleet.status]) said about the app. */
    enum class Remote { UNCHECKED, CHECKING, INSTALLED, UPDATE_AVAILABLE, MISSING, BLOCKED, ERROR }
    /** The job board's phase of the app's row, if any. */
    enum class Job { NONE, QUEUED, DOWNLOADING, VERIFYING, INSTALLING, DONE, FAILED }

    /** PackageInstaller's last terminal answer for the app: [status] is PackageInstaller.STATUS_* (0 success, -1 pending user action, >0 failures). */
    data class InstallerResult(val status: Int, val message: String, val at: Long)

    /** Everything [derive] reads; the Android collector (libs:appstore StorePhoneReporter) fills it from the real sources. Times are unix seconds. */
    data class Inputs(
        val id: String, val name: String, val pkg: String,
        val remote: Remote = Remote.UNCHECKED, val remoteDetail: String? = null, val checkedAt: Long? = null,
        val remoteVersionName: String? = null, val remoteSha12: String? = null, val remoteBytes: Long = 0,
        val installedCode: Long? = null, val installedName: String? = null,
        val cachedCode: Long? = null, val jobCode: Long? = null, val cachedBytes: Long = 0, val cachedAt: Long? = null, val partialBytes: Long = 0,
        val job: Job = Job.NONE, val jobBytes: Long = 0, val jobTotal: Long = 0, val jobPercent: Int = -1, val jobReason: String = "", val jobStage: String = "",
        val downloadNote: String? = null, val downloadNoteAt: Long? = null, val installNote: String? = null, val installNoteAt: Long? = null,
        val installerResult: InstallerResult? = null,
    )

    fun derive(i: Inputs): App {
        // built: the versionCode of the build the phone should run. Known from the cached APK's own record, or equal to the installed one when the update check says the phone runs the published build.
        val builtCode = i.cachedCode ?: i.jobCode?.takeIf { it > 0 } ?: if (i.remote == Remote.INSTALLED) i.installedCode else null
        val size = i.remoteBytes.takeIf { it > 0 } ?: i.cachedBytes.takeIf { it > 0 }
        val fetch = when (i.remote) {
            Remote.UNCHECKED -> Fetch("unknown", null, "not checked yet")
            Remote.CHECKING -> Fetch("checking", i.checkedAt, "checking for a new build")
            Remote.ERROR -> Fetch("error", i.checkedAt, i.remoteDetail ?: "the check failed")
            Remote.UPDATE_AVAILABLE -> Fetch("ok", i.checkedAt, "update available")
            Remote.INSTALLED -> Fetch("ok", i.checkedAt, "up to date")
            Remote.MISSING -> Fetch("ok", i.checkedAt, "not installed, published")
            Remote.BLOCKED -> Fetch("ok", i.checkedAt, "not published")
        }
        val download = when {
            i.job == Job.DOWNLOADING || (i.job == Job.VERIFYING && i.jobStage == "downloading") -> {
                val pct = if (i.jobPercent >= 0) i.jobPercent else if (i.jobTotal > 0) (i.jobBytes * 100 / i.jobTotal).toInt() else 0
                Download("downloading", pct.coerceIn(0, 100), i.jobBytes, i.jobTotal, size, i.cachedAt, if (i.jobTotal <= 0) "size unknown" else null)
            }
            i.job == Job.QUEUED -> Download("queued", 0, 0, 0, size, null, "waiting for a download slot")
            i.job == Job.FAILED && i.jobStage != "installing" -> Download("failed", 0, i.jobBytes, i.jobTotal, size, i.downloadNoteAt, i.jobReason.ifBlank { i.downloadNote })
            i.downloadNote != null && i.cachedBytes <= 0 -> Download("failed", 0, i.partialBytes, 0, size, i.downloadNoteAt, i.downloadNote)
            i.cachedBytes > 0 -> Download("cached", 100, i.cachedBytes, i.cachedBytes, i.cachedBytes, i.cachedAt, "APK cached, sha256 verified at download")
            i.partialBytes > 0 -> Download("waiting", if (size != null && size > 0) (i.partialBytes * 100 / size).toInt().coerceIn(0, 99) else 0, i.partialBytes, size ?: 0, size, null, "interrupted: Download resumes")
            else -> Download("none", 0, 0, 0, size, null, null)
        }
        val r = i.installerResult
        val atBuilt = i.installedCode != null && builtCode != null && i.installedCode == builtCode
        val install = when {
            i.job == Job.INSTALLING || (i.job == Job.VERIFYING && i.jobStage == "installing") -> Install("installing", null, "installing from the cache")
            r != null && r.status == PENDING_USER_ACTION -> Install("handed_off", r.at, "waiting for the system confirmation: ${r.message}".take(300), r.status, r.message.take(300))
            r != null && r.status > 0 && !atBuilt -> Install("failed", r.at, "the installer refused: ${r.message}".take(300), r.status, r.message.take(300))
            i.installNote != null -> Install("failed", i.installNoteAt, i.installNote.take(300), r?.status, r?.message?.take(300))
            atBuilt -> Install("installed", r?.takeIf { it.status == SUCCESS }?.at, "installed ${i.installedName ?: ""}".trim(), r?.takeIf { it.status == SUCCESS }?.status, r?.takeIf { it.status == SUCCESS }?.message?.take(300))
            i.cachedBytes > 0 -> Install("ready", null, "cached, ready to install")
            else -> Install("none")
        }
        val vs = verifyOf(i.installedCode, builtCode)
        return App(i.id, i.name, i.pkg, builtCode, i.remoteVersionName, i.remoteSha12, size, i.installedCode, i.installedName, fetch, download, install,
            Verify(vs, i.installedCode, builtCode, if (vs == "ok") install.at else null))
    }

    /** Set by the host that reports (Cloud Store): called with the Android Context (an Any here, so this file is shared with the wasm page) and the package when PackageInstaller's terminal result for it was stored ([com.diegonmarcos.superapp.updater.cache.ApkCache.installerResult]). */
    var onInstallerResult: ((Any, String) -> Unit)? = null

    const val SUCCESS = 0
    const val PENDING_USER_ACTION = -1

    /** The whole-phone check line: the newest check time, an error if any app's check failed. */
    fun checkOf(apps: List<App>, checking: Boolean): Check {
        val errors = apps.filter { it.fetch.state == "error" }
        val at = apps.mapNotNull { it.fetch.at }.maxOrNull()
        val state = when {
            checking -> "checking"
            apps.isEmpty() || apps.all { it.fetch.state == "unknown" } -> "unknown"
            errors.isNotEmpty() && errors.size == apps.count { it.fetch.state != "unknown" } -> "error"
            else -> "ok"
        }
        val detail = when {
            errors.isNotEmpty() -> "${errors.size} of ${apps.size} checks failed: ${errors.first().fetch.detail.orEmpty()}".take(500)
            else -> null
        }
        return Check(state, at, detail, apps.count { it.fetch.state != "unknown" })
    }

    // ── JSON: the API's schema (code/shared/libs/phone-store.ts) ────────

    fun toJson(r: Report): String = buildJsonObject {
        put("schema", SCHEMA); put("host", r.host); put("reporter", REPORTER); put("reporter_version", r.reporterVersion.ifBlank { "0" })
        put("model", r.model); put("generated_at", r.generatedAt); put("heartbeat_s", r.heartbeatS)
        put("check", buildJsonObject { put("state", r.check.state); put("at", r.check.at); put("detail", r.check.detail); put("apps_checked", r.check.appsChecked) })
        put("apps", buildJsonArray { r.apps.forEach { add(appJson(it)) } })
    }.toString()

    private fun appJson(a: App): JsonObject = buildJsonObject {
        put("id", a.id); put("name", a.name); put("pkg", a.pkg)
        put("built", buildJsonObject { put("version_code", a.builtVersionCode); put("version_name", a.builtVersionName); put("sha12", a.builtSha12); put("size_bytes", a.builtSizeBytes) })
        put("installed", buildJsonObject { put("version_code", a.installedVersionCode); put("version_name", a.installedVersionName) })
        put("fetch", buildJsonObject { put("state", a.fetch.state); put("at", a.fetch.at); put("detail", a.fetch.detail) })
        put("download", buildJsonObject {
            put("state", a.download.state); put("percent", a.download.percent); put("bytes_done", a.download.bytesDone); put("bytes_total", a.download.bytesTotal)
            put("size_bytes", a.download.sizeBytes); put("at", a.download.at); put("detail", a.download.detail)
        })
        put("install", buildJsonObject { put("state", a.install.state); put("at", a.install.at); put("detail", a.install.detail); put("result_code", a.install.resultCode); put("result", a.install.result) })
        put("verify", buildJsonObject { put("state", a.verify.state); put("installed_version_code", a.verify.installedVersionCode); put("built_version_code", a.verify.builtVersionCode); put("at", a.verify.at) })
    }

    private fun JsonObject.obj(k: String): JsonObject? = (this[k] as? JsonObject)
    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    private fun JsonObject.i(k: String): Int? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
    private fun JsonObject.b(k: String): Boolean? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    /** Null when [text] is not a phone report or a /stores/phone/<host>/state answer. */
    fun parse(text: String): Report? = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val host = o.s("host") ?: return null
        val check = o.obj("check")
        val apps = (o["apps"] as? JsonArray ?: return null).map { e ->
            val a = e.jsonObject
            val built = a.obj("built"); val inst = a.obj("installed"); val f = a.obj("fetch"); val d = a.obj("download"); val ins = a.obj("install"); val v = a.obj("verify")
            App(
                a.s("id") ?: return null, a.s("name") ?: a.s("id")!!, a.s("pkg") ?: "",
                built?.l("version_code"), built?.s("version_name"), built?.s("sha12"), built?.l("size_bytes"), inst?.l("version_code"), inst?.s("version_name"),
                Fetch(f?.s("state") ?: "unknown", f?.l("at"), f?.s("detail")),
                Download(d?.s("state") ?: "none", d?.i("percent") ?: 0, d?.l("bytes_done") ?: 0, d?.l("bytes_total") ?: 0, d?.l("size_bytes"), d?.l("at"), d?.s("detail")),
                Install(ins?.s("state") ?: "none", ins?.l("at"), ins?.s("detail"), ins?.i("result_code"), ins?.s("result")),
                Verify(v?.s("state") ?: "unknown", v?.l("installed_version_code"), v?.l("built_version_code"), v?.l("at")),
            )
        }
        Report(host, o.s("model"), o.l("generated_at") ?: 0, o.l("heartbeat_s") ?: HEARTBEAT_S,
            Check(check?.s("state") ?: "unknown", check?.l("at"), check?.s("detail"), check?.i("apps_checked") ?: 0), apps,
            o.s("reporter_version").orEmpty(), o.l("received_at"), o.l("age_s"), o.b("stale") ?: false)
    }.getOrNull()

    // ── the texts both apps show (one wording) ──────────────────────────

    /** `%.1f` (US locale, half up on the printed digit), without java.util.Locale so the file is wasm-pure. */
    private fun oneDecimal(v: Double): String { val t = kotlin.math.floor(v * 10 + 0.5).toLong(); return (t / 10).toString() + "." + (t % 10) }

    fun human(b: Long): String = when {
        b >= 1L shl 30 -> oneDecimal(b / (1L shl 30).toDouble()) + " GB"
        b >= 1L shl 20 -> oneDecimal(b / (1L shl 20).toDouble()) + " MB"
        b >= 1024 -> oneDecimal(b / 1024.0) + " kB"
        else -> "$b B"
    }

    fun fetchText(f: Fetch): String = when (f.state) {
        "unknown" -> "not checked yet"
        "checking" -> "checking for a new build"
        "error" -> "check failed: ${f.detail.orEmpty()}"
        else -> f.detail ?: "checked"
    }

    fun downloadText(d: Download): String = when (d.state) {
        "downloading" -> if (d.bytesTotal > 0) "downloading ${d.percent}%  ${human(d.bytesDone)} of ${human(d.bytesTotal)}" else "downloading  ${human(d.bytesDone)}, size unknown"
        "queued" -> "queued: ${d.detail ?: "waiting for a slot"}"
        "waiting" -> "${d.detail ?: "waiting"}  ${human(d.bytesDone)} kept"
        "cached" -> "cached ${human(d.bytesDone)}"
        "failed" -> "failed: ${d.detail.orEmpty()}"
        else -> "nothing to download" + (d.sizeBytes?.let { " (${human(it)} when needed)" } ?: "")
    }

    fun installText(i: Install): String = when (i.state) {
        "installing" -> "installing"
        "handed_off" -> "waiting for the system installer: ${i.result ?: i.detail.orEmpty()}"
        "installed" -> i.detail ?: "installed"
        "failed" -> "failed" + (i.resultCode?.let { " (installer status $it)" } ?: "") + ": ${i.result ?: i.detail.orEmpty()}"
        "ready" -> "cached, ready to install"
        else -> "nothing to install"
    }

    fun verifyText(v: Verify): String = when (v.state) {
        "ok" -> "installed versionCode ${v.installedVersionCode} = built ${v.builtVersionCode}"
        "mismatch" -> "installed versionCode ${v.installedVersionCode} is not built ${v.builtVersionCode}"
        else -> "unknown: installed ${v.installedVersionCode ?: "?"}, built ${v.builtVersionCode ?: "?"}"
    }

    // ── parity: what this phone says vs what the API holds ──────────────

    /** The differences between a local report and the one the API serves; empty = the same truth. Compares what a person reads: the four stage states, progress, the installer result and both versionCodes. */
    fun parity(local: Report, remote: Report): List<String> {
        val out = mutableListOf<String>()
        val l = local.apps.associateBy { it.id }; val r = remote.apps.associateBy { it.id }
        (l.keys - r.keys).sorted().forEach { out += "$it: on the phone, not in the API" }
        (r.keys - l.keys).sorted().forEach { out += "$it: in the API, not on the phone" }
        for (id in l.keys.intersect(r.keys).sorted()) {
            val a = l.getValue(id); val b = r.getValue(id)
            fun cmp(what: String, x: Any?, y: Any?) { if (x != y) out += "$id $what: phone $x, API $y" }
            cmp("fetch", a.fetch.state, b.fetch.state); cmp("download", a.download.state, b.download.state); cmp("download percent", a.download.percent, b.download.percent)
            cmp("install", a.install.state, b.install.state); cmp("install result", a.install.resultCode, b.install.resultCode)
            cmp("verify", a.verify.state, b.verify.state); cmp("installed versionCode", a.installedVersionCode, b.installedVersionCode); cmp("built versionCode", a.builtVersionCode, b.builtVersionCode)
        }
        return out
    }

    /** Which declared host a phone is, from its model: the declared prefixes per host (data/fleet/appstore-report.json); the first whose prefix the model starts with. Null when none matches. */
    fun hostOf(model: String, byPrefix: Map<String, List<String>>): String? {
        val m = model.trim().uppercase()
        return byPrefix.entries.firstOrNull { (_, prefixes) -> prefixes.any { m.startsWith(it.uppercase()) } }?.key
    }
}
