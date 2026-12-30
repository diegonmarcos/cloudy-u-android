package app.sterna.intel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #2214 M9-M11 the page models of the Intelligence section, parsed from the service's and the gateway's own answers. Pure
 * (kotlinx.serialization, shared with the web build), so every field the pages draw is unit-tested against the wire shape (IntelModelsTest). Nothing here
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

    fun status(o: JsonObject): IntelStatus {
        val mods = o.obj("modules") ?: JsonObject(emptyMap())
        val modules = mods.keys.sorted().map { id ->
            val m = mods.getValue(id) as JsonObject
            IntelModule(
                id = id,
                switchOn = m.flag("switch"),
                health = m.text("health", "unknown"),
                backlog = long(m, "backlog"),
                lastRun = long(m, "last_run"),
                lastOutcome = str(m, "last_outcome"),
                lastError = str(m, "last_error"),
                counters = longs(m.obj("counters")),
            )
        }
        val t1 = mods.obj("folders_tier1")?.obj("tier1")?.let(::tier1)
        // the status block nests the counts under graph.stats, with the backfill beside them; /v1/graph/stats is flat
        val graph = mods.obj("search_graph")?.obj("graph")?.let { g ->
            g.obj("stats")?.let { st -> graph(JsonObject(st + ("backfill" to (g["backfill"] ?: JsonNull)))) } ?: graph(g)
        }
        return IntelStatus(
            service = o.text("service"),
            version = str(o, "version"),
            spendUsd = o.num("spend_usd"),
            modules = modules,
            tier1 = t1,
            graph = graph,
        )
    }

    fun tier1(t: JsonObject): Tier1Model {
        val per = t.obj("held_out")?.obj("per_label") ?: JsonObject(emptyMap())
        val agreement = t.obj("agreement_with_tier0") ?: JsonObject(emptyMap())
        val trained = t.obj("export_per_class") ?: JsonObject(emptyMap())
        val apply = t.obj("apply") ?: JsonObject(emptyMap())
        val written = apply.obj("keywords_written") ?: JsonObject(emptyMap())
        val target = dbl(apply, "target_precision") ?: str(apply, "target_precision")?.toDoubleOrNull()
        val names = (per.keys + agreement.keys).sorted()
        val labels = names.map { l ->
            val p = per.obj(l)
            val a = agreement.obj(l)
            LabelMetric(
                label = l,
                precision = p?.let { dbl(it, "precision") },
                recall = p?.let { dbl(it, "recall") },
                trained = long(trained, l),
                heldOutN = p?.let { long(it, "n") },
                decided = a?.let { long(it, "decided") },
                agree = a?.let { long(it, "agree") },
                written = written.obj("\$c3s_$l")?.let { long(it, "total") },
            )
        }
        val thresholds = t.obj("thresholds")
        return Tier1Model(
            mode = t.text("mode", "shadow"),
            model = str(t, "model"),
            servedVersion = long(t, "served_version"),
            heldOutPrecision = dbl(t, "held_out_precision"),
            targetPrecision = target,
            threshold = thresholds?.let { th -> target?.let { dbl(th, it.toString()) } ?: th.keys.firstOrNull()?.let { dbl(th, it) } },
            halted = str(apply, "halted"),
            lastTrain = long(t, "last_train"),
            lastTrainOutcome = str(t, "last_train_outcome"),
            labels = labels,
            outcomes = longs(apply.obj("outcomes")),
        )
    }

    fun graph(g: JsonObject): GraphStats = GraphStats(
        nodes = g.count("nodes"),
        edges = g.count("edges"),
        messages = g.count("messages"),
        nodesByKind = longs(g.obj("nodes_by_kind")),
        edgesByKind = longs(g.obj("edges_by_kind")),
        backfill = g["backfill"]?.takeUnless { it is JsonNull }?.let { b -> (b as? JsonObject)?.let { str(it, "state") ?: it.toString() } ?: (b as? JsonPrimitive)?.content ?: b.toString() },
    )

    fun taxonomy(o: JsonObject): List<IntelFolder> {
        return o.arr("folders").mapNotNull { e ->
            val f = e as? JsonObject ?: return@mapNotNull null
            IntelFolder(
                code = str(f, "code") ?: return@mapNotNull null,
                name = f.text("name"),
                axis = str(f, "axis"),
                keyword = str(f, "keyword"),
                kind = f.text("kind"),
                parent = str(f, "parent"),
            )
        }
    }

    fun usage(o: JsonObject): Usage {
        val group = o.text("group", "service")
        val rows = o.arr("rows").mapNotNull { e ->
            val r = e as? JsonObject ?: return@mapNotNull null
            UsageRow(
                key = str(r, group) ?: return@mapNotNull null,
                calls = r.count("calls"),
                costUsd = r.num("cost_usd"),
                promptTokens = r.count("prompt_tokens"),
                completionTokens = r.count("completion_tokens"),
                localCalls = r.count("local_calls"),
            )
        }
        val total = o.obj("total") ?: JsonObject(emptyMap())
        return Usage(group, str(o, "from"), str(o, "to"), rows, total.num("cost_usd"), total.count("calls"), total.count("local_calls"))
    }

    /** The rows of [u] that belong to the mail services: by service id, or by the `service model` pair's first word. */
    fun mailRows(u: Usage, services: Set<String>? = null): List<UsageRow> = u.rows.filter { r ->
        val svc = r.key.substringBefore(' ')
        svc.startsWith(MAIL_PREFIX) && (services == null || svc in services)
    }

    fun budgets(o: JsonObject): Budgets {
        fun row(scope: String, r: JsonObject) = BudgetRow(
            scope = scope,
            cap = r.obj("cap")?.let { Cap(dbl(it, "daily_usd"), dbl(it, "monthly_usd")) } ?: Cap(null, null),
            spentTodayUsd = r.num("spent_today_usd"),
            spentMonthUsd = r.num("spent_month_usd"),
        )
        fun rows(x: JsonObject?) = x?.keys?.sorted()?.map { row(it, x.getValue(it) as JsonObject) }.orEmpty()
        return Budgets(o.obj("global")?.let { row("global", it) }, rows(o.obj("services")), rows(o.obj("models")))
    }

    /**
     * The body of ONE budget change, in the gateway's Overrides shape: `{"global": cap}` or `{"services"|"models": {scope: cap}}`.
     * Caps are finite and >= 0 (the gateway refuses anything else; refused here first, so nothing is sent).
     */
    fun budgetUpdate(kind: String, scope: String, cap: Cap): String {
        require(kind == "global" || kind == "services" || kind == "models") { "budget kind is global, services or models" }
        listOfNotNull(cap.dailyUsd, cap.monthlyUsd).forEach { require(it.isFinite() && it >= 0.0) { "caps are finite and >= 0" } }
        val c = buildJsonObject {
            cap.dailyUsd?.let { put("daily_usd", it) }
            cap.monthlyUsd?.let { put("monthly_usd", it) }
        }
        return buildJsonObject { if (kind == "global") put("global", c) else put(kind, buildJsonObject { put(scope, c) }) }.toString()
    }

    /** The Decisions Engine's `keys` answer for [provider]: held and the last four characters, never a key. */
    fun engineKey(o: JsonObject, provider: String = "openrouter"): KeyHeld? {
        if (!o.flag("ok")) return null
        val arr = o["providers"] as? JsonArray ?: return KeyHeld(false, null)
        for (p in arr.filterIsInstance<JsonObject>()) {
            if (p.text("id") == provider) return KeyHeld(p.flag("key_present"), str(p, "key_hint")?.takeLast(4))
        }
        return KeyHeld(false, null)
    }

    /** The gateway's own key status (`/v1/key` c3.key_status, or `/v1/admin/keys`): `{providers: [{provider, held, last4}]}`. */
    fun gatewayKey(o: JsonObject, provider: String = "openrouter"): KeyHeld? {
        val ks = o.obj("c3")?.obj("key_status") ?: o
        val arr = ks["providers"] as? JsonArray ?: return null
        for (p in arr.filterIsInstance<JsonObject>()) {
            if (p.text("provider") == provider) return KeyHeld(p.flag("held"), str(p, "last4"))
        }
        return KeyHeld(false, null)
    }

    /** The service's error type (`{"error": {"type": ...}}`), e.g. switched_off, not_forwarded, unauthorized. */
    fun errorType(body: String): String? = runCatching { parse(body).obj("error")?.let { str(it, "type") } }.getOrNull()

    /** An answer's body as the object every parser reads; throws when it is not one. */
    fun parse(body: String): JsonObject = Json.parseToJsonElement(body) as JsonObject

    private fun str(o: JsonObject, k: String): String? = o[k]?.takeUnless { it is JsonNull }?.let { o.text(k).ifBlank { null } }
    private fun number(o: JsonObject, k: String): String? = (o[k] as? JsonPrimitive)?.takeUnless { it is JsonNull || it.isString }?.content
    private fun long(o: JsonObject, k: String): Long? = number(o, k)?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }
    private fun dbl(o: JsonObject, k: String): Double? = number(o, k)?.toDoubleOrNull()
    private fun longs(o: JsonObject?): Map<String, Long> =
        o?.keys?.mapNotNull { k -> long(o, k)?.let { k to it } }?.toMap().orEmpty()

    // an absent field reads as its default, as the page draws it
    private fun JsonObject.obj(k: String): JsonObject? = get(k) as? JsonObject
    private fun JsonObject.arr(k: String): List<JsonElement> = (get(k) as? JsonArray).orEmpty()
    private fun JsonObject.text(k: String, or: String = ""): String =
        get(k)?.let { if (it is JsonNull) null else (it as? JsonPrimitive)?.content ?: it.toString() } ?: or
    private fun JsonObject.flag(k: String): Boolean = (get(k) as? JsonPrimitive)?.content?.equals("true", ignoreCase = true) == true
    private fun JsonObject.num(k: String): Double = (get(k) as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeUnless { it.isNaN() } ?: 0.0
    private fun JsonObject.count(k: String): Long = (get(k) as? JsonPrimitive)?.content?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() } ?: 0L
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
        return buildJsonObject { put("email_id", emailId); put("keyword", kw) }.toString()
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
    fun hitIds(mode: SearchMode, o: JsonObject): List<String> {
        val (list, field) = if (mode == SearchMode.GRAPH) "threads" to "last_email_id" else "results" to "email_id"
        return (o[list] as? JsonArray).orEmpty()
            .mapNotNull { ((it as? JsonObject)?.get(field) as? JsonPrimitive)?.takeUnless { v -> v is JsonNull }?.content?.ifBlank { null } }
            .distinct()
    }
}
