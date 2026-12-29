package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.C3Reply
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * #2468 P10 the Commit path of Routing > DNS and > Caddy. The app sends a structured change list, never a patch, through the c3 API's
 * POST /workflows/dispatch; CI re-plans it against the declaration at base_sha and commits it (cloud-decl-apply.py). The app never
 * applies DNS and never sends a confirm input. Pure Kotlin: the JVM suite runs what the phone runs.
 */
object DeclCommit {

    const val OWNER = "diegonmarcos/"
    const val MAX_OPS = 50

    /** One dispatch: the changes of one [target] in one repository. */
    data class Batch(val target: String, val repo: String, val workflow: String, val baseSha: String, val changes: List<DeclEdit.Change>)

    /** A dispatched batch, followed by its [requestId] (the dispatch answers no run id; the run is named after it). */
    data class Sent(val target: String, val repo: String, val workflow: String, val requestId: String)

    data class Pipeline(val committed: Boolean?, val validated: Boolean?, val line: String, val url: String = "")

    private val DELETES = setOf(DeclEdit.Kind.RECORD_DELETE, DeclEdit.Kind.GATE_DELETE)
    private val DNS = setOf(DeclEdit.Kind.RECORD_ADD, DeclEdit.Kind.RECORD_SET, DeclEdit.Kind.RECORD_DELETE, DeclEdit.Kind.SETTING_SET)

    fun target(c: DeclEdit.Change): String = if (c.kind !in DNS) "caddy" else if (c.target.startsWith("hickory")) "dns-mesh" else "dns-public"

    fun batches(decl: DeclEdit.Decl, changes: List<DeclEdit.Change>): List<Batch> = changes.groupBy(::target).map { (t, cs) ->
        val public = t == "dns-public"
        val repo = if (public) "cloudy-t-infra" else "cloudy-u-containers"
        Batch(t, OWNER + repo, if (public) "decl-apply-dns.yml" else "decl-apply.yml", decl.sources[repo].orEmpty(), cs)
    }

    /** Why these changes cannot be committed from the app, or null. The server refuses the same, this only says it before sending. */
    fun refusal(decl: DeclEdit.Decl, changes: List<DeclEdit.Change>): String? = when {
        changes.isEmpty() -> "nothing staged"
        changes.any { it.kind in DELETES } -> "a delete is never committed from the app: copy the patch"
        changes.size > MAX_OPS -> "more than $MAX_OPS changes in one commit"
        batches(decl, changes).any { !Regex("^[0-9a-f]{40}$").matches(it.baseSha) } -> "this build does not carry the source commit of its declarations"
        else -> null
    }

    fun ops(changes: List<DeclEdit.Change>): String = buildJsonArray {
        changes.forEach { c -> addJsonObject { put("op", c.kind.name.lowercase()); put("key", c.target); putJsonObject("fields") { c.values.forEach { (k, v) -> put(k, v) } } } }
    }.toString()

    /** The POST /workflows/dispatch body: exactly target, ops, base_sha and request_id, never a patch and never a confirm input. */
    fun body(b: Batch, requestId: String): String = buildJsonObject {
        put("repo", b.repo)
        put("workflow", b.workflow)
        put("ref", "main")
        putJsonObject("inputs") { put("target", b.target); put("ops", ops(b.changes)); put("base_sha", b.baseSha); put("request_id", requestId) }
    }.toString()

    fun runsUrl(s: Sent) = "https://api.github.com/repos/${s.repo}/actions/workflows/${s.workflow}/runs?event=workflow_dispatch&per_page=20"
    fun jobsUrl(s: Sent, runId: String) = "https://api.github.com/repos/${s.repo}/actions/runs/$runId/jobs"

    private fun list(body: String, key: String): List<JsonObject> =
        ((runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject)?.get(key) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** true = every one succeeded, false = one failed, null = not finished (or not there yet). */
    private fun outcome(jobs: List<JsonObject>): Boolean? = when {
        jobs.any { it.str("conclusion") in setOf("failure", "cancelled", "timed_out") } -> false
        jobs.isNotEmpty() && jobs.all { it.str("conclusion") == "success" } -> true
        else -> null
    }

    /** The run of [s] among the workflow's recent runs. */
    fun run(s: Sent, runsBody: String): JsonObject? = list(runsBody, "workflow_runs").firstOrNull { it.str("display_title") == "decl-apply ${s.requestId}" }

    /** committed, validated, then what it still waits for. A DNS commit always ends at "awaiting apply": the app cannot apply it. */
    fun pipeline(s: Sent, runsBody: String, jobsBody: String): Pipeline {
        val run = run(s, runsBody) ?: return Pipeline(null, null, "${s.target}: dispatched, its run is not listed yet")
        val jobs = list(jobsBody, "jobs")
        val committed = outcome(jobs.filter { it.str("name") == "commit" })
        // the public zone is validated by the planner before it commits; the other targets have a validate job after the render
        val later = if (s.target == "dns-public") committed else outcome(jobs.filter { it.str("name").let { n -> n == "validate" || n.startsWith("validate /") } })
        val done = run.str("status") == "completed"
        val validated = if (later == null && done) false else later
        val line = s.target + ": " + when {
            committed == false -> "refused, nothing committed (open the run)"
            committed == null -> if (done) "nothing committed (open the run)" else "committing"
            validated == false -> "committed, NOT validated (open the run)"
            validated == null -> "committed, validating"
            s.target == "caddy" -> "committed, validated, awaiting Ship (behind the Caddy validate gate)"
            else -> "committed, validated, awaiting apply (a separate confirmed step, never from this app)"
        }
        return Pipeline(committed, validated, line, run.str("html_url"))
    }

    /** One read of the pipeline of [s] through [get]. */
    suspend fun read(s: Sent, get: suspend (String) -> C3Reply): Pipeline {
        val runs = get(runsUrl(s))
        if (runs.code != 200) return Pipeline(null, null, "${s.target}: GitHub not read (HTTP ${runs.code})")
        val id = run(s, runs.body)?.str("id") ?: return pipeline(s, runs.body, "")
        val jobs = get(jobsUrl(s, id))
        if (jobs.code != 200) return Pipeline(null, null, "${s.target}: GitHub jobs not read (HTTP ${jobs.code})")
        return pipeline(s, runs.body, jobs.body)
    }
}
