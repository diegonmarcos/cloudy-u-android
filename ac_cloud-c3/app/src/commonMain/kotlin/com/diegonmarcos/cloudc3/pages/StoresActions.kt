package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * #2149 P5 Item actions of the Stores factory floor, through the EXISTING safe declared paths only, every one asking for confirmation, every one with a dry run
 * where the path has one, every one showing the gate decision and the run id:
 *
 *  - VM item: Deploy latest = c3-store `store.install.request` (the c3 API's MCP front POST /mcp/stores): it dispatches the CI-gated Ship workflow for the service on the
 *    host and returns the gate decision (disk headroom, consent, provenance, newest-wins lane: all enforced by CI, never skipped) and the run id. Roll back =
 *    `store.rollback.request`: the Ship workflows cannot pin an earlier digest, so it answers the previous digest and the declared path (revert, then ship) as a refusal,
 *    which is shown as the decision. Redeploy (an item that is current, which c3-store refuses as "nothing to install") and a host c3-store does not report for
 *    both go to the existing CI-gated Ship dispatch (POST /workflows/dispatch, workflow ship.yml, inputs services and vm): ONE client interface ([Backend]), so
 *    c3-store plugs in without the screen changing. Stop / Start = the existing container routes (POST /vms/:vm/containers/:name/stop|start).
 *  - Phone item: Install via Cloud Store = the hand-off intent to Cloud Store (the installer of record), which downloads, verifies and installs it itself.
 *
 * This file is pure (plans, request bodies, answer parsing); [StoresActionClient] does the I/O.
 */
object StoresActions {
    enum class Kind(val id: String, val label: String, val destructive: Boolean) {
        DEPLOY_LATEST("deploy_latest", "Deploy latest", false), REDEPLOY("redeploy", "Redeploy", false), ROLLBACK("rollback", "Roll back", true),
        STOP("stop", "Stop", true), START("start", "Start", false), INSTALL_VIA_STORE("install_via_store", "Install via Cloud Store", false)
    }

    /** What an action is about: [item] is the container (VM) or the app id (phone); [pkg] the Android package of a phone item. */
    data class Request(val kind: Kind, val hostId: String, val hostLabel: String, val item: String, val pkg: String = "")

    /** The actions a host kind offers for an item kind (a container on a VM, an APK on a phone). */
    fun available(host: StoresPipeline.HostKind, itemKind: String): List<Kind> = when {
        host == StoresPipeline.HostKind.VM && itemKind == "container" -> listOf(Kind.DEPLOY_LATEST, Kind.REDEPLOY, Kind.ROLLBACK, Kind.STOP, Kind.START)
        host == StoresPipeline.HostKind.PHONE && itemKind == "apk" -> listOf(Kind.INSTALL_VIA_STORE)
        else -> emptyList()
    }

    /** Which path carries the action, and what it sends: shown in the confirmation before anything is done. */
    data class Plan(val via: String, val sends: String, val gates: String, val hasDryRun: Boolean)

    fun plan(r: Request): Plan = when (r.kind) {
        Kind.DEPLOY_LATEST -> Plan("c3-store store.install.request (POST /mcp/stores)", "install ${r.item} on ${r.hostLabel}: dispatches ship.yml for the service on that host",
            "disk headroom, consent, provenance and the newest-wins lane are enforced by the CI workflow and cannot be skipped from here", true)
        Kind.REDEPLOY -> Plan("c3-store store.install.request, else the CI-gated Ship dispatch (POST /workflows/dispatch)", "re-run ship.yml for ${r.item} on ${r.hostLabel}",
            "the same CI gates (disk headroom, consent, provenance, lane) apply to the dispatched run", true)
        Kind.ROLLBACK -> Plan("c3-store store.rollback.request (POST /mcp/stores)", "ask for the previous running version of ${r.item} on ${r.hostLabel}",
            "the Ship workflows cannot pin an earlier digest: the answer is the previous digest and the declared path (revert the source commit, then ship)", true)
        Kind.STOP -> Plan("the container route POST /vms/${r.hostId}/containers/${r.item}/stop", "stop container ${r.item} on ${r.hostLabel}",
            "no server-side dry run on this path; it acts on the running container only", false)
        Kind.START -> Plan("the container route POST /vms/${r.hostId}/containers/${r.item}/start", "start container ${r.item} on ${r.hostLabel}",
            "no server-side dry run on this path; it acts on the declared container only", false)
        Kind.INSTALL_VIA_STORE -> Plan("hand-off to Cloud Store's install intent (com.diegonmarcos.cloudstore.OPEN, install_pkg)", "Cloud Store downloads, verifies (sha256) and installs ${r.pkg.ifBlank { r.item }} itself",
            "Cloud Store is the installer of record: its own download, signature and install gates apply", true)
    }

    /** What the user is shown after a dry run or a run. [decision] is the gate decision in one line; [gates] the gate details; [runId] / [runUrl] when a CI run exists. */
    data class Outcome(
        val ok: Boolean, val dryRun: Boolean, val decision: String, val gates: List<String> = emptyList(), val plan: String = "",
        val runId: Long? = null, val runUrl: String = "", val via: String = "", val detail: String = "", val errorCode: String? = null,
    ) {
        fun lines(): List<String> = buildList {
            add((if (dryRun) "DRY RUN " else "") + (if (ok) "OK" else "REFUSED / FAILED") + ": " + decision)
            if (via.isNotBlank()) add("via $via")
            if (plan.isNotBlank()) add("plan: $plan")
            gates.forEach { add("gate: $it") }
            if (runId != null) add("run id: $runId" + if (runUrl.isNotBlank()) "  $runUrl" else "") else if (runUrl.isNotBlank() && !dryRun) add("runs: $runUrl")
            if (detail.isNotBlank()) add(detail)
        }
        companion object {
            fun unavailable(why: String = "no action backend in this screen") = Outcome(false, false, why)
        }
    }

    /** One client interface for the VM deploy paths: c3-store today through the c3 API's MCP front; the Ship dispatch behind it. */
    interface Backend {
        suspend fun install(host: String, item: String, dryRun: Boolean, key: String): Outcome
        suspend fun rollback(host: String, item: String, dryRun: Boolean, key: String): Outcome
        suspend fun dispatch(host: String, item: String, dryRun: Boolean): Outcome
    }

    const val SHIP_REPO = "diegonmarcos/cloudy-t-infra"
    const val SHIP_WORKFLOW = "ship.yml"

    /** Pure: a JSON-RPC tools/call body for the c3-store MCP front. A write needs an idempotency key unless it is a dry run. */
    fun rpcBody(tool: String, host: String, item: String, dryRun: Boolean, key: String): String = buildJsonObject {
        put("jsonrpc", "2.0"); put("id", 1); put("method", "tools/call")
        put("params", buildJsonObject {
            put("name", tool)
            put("arguments", buildJsonObject {
                put("host", host); put("item", item); put("dry_run", dryRun)
                if (!dryRun) put("idempotency_key", key)
            })
        })
    }.toString()

    /** Pure: the body of the existing Ship dispatch (POST /workflows/dispatch). */
    fun dispatchBody(host: String, item: String): String = buildJsonObject {
        put("repo", SHIP_REPO); put("workflow", SHIP_WORKFLOW); put("ref", "main")
        put("inputs", buildJsonObject { put("services", item); put("vm", host) })
    }.toString()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    private fun JsonObject.b(k: String): Boolean? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    /** The gate object c3-store returns, as readable lines: disk headroom, consent, provenance, lane, target. */
    fun gateLines(g: JsonObject?): List<String> {
        if (g == null) return emptyList()
        val out = mutableListOf<String>()
        g.s("disk_headroom").takeIf { it.isNotBlank() }?.let { out += "disk headroom: $it" }
        (g["consent"] as? JsonObject)?.let { c ->
            out += if (c.b("required") == true) "consent: required, ${if (c.b("given") == true) "given" else "NOT given"}${c.s("how").takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}" else "consent: not required"
        }
        g.s("provenance").takeIf { it.isNotBlank() }?.let { out += "provenance: $it" }
        g.s("lane").takeIf { it.isNotBlank() }?.let { out += "lane: $it" }
        (g["target"] as? JsonObject)?.let { t -> out += "target: ${t.s("workflow")} on ${t.s("vm")} (${t.s("repo")})" }
        return out
    }

    /**
     * Pure: the JSON-RPC answer of /mcp/stores to one tool call as an [Outcome]. A refusal keeps c3-store's own code and message as the decision. [fallthrough] is the
     * c3-store error code, kept in [Outcome.errorCode], is what [fallsThrough] reads: where the Ship dispatch may continue (no report from that host, an item it cannot map) the decision is not final.
     */
    fun parseRpc(body: String, dryRun: Boolean, via: String): Outcome? = runCatching {
        val root = json.parseToJsonElement(body) as JsonObject
        (root["error"] as? JsonObject)?.let { e -> return@runCatching Outcome(false, dryRun, "MCP error ${e.s("code")}: ${e.s("message")}", via = via, errorCode = "rpc_error") }
        val text = (((root["result"] as? JsonObject)?.get("content") as? JsonArray)?.firstOrNull() as? JsonObject)?.s("text") ?: return null
        val o = json.parseToJsonElement(text) as JsonObject
        if (o.b("ok") == true) {
            val plan = (o["plan"] as? JsonObject) ?: (o["dispatched"] as? JsonObject)
            val planText = plan?.let { p -> "${p.s("workflow")} on ${p.s("repo")}" + ((p["inputs"] as? JsonObject)?.let { i -> " with " + i.entries.joinToString(", ") { (k, v) -> "$k=${(v as? JsonPrimitive)?.contentOrNull}" } } ?: "") +
                (if (p.b("stale_report") == true) "; the host's report is stale (${p.l("report_age_s")} s old)" else "") }.orEmpty()
            val runId = o.l("run_id")
            Outcome(true, dryRun || o.b("dry_run") == true, if (dryRun) "accepted by the gates; nothing was dispatched" else "accepted; the CI workflow was dispatched",
                gateLines(o["gate"] as? JsonObject), planText, runId, o.s("run_url"), via)
        } else {
            val e = o["error"] as? JsonObject
            val code = e?.s("code").orEmpty()
            Outcome(false, dryRun, "refused ($code): ${e?.s("message").orEmpty()}", gateLines(e?.get("gate") as? JsonObject), via = via, detail = e?.s("cause").orEmpty(), errorCode = code)
        }
    }.getOrNull()

    /** The c3-store errors after which the Ship dispatch is a legitimate continuation (c3-store does not serve this host or item, or the item is current and a redeploy was asked); never a gate refusal. */
    fun fallsThrough(kind: Kind, code: String?): Boolean = when (code) {
        "no_report", "unknown_item", "service_unmapped", "rpc_error" -> kind == Kind.DEPLOY_LATEST || kind == Kind.REDEPLOY
        "nothing_to_install" -> kind == Kind.REDEPLOY
        else -> false
    }

    /** Run [r] through [b]: the c3-store path first, the Ship dispatch only where [fallsThrough] allows it. Rollback never dispatches. */
    suspend fun run(r: Request, dryRun: Boolean, b: Backend, key: String): Outcome = when (r.kind) {
        Kind.DEPLOY_LATEST, Kind.REDEPLOY -> {
            val first = b.install(r.hostId, r.item, dryRun, key)
            if (first.ok || !fallsThrough(r.kind, first.errorCode)) first
            else {
                val d = b.dispatch(r.hostId, r.item, dryRun)
                d.copy(decision = d.decision + "  (c3-store said: ${first.decision})", gates = first.gates + d.gates)
            }
        }
        Kind.ROLLBACK -> b.rollback(r.hostId, r.item, dryRun, key)
        else -> Outcome.unavailable("${r.kind.label} is not a deploy path")
    }
}
