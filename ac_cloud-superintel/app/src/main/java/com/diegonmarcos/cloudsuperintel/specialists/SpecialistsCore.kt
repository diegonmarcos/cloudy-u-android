package com.diegonmarcos.cloudsuperintel.specialists

import com.diegonmarcos.superapp.aiengine.AiRoute
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * #2217 A3 (plan 8.2 and 8.3) the rules behind the binder's v2 methods, with no Android in them (JVM-tested):
 *  - [rows]: `specialists()` — one row per device specialist the gateway declares (GET /v1/experts, device=true), with
 *    the state ON THIS PHONE: built in and ready, installed, not installed;
 *  - [route]: `route()` — the gateway's POST /v1/route envelope in, the same answer out (`route_taken` = device:si,
 *    cost 0), a refusal as the gateway's typed error body;
 *  - [Installer]: `install()` / `uninstall()` — the model files of a specialist into `<root>/<id>/`, downloaded from the
 *    gateway (`/v1/experts/models/{id}/file`), resumed where a partial file stopped, refused on a sha256 or size
 *    mismatch, inside the storage quota (default 500 MB) and the free space.
 */
object SpecialistsCore {
    const val ROUTE_TAKEN = "device:si"
    const val DEFAULT_QUOTA_BYTES = 500L * 1024 * 1024
    /** #2217 A3 the storage quota setting's choices (Models > Specialists Lite): 500 MB is the plan's default. */
    val QUOTA_CHOICES_MB = listOf(250L, 500L, 1000L, 2000L)

    /** A stored quota as one of the choices: an unknown or missing value is the default (the setting never holds anything else). */
    fun quotaOf(stored: Long?): Long = stored?.takeIf { b -> QUOTA_CHOICES_MB.any { it * 1024 * 1024 == b } } ?: DEFAULT_QUOTA_BYTES
    /** Free space kept after an install, on top of the files themselves. */
    const val FREE_MARGIN_BYTES = 200L * 1024 * 1024

    const val STATE_READY = "ready"
    const val STATE_INSTALLED = "installed"
    const val STATE_NOT_INSTALLED = "not_installed"

    /** The code specialists that need the gateway's device bundle (lang-detect needs nothing). */
    val NEEDS_BUNDLE = setOf("pii-redact", "prompt-guard", "meta-gate")

    data class Row(val id: String, val label: String, val tier: String, val task: String, val state: String, val bytes: Long, val runtime: String, val licence: String) {
        fun encode(): String = listOf(id, label, tier, task, state, bytes.toString(), runtime, licence).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
    }

    data class FileDecl(val name: String, val sha256: String, val bytes: Long, val url: String)

    /** The device file list of one expert row of /v1/experts (onnx rows carry `files`). */
    fun files(expert: JSONObject): List<FileDecl> {
        val fs = expert.optJSONArray("files") ?: return emptyList()
        return (0 until fs.length()).map { fs.getJSONObject(it) }.map { FileDecl(it.getString("name"), it.getString("sha256").lowercase(), it.getLong("bytes"), it.optString("url")) }
    }

    /** Is every declared file of [id] on disk with its declared size (the sha was checked when it was written). */
    fun installed(root: File, id: String, files: List<FileDecl>): Boolean =
        files.isNotEmpty() && files.all { File(File(root, id), it.name).let { f -> f.isFile && f.length() == it.bytes } }

    fun rows(experts: JSONObject?, bundle: Boolean, root: File): List<Row> {
        val es = experts?.optJSONArray("experts") ?: return listOf(Row("lang-detect", "Language detection", "tiny", "nlp/lang-detect", STATE_READY, 0, "builtin", "MIT"))
        return (0 until es.length()).map { es.getJSONObject(it) }.filter { it.optBoolean("device") }.map { e ->
            val id = e.getString("id")
            val runtime = e.optString("runtime")
            val fs = files(e)
            val state = when {
                runtime == "onnx" -> if (installed(root, id, fs)) STATE_INSTALLED else STATE_NOT_INSTALLED
                runtime == "trained" -> STATE_NOT_INSTALLED   // a classifier artifact is pulled per name; none on this phone yet
                id in NEEDS_BUNDLE -> if (bundle) STATE_READY else STATE_NOT_INSTALLED
                LocalExperts.TASKS.containsValue(id) -> STATE_READY
                else -> STATE_NOT_INSTALLED
            }
            Row(id, e.optString("label", id), e.optString("tier"), e.optString("task"), state,
                if (runtime == "onnx") fs.sumOf { it.bytes } else e.optLong("declared_bytes", 0), runtime, e.optString("licence"))
        }
    }

    /** The gateway's typed error body. */
    fun error(type: String, message: String, extra: JSONObject.() -> Unit = {}): String =
        JSONObject().put("error", JSONObject().put("type", type).put("message", message).apply(extra)).toString()

    /**
     * One `route()` call: {task, payload, options} in, {task, result, route_taken, latency_ms, cost_usd, request_id} out.
     * [experts] is null when the bundle-dependent specialists are not installed yet (their tasks answer expert_not_installed).
     */
    fun route(requestJson: String?, experts: LocalExperts?, requestId: String, now: () -> Long = System::currentTimeMillis, embedder: Embedder? = null): String {
        val req = runCatching { JSONObject(requestJson ?: "") }.getOrNull() ?: return error("bad_request", "the request is not a JSON object")
        val task = req.opt("task") as? String ?: return error("bad_request", "task (string) is required")
        val payload = when (val p = req.opt("payload")) { null, JSONObject.NULL -> JSONObject(); is JSONObject -> p; else -> return error("bad_request", "payload must be an object") }
        if (task == EMBED_TASK) return embed(task, payload, embedder, requestId, now)
        val id = LocalExperts.TASKS[task] ?: return error("unknown_task", "no specialist on this phone answers $task")
        val t0 = now()
        val ex = experts ?: LocalExperts.langOnly
        if (experts == null && id in NEEDS_BUNDLE) return error("expert_not_installed", "$id is not installed on this phone: install it in Cloud SI > Models") { put("expert", id) }
        return try {
            val (result, _) = ex.run(task, payload)
            JSONObject().put("task", task).put("result", result).put("route_taken", ROUTE_TAKEN).put("latency_ms", now() - t0)
                .put("cost_usd", 0.0).put("request_id", requestId).toString()
        } catch (e: LocalExperts.RouteError) {
            error(e.type, e.message.orEmpty()) { if (e.type == "expert_not_installed") put("expert", e.message.orEmpty()) }
        } catch (t: Throwable) {
            error("internal", "the specialist failed: ${t.javaClass.simpleName}")
        }
    }

    /** #2217 A3 the on-device embedder's task and model (the gateway's nlp/embed default, e5-small). */
    const val EMBED_TASK = "nlp/embed"
    const val EMBED_MODEL = "local/e5-small"
    const val EMBED_ID = "e5-small"
    /** The gateway's runtime.gateway.models.max_inputs. */
    const val MAX_EMBED_INPUTS = 256

    /** A loaded text embedder: the vectors of the texts (one inference each) and the tokens fed. [E5Embedder] is the real one. */
    interface TextEmbedder {
        fun embed(texts: List<String>): Pair<List<FloatArray>, Int>
    }

    /** The installed e5-small on this phone: null when its files are not installed; throws when it does not load (DeviceSpecialists.embedder). */
    fun interface Embedder {
        fun get(): TextEmbedder?
    }

    /**
     * nlp/embed {texts[], model?} -> {model, dimensions, tokens, vectors}: the gateway's answer (api.rs model_task), made
     * on the phone by e5-small. Another model (bge-m3 is proxied by the gateway) runs on the gateway only.
     */
    private fun embed(task: String, payload: JSONObject, embedder: Embedder?, requestId: String, now: () -> Long): String {
        val texts = (payload.opt("texts") as? JSONArray)?.takeIf { it.length() > 0 }
            ?.let { a -> (0 until a.length()).map { a.opt(it) as? String ?: return error("bad_request", "payload.texts is a non-empty array of strings") } }
            ?: return error("bad_request", "payload.texts is a non-empty array of strings")
        val model = when (val m = payload.opt("model")) { null, JSONObject.NULL -> EMBED_MODEL; is String -> m; else -> return error("bad_request", "payload.model must be a string") }
        if (model != EMBED_MODEL) return error("expert_not_installed", "$model is not on this phone: it runs on the C3 ML Routing gateway") { put("expert", model) }
        if (texts.size > MAX_EMBED_INPUTS) return error("bad_request", "at most $MAX_EMBED_INPUTS texts per call")
        val t0 = now()
        val e5 = runCatching { embedder?.get() }.getOrElse { return error("expert_not_installed", "$EMBED_ID does not load on this phone: ${it.message}") { put("expert", EMBED_ID) } }
            ?: return error("expert_not_installed", "$EMBED_ID is not installed on this phone: install it in Cloud SI > Models") { put("expert", EMBED_ID) }
        val (vecs, tokens) = runCatching { e5.embed(texts) }.getOrElse { return error("internal", "the specialist failed: ${it.javaClass.simpleName}") }
        val vectors = JSONArray()
        for (v in vecs) vectors.put(JSONArray().also { a -> v.forEach { a.put(it as Any) } })
        val result = JSONObject().put("model", model).put("dimensions", vecs.firstOrNull()?.size ?: 0).put("tokens", tokens).put("vectors", vectors)
        return JSONObject().put("task", task).put("result", result).put("route_taken", ROUTE_TAKEN).put("latency_ms", now() - t0)
            .put("cost_usd", 0.0).put("request_id", requestId).toString()
    }

    /** The largest payload routeFd() reads (the gateway's body limit). */
    const val MAX_FD_BYTES = 64L * 1024 * 1024

    /**
     * routeFd(): the same envelope, with the payload's text read from a descriptor (a text over the binder's 1 MB
     * transaction limit). The bytes must be UTF-8; they become payload.text. No device specialist takes an image or
     * audio yet, so those tasks answer unknown_task exactly as route() does.
     */
    fun routeFd(
        requestJson: String?, input: InputStream, experts: LocalExperts?, requestId: String,
        send: (String) -> String = { route(it, experts, requestId) },
    ): String {
        val req = runCatching { JSONObject(requestJson ?: "") }.getOrNull() ?: return error("bad_request", "the request is not a JSON object")
        val bytes = input.use { i ->
            val out = java.io.ByteArrayOutputStream()
            val b = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                val n = i.read(b); if (n < 0) break
                total += n
                if (total > MAX_FD_BYTES) return error("bad_request", "the payload is over ${mb(MAX_FD_BYTES)}")
                out.write(b, 0, n)
            }
            out.toByteArray()
        }
        val text = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrElse { return error("bad_request", "the descriptor's bytes are not UTF-8 text") }
        val payload = (req.opt("payload") as? JSONObject) ?: JSONObject()
        req.put("payload", payload.put("text", text))
        return send(req.toString())
    }

    /** options.policy of an envelope that must not leave the phone (libs:ai-engine AiRoute sets it on its Cloud SI step). */
    const val POLICY_LOCAL = "local"

    /**
     * #2336 the binder's route(): the C3 ML Routing gateway first (mesh, then public: [gateway]), this phone's specialists
     * ([local]) when no gateway road answers or options.policy is `local`. A gateway refusal about the request itself
     * (blocked_pii, a bad request) is the answer: the phone is not asked to do what the gateway refused.
     */
    fun dispatch(requestJson: String?, gateway: AiRoute?, local: (String?) -> String): String {
        val req = runCatching { JSONObject(requestJson ?: "") }.getOrNull() ?: return local(requestJson)
        val task = req.opt("task") as? String ?: return local(requestJson)
        val options = req.optJSONObject("options") ?: JSONObject()
        if (gateway == null || options.optString("policy") == POLICY_LOCAL) return local(requestJson)
        val sent = JSONObject(options.toString()).apply { remove("policy") }
        return when (val a = gateway.route(task, req.optJSONObject("payload") ?: JSONObject(), sent)) {
            is AiRoute.Answer.Ok -> a.body
            is AiRoute.Answer.Refused -> if (a.type == AiRoute.NO_ROUTE) local(requestJson)
                else error(a.type, a.message) { a.expert?.let { put("expert", it) } }
        }
    }

    /** What the installer reads from the network: the response code, its length header, the body from byte [from]. */
    fun interface Fetch {
        fun open(url: String, from: Long): Response
    }

    class Response(val code: Int, val contentLength: Long, val sha256Header: String?, val body: InputStream?)

    /**
     * The install state machine of one specialist's files. Per file: already complete (size matches) = kept; a partial
     * `.part` resumes with a Range request when the server answers 206, else starts again; the finished file must match
     * the declared size AND sha256, else it is deleted and the install refused. Before any byte: the quota and the
     * free space are checked against what is still missing.
     */
    class Installer(private val root: File, private val quotaBytes: Long, private val freeBytes: () -> Long, private val fetch: Fetch) {
        fun interface Progress { fun step(line: String) }

        fun usedBytes(): Long = root.listFiles()?.filter { it.isDirectory }?.sumOf { d -> d.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.sumOf { it.length() } ?: 0L } ?: 0L

        /** "" = installed, else the refusal sentence. */
        fun install(id: String, files: List<FileDecl>, progress: Progress): String {
            if (files.isEmpty()) return "$id has no device file to install"
            val dir = File(root, id)
            val missing = files.filter { File(dir, it.name).let { f -> !(f.isFile && f.length() == it.bytes) } }
            if (missing.isEmpty()) return ""
            val need = missing.sumOf { it.bytes - (File(dir, it.name + ".part").takeIf { p -> p.isFile }?.length() ?: 0L).coerceAtMost(it.bytes) }
            val used = usedBytes()
            if (used + missing.sumOf { it.bytes } > quotaBytes) return "$id needs ${mb(missing.sumOf { it.bytes })} and the specialists quota is ${mb(quotaBytes)} (${mb(used)} used): raise the quota or remove one"
            if (freeBytes() < need + FREE_MARGIN_BYTES) return "$id needs ${mb(need)} free plus ${mb(FREE_MARGIN_BYTES)} kept free, and the phone has ${mb(freeBytes())}"
            dir.mkdirs()
            for (f in missing) {
                val why = one(dir, f, progress)
                if (why.isNotEmpty()) return why
            }
            return ""
        }

        private fun one(dir: File, f: FileDecl, progress: Progress): String {
            val part = File(dir, f.name + ".part")
            var from = if (part.isFile) part.length().coerceAtMost(f.bytes) else 0L
            if (from == f.bytes && from > 0) from = 0L.also { part.delete() }   // a complete .part is re-verified from scratch
            val r = runCatching { fetch.open(f.url, from) }.getOrElse { return "${f.name}: the gateway did not answer (${it.javaClass.simpleName})" }
            val body = r.body ?: return "${f.name}: the gateway answered ${r.code}"
            body.use { input ->
                val append = when (r.code) {
                    206 -> from > 0
                    200 -> false
                    else -> return "${f.name}: the gateway answered ${r.code}"
                }
                progress.step("${f.name}: ${if (append) "resuming at ${mb(from)}" else "downloading"} of ${mb(f.bytes)}")
                java.io.FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(256 * 1024)
                    var total = if (append) from else 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > f.bytes) { part.delete(); return "${f.name}: the gateway sent more than the declared ${f.bytes} bytes: refused" }
                        out.write(buf, 0, n)
                    }
                }
            }
            if (part.length() != f.bytes) return "${f.name}: ${part.length()} of ${f.bytes} bytes arrived; install again to resume"
            val sha = sha256(part)
            if (sha != f.sha256) { part.delete(); return "${f.name}: sha256 $sha is not the declared ${f.sha256}: refused and deleted" }
            if (!part.renameTo(File(dir, f.name))) return "${f.name}: could not be put in place"
            progress.step("${f.name}: verified")
            return ""
        }

        /** "" = removed (or was not there). */
        fun uninstall(id: String): String {
            val dir = File(root, id)
            if (!dir.exists()) return ""
            return if (dir.deleteRecursively()) "" else "$id: could not remove ${dir.name}"
        }
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(256 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun mb(b: Long): String = "%.1f MB".format(java.util.Locale.ROOT, b / 1048576.0)

    /** The specialists rows as the binder answers them. */
    fun encodeAll(rows: List<Row>): Array<String> = rows.map { it.encode() }.toTypedArray()

    /** The expert row of [id] in a /v1/experts answer. */
    fun expert(experts: JSONObject?, id: String): JSONObject? = experts?.optJSONArray("experts")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("id") == id } }

    /** The file URLs of an expert, resolved against the gateway base (the gateway's own download route; "" = the path alone, for [DoorFetch]). */
    fun withUrls(base: String, id: String, files: List<FileDecl>): List<FileDecl> =
        files.map { it.copy(url = base.trimEnd('/') + "/v1/experts/models/" + id + "/file?name=" + java.net.URLEncoder.encode(it.name, "UTF-8")) }

    // ---- #2217 A3 public-address fallback (plan 8.2: "mesh first, public with the fleet bearer") ----

    /** One address of the gateway: the mesh (no credential) or the public c3-pvt path with the fleet bearer. Never logged. */
    data class Door(val name: String, val base: String, val headers: Map<String, String>) {
        override fun toString(): String = "Door($name)"   // the bearer never reaches a log line or a refusal
    }

    const val DOOR_MESH = "mesh"
    const val DOOR_PUBLIC = "public"

    /** The doors in order: the mesh when declared, then the public address when declared AND a fleet bearer is filed. */
    fun doors(mesh: String, public: String, bearer: String?): List<Door> = listOfNotNull(
        mesh.trim().trimEnd('/').takeIf { it.isNotEmpty() }?.let { Door(DOOR_MESH, it, emptyMap()) },
        public.trim().trimEnd('/').takeIf { it.isNotEmpty() && !bearer.isNullOrBlank() }?.let { Door(DOOR_PUBLIC, it, com.diegonmarcos.superapp.aiengine.AiRoute.publicHeaders(bearer!!)) },
    )

    /**
     * Is the next door tried after this answer: a transport failure (code <= 0), the edge's sign-in redirect (3xx; redirects
     * are never followed), the edge refusing the bearer (401, 403) or a server fault (5xx). Any other answer is the answer.
     */
    fun nextDoor(code: Int): Boolean = code <= 0 || code in 300..399 || code == 401 || code == 403 || code >= 500

    /** What one door answered: the code (0 = no answer) and, on a 2xx, the body text. */
    class Answer(val code: Int, val body: String?)

    /** A GET through the doors in order; the first answer that is not [nextDoor] wins. Null body = no door gave a 2xx. */
    fun getThrough(doors: List<Door>, path: String, open: (url: String, headers: Map<String, String>) -> Answer): Answer {
        var last = Answer(0, null)
        for (d in doors) {
            val a = runCatching { open(d.base + path, d.headers) }.getOrElse { Answer(0, null) }
            if (!nextDoor(a.code)) return a
            last = a
        }
        return last
    }

    /**
     * The installer's [Fetch] over the doors: a file URL is the gateway PATH ([withUrls] with base ""), opened at each door in
     * order with that door's headers and the same Range; a door whose answer is [nextDoor] is closed and the next one tried.
     */
    class DoorFetch(private val doors: () -> List<Door>, private val open: (url: String, headers: Map<String, String>, from: Long) -> Response) : Fetch {
        override fun open(url: String, from: Long): Response {
            val ds = doors()
            if (ds.isEmpty()) throw java.io.IOException("no gateway address is declared in this build")
            var last: Response? = null
            var failure: Throwable? = null
            for (d in ds) {
                val r = runCatching { open(d.base + url, d.headers, from) }.getOrElse { failure = it; null }
                if (r != null && !nextDoor(r.code)) return r
                r?.body?.let { b -> runCatching { b.close() } }
                if (r != null) last = Response(r.code, r.contentLength, r.sha256Header, null)
            }
            return last ?: throw (failure ?: java.io.IOException("no gateway door answered"))
        }
    }

    internal fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }
}
