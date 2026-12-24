package com.diegonmarcos.superapp.updater

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2309 Installed against published, per constellation app. Published = the newest run of the public build-history log that carries a
 * versionCode (a publish), the same source the fleet MCP's phone.versions reads; installed = PackageManager. One small request for
 * the whole fleet, no APK hashing. Blocking: call off the main thread.
 */
object VersionPreflight {
    private const val HISTORY = "https://raw.githubusercontent.com/diegonmarcos/cloudy_db_infra-ops-obsv_configs-sync/main/build-history/v1"

    class Version(val name: String, val code: Long)

    enum class Verdict { STALE, UNKNOWN, CURRENT }

    class Row(val label: String, val pkg: String, val installed: Version, val published: Version?) {
        val verdict: Verdict get() = VersionPreflight.verdict(installed.code, published?.code)
        val line: String get() = "${if (verdict == Verdict.STALE) "STALE BUILD" else verdict.name}  $label\n" +
            "  installed ${installed.name} (${installed.code})\n" +
            "  published " + (published?.let { "${it.name} (${it.code})" } ?: "not recorded")
    }

    fun verdict(installed: Long, published: Long?): Verdict =
        if (published == null) Verdict.UNKNOWN else if (installed < published) Verdict.STALE else Verdict.CURRENT

    private fun built(o: JSONObject?): Version? =
        o?.optLong("version_code")?.takeIf { it > 0 }?.let { Version(o.optString("version_name"), it) }

    /** The newest publish of [id] in the index, else in the app's log [lines] (the index's latest run may have published nothing). */
    fun published(index: JSONObject, id: String, lines: (year: String) -> String): Version? {
        val app = index.optJSONObject("apps")?.optJSONObject(id) ?: return null
        built(app.optJSONObject("latest"))?.let { return it }
        val years = app.optJSONArray("years") ?: return null
        for (year in (0 until years.length()).map { years.getString(it) }.sortedDescending()) {
            lines(year).lineSequence().filter { it.isNotBlank() }.mapNotNull { built(JSONObject(it)) }
                .maxByOrNull { it.code }?.let { return it }
        }
        return null
    }

    /** Every installed fleet app, stale first. Throws when the publish index cannot be read: never "all current" by default. */
    fun check(ctx: Context): List<Row> {
        val index = JSONObject(get("$HISTORY/index.json"))
        return Fleet.parse(BuildConfig.CONSTELLATION_FLEET_B64).filter { it.kind == "app" }.mapNotNull { app ->
            val pkg = Fleet.installedId(ctx, app) ?: return@mapNotNull null
            val pi = runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            @Suppress("DEPRECATION")
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
            val pub = runCatching { published(index, app.id) { year -> get("$HISTORY/apps/${app.id}/$year.jsonl") } }.getOrNull()
            Row(app.label, pkg, Version(pi.versionName.orEmpty(), code), pub)
        }.sortedBy { it.verdict }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            check(c.responseCode in 200..299) { "HTTP ${c.responseCode}" }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
