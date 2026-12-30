package app.sterna.intel

import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.json.JSONObject

/**
 * #2214 M9-M11 what the Intelligence pages read and write. The service is reached through the communication MCP's exact
 * `/v1/intel/<path>` allowlist (status, taxonomy, classification, graph, feedback...), never `/v1/switches` or `/v1/reindex`:
 * the module switches change only through build.json plus a deploy. The gateway is its own fleet entry (c3-ml-routing-api).
 *
 * [intelBase] and [gatewayBase] are the registered public base URLs (MailFleetServices); [http] routes them mesh first.
 */
class IntelRepository(
    private val http: IntelHttp,
    private val intelBase: () -> String,
    private val gatewayBase: () -> String,
) {
    sealed class Result<out T> {
        data class Ok<T>(val value: T, val via: String? = null) : Result<T>()
        /** [type] is the service's error type (switched_off, not_forwarded, unauthorized, ...) or `unreachable`. */
        data class Failed(val type: String, val message: String) : Result<Nothing>()
    }

    private fun intel(path: String) = intelBase().trimEnd('/') + "/v1/intel/" + path.trimStart('/')
    private fun gateway(path: String) = gatewayBase().trimEnd('/') + "/" + path.trimStart('/')

    private suspend fun <T> read(url: () -> String, headers: Map<String, String> = emptyMap(), parse: (JsonObject) -> T): Result<T> =
        call { http.get(url(), headers) }.map { parse(IntelJson.parse(it)) }

    private suspend fun call(block: () -> IntelHttp.Reply): Pair<IntelHttp.Reply?, Result.Failed?> = withContext(Dispatchers.IO) {
        try {
            block() to null
        } catch (e: IntelHttp.WriteRefused) {
            null to Result.Failed("refused", e.message.orEmpty())
        } catch (e: IOException) {
            null to Result.Failed("unreachable", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
        } catch (e: IllegalArgumentException) {
            null to Result.Failed("bad_request", e.message.orEmpty())
        }
    }

    private fun <T> Pair<IntelHttp.Reply?, Result.Failed?>.map(parse: (String) -> T): Result<T> {
        second?.let { return it }
        val r = first ?: return Result.Failed("unreachable", "no answer")
        if (!r.ok) return Result.Failed(IntelJson.errorType(r.body) ?: "http_${r.code}", "HTTP ${r.code}")
        return runCatching { Result.Ok(parse(r.body)) }.getOrElse { Result.Failed("bad_answer", "the answer is not the expected JSON") }
    }

    suspend fun status(): Result<IntelStatus> = read({ intel("status") }) { IntelJson.status(it) }
    suspend fun taxonomy(): Result<List<IntelFolder>> = read({ intel("taxonomy") }) { IntelJson.taxonomy(it) }
    suspend fun graphStats(): Result<GraphStats> = read({ intel("graph/stats") }) { IntelJson.graph(it) }

    /** "Why this folder": tier 1's decision for one mail (label, confidence, model version, tier 0 agreement). */
    suspend fun classification(emailId: String): Result<JSONObject> = call { http.get(intel("messages/${enc(emailId)}/classification")) }.map { JSONObject(it) }

    /** #2214 M9 Refile: ONE keyword on one axis, on the public origin with the fleet bearer (never the mesh). */
    suspend fun refile(emailId: String, folder: IntelFolder): Result<JSONObject> =
        call { http.write("POST", intel("feedback"), Refile.body(emailId, folder)) }.map { JSONObject(it) }

    /**
     * #2214 M10 the mail ids of a non-keyword search: Semantic/Hybrid through `/v1/intel/search`, Graph through
     * `/v1/intel/graph/threads` with the typed words as the node (a person, an address or a domain).
     */
    suspend fun searchIds(mode: SearchMode, q: String, limit: Int = 50): Result<List<String>> = when (mode) {
        SearchMode.KEYWORD -> Result.Failed("bad_request", "keyword search is the app's own")
        SearchMode.GRAPH -> read({ intel("graph/threads?node=${enc(q.trim())}&limit=$limit") }) { SearchModes.hitIds(mode, it) }
        else -> read({ intel("search?q=${enc(q.trim())}&mode=${mode.wire}&limit=$limit") }) { SearchModes.hitIds(mode, it) }
    }

    /** The gateway's spend, by service, model or service_model; read mesh first and token-free. */
    suspend fun usage(group: String): Result<Usage> = read({ gateway("v1/usage?group=${enc(group)}") }) { IntelJson.usage(it) }

    /** OpenRouter's own key status and balance through the gateway (`/v1/key`), as service mail-smart-folders. */
    suspend fun gatewayKey(): Result<JsonObject> = read({ gateway("v1/key") }, mapOf(SERVICE_HEADER to IntelJson.SMART_FOLDERS)) { it }

    /** The gateway's caps: an admin read, public origin only. */
    suspend fun budgets(): Result<Budgets> = call { http.getAdmin(gateway("v1/admin/budgets")) }.map { IntelJson.budgets(IntelJson.parse(it)) }

    /** One cap change, public origin only, answered by the gateway's new report. */
    suspend fun setBudget(kind: String, scope: String, cap: Cap): Result<Budgets> =
        call { http.write("PUT", gateway("v1/admin/budgets"), IntelJson.budgetUpdate(kind, scope, cap)) }.map { IntelJson.budgets(IntelJson.parse(it)) }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        const val SERVICE_HEADER = "X-C3-Service"
    }
}
