package com.diegonmarcos.cloudc3.cloud
/* #648 MOVED from aa_cloud-superapp with the c3 pages, body unchanged; the package,
   the R/BuildConfig it resolves against, and the base-url BuildConfig field name (this app bakes ui.c3_ops.base_url as C3_OPS_BASE_URL) are the only edits. */

import android.util.Log
import com.diegonmarcos.cloudc3.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The acting half of the container sheet — c3-infra-api's operations routes.
 *
 * The API already draws the line this UI needs. It exposes a container and its
 * service as SEPARATE things:
 *
 *   POST /vms/{vm}/containers/{name}/{start|stop|restart|update}
 *   POST /vms/{vm}/services/{service}/{start|stop}
 *
 * which is exactly the Container / App split the sheet renders. So the two
 * columns are not a presentation choice layered on top of one endpoint — they
 * are the two things the infrastructure actually distinguishes: the container
 * is the box, the service is what systemd runs inside it.
 *
 * #2137 MESH FIRST (see [legs]): the mesh legs need no token. The PUBLIC route sits behind Caddy's forward_auth on
 * c3-pvt.diegonmarcos.com/c3-infra-api, so there an Authelia bearer is mandatory. The
 * token is the one libs:ops already keeps for Dagu ([com.diegonmarcos.superapp
 * .ops.dagu.DaguPrefs]) — reused rather than re-collected, because a second
 * place to paste the same token is a second place for it to go stale.
 *
 * Failures are NAMED. "Action failed" on a stop button is indistinguishable
 * from a container that ignored the request, and this screen can stop things
 * people depend on.
 *
 * Diagnose with:  adb logcat -s C3Ops
 */
object OpsClient {

    const val TAG = "C3Ops"

    enum class Kind { UNAUTHORIZED, FORBIDDEN, NOT_FOUND, SERVER, NETWORK, NO_TOKEN, NOT_CONFIGURED }

    sealed class Outcome {
        /** [body] is the whole response; [message] is the one-line summary a status line prints. */
        data class Ok(val message: String, val body: String = "") : Outcome()
        data class Failed(val kind: Kind, val message: String) : Outcome()
    }

    /**
     * Read-only GET against the same API, same bearer, same named failures. The Home page's
     * down list and the sheet's read-back use it: a status nobody could fetch must reach the
     * screen as a [Outcome.Failed], never as an empty body that reads as "nothing is down".
     */
    fun get(path: String, bearer: String, what: String): Outcome =
        request("GET", path, bearer, what, null)

    /** #2119 Health > Probes: one probe now (`POST /tests/probe/run`); [json] is built by [com.diegonmarcos.cloudc3.pages.Probes.requestJson]. */
    fun runProbe(json: String, bearer: String): Outcome =
        post("/tests/probe/run", bearer, "probe", json)

    /** Container-level: the box itself. */
    fun container(vm: String, name: String, action: String, bearer: String): Outcome =
        post("/vms/$vm/containers/$name/$action", bearer, "container $name: $action")

    /** Service-level: what runs inside the box. */
    fun service(vm: String, service: String, action: String, bearer: String): Outcome =
        post("/vms/$vm/services/$service/$action", bearer, "service $service: $action")

    /**
     * #1955 C A2 Ask the API to run one health engine report (`POST /reports/run`). [kind] and [subject] are validated by the caller against the
     * allow-list (XrayModel); the API's own answer, including a refusal of a kind it does not serve yet (#1977), is returned verbatim.
     */
    fun runReport(kind: String, subject: String, bearer: String): Outcome =
        post("/reports/run", bearer, "run $kind", "{\"report\":\"$kind\",\"subject\":\"$subject\"}")

    /**
     * #1983 Ask the API to run one engine's report (`POST /reports/run`, no GitHub token in the APK). [kind] is checked against the allow-list
     * (EnginesModel.RUN_KINDS) before it leaves the phone; a kind outside it is refused here without a request.
     */
    fun runEngine(kind: String, bearer: String): Outcome {
        val body = com.diegonmarcos.cloudc3.pages.EnginesModel.runBody(kind)
            ?: return fail(Kind.NOT_FOUND, "refused: '$kind' is not an allow-listed report kind")
        return post("/reports/run", bearer, "run $kind", body)
    }

    /** #1983 Dispatch one test workflow of a card: [file] is checked against the allow-list (EnginesModel.DISPATCH) before it leaves the phone. */
    fun dispatchCard(file: String, bearer: String): Outcome {
        val a = com.diegonmarcos.cloudc3.pages.EnginesModel.dispatchArgs(file)
            ?: return fail(Kind.NOT_FOUND, "refused: '$file' is not an allow-listed workflow")
        return dispatchWorkflow(a.first, a.second, a.third, bearer)
    }

    /**
     * Trigger a GitHub Actions `workflow_dispatch` run.
     *
     * The GitHub token is NOT in this app, deliberately. GitHub only accepts a
     * repo-scoped PAT for workflow_dispatch, and an APK is an unzippable
     * archive — a token shipped inside one is a published token. So the app
     * calls c3-infra-api's POST /workflows/dispatch with the Authelia bearer
     * it already holds, and the server, which is where fleet secrets already
     * live, holds the PAT and makes the GitHub call.
     *
     * Success requires the proxy to answer `{"ok":true}`. A 2xx alone is not
     * enough: the route reports GitHub refusing the dispatch inside its own
     * response, so accepting any 2xx would turn a refused run into a green
     * toast.
     */
    fun dispatchWorkflow(repo: String, workflow: String, ref: String, bearer: String): Outcome {
        val payload = JSONObject()
            .put("repo", repo)
            .put("workflow", workflow)
            .put("ref", ref)
            .toString()
        val outcome = post("/workflows/dispatch", bearer, "dispatch $workflow ($repo@$ref)", payload)
        if (outcome is Outcome.Failed) return outcome
        val body = (outcome as Outcome.Ok).message
        // The proxy answers 501 when it has no GITHUB_TOKEN and 502 when
        // GitHub refuses, both of which land in Failed above. This last check
        // catches the remaining case: a 2xx whose body did not confirm.
        if (!body.contains("\"ok\":true")) {
            return fail(Kind.SERVER,
                "The dispatch proxy answered 2xx but did not confirm the run started.\n$body")
        }
        return Outcome.Ok("✓ dispatched $workflow on $ref")
    }

    /** #2149 P5 POST [json] to [path] on the c3 API (the c3-store MCP front `/mcp/stores`): mesh first, the same named failures. */
    fun postJson(path: String, json: String, bearer: String, what: String): Outcome = post(path, bearer, what, json)

    /**
     * #2149 P5 The existing CI-gated Ship dispatch WITH its inputs (`POST /workflows/dispatch`, [body] from StoresActions.dispatchBody): the server holds the
     * GitHub token, the workflow enforces disk headroom, consent, provenance and the lane. A 2xx without `{"ok":true}` is a failure, as in [dispatchWorkflow].
     */
    fun dispatchShip(body: String, what: String, bearer: String): Outcome {
        val out = post("/workflows/dispatch", bearer, what, body)
        if (out is Outcome.Failed) return out
        if (!(out as Outcome.Ok).message.contains("\"ok\":true")) return fail(Kind.SERVER, "The dispatch proxy answered 2xx but did not confirm the run started.\n${out.message}")
        return Outcome.Ok("dispatched $what")
    }

    /**
     * Blocking POST. Call from a background thread.
     *
     * [json] is null for the container/service routes: they are addressed
     * entirely by their path, so an empty POST is the whole request.
     */
    private fun post(path: String, bearer: String, what: String, json: String? = null): Outcome =
        request("POST", path, bearer, what, json)

    /** One way to reach the API: [base] (no trailing slash), whether it takes the Authelia bearer (the public route) or none (the mesh). */
    data class Leg(val name: String, val base: String, val bearer: Boolean)

    /** What one HTTP exchange returned; a transport that could not connect throws instead. */
    data class Raw(val code: Int, val body: String)

    /**
     * #2137 Rule 13, mesh first, public bearer fallback. The mesh legs ([meshCsv] = build.json::ui.c3_ops.mesh_urls: the mesh name, then wg-public
     * 10.1.0.4, then wg0 10.0.0.6) carry NO Authorization header: the server trusts the WireGuard source address. Only then the public c3-pvt
     * route (forward_auth), with the bearer.
     */
    fun legs(publicBase: String, meshCsv: String): List<Leg> =
        meshCsv.split(',').map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }
            .map { Leg("mesh ${it.substringAfter("://")}", it, false) } +
            listOfNotNull(publicBase.trim().trimEnd('/').takeIf { it.isNotEmpty() }?.let { Leg("public", it, true) })

    private fun request(method: String, path: String, bearer: String, what: String, json: String?): Outcome =
        chain(legs(BuildConfig.C3_OPS_BASE_URL, BuildConfig.C3_OPS_MESH_URLS), method, path, bearer, what, json) { leg, url, m, tok, body ->
            send(leg, url, m, tok, body)
        }

    /**
     * Try [legs] in order; the first 2xx wins. A GET moves to the next leg on any failure; a POST only when the leg could not be reached
     * (a mesh answer that is an error is final: the action may have run, so it is never repeated on the public route). When no leg works,
     * the first line of the failure names EVERY leg and its own error (not just the last), the kind is the last leg's.
     */
    internal fun chain(
        legs: List<Leg>, method: String, path: String, bearer: String, what: String, json: String?,
        send: (Leg, String, String, String?, String?) -> Raw,
    ): Outcome {
        if (legs.isEmpty()) {
            return fail(Kind.NOT_CONFIGURED,
                "No ops endpoint in this build (build.json::ui.c3_ops.base_url is empty).")
        }
        val seen = mutableListOf<Pair<Leg, Outcome.Failed>>()
        for (leg in legs) {
            val out: Outcome = if (leg.bearer && bearer.isBlank()) {
                Outcome.Failed(Kind.NO_TOKEN,
                    "No Authelia token on this device. Configs → Profile → Config import, or the " +
                    "Dagu login, supplies one; the public route is behind forward_auth and cannot be " +
                    "called without it.")
            } else {
                val url = leg.base + path
                Log.i(TAG, "$method $url (${if (leg.bearer) "token ${bearer.length} chars, not logged" else "no token, mesh"})")
                try { classify(send(leg, url, method, bearer.takeIf { leg.bearer }, json), bearer.takeIf { leg.bearer }, what) }
                catch (t: Throwable) {
                    Log.w(TAG, "network failure on ${leg.name}: ${t.javaClass.simpleName}")
                    Outcome.Failed(Kind.NETWORK, "Could not reach $url — ${t.javaClass.simpleName}")
                }
            }
            if (out is Outcome.Ok) { Log.i(TAG, "answered via ${leg.name}"); return out }
            out as Outcome.Failed
            seen += leg to out
            if (method == "POST" && out.kind != Kind.NETWORK && leg !== legs.last() && !(leg.bearer)) return fail(out.kind, out.message)
        }
        // #2152 a missing token is only the public leg's own limit (the mesh needs none): when a mesh leg failed for a real reason, THAT is
        // the failure's kind, so the page says "mesh unreachable" and not "this device has no token".
        val last = seen.map { it.second }.lastOrNull { it.kind != Kind.NO_TOKEN } ?: seen.last().second
        val line = seen.joinToString(" | ") { (l, f) -> "${l.name}: ${f.kind.name} ${f.message.lineSequence().first().take(120)}" }
        return fail(last.kind, line + "\n" + seen.joinToString("\n") { (l, f) -> "[${l.name}] ${f.message}" })
    }

    private fun send(leg: Leg, url: String, method: String, bearer: String?, json: String?): Raw {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                doOutput = method == "POST"
                connectTimeout = if (leg.bearer) 8_000 else 4_000   // a dead mesh leg must not hold the next one for long
                readTimeout = 30_000          // start/update can be slow
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
                if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
                setRequestProperty("User-Agent", "Cloud-SuperApp-C3Ops/1")
            }
            if (method == "POST") conn.outputStream.use {
                it.write(json?.toByteArray(Charsets.UTF_8) ?: ByteArray(0))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return Raw(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            conn?.disconnect()
        }
    }

    internal fun classify(raw: Raw, bearer: String?, what: String): Outcome {
        val code = raw.code
        val snippet = (if (bearer.isNullOrBlank()) raw.body else raw.body.replace(bearer, "«token»")).take(200)
        Log.i(TAG, "HTTP $code for $what")
        return when {
            // A redirect here is the login page, same as the config route.
            code in 300..399 -> Outcome.Failed(Kind.UNAUTHORIZED,
                "HTTP $code — redirected to a login page. The Authelia token is missing or expired.")
            code == 401 -> Outcome.Failed(Kind.UNAUTHORIZED, "HTTP 401 — token rejected (bad or expired).\n$snippet")
            code == 403 -> Outcome.Failed(Kind.FORBIDDEN, "HTTP 403 — token accepted but not allowed to do this.\n$snippet")
            code == 404 -> Outcome.Failed(Kind.NOT_FOUND,
                "HTTP 404 — the API knows no such VM/container for this path. Check the vm and " +
                "name recorded in data/services_*.json.\n$snippet")
            code >= 500 -> Outcome.Failed(Kind.SERVER, "HTTP $code — the ops API errored.\n$snippet")
            code !in 200..299 -> Outcome.Failed(Kind.SERVER, "HTTP $code.\n$snippet")
            else -> Outcome.Ok("✓ $what" + if (snippet.isBlank()) "" else "\n$snippet", raw.body)
        }
    }

    private fun fail(kind: Kind, message: String): Outcome.Failed {
        Log.w(TAG, "$kind: ${message.lineSequence().first()}")
        return Outcome.Failed(kind, message)
    }
}
