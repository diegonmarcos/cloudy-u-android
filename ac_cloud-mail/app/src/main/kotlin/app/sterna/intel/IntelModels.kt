package app.sterna.intel

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2214 M9-M11 the page models of the Intelligence section, parsed from the service's and the gateway's own answers. Pure
 * (org.json only), so every field the pages draw is unit-tested against the wire shape (IntelModelsTest). Nothing here
 * invents a value: a field the answer does not carry stays null and the page says "not reported".
 */

/** One module of `/v1/status` (folders_tier1, folders_tier2, search_semantic, search_graph). */
data class IntelModule(
    val id: String,
    val switchOn: Boolean,
    val health: String,
    val backlog: Long?,
    val lastRun: Long?,
    val lastOutcome: String?,
    val lastError: String?,
    val counters: Map<String, Long>,
)

/** One label of tier 1's served model: held-out precision/recall, how many training mails, and the shadow agreement with tier 0. */
data class LabelMetric(
    val label: String,
    val precision: Double?,
    val recall: Double?,
    /** Training mails of this label (the service's export_per_class, what its apply gate counts). */
    val trained: Long?,
    /** Hold-out mails the precision and recall were measured on (held_out.per_label[].n). */
    val heldOutN: Long?,
    val decided: Long?,
    val agree: Long?,
    val written: Long?,
) {
    val agreementRate: Double? get() = if (decided != null && decided > 0 && agree != null) agree.toDouble() / decided else null

    /** The plan's bar for auto-apply: a label trained on at least [MIN_TRAINED] mails reaching [target] held-out precision. */
    fun meetsBar(target: Double): Boolean = (trained ?: 0) >= MIN_TRAINED && (precision ?: 0.0) >= target

    companion object {
        /** #2214 plan 4.3: a folder with under 10 examples is never auto-applied by tier 1. */
        const val MIN_TRAINED = 10L
    }
}

/** The tier 1 block of `/v1/status` (modules.folders_tier1.tier1). */
data class Tier1Model(
    val mode: String,
    val model: String?,
    val servedVersion: Long?,
    val heldOutPrecision: Double?,
    val targetPrecision: Double?,
    val threshold: Double?,
    val halted: String?,
    val lastTrain: Long?,
    val lastTrainOutcome: String?,
    val labels: List<LabelMetric>,
    val outcomes: Map<String, Long>,
)

/** The knowledge graph counts (`/v1/graph/stats`, or the status block). */
data class GraphStats(
    val nodes: Long,
    val edges: Long,
    val messages: Long,
    val nodesByKind: Map<String, Long>,
    val edgesByKind: Map<String, Long>,
    val backfill: String?,
)

data class IntelStatus(
    val service: String,
    val version: String?,
    val spendUsd: Double,
    val modules: List<IntelModule>,
    val tier1: Tier1Model?,
    val graph: GraphStats?,
) {
    fun module(id: String): IntelModule? = modules.firstOrNull { it.id == id }
}

/** One folder of `/v1/taxonomy`, and which tier decides it. */
data class IntelFolder(
    val code: String,
    val name: String,
    val axis: String?,
    val keyword: String?,
    val kind: String,
    val parent: String?,
) {
    /** Tier 1 decides only the folders that carry a `$c3` keyword; every other folder is tier 0 (Sieve and the sorter's views). */
    val tier: Int get() = if (keyword != null) 1 else 0
}

/** One row of the gateway's `/v1/usage` (grouped by service, model or service_model). */
data class UsageRow(
    val key: String,
    val calls: Long,
    val costUsd: Double,
    val promptTokens: Long,
    val completionTokens: Long,
    val localCalls: Long,
)

data class Usage(val group: String, val from: String?, val to: String?, val rows: List<UsageRow>, val totalUsd: Double, val calls: Long, val localCalls: Long)

/** One cap of the gateway's budgets (USD, daily and monthly); null = none declared, 0 = off. */
data class Cap(val dailyUsd: Double?, val monthlyUsd: Double?) {
    val off: Boolean get() = (dailyUsd ?: 0.0) <= 0.0 && (monthlyUsd ?: 0.0) <= 0.0
}

data class BudgetRow(val scope: String, val cap: Cap, val spentTodayUsd: Double, val spentMonthUsd: Double)

data class Budgets(val global: BudgetRow?, val services: List<BudgetRow>, val models: List<BudgetRow>)

/** Whether a provider key is held, and its last four characters; never the key. */
data class KeyHeld(val held: Boolean, val last4: String?)

object IntelJson {
    /** The mail services the Intelligence pages account for (the gateway's declared `mail-*` ids). */
    const val MAIL_PREFIX = "mail-"
    const val SMART_FOLDERS = "mail-smart-folders"
    const val SEARCH_SEMANTIC = "mail-search-semantic"
    const val SEARCH_GRAPH = "mail-search-graph"

    fun status(o: JSONObject): IntelStatus {
        val mods = o.optJSONObject("modules") ?: JSONObject()
        val modules = mods.keys().asSequence().sorted().map { id ->
            val m = mods.getJSONObject(id)
            IntelModule(
                id = id,
                switchOn = m.optBoolean("switch", false),
                health = m.optString("health", "unknown"),
                backlog = long(m, "backlog"),
                lastRun = long(m, "last_run"),
                lastOutcome = str(m, "last_outcome"),
                lastError = str(m, "last_error"),
                counters = longs(m.optJSONObject("counters")),
            )
        }.toList()
        val t1 = mods.optJSONObject("folders_tier1")?.optJSONObject("tier1")?.let(::tier1)
        // the status block nests the counts under graph.stats, with the backfill beside them; /v1/graph/stats is flat
        val graph = mods.optJSONObject("search_graph")?.optJSONObject("graph")?.let { g ->
            g.optJSONObject("stats")?.let { st -> graph(JSONObject(st.toString()).put("backfill", g.opt("backfill") ?: JSONObject.NULL)) } ?: graph(g)
        }
        return IntelStatus(
            service = o.optString("service", ""),
            version = str(o, "version"),
            spendUsd = o.optDouble("spend_usd", 0.0).let { if (it.isNaN()) 0.0 else it },
            modules = modules,
            tier1 = t1,
            graph = graph,
        )
    }

    fun tier1(t: JSONObject): Tier1Model {
        val per = t.optJSONObject("held_out")?.optJSONObject("per_label") ?: JSONObject()
        val agreement = t.optJSONObject("agreement_with_tier0") ?: JSONObject()
        val trained = t.optJSONObject("export_per_class") ?: JSONObject()
        val apply = t.optJSONObject("apply") ?: JSONObject()
        val written = apply.optJSONObject("keywords_written") ?: JSONObject()
        val target = dbl(apply, "target_precision") ?: str(apply, "target_precision")?.toDoubleOrNull()
        val names = (per.keys().asSequence() + agreement.keys().asSequence()).toSortedSet()
        val labels = names.map { l ->
            val p = per.optJSONObject(l)
            val a = agreement.optJSONObject(l)
            LabelMetric(
                label = l,
                precision = p?.let { dbl(it, "precision") },
                recall = p?.let { dbl(it, "recall") },
                trained = long(trained, l),
                heldOutN = p?.let { long(it, "n") },
                decided = a?.let { long(it, "decided") },
                agree = a?.let { long(it, "agree") },
                written = written.optJSONObject("\$c3s_$l")?.let { long(it, "total") },
            )
        }
        val thresholds = t.optJSONObject("thresholds")
        return Tier1Model(
            mode = t.optString("mode", "shadow"),
            model = str(t, "model"),
            servedVersion = long(t, "served_version"),
            heldOutPrecision = dbl(t, "held_out_precision"),
            targetPrecision = target,
            threshold = thresholds?.let { th -> target?.let { dbl(th, it.toString()) } ?: th.keys().asSequence().firstOrNull()?.let { dbl(th, it) } },
            halted = str(apply, "halted"),
            lastTrain = long(t, "last_train"),
            lastTrainOutcome = str(t, "last_train_outcome"),
            labels = labels,
            outcomes = longs(apply.optJSONObject("outcomes")),
        )
    }

    fun graph(g: JSONObject): GraphStats = GraphStats(
        nodes = g.optLong("nodes", 0),
        edges = g.optLong("edges", 0),
        messages = g.optLong("messages", 0),
        nodesByKind = longs(g.optJSONObject("nodes_by_kind")),
        edgesByKind = longs(g.optJSONObject("edges_by_kind")),
        backfill = g.opt("backfill")?.takeUnless { it == JSONObject.NULL }?.let { b -> (b as? JSONObject)?.let { str(it, "state") ?: it.toString() } ?: b.toString() },
    )

    fun taxonomy(o: JSONObject): List<IntelFolder> {
        val arr = o.optJSONArray("folders") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val f = arr.optJSONObject(i) ?: return@mapNotNull null
            IntelFolder(
                code = str(f, "code") ?: return@mapNotNull null,
                name = f.optString("name", ""),
                axis = str(f, "axis"),
                keyword = str(f, "keyword"),
                kind = f.optString("kind", ""),
                parent = str(f, "parent"),
            )
        }
    }

    fun usage(o: JSONObject): Usage {
        val group = o.optString("group", "service")
        val arr = o.optJSONArray("rows") ?: JSONArray()
        val rows = (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            UsageRow(
                key = str(r, group) ?: return@mapNotNull null,
                calls = r.optLong("calls", 0),
                costUsd = r.optDouble("cost_usd", 0.0),
                promptTokens = r.optLong("prompt_tokens", 0),
                completionTokens = r.optLong("completion_tokens", 0),
                localCalls = r.optLong("local_calls", 0),
            )
        }
        val total = o.optJSONObject("total") ?: JSONObject()
        return Usage(group, str(o, "from"), str(o, "to"), rows, total.optDouble("cost_usd", 0.0), total.optLong("calls", 0), total.optLong("local_calls", 0))
    }

    /** The rows of [u] that belong to the mail services: by service id, or by the `service model` pair's first word. */
    fun mailRows(u: Usage, services: Set<String>? = null): List<UsageRow> = u.rows.filter { r ->
        val svc = r.key.substringBefore(' ')
        svc.startsWith(MAIL_PREFIX) && (services == null || svc in services)
    }

    fun budgets(o: JSONObject): Budgets {
        fun row(scope: String, r: JSONObject) = BudgetRow(
            scope = scope,
            cap = r.optJSONObject("cap")?.let { Cap(dbl(it, "daily_usd"), dbl(it, "monthly_usd")) } ?: Cap(null, null),
            spentTodayUsd = r.optDouble("spent_today_usd", 0.0),
            spentMonthUsd = r.optDouble("spent_month_usd", 0.0),
        )
        fun rows(x: JSONObject?) = x?.keys()?.asSequence()?.sorted()?.map { row(it, x.getJSONObject(it)) }?.toList().orEmpty()
        return Budgets(o.optJSONObject("global")?.let { row("global", it) }, rows(o.optJSONObject("services")), rows(o.optJSONObject("models")))
    }

    /**
     * The body of ONE budget change, in the gateway's Overrides shape: `{"global": cap}` or `{"services"|"models": {scope: cap}}`.
     * Caps are finite and >= 0 (the gateway refuses anything else; refused here first, so nothing is sent).
     */
    fun budgetUpdate(kind: String, scope: String, cap: Cap): String {
        require(kind == "global" || kind == "services" || kind == "models") { "budget kind is global, services or models" }
        listOfNotNull(cap.dailyUsd, cap.monthlyUsd).forEach { require(it.isFinite() && it >= 0.0) { "caps are finite and >= 0" } }
        val c = JSONObject().apply {
            cap.dailyUsd?.let { put("daily_usd", it) }
            cap.monthlyUsd?.let { put("monthly_usd", it) }
        }
        return (if (kind == "global") JSONObject().put("global", c) else JSONObject().put(kind, JSONObject().put(scope, c))).toString()
    }

    /** The Decisions Engine's `keys` answer for [provider]: held and the last four characters, never a key. */
    fun engineKey(o: JSONObject, provider: String = "openrouter"): KeyHeld? {
        if (!o.optBoolean("ok", false)) return null
        val arr = o.optJSONArray("providers") ?: return KeyHeld(false, null)
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            if (p.optString("id") == provider) return KeyHeld(p.optBoolean("key_present", false), str(p, "key_hint")?.takeLast(4))
        }
        return KeyHeld(false, null)
    }

    /** The gateway's own key status (`/v1/key` c3.key_status, or `/v1/admin/keys`): `{providers: [{provider, held, last4}]}`. */
    fun gatewayKey(o: JSONObject, provider: String = "openrouter"): KeyHeld? {
        val ks = o.optJSONObject("c3")?.optJSONObject("key_status") ?: o
        val arr = ks.optJSONArray("providers") ?: return null
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            if (p.optString("provider") == provider) return KeyHeld(p.optBoolean("held", false), str(p, "last4"))
        }
        return KeyHeld(false, null)
    }

    /** The service's error type (`{"error": {"type": ...}}`), e.g. switched_off, not_forwarded, unauthorized. */
    fun errorType(body: String): String? = runCatching { JSONObject(body).optJSONObject("error")?.let { str(it, "type") } }.getOrNull()

    private fun str(o: JSONObject, k: String): String? = if (!o.has(k) || o.isNull(k)) null else o.optString(k).ifBlank { null }
    private fun long(o: JSONObject, k: String): Long? = if (!o.has(k) || o.isNull(k)) null else (o.opt(k) as? Number)?.toLong()
    private fun dbl(o: JSONObject, k: String): Double? = if (!o.has(k) || o.isNull(k)) null else (o.opt(k) as? Number)?.toDouble()
    private fun longs(o: JSONObject?): Map<String, Long> =
        o?.keys()?.asSequence()?.mapNotNull { k -> (o.opt(k) as? Number)?.let { k to it.toLong() } }?.toMap().orEmpty()
}

/**
 * #2214 M9 Refile: a human decision on ONE axis, sent as `POST /v1/intel/feedback {email_id, keyword}`. The keyword is the
 * declared folder's own (`$c3<axis>_<code>`); the service adds the axis' manual marker (`$c3<axis>_m`) and replaces that
 * axis' previous value in the same patch, so one request is one keyword on one axis, never a mailbox move.
 */
object Refile {
    private val KEYWORD = Regex("""^\${'$'}c3[a-z]_[0-9a-z]+$""")

    /** The folders Refile may offer for [axis]: declared, keyword-carrying, never a manual marker. */
    fun choices(folders: List<IntelFolder>, axis: String): List<IntelFolder> =
        folders.filter { it.axis == axis && it.keyword != null && KEYWORD.matches(it.keyword) && !it.keyword.endsWith("_m") }

    /** The axes Refile offers, in taxonomy order. */
    fun axes(folders: List<IntelFolder>): List<String> = folders.mapNotNull { f -> f.axis?.takeIf { choices(folders, it).isNotEmpty() } }.distinct()

    /** The request body for refiling [emailId] into [folder]; refused for a folder with no declared keyword. */
    fun body(emailId: String, folder: IntelFolder): String {
        val kw = folder.keyword
        require(emailId.isNotBlank()) { "no mail to refile" }
        require(kw != null && KEYWORD.matches(kw) && !kw.endsWith("_m")) { "${folder.code} carries no declared keyword" }
        return JSONObject().put("email_id", emailId).put("keyword", kw).toString()
    }
}

/**
 * #2214 M10 the search box's mode selector: Keyword (the app's own search) | Semantic | Hybrid | Graph. Every mode is ALWAYS
 * offered; one whose module is off or whose service cannot be reached is greyed out (disabled, never hidden) with its reason, and
 * a search in it falls back to Keyword and says so. Semantic and Hybrid need search_semantic, Graph needs search_graph.
 */
enum class SearchMode(val wire: String, val module: String?) {
    KEYWORD("keyword", null), SEMANTIC("semantic", "search_semantic"), HYBRID("hybrid", "search_semantic"), GRAPH("graph", "search_graph")
}

data class ModeAvailability(val mode: SearchMode, val available: Boolean, val reason: String?)

object SearchModes {
    const val UNREACHABLE = "the Mail Intelligence service cannot be reached"

    fun availability(status: IntelStatus?, unreachable: String? = null): List<ModeAvailability> = SearchMode.values().map { m ->
        when (m) {
            SearchMode.KEYWORD -> ModeAvailability(m, true, null)
            else -> {
                val id = m.module!!
                val mod = status?.module(id)
                val why = when {
                    status == null -> unreachable ?: UNREACHABLE
                    mod == null -> "$id is not reported by the service"
                    !mod.switchOn -> "$id is switched off"
                    mod.health != "ok" -> "$id is ${mod.health}"
                    else -> null
                }
                ModeAvailability(m, why == null, why)
            }
        }
    }

    /** The mode a search in [requested] actually runs in, and the note shown when it fell back. */
    fun effective(requested: SearchMode, availability: List<ModeAvailability>): Pair<SearchMode, String?> {
        val a = availability.firstOrNull { it.mode == requested }
        return if (a == null || a.available) requested to null else SearchMode.KEYWORD to "Keyword search: ${a.reason}"
    }

    /**
     * The mail ids a Semantic/Hybrid answer (`/v1/search`: results[].email_id) or a Graph answer (`/v1/graph/threads`:
     * threads[].last_email_id) names, in the service's order, without duplicates. The app draws them as its own list rows.
     */
    fun hitIds(mode: SearchMode, o: JSONObject): List<String> {
        val (arr, field) = if (mode == SearchMode.GRAPH) o.optJSONArray("threads") to "last_email_id" else o.optJSONArray("results") to "email_id"
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.optString(field)?.ifBlank { null } }.distinct()
    }
}
