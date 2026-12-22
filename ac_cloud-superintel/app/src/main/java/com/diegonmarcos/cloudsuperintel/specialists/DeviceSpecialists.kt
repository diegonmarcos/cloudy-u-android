package com.diegonmarcos.cloudsuperintel.specialists

import android.content.Context
import com.diegonmarcos.cloudsuperintel.BuildConfig
import com.diegonmarcos.cloudsuperintel.Specialists
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2217 A3 the live side of the binder's v2 methods (the rules are [SpecialistsCore], JVM-tested): the gateway's device
 * bundle (GET /v1/experts/device, kept on disk so the code specialists keep running when the gateway is off), the
 * model files under `filesDir/specialists/<id>/`, and the storage quota (default 500 MB). Mesh only: the gateway's
 * mesh address is the one declared (BuildConfig.ML_ROUTING_URL); nothing here listens on the network.
 */
class DeviceSpecialists(ctx: Context, private val base: String = BuildConfig.ML_ROUTING_URL) {
    private val app = ctx.applicationContext
    val root: File get() = File(app.filesDir, "specialists").apply { mkdirs() }
    private val bundleFile get() = File(root, "device-bundle.json")

    @Volatile private var experts: LocalExperts? = null

    /** The bundle kept on disk (null = never fetched). */
    fun bundle(): LocalExperts.Bundle? = runCatching { LocalExperts.Bundle.parse(bundleFile.readText()) }.getOrNull()

    /** The code specialists over the kept bundle; null until a bundle was installed. */
    fun localExperts(): LocalExperts? {
        experts?.let { return it }
        val b = bundle() ?: return null
        return LocalExperts(b).also { experts = it }
    }

    private fun get(path: String, connectMs: Int = 3000, readMs: Int = 8000): String? = runCatching {
        val c = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = connectMs; c.readTimeout = readMs
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("X-C3-Service", "si-engine")
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally { c.disconnect() }
    }.getOrNull()

    /** Fetch the bundle and keep it ("" = installed, else why not). The parse must succeed before the old one is replaced. */
    fun installBundle(): String {
        if (base.isBlank()) return "the C3 ML Routing gateway address is not declared in this build"
        val text = get("/v1/experts/device") ?: return "the C3 ML Routing gateway did not answer on the mesh: try again on the fleet network"
        val b = runCatching { LocalExperts.Bundle.parse(text) }.getOrElse { return "the gateway's device bundle is unreadable: ${it.javaClass.simpleName}" }
        runCatching { LocalExperts(b).run("nlp/prompt-guard", JSONObject().put("text", "ok")) }.onFailure { return "the gateway's device bundle does not run here: ${it.message}" }
        val tmp = File(root, "device-bundle.json.part")
        tmp.writeText(text)
        if (!tmp.renameTo(bundleFile)) return "the device bundle could not be put in place"
        experts = null
        return ""
    }

    fun quotaBytes(): Long = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_QUOTA, SpecialistsCore.DEFAULT_QUOTA_BYTES)

    private val fetch = SpecialistsCore.Fetch { url, from ->
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 60_000
        c.setRequestProperty("X-C3-Service", "si-engine")
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        val code = c.responseCode
        SpecialistsCore.Response(code, c.contentLengthLong, c.getHeaderField("x-c3-file-sha256"), if (code in 200..299) c.inputStream else null)
    }

    fun installer() = SpecialistsCore.Installer(root, quotaBytes(), { root.usableSpace }, fetch)

    /** install(id): the bundle for the code specialists, the model files for an onnx one. "" = done. */
    fun install(id: String, progress: SpecialistsCore.Installer.Progress): String {
        if (id in SpecialistsCore.NEEDS_BUNDLE) return installBundle()
        if (id == "lang-detect") return ""
        val experts = Specialists.experts(app, base) ?: return "the gateway's specialist list is not known yet: open Cloud SI > Models on the fleet network once"
        val e = SpecialistsCore.expert(experts, id) ?: return "no specialist $id is declared by the gateway"
        if (!e.optBoolean("device")) return "$id runs on the gateway only"
        val files = SpecialistsCore.withUrls(base, id, SpecialistsCore.files(e))
        return installer().install(id, files, progress)
    }

    fun uninstall(id: String): String = when {
        id in SpecialistsCore.NEEDS_BUNDLE -> "the built-in specialists share one bundle and stay installed"
        id == "lang-detect" -> "lang-detect is built in"
        else -> installer().uninstall(id)
    }

    fun rows(): List<SpecialistsCore.Row> = SpecialistsCore.rows(Specialists.cachedExperts(app), bundle() != null, root)

    companion object {
        const val PREFS = "specialists"
        const val KEY_QUOTA = "quota_bytes"
    }
}
