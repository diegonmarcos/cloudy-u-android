package com.diegonmarcos.cloudsuperintel.specialists

import android.content.Context
import com.diegonmarcos.cloudsuperintel.BuildConfig
import com.diegonmarcos.cloudsuperintel.Specialists
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2217 A3 the live side of the binder's v2 methods (the rules are [SpecialistsCore], JVM-tested): the gateway's device
 * bundle (GET /v1/experts/device, kept on disk so the code specialists keep running when the gateway is off), the
 * model files under `filesDir/specialists/<id>/`, and the storage quota (default 500 MB). #2217 A3 every read goes
 * through [gatewayDoors]: the gateway's mesh address (BuildConfig.ML_ROUTING_URL) first, then its public c3-pvt address
 * (BuildConfig.ML_ROUTING_PUBLIC_URL) with the fleet bearer Cloud Account files; nothing here listens on the network.
 */
class DeviceSpecialists(ctx: Context, private val doors: () -> List<SpecialistsCore.Door> = { gatewayDoors(ctx) }) {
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

    private fun get(path: String): String? = SpecialistsCore.getThrough(doors(), path, ::httpGet).body?.takeIf { it.isNotEmpty() }

    /** Fetch the bundle and keep it ("" = installed, else why not). The parse must succeed before the old one is replaced. */
    fun installBundle(): String {
        if (doors().isEmpty()) return "the C3 ML Routing gateway address is not declared in this build"
        val text = get("/v1/experts/device") ?: return "the C3 ML Routing gateway did not answer on the mesh or on its public address: try again on the fleet network, or once Cloud Account has filed the fleet bearer"
        val b = runCatching { LocalExperts.Bundle.parse(text) }.getOrElse { return "the gateway's device bundle is unreadable: ${it.javaClass.simpleName}" }
        runCatching { LocalExperts(b).run("nlp/prompt-guard", JSONObject().put("text", "ok")) }.onFailure { return "the gateway's device bundle does not run here: ${it.message}" }
        val tmp = File(root, "device-bundle.json.part")
        tmp.writeText(text)
        if (!tmp.renameTo(bundleFile)) return "the device bundle could not be put in place"
        experts = null
        return ""
    }

    fun quotaBytes(): Long {
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return SpecialistsCore.quotaOf(if (p.contains(KEY_QUOTA)) p.getLong(KEY_QUOTA, SpecialistsCore.DEFAULT_QUOTA_BYTES) else null)
    }

    /** #2217 A3 the quota setting: one of SpecialistsCore.QUOTA_CHOICES_MB (anything else is refused, false). */
    fun setQuotaMb(mb: Long): Boolean {
        if (mb !in SpecialistsCore.QUOTA_CHOICES_MB) return false
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_QUOTA, mb * 1024 * 1024).apply()
        return true
    }

    /** The bytes the installed model files take (what the quota counts). */
    fun usedBytes(): Long = installer().usedBytes()

    private val fetch = SpecialistsCore.DoorFetch(doors) { url, headers, from ->
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 60_000
        c.instanceFollowRedirects = false   // the edge's sign-in redirect is a refusal, never a page to download
        c.setRequestProperty("X-C3-Service", "si-engine")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        val code = c.responseCode
        SpecialistsCore.Response(code, c.contentLengthLong, c.getHeaderField("x-c3-file-sha256"), if (code in 200..299) c.inputStream else null)
    }

    fun installer() = SpecialistsCore.Installer(root, quotaBytes(), { root.usableSpace }, fetch)

    /** install(id): the bundle for the code specialists, the model files for an onnx one. "" = done. */
    fun install(id: String, progress: SpecialistsCore.Installer.Progress): String {
        if (id in SpecialistsCore.NEEDS_BUNDLE) return installBundle()
        if (id == "lang-detect") return ""
        val experts = Specialists.experts(app, doors()) ?: return "the gateway's specialist list is not known yet: open Cloud SI > Models on the fleet network once"
        val e = SpecialistsCore.expert(experts, id) ?: return "no specialist $id is declared by the gateway"
        if (!e.optBoolean("device")) return "$id runs on the gateway only"
        val files = SpecialistsCore.withUrls("", id, SpecialistsCore.files(e))   // paths: DoorFetch puts each door's base in front
        return installer().install(id, files, progress)
    }

    fun uninstall(id: String): String = when {
        id in SpecialistsCore.NEEDS_BUNDLE -> "the built-in specialists share one bundle and stay installed"
        id == "lang-detect" -> "lang-detect is built in"
        else -> {
            if (id == SpecialistsCore.EMBED_ID) dropEmbedder()   // the session holds model.onnx open: close it before the files go
            installer().uninstall(id)
        }
    }

    @Volatile private var e5: E5Embedder? = null
    private val e5Lock = Any()

    /**
     * #2217 A3 e5-small on this phone (nlp/embed): loaded on the first call once every declared file is installed (the
     * tokenizer checked against the gateway's canary before the session is built), then kept while the engine service
     * lives. Null = not installed. A load that fails throws (route answers expert_not_installed with the reason).
     */
    fun embedder(): E5Embedder? {
        e5?.let { return it }
        synchronized(e5Lock) {
            e5?.let { return it }
            val files = SpecialistsCore.files(SpecialistsCore.expert(Specialists.cachedExperts(app), SpecialistsCore.EMBED_ID) ?: return null)
            if (!SpecialistsCore.installed(root, SpecialistsCore.EMBED_ID, files)) return null
            return E5Embedder.load(File(root, SpecialistsCore.EMBED_ID)).also { e5 = it }
        }
    }

    /** Close the held e5-small session (uninstall, the engine service's end). */
    fun dropEmbedder() {
        synchronized(e5Lock) {
            e5?.let { runCatching { it.close() } }
            e5 = null
        }
    }

    fun rows(): List<SpecialistsCore.Row> = SpecialistsCore.rows(Specialists.cachedExperts(app), bundle() != null, root)

    companion object {
        const val PREFS = "specialists"

        /** The specialists' settings file, opened here so the fleet config guard reads the store name (#2336). */
        fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        const val KEY_QUOTA = "quota_bytes"

        /** The fleet bearer Cloud Account files (the same credential Cloud SI's C3 Bot feed sends); null when not filed. */
        fun bearer(ctx: Context): String? =
            runCatching { AccountClient.credential(ctx.applicationContext, "fleet.bearer", "The fleet bearer").value }.getOrNull()?.takeIf { it.isNotBlank() }

        /** The gateway's doors on this phone: the mesh, then the public address with the fleet bearer (read per call). */
        fun gatewayDoors(ctx: Context): List<SpecialistsCore.Door> =
            SpecialistsCore.doors(BuildConfig.ML_ROUTING_URL, BuildConfig.ML_ROUTING_PUBLIC_URL,
                if (BuildConfig.ML_ROUTING_PUBLIC_URL.isBlank()) null else bearer(ctx))

        /** One GET at one door (redirects not followed): its code and, on a 2xx, its body. */
        fun httpGet(url: String, headers: Map<String, String>): SpecialistsCore.Answer {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 3000; c.readTimeout = 8000
                c.instanceFollowRedirects = false
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("X-C3-Service", "si-engine")
                headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                val code = c.responseCode
                return SpecialistsCore.Answer(code, if (code in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null)
            } finally { c.disconnect() }
        }
    }
}
