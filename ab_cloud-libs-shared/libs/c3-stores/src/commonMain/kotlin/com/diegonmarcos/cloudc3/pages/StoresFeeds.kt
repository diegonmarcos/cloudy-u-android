package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.StoresBoard.Board
import com.diegonmarcos.cloudc3.pages.StoresBoard.Fact
import com.diegonmarcos.cloudc3.pages.StoresBoard.Line
import com.diegonmarcos.cloudc3.pages.StoresBoard.Read
import com.diegonmarcos.cloudc3.pages.StoresBoard.Row
import com.diegonmarcos.cloudc3.pages.StoresBoard.Section
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2219 #2274 Stores > Tickets: the fleet's ticket system (the Product Backlog of cloud-me-pvt-tasks) as a Stores board. Source: the generated ticket index
 * (1___BACKLOG___/1.1.Product-Backlog/dist/tickets-index.json, a manifest of shards, every ticket open and done, nothing dropped), read as `contents`
 * through [TicketSources] (mesh, public route, GitHub). Pages: Open, All, Owner-pending, Awaiting phone check, Completed. State chips are the status, then project and flag chips; the views are
 * the backlog site's cuts (project, repo, status, scope, priority, batch, effort, model). Opening a ticket reads its own file (description, progress, every other
 * field) and its asset directory; a search also reads the text shards (description and progress of every listed ticket). Pure (no Android): StoresFeedsTest runs it.
 */
object StoresTickets {
    const val REPO = "diegonmarcos/cloud-me-pvt-tasks"
    const val ROOT = "1___BACKLOG___/1.1.Product-Backlog"
    const val DIST = "$ROOT/dist"
    const val ASSETS = "4___ASSETS___"
    const val SCHEMA = "tickets-index/v1"
    const val TEXT_SCHEMA = "tickets-text/v1"
    const val OWNER = "diegonmarcos"

    private fun encodePath(p: String) = p.replace("%", "%25").replace(" ", "%20").replace("#", "%23").replace("&", "%26").replace("?", "%3F").replace("+", "%2B")

    /** The repository path a [repoPath] names (the reverse of [encodePath]). */
    fun relOf(route: String) = route.substringAfter("contents?path=").replace("%20", " ").replace("%23", "#").replace("%26", "&").replace("%3F", "?").replace("%2B", "+").replace("%25", "%")

    /** The git-proxy route of one file or directory of the repo. */
    fun repoPath(path: String) = "/git/repos/$REPO/contents?path=${encodePath(path)}"
    fun contentsPath(rel: String) = repoPath("$DIST/$rel")
    val MANIFEST = "gp:" + contentsPath("tickets-index.json")
    fun shardKey(file: String) = "gp:" + contentsPath(file)
    fun fileKey(file: String) = "gp:" + repoPath("$ROOT/$file")
    fun assetsKey(id: String) = "gp:" + repoPath("$ASSETS/$id")
    fun assetKey(path: String) = "gp:" + repoPath(path)
    /** #2327 a key read through the ticket address chain. */
    fun isTicketKey(key: String) = key.startsWith("gp:/git/repos/$REPO/")

    /** The source that gave the listed tickets (a kept copy says so), then each source that failed with its reason. */
    fun sourceLines(reads: List<Read>): List<String> {
        val answered = reads.filter { it.body != null && it.source.isNotBlank() }
        val kept = answered.any { it.error != null }
        return listOfNotNull(answered.map { it.source }.distinct().takeIf { it.isNotEmpty() }?.let { "source: " + (if (kept) "kept copy, read from " else "") + it.joinToString(" + ") }) +
            reads.flatMap { it.tried }.distinctBy { it.substringBefore(':') }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.n(k: String) = s(k).toIntOrNull() ?: 0
    private fun JsonObject.b(k: String) = s(k) == "true"
    private fun JsonObject.strs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.contentOrNull }
    private fun parseObject(text: String?) = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    /** The bytes of a git-proxy `contents` answer ({encoding: base64, content}); null when it is not a file, too large for inline content or unreadable. */
    @OptIn(ExperimentalEncodingApi::class)
    fun decodeBytes(body: String?): ByteArray? {
        val o = parseObject(body) ?: return null
        if (o.s("encoding") != "base64") return null
        return runCatching { Base64.Mime.decode(o.s("content")) }.getOrNull()
    }

    fun decode(body: String?): String? = decodeBytes(body)?.decodeToString()

    data class ShardRef(val file: String, val count: Int, val kind: String = "")

    private fun refs(manifestBody: String?, list: String): List<ShardRef> {
        val m = parseObject(decode(manifestBody)) ?: return emptyList()
        if (m.s("schema") != SCHEMA) return emptyList()
        return (m[list] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> ShardRef(o.s("file"), o.n("count"), o.s("kind")) } }
    }

    /** The shards the manifest lists, in order; empty when the manifest is unreadable. */
    fun shards(manifestBody: String?) = refs(manifestBody, "shards")

    /** The search text shards a page needs: Completed the done ones, All both, the other pages the open ones. */
    fun textShards(manifestBody: String?, page: String) = refs(manifestBody, "text").filter { page in listOf("all", "history", "summary") || it.kind == (if (page == "done") "done" else "open") }

    /** #2509 one roadmap item (data/roadmap.json): [target] is YYYY-MM, "" until the owner sets one. */
    data class Item(val id: String, val title: String, val target: String, val order: Int, val depends: List<String>)

    /** #2509 what the manifest declares: the roadmap items, the stage a status stands in and the groupings (data/ticket-board.json). */
    data class Declared(val items: List<Item> = emptyList(), val statusStage: Map<String, String> = STATUS_STAGE, val views: List<Pair<String, String>> = ROADMAP_VIEWS) {
        fun title(id: String) = items.firstOrNull { it.id == id }?.title
    }

    /** What an index without a board declaration stands for; any status not named is idle. */
    val STATUS_STAGE = mapOf("in_progress" to "doing", "owner_pending" to "doing", "built" to "post_tests", "completed" to "completed", "accepted" to "completed", "on_device" to "completed", "shipped" to "completed")
    val ROADMAP_VIEWS = listOf("items" to "Items", "project" to "By project", "repo" to "By repo", "category" to "By category", "family" to "By family", "scope" to "By scope", "priority" to "By priority",
        "group" to "By status group", "batch" to "By batch", "effort" to "By effort", "model" to "By model")

    fun declared(manifestBody: String?): Declared {
        val m = parseObject(decode(manifestBody)) ?: return Declared()
        val items = (m["roadmap"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> Item(o.s("id"), o.s("title"), o.s("target"), o.n("order"), o.strs("depends")) } }.sortedBy { it.order }
        val board = m["board"] as? JsonObject
        val stages = (board?.get("status_stage") as? JsonObject)?.mapValues { word(it.value) }
        val views = (board?.get("views") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> o.s("id") to o.s("label") } }
        return Declared(items, stages ?: STATUS_STAGE, views.ifEmpty { ROADMAP_VIEWS })
    }

    /** The source keys the page reads: the manifest, the shards it names, and while a search is typed the text shards. */
    fun keys(manifestBody: String?, page: String = "all", searching: Boolean = false): List<String> =
        listOf(MANIFEST) + (shards(manifestBody) + if (searching) textShards(manifestBody, page) else emptyList()).map { shardKey(it.file) }

    /** One ticket of the index, every field of an entry (see the backlog's data layer). */
    data class Ticket(
        val id: String, val ticket: String, val subject: String, val activeForm: String, val status: String, val priority: String,
        val area: String, val areaName: String, val project: String, val projectName: String, val family: String, val familyName: String,
        val repos: List<String>, val blocks: List<String>, val blockedBy: List<String>, val progressLast: String, val progressCount: Int,
        val created: String, val updated: String, val statusDate: String, val shipped: Boolean, val ownerPending: Boolean,
        val effort: String = "", val complexity: String = "", val agentModel: String = "", val agentSlot: String = "", val batch: String = "",
        val icon: String = "", val note: String = "", val tags: List<String> = emptyList(), val file: String = "",
        val commit: String = "", val stage: String = "", val stageAt: String = "",
        val roadmap: String = "", val holdReason: String = "", val easyWin: Boolean = false, val awaitingPhoneCheck: Boolean = false,
    ) {
        val state get() = stateOf(status)
        val open get() = state != "completed" && state != "accepted"
    }

    // the answers are parsed once: every board build asks again for the same bodies
    private val shardMemo = HashMap<String, List<Ticket>>()
    private val textMemo = HashMap<String, Map<String, String>>()
    private fun <T> memo(m: HashMap<String, T>, body: String, make: () -> T): T = m[body] ?: make().also { if (m.size > 40) m.clear(); m[body] = it }

    fun parseShard(body: String?): List<Ticket> = if (body == null) emptyList() else memo(shardMemo, body) {
        val o = parseObject(decode(body))
        if (o == null || o.s("schema") != SCHEMA) emptyList() else (o["tickets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { t ->
            Ticket(t.s("id"), t.s("ticket"), t.s("subject"), t.s("activeForm"), t.s("status"), t.s("priority"), t.s("area"), t.s("areaName"), t.s("project"), t.s("projectName"),
                t.s("family"), t.s("familyName"), t.strs("repos"), t.strs("blocks"), t.strs("blockedBy"), t.s("progressLast"), t.n("progressCount"), t.s("created"), t.s("updated"),
                t.s("statusDate"), t.b("shipped"), t.b("ownerPending"), t.s("effort"), t.s("complexity"), t.s("agentModel"), t.s("agentSlot"), t.s("batch"),
                t.s("icon"), t.s("note"), t.strs("tags"), t.s("file"),
                t.s("commit"), t.s("stage"), t.s("stageAt"), t.s("roadmap"), t.s("holdReason"), t.b("easyWin"), t.b("awaitingPhoneCheck"))
        } }
    }

    fun parseText(body: String?): Map<String, String> = if (body == null) emptyMap() else memo(textMemo, body) {
        val o = parseObject(decode(body))
        if (o == null || o.s("schema") != TEXT_SCHEMA) emptyMap() else (o["tickets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { t -> t.s("id") to t.s("text").lowercase() } }.toMap()
    }

    val STATES = listOf("in_progress" to "In progress", "pending" to "Pending", "owner_pending" to "Owner-pending", "on_hold" to "On hold", "built" to "Built", "on_device" to "On device", "accepted" to "Accepted", "shipped" to "Awaiting phone check", "completed" to "Completed", "other" to "Other status")

    fun stateOf(status: String): String = when {
        status == "completed" || status == "DONE" -> "completed"
        status == "BUILT" -> "built"
        status == "ON DEVICE" -> "on_device"
        status == "ACCEPTED" -> "accepted"
        status.startsWith("SHIPPED") -> "shipped"
        status == "owner-pending" -> "owner_pending"
        status == "in_progress" || status == "pending" || status == "on_hold" -> status
        else -> "other"
    }

    /** #2480 the six stages: (metadata.stage, heading). A ticket always has one. */
    val STAGES = listOf("idle" to "0 Idle", "doing" to "1 Doing", "pre_checks" to "2 Pre-checks", "compiling" to "3 Compiling", "post_tests" to "4 Post-tests", "completed" to "5 Completed")
    val GROUPS = STAGES.map { it.second }
    /** The condition of the current stage: derived, never stored, never blank. */
    val STAGE_STATES = listOf("running" to "Running", "green" to "Green", "red" to "Red", "question" to "Waiting: Question", "action" to "Waiting: Action", "stale" to "Stale", "regression" to "Regression")
    /** The hand switches made on this phone, kept until the ticket index carries a newer one: {"<id>":"<stage>|<ISO time>"}. */
    const val SWITCHED = "tickets:switched"

    fun switches(body: String?): Map<String, Pair<String, String>> =
        parseObject(body)?.entries.orEmpty().associate { (id, v) -> word(v).let { id to (it.substringBefore('|') to it.substringAfter('|', "")) } }

    fun withSwitch(body: String?, id: String, stage: String, at: String): String =
        JsonObject(parseObject(body).orEmpty() + (id to JsonPrimitive("$stage|$at"))).toString()

    /** The ticket file [text] with its stage switched and everything else as it was; null (nothing is written) when it is not ticket [id] or [stage] is no stage. */
    fun switched(text: String?, id: String, stage: String, at: String): String? {
        val doc = parseObject(text) ?: return null
        if (doc.s("id") != id || STAGES.none { it.first == stage }) return null
        val meta = (doc["metadata"] as? JsonObject).orEmpty() + ("stage" to JsonPrimitive(stage)) + ("stage_at" to JsonPrimitive(at))
        return pretty.encodeToString(JsonElement.serializer(), JsonObject(doc + ("metadata" to JsonObject(meta)))) + "\n"
    }

    /** The repositories whose workflow runs the page reads (the same reads as Stores > Workflows). */
    val RUN_REPOS = listOf("cloudy-u-android", "cloudy-u-containers", "cloudy-t-infra", "cloud-me-pub-stack", "cloudy-u-linux")
    val RUN_KEYS = RUN_REPOS.map { StoresBoard.ghRuns(it) }

    const val DOING_LIMIT_S = 3 * 86_400L
    const val CHECK_LIMIT_S = 86_400L

    /** 2 Pre-checks, 3 Compiling, 4 Post-tests: what a workflow checks, read from its file name. */
    private val POST = Regex("emulator|mutation|e2e|screenshot|shots|render|smoke|verify|^test-")
    private val BUILD = Regex("^ship|build|deploy")
    fun phase(file: String) = when { POST.containsMatchIn(file) -> 4; BUILD.containsMatchIn(file) -> 3; else -> 2 }

    private val runMemo = HashMap<String, List<StoresBoard.GhRun>>()
    private val LEADING_IDS = Regex("^(?:#\\d+[\\s,+/&]*)+")
    private val ID = Regex("#(\\d+)")

    /** The CI runs read, found by the ticket they belong to: the commit its evidence names, or a commit subject that starts with its number. */
    class Runs(val all: List<Pair<String, StoresBoard.GhRun>>) {
        private val bySha = all.groupBy { it.second.sha.take(7) }
        private val byId = all.flatMap { r -> ID.findAll(LEADING_IDS.find(r.second.title)?.value.orEmpty()).map { it.groupValues[1] to r }.toList() }.groupBy({ it.first }, { it.second })
        private val newest = all.filter { verdict(it.second) != "" }.groupBy { it.first to it.second.file }.mapValues { g -> g.value.maxBy { it.second.startS ?: 0L }.second }
        fun of(t: Ticket): List<Pair<String, StoresBoard.GhRun>> {
            val bySame = if (t.commit.length < 7) null else bySha[t.commit.take(7)]?.filter { it.second.sha.startsWith(t.commit) }
            return (byId[t.id].orEmpty() + bySame.orEmpty()).distinct()
        }
        fun newestOf(repo: String, file: String) = newest[repo to file]
    }

    fun runs(reads: Map<String, Read>) = Runs(RUN_REPOS.flatMap { repo ->
        val body = reads[StoresBoard.ghRuns(repo)]?.body ?: return@flatMap emptyList<Pair<String, StoresBoard.GhRun>>()
        memo(runMemo, body) { StoresBoard.parseGhRuns(body).orEmpty() }.map { repo to it }
    })

    /** running / failed / success; "" for a run that says nothing (cancelled by a newer one, skipped). */
    private fun verdict(r: StoresBoard.GhRun) = if (r.conclusion == "cancelled" || r.conclusion == "skipped") "" else StoresBoard.runState(r).let { if (it == "queued") "running" else if (it == "idle") "" else it }

    /** Where a ticket stands ([stage], an index of [STAGES]), how that stage is doing ([state]), its links to other tickets and the runs read for it. */
    data class Derived(val stage: Int, val state: String, val links: List<String>, val runs: List<Pair<String, StoresBoard.GhRun>> = emptyList()) {
        val section get() = GROUPS[stage]
        val word get() = STAGE_STATES.first { it.first == state }.second
    }

    private val QUESTION = Regex("BLOCKED \\(question\\)", RegexOption.IGNORE_CASE)
    private val ACTION = Regex("BLOCKED \\(action\\)", RegexOption.IGNORE_CASE)
    private val DUPLICATE = Regex("duplicate of #\\d+", RegexOption.IGNORE_CASE)

    /** The stage of a ticket that stores none, from its stored status and the declared mapping. */
    private fun fallback(t: Ticket, mapping: Map<String, String>) = STAGES.indexOfFirst { it.first == mapping[t.state] }.coerceAtLeast(0)

    /**
     * #2480 The stored stage (metadata.stage, or a newer [hand] switch made here) is the ticket's; CI only moves it forward: past the latest check stage whose runs, and
     * every earlier one's, are green. Runs older than the last hand switch do not count. A red or running stage never moves. The state is derived from the same runs.
     */
    fun derive(t: Ticket, ci: Runs, nowS: Long, hand: Pair<String, String>? = null, mapping: Map<String, String> = STATUS_STAGE): Derived {
        val (set, at) = hand?.takeIf { it.second > t.stageAt } ?: (t.stage to t.stageAt)
        val base = STAGES.indexOfFirst { it.first == set }.takeIf { it >= 0 } ?: fallback(t, mapping)
        val linked = ci.of(t)
        val since = StoresPipeline.isoS(at) ?: 0L
        val current = linked.filter { verdict(it.second) != "" && (it.second.startS ?: 0L) >= since }
            .groupBy { it.first to it.second.file }.map { g -> g.value.maxBy { it.second.startS ?: 0L } }
        val phases = current.groupBy({ phase(it.second.file) }, { verdict(it.second) })
        val green = phases.keys.sorted().takeWhile { p -> phases.getValue(p).all { it == "success" } }.maxOrNull()
        val stage = if (base in 1..4 && green != null && green >= base) minOf(green + 1, 5) else base
        // Regression: a workflow green for this completed ticket has since failed
        val regression = stage == 5 && current.any { (repo, r) -> verdict(r) == "success" && ci.newestOf(repo, r.file)?.let { (it.startS ?: 0L) > (r.startS ?: 0L) && verdict(it) == "failed" } == true }
        val running = current.any { verdict(it.second) == "running" }
        val last = (linked.mapNotNull { it.second.updatedS } + listOfNotNull(since.takeIf { it > 0 }, StoresPipeline.isoS(t.statusDate + "T00:00:00Z"))).maxOrNull()
        val state = when {
            regression -> "regression"
            stage < 5 && QUESTION.containsMatchIn(t.progressLast) -> "question"
            stage < 5 && (t.state == "owner_pending" || ACTION.containsMatchIn(t.progressLast)) -> "action"
            stage in 1..4 && current.any { verdict(it.second) == "failed" } -> "red"
            running -> "running"
            stage in 1..4 && last != null && nowS - last > if (stage == 1) DOING_LIMIT_S else CHECK_LIMIT_S -> "stale"
            else -> "green"
        }
        val links = listOfNotNull("blocked".takeIf { t.blockedBy.isNotEmpty() }, "blocks".takeIf { t.blocks.isNotEmpty() },
            "duplicate".takeIf { DUPLICATE.containsMatchIn(t.subject + " " + t.progressLast) })
        return Derived(stage, state, links, linked)
    }

    /** What each page lists. Owner-pending and Awaiting phone check also take the open tickets the backlog marks so in their subject or newest status line. */
    fun inPage(page: String, t: Ticket): Boolean = when (page) {
        "open" -> t.open
        "owner" -> t.open && (t.state == "owner_pending" || t.ownerPending)
        "phone" -> t.open && (t.state == "built" || t.state == "on_device" || t.state == "shipped" || t.shipped || t.awaitingPhoneCheck)
        "done" -> !t.open
        "hold" -> t.state == "on_hold"
        "backlog" -> t.open && t.state != "on_hold"
        else -> true
    }

    val PAGES = listOf("open" to "Open tickets", "all" to "All tickets", "owner" to "Owner-pending tickets", "phone" to "Tickets awaiting phone check", "done" to "Completed tickets", "summary" to "Summary", "hold" to "On Hold", "backlog" to "Backlog \u00B7 Opened", "history" to "History")

    /** #2509 the former Tickets pages, kept as the chips of History. */
    val LISTS = listOf("open" to "Open", "owner" to "Owner-pending", "phone" to "Awaiting phone check", "done" to "Completed")

    /** The backlog site's cuts; the first is the default. */
    val VIEWS = listOf("group" to "By status group", "project" to "By project", "repo" to "By repo", "status" to "By status", "scope" to "By scope", "priority" to "By priority", "batch" to "By batch", "effort" to "By effort", "model" to "By model")
    val EFFORTS = listOf("trivial", "small", "medium", "large", "epic")
    val MODELS = listOf("haiku_low-effort", "sonnet_low-effort", "sonnet_high-effort", "opus_high-effort", "fable-high_effort")

    val FLAGS = listOf("high" to "High priority", "batched" to "Easy wins (batched)", "running" to "Agent running", "idle" to "Idle",
        "blocked" to "Blocked by", "blocks" to "Blocks", "duplicate" to "Duplicate", "owner" to "Owner-pending", "phone" to "Awaiting phone check")
    fun flags(t: Ticket, d: Derived) = d.links + listOfNotNull("high".takeIf { t.priority == "high" }, "batched".takeIf { t.batch.isNotBlank() || t.easyWin }, "running".takeIf { t.icon == "\uD83D\uDFE2" },
        "idle".takeIf { t.icon == "\uD83D\uDFE1" }, "owner".takeIf { inPage("owner", t) }, "phone".takeIf { inPage("phone", t) })

    private fun tone(state: String) = when (state) { "green" -> Tone.OK; "red", "regression" -> Tone.BAD; else -> Tone.WARN }

    private fun scopeLabel(t: Ticket) = "${t.area} ${t.areaName} \u203A ${t.project} ${t.projectName}"
    private fun ordinal(list: List<String>, v: String) = list.indexOf(v).let { if (it < 0) list.size else it }.toString().padStart(2, '0')

    /** The row of a ticket: every field of the entry is a fact or the reason, the last progress entry is a section of its own. */
    fun row(t: Ticket, text: String = "", d: Derived = derive(t, Runs(emptyList()), 0L), road: String = ""): Row = Row(
        id = "ticket:${t.id}", group = d.section, state = t.state, tone = tone(d.state), choices = STAGES, choice = STAGES[d.stage].first,
        title = t.subject.ifBlank { "#${t.id}" }, reason = (if (t.state == "on_hold") "Hold: ${t.holdReason.ifBlank { "no reason recorded" }}" else t.progressLast.ifBlank { "no progress entry" }).take(240),
        metric = t.statusDate.ifBlank { t.updated }, atS = 0L,
        facts = listOf(
            Fact("id", t.id), Fact("ticket", t.ticket.ifBlank { "-" }), Fact("status", t.status), Fact("priority", t.priority), Fact("area", "${t.area} ${t.areaName}"), Fact("project", "${t.project} ${t.projectName}"),
            Fact("family", "${t.family} ${t.familyName}".trim()), Fact("repos", t.repos.joinToString(", ").ifBlank { "-" }), Fact("blocks", t.blocks.joinToString(", ").ifBlank { "-" }),
            Fact("blocked by", t.blockedBy.joinToString(", ").ifBlank { "-" }), Fact("progress entries", t.progressCount.toString()), Fact("created", t.created), Fact("updated", t.updated),
            Fact("status date", t.statusDate.ifBlank { "-" }), Fact("shipped", if (t.shipped) "yes, awaiting the owner" else "no"), Fact("waiting on the owner", if (t.ownerPending) "yes" else "no"),
            Fact("active form", t.activeForm.ifBlank { "-" }), Fact("effort", t.effort.ifBlank { "-" }), Fact("complexity", t.complexity.ifBlank { "-" }), Fact("agent model", t.agentModel.ifBlank { "-" }),
            Fact("agent slot", t.agentSlot.ifBlank { "-" }), Fact("batch", t.batch.ifBlank { "-" }), Fact("assignment", "${t.icon} ${t.note}".trim().ifBlank { "-" }),
            Fact("tags", t.tags.joinToString(", ").ifBlank { "-" }), Fact("ticket file", t.file.ifBlank { "-" }),
            Fact("stage", d.section), Fact("state", d.word), Fact("stage switched", t.stageAt.ifBlank { "-" }), Fact("commit", t.commit.ifBlank { "-" }),
            Fact("roadmap", road.ifBlank { "No roadmap" }), Fact("hold reason", t.holdReason.ifBlank { "-" }),
        ),
        sections = listOf(Section("Last progress entry", listOf(Line(Tone.NONE, t.progressLast.ifBlank { "none recorded" }))),
            Section("CI runs", d.runs.map { (repo, r) -> Line(when (verdict(r)) { "failed" -> Tone.BAD; "running" -> Tone.WARN; "success" -> Tone.OK; else -> Tone.NONE }, "$repo ${r.file} #${r.number}  ${StoresBoard.runState(r)}", url = r.url) })),
        badges = listOf("STATUS ${t.status}", "STAGE ${STAGES[d.stage].second.substringAfter(' ')}", "STATE ${d.word}", if (road.isBlank()) "No roadmap" else "RoadMap: $road") + d.links.map { f -> FLAGS.first { it.first == f }.second },
        chips = listOfNotNull(t.status.takeIf { it.isNotBlank() }, "area ${t.area} ${t.areaName}", "project ${t.project} ${t.projectName}", t.family.takeIf { it.isNotBlank() }?.let { "family $it ${t.familyName}" }) + t.repos,
        meta = mapOf(
            "chip" to t.project, "project" to t.projectName.ifBlank { t.project }, "repo" to (t.repos.firstOrNull() ?: "no repo"), "status" to t.status, "scope" to scopeLabel(t), "priority" to "${t.priority} priority",
            "batch" to t.batch.ifBlank { "not batched" }, "effort" to "${t.effort.ifBlank { "unknown" }} effort", "model" to t.agentModel.ifBlank { "unknown model" },
            "ord_status" to ordinal(STATES.map { it.first }, t.state), "ord_scope" to "${t.area}.${t.project}", "ord_priority" to if (t.priority == "high") "0" else "1",
            "ord_batch" to if (t.batch.isBlank()) "~" else t.batch, "ord_effort" to ordinal(EFFORTS, t.effort), "ord_model" to ordinal(MODELS, t.agentModel),
            "flags" to flags(t, d).joinToString(" "), "f_stage" to STAGES[d.stage].first, "f_state" to d.state, "f_page" to LISTS.map { it.first }.filter { inPage(it, t) }.joinToString(" "),
            // #2509 the summary's counts: an on hold ticket is in no stage, a completed one in no state
            "f_status" to t.state, "f_sumstage" to if (t.state == "on_hold") "" else STAGES[d.stage].first, "f_sumstate" to if (t.open) d.state else "", "f_flag" to flags(t, d).joinToString(" "),
            "search" to searchText(t) + road.lowercase().let { if (it.isBlank()) "" else " $it" } + t.holdReason.lowercase().let { if (it.isBlank()) "" else " $it" } + if (text.isBlank()) "" else " $text", "file" to t.file, "ticket" to t.id,
        ),
    )

    fun searchText(t: Ticket) = listOf("#${t.id}", t.subject, t.status, t.areaName, t.projectName, t.familyName, t.repos.joinToString(" "), t.progressLast, t.activeForm, t.tags.joinToString(" ")).joinToString(" ").lowercase()

    // ── the opened ticket: its own file and its asset directory ───────────

    data class Entry(val date: String, val text: String)

    private val ENTRY_SPLIT = Regex("\\s\\|\\s|\\n{2,}|\\n(?=(?:STATUS[^\\n]{0,20}?)?\\d{4}-\\d{2}-\\d{2})")
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

    /** The progress field (one string or a list) as dated entries, in the order written; an undated entry has no date. */
    fun timeline(progress: List<String>): List<Entry> = progress.flatMap { it.split(ENTRY_SPLIT) }.map { it.trim() }.filter { it.isNotBlank() }
        .map { e -> Entry(DATE.find(e.take(40))?.value.orEmpty(), e) }

    private val SHA = Regex("(?<![0-9A-Za-z_./])[0-9a-f]{7,40}(?![0-9A-Za-z_])")
    private val REPO_WORD = Regex("cloudy?-[a-z0-9]+(?:-[a-z0-9]+)*|_?git-repos-master")

    data class Commit(val repo: String, val sha: String)

    /** The commit ids written in the texts; each is of the last repo of the ticket named before it in the same text, else the ticket's first repo. */
    fun commits(texts: List<String>, repos: List<String>): List<Commit> = texts.flatMap { text ->
        SHA.findAll(text).filter { m -> m.value.any { it.isDigit() } && m.value.any { it in 'a'..'f' } }.mapNotNull { m ->
            val named = REPO_WORD.findAll(text.substring(0, m.range.first)).map { it.value }.lastOrNull { it in repos }
            (named ?: repos.firstOrNull())?.let { Commit(it, m.value) }
        }.toList()
    }.distinctBy { it.sha }

    data class Asset(val name: String, val path: String, val size: Long, val url: String)

    fun assets(body: String?): List<Asset> = (parseObject(body)?.get("entries") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { e ->
        if (e.s("type") != "file") null else Asset(e.s("name"), e.s("path"), e.s("size").toLongOrNull() ?: 0L, e.s("html_url"))
    } }

    fun isImage(name: String) = name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif")
    fun isHtml(name: String) = name.substringAfterLast('.').lowercase() in setOf("html", "htm")

    private fun word(v: JsonElement): String = if (v is JsonPrimitive) v.contentOrNull ?: "null" else v.toString()

    private fun link(id: String, byId: Map<String, Ticket>): Line {
        val t = byId[id] ?: return Line(Tone.NONE, "#$id (not in the index)")
        return Line(tone(derive(t, Runs(emptyList()), 0L).state), "${t.subject.ifBlank { "#$id" }} (${t.status})", act = "row:ticket:$id")
    }

    /** The row with everything the sheet shows: links, and once read the ticket file (every field), the progress timeline, commits and assets. */
    fun detail(r: Row, t: Ticket, byId: Map<String, Ticket>, reads: Map<String, Read>): Row {
        val read = reads[fileKey(t.file)]
        val doc = parseObject(decode(read?.body))
        val links = listOf(Section("Blocked by", t.blockedBy.map { link(it, byId) }), Section("Blocks", t.blocks.map { link(it, byId) }))
        if (doc == null) {
            val why = if (t.file.isBlank()) "the index names no ticket file" else read?.error ?: "reading the ticket file..."
            return r.copy(sections = r.sections + Section("Description", listOf(Line(Tone.WARN, why))) + links)
        }
        val meta = doc["metadata"] as? JsonObject
        val progress = when (val p = meta?.get("progress")) { is JsonArray -> p.map(::word); null, JsonNull -> emptyList(); else -> listOf(word(p!!)) }
        val description = doc.s("description")
        val extra = (doc.entries.filter { it.key !in setOf("id", "subject", "description", "status", "activeForm", "blocks", "blockedBy", "metadata") }.map { Fact("file.${it.key}", word(it.value)) } +
            meta?.entries.orEmpty().filter { it.key != "progress" }.map { Fact("metadata.${it.key}", word(it.value)) })
        val found = commits(listOf(description) + progress + meta?.entries.orEmpty().filter { it.key != "progress" }.map { word(it.value) }, t.repos)
        val assetRead = reads[assetsKey(t.id)]
        val files = assets(assetRead?.body)
        val assetLines = files.map { Line(Tone.NONE, "${it.name} (${(it.size + 1023) / 1024} KB)", url = it.url) }.ifEmpty {
            val why = assetRead?.error
            listOf(Line(Tone.NONE, when { assetRead == null -> "reading..."; why == null || "HTTP 404" in why -> "no asset"; else -> "not read: $why" }))
        }
        return r.copy(
            facts = r.facts + extra,
            sections = r.sections + listOf(
                Section("Description", description.split(Regex("\\n{2,}")).filter { it.isNotBlank() }.map { Line(Tone.NONE, it.trim()) }),
                Section("Progress timeline", timeline(progress).map { Line(Tone.NONE, it.text) }.ifEmpty { listOf(Line(Tone.NONE, "none recorded")) }),
            ) + links + listOf(
                Section("Commits", found.map { Line(Tone.NONE, "${it.repo} ${it.sha}", url = "https://github.com/$OWNER/${it.repo}/commit/${it.sha}") }),
                Section("Assets", assetLines),
                Section("Ticket file", listOf(Line(Tone.NONE, t.file + if (read?.error != null) ", refresh failed, showing the kept copy" else ""))),
            ),
            meta = r.meta + ("assets" to files.joinToString("\n") { it.path }),
        )
    }

    /** #2435 what Cloud Drive's clone is: its commit and age, and what is wrong with it. A line starting "source: " is information, any other a problem. */
    fun cloneLines(clone: TicketSources.Clone?, now: Long): List<String> = listOfNotNull(
        clone?.takeIf { it.cloned }?.let { "source: clone commit ${it.commit.take(8).ifBlank { "unknown" }}, last pull " + if (it.syncedMs <= 0) "unknown" else "${StoresBoard.agoMs(now, it.syncedMs)} (${StoresBoard.dateTime(it.syncedMs / 1000)})" },
        clone?.takeIf { it.cloning }?.let { "source: Cloud Drive is cloning ${TicketSources.DRIVE_REPO}..." },
        clone?.pullError?.takeIf { it.isNotBlank() }?.let { "Cloud Drive pull failed: $it" },
        clone?.takeIf { !it.cloned && !it.cloning && !it.signedIn }?.let { "Cloud Drive has no GitHub sign-in: sign in once there and it clones the tickets" },
        clone?.takeIf { !it.cloned && !it.cloning && it.error.isNotBlank() }?.let { "Cloud Drive: ${it.error}" },
    )

    /** #2509 the summary's four sections of counts, each over the f_ value a tap filters by. */
    fun tiles(rows: List<Row>): List<StoresBoard.TileGroup> {
        fun count(key: String, id: String) = rows.count { id in it.meta["f_$key"].orEmpty().split(' ') }
        fun of(key: String, words: List<Pair<String, String>>, tone: (String) -> Tone) = words.map { StoresBoard.Tile(it.first, it.second, count(key, it.first), tone(it.first)) }
        val status = listOf("pending" to "pending", "in_progress" to "in_progress", "built" to "BUILT", "on_device" to "ON DEVICE", "accepted" to "ACCEPTED", "on_hold" to "on_hold", "completed" to "completed")
        val rest = STATES.filter { s -> status.none { it.first == s.first } && count("status", s.first) > 0 }
        return listOf(
            StoresBoard.TileGroup("status", "Status", "the ticket record (status field; delivered states need evidence)",
                of("status", status + rest) { if (it == "built" || it == "completed") Tone.OK else Tone.NONE }),
            StoresBoard.TileGroup("sumstage", "Stage", "where the work is (metadata.stage)",
                of("sumstage", STAGES.map { it.first to it.second.substringAfter(' ') }) { if (it == "completed") Tone.OK else Tone.NONE }),
            StoresBoard.TileGroup("sumstate", "State", "how the stage is doing (derived from real CI runs, never stored)", of("sumstate", STAGE_STATES) { tone(it) }),
            StoresBoard.TileGroup("flag", "Flags", "declared on the ticket or derived by the backlog",
                of("flag", listOf("high" to "High priority", "batched" to "Easy win", "blocked" to "Blocked by", "blocks" to "Blocks", "owner" to "Owner-pending", "phone" to "Awaiting phone check")) { if (it == "high") Tone.BAD else Tone.NONE }),
        )
    }

    /** [reads] holds the manifest, the shards, the text shards and the files of the opened tickets under their keys. */
    fun board(page: String, reads: Map<String, Read>, now: Long): Board {
        val manifest = reads[MANIFEST]
        val nowS = now / 1000
        val refs = shards(manifest?.body)
        val shardReads = refs.map { reads[shardKey(it.file)] }
        val tickets = shardReads.flatMap { parseShard(it?.body) }
        val byId = tickets.associateBy { it.id }
        val textRefs = textShards(manifest?.body, page)
        val texts = HashMap<String, String>()
        textRefs.forEach { texts.putAll(parseText(reads[shardKey(it.file)]?.body)) }
        val ci = runs(reads)
        val hand = switches(reads[SWITCHED]?.body)
        val decl = declared(manifest?.body)
        val derived = tickets.associate { it.id to derive(it, ci, nowS, hand[it.id], decl.statusStage) }
        val rows = tickets.associate { t -> t.id to detail(row(t, texts[t.id].orEmpty(), derived.getValue(t.id), decl.title(t.roadmap).orEmpty()), t, byId, reads) }
        val unreadRuns = RUN_REPOS.filter { reads[StoresBoard.ghRuns(it)]?.let { r -> r.body == null && r.error != null } == true }
        val shown = tickets.filter { inPage(page, it) }
        val stamp = StoresBoard.stamp(listOf("ticket index" to MANIFEST) + refs.map { it.file to shardKey(it.file) }, reads)
        val projects = shown.groupBy { it.project }.map { (p, ts) -> p to ts.first().projectName.ifBlank { p } }.sortedBy { it.second }
        val missing = refs.size - shardReads.count { it?.body != null }
        val asked = textRefs.map { reads[shardKey(it.file)] }.count { it != null }
        val readText = textRefs.count { reads[shardKey(it.file)]?.body != null }
        val word = PAGES.firstOrNull { it.first == page }?.second ?: page
        val clone = TicketSources.clone(reads[TicketSources.DRIVE_STATE]?.body)
        val sources = sourceLines(listOfNotNull(manifest) + shardReads.filterNotNull()) + cloneLines(clone, now)
        val failed = sources.filterNot { it.startsWith("source: ") }
        // #2435 never a count of nothing: with no ticket read the page says it has not read them
        val unread = tickets.isEmpty() && (manifest?.body == null || missing > 0)
        return Board(
            page = "tickets_$page",
            headline = when {
                unread -> "$word (not read)"
                page == "summary" -> "$word: ${tickets.size} tickets \u00B7 ${tickets.count { inPage("backlog", it) }} opened (Backlog) \u00B7 ${tickets.count { inPage("hold", it) }} on hold"
                else -> "$word (${shown.size}" + (if (page == "all" || page == "history") ")" else " of ${tickets.size})")
            },
            states = STATES.filter { s -> shown.any { it.state == s.first } },
            tiles = if (page == "summary" && tickets.isNotEmpty()) tiles(shown.map { rows.getValue(it.id) }) else emptyList(),
            rows = shown.map { rows.getValue(it.id) }, linked = rows.values.toList(),
            // the chain's own lines say what failed, one per source: not the same reason once per file
            stamp = if (sources.isEmpty()) stamp else stamp.copy(errors = emptyList()), sources = sources,
            empty = when {
                tickets.isNotEmpty() -> "No ticket on this page."
                failed.isNotEmpty() -> "No ticket can be shown. " + failed.joinToString("; ")
                manifest?.body == null -> "Reading the ticket index..."
                else -> ""
            }, foldable = true, chips = if (page == "summary") emptyList() else projects,
            flags = if (page == "summary") emptyList() else FLAGS.filter { f -> shown.any { f.first in flags(it, derived.getValue(it.id)) } },
            views = if (page == "summary") emptyList() else VIEWS, searchable = true,
            // the stage sections: the ones the page can hold (no Completed in the backlog)
            sections = when { tickets.isEmpty() || page == "summary" || page == "hold" -> emptyList(); page == "backlog" -> GROUPS.dropLast(1); else -> GROUPS },
            filters = when (page) {
                "summary" -> emptyList()
                "history", "all" -> listOf("page" to LISTS, "stage" to STAGES, "state" to STAGE_STATES)
                "backlog" -> listOf("stage" to STAGES.dropLast(1), "state" to STAGE_STATES)
                else -> listOf("stage" to STAGES, "state" to STAGE_STATES)
            },
            button = if (clone != null && !clone.cloned && !clone.signedIn) "Sign in to GitHub in Cloud Drive" else "",
            note = when {
                manifest?.body == null -> "the ticket index is not read yet"
                refs.isEmpty() -> "the ticket index manifest is unreadable"
                missing > 0 -> "$missing of ${refs.size} index shards are not read: their tickets are missing from this list"
                asked > 0 && readText < textRefs.size -> "search: descriptions and progress read in $readText of ${textRefs.size} parts"
                unreadRuns.isNotEmpty() -> "CI runs not read for ${unreadRuns.joinToString(", ")}: their tickets show the stage of the stored status"
                else -> ""
            },
        )
    }
}

/**
 * #2219 + #2330 Stores > Agents and AGI > Agents (Active | Idle | History): every agent session with its subagents nested, as the c3-infra agent tracker reported them, read
 * from the c3 API `GET /agents/sessions` (cloudy-c3-api). Active = activity within 5 minutes, Idle = quiet but not ended, History = ended (by the poster, or idle over 24 h).
 * A page lists the sessions in its state or holding a subagent in it. Design: the plugin's rules/agent-tracker.md.
 */
object StoresAgents {
    const val SOURCE = "api:/agents/sessions"
    val STATES = listOf("active" to "Active", "idle" to "Idle", "history" to "History")

    data class Sub(
        val id: String, val type: String, val name: String, val model: String, val host: String, val repo: String, val status: String, val tool: String,
        val startedAt: Long, val lastActivity: Long, val state: String, val ended: Boolean,
    )

    data class Session(
        val id: String, val agent: String, val host: String, val repo: String, val firstSeen: Long, val lastActivity: Long, val ageS: Long,
        val state: String, val ended: Boolean, val endedBy: String,
        val kind: String = "session", val name: String = "", val model: String = "", val status: String = "", val tool: String = "", val subagents: List<Sub> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String) = s(k).toLongOrNull() ?: 0L

    private fun sub(a: JsonObject) = Sub(a.s("agent_id"), a.s("agent_type"), a.s("name"), a.s("model"), a.s("host"), a.s("repo"), a.s("status"), a.s("tool"),
        a.l("started_at"), a.l("last_activity"), a.s("state"), a.s("ended") == "true")

    fun parse(body: String?): List<Session> {
        val o = body?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return emptyList()
        return (o["sessions"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { s ->
            Session(s.s("session_id"), s.s("agent"), s.s("host"), s.s("repo"), s.l("first_seen"), s.l("last_activity"), s.l("age_s"), s.s("state"), s.s("ended") == "true", s.s("ended_by"),
                s.s("kind").ifBlank { "session" }, s.s("name"), s.s("model"), s.s("status"), s.s("tool"), (s["subagents"] as? JsonArray).orEmpty().mapNotNull { a -> (a as? JsonObject)?.let(::sub) })
        } }
    }

    /** #2435 a subagent that ended its turn to wait on its own background command is running, and says so. */
    private fun statusWord(status: String) = if (status == "waiting") "waiting on its own background work" else status

    private fun tone(state: String) = when (state) { "active" -> Tone.OK; "idle" -> Tone.WARN; else -> Tone.NONE }

    private fun meta(s: Session, type: String, host: String, repo: String, vararg words: String) = mapOf(
        "chip" to s.agent, "host" to host.ifBlank { "unknown host" }, "repo" to repo.ifBlank { "no repo" }, "type" to type,
        "search" to words.filter { it.isNotBlank() }.joinToString(" ").lowercase(),
    )

    private fun child(s: Session, a: Sub, nowS: Long): Row {
        val type = a.type.ifBlank { "subagent" }
        val host = a.host.ifBlank { s.host }
        val repo = a.repo.ifBlank { s.repo }
        return Row(
            id = "subagent:${s.id}:${a.id}", group = s.agent, state = a.state, tone = tone(a.state),
            title = listOf(type, a.name).filter { it.isNotBlank() }.joinToString(" \u00B7 "),
            reason = "${a.state}, started ${StoresBoard.dateTime(a.startedAt)}, last activity ${StoresBoard.agoS(nowS, a.lastActivity)}" +
                (if (a.tool.isNotBlank()) ", ${a.tool}" else "") + if (a.status.isNotBlank()) " (${statusWord(a.status)})" else "",
            metric = StoresBoard.agoS(nowS, a.lastActivity), atS = a.lastActivity,
            facts = listOf(Fact("type", type), Fact("description", a.name.ifBlank { "-" }), Fact("state", a.state), Fact("status", a.status.ifBlank { "-" }),
                Fact("started", StoresBoard.dateTime(a.startedAt)), Fact("last activity", StoresBoard.dateTime(a.lastActivity)), Fact("last tool", a.tool.ifBlank { "-" }),
                Fact("model", a.model.ifBlank { "-" }), Fact("agent id", a.id), Fact("session", s.id), Fact("host", host.ifBlank { "-" }), Fact("repo", repo.ifBlank { "-" })),
            meta = meta(s, type, host, repo, a.id, type, a.name, s.id, s.agent, host, repo, a.state),
        )
    }

    /** One session row; [subs] are the subagents nested under it on this page, the facts and the reason count all of them. */
    fun row(s: Session, nowS: Long, subs: List<Sub> = s.subagents): Row = Row(
        id = "session:${s.id}", group = s.agent, state = s.state, tone = tone(s.state),
        title = "${s.agent} \u00B7 ${s.repo.ifBlank { s.host.ifBlank { "unknown" } }}",
        reason = "session ${s.id.take(12)} on ${s.host.ifBlank { "unknown host" }}, last activity ${StoresBoard.agoS(nowS, s.lastActivity)}" + (if (s.ended) ", ended" + (if (s.endedBy.isNotBlank()) " (${s.endedBy})" else "") else "") +
            if (s.subagents.isEmpty()) "" else ", ${s.subagents.count { it.state == "active" }} running of ${plural(s.subagents.size, "subagent")} this session",
        metric = StoresBoard.agoS(nowS, s.lastActivity), atS = s.lastActivity,
        facts = listOf(Fact("session", s.id), Fact("agent", s.agent), Fact("host", s.host.ifBlank { "-" }), Fact("repo", s.repo.ifBlank { "-" }), Fact("state", s.state),
            Fact("first seen", StoresBoard.dateTime(s.firstSeen)), Fact("last activity", StoresBoard.dateTime(s.lastActivity)), Fact("ended", if (s.ended) "yes (${s.endedBy.ifBlank { "-" }})" else "no"),
            Fact("kind", s.kind), Fact("name", s.name.ifBlank { "-" }), Fact("status", s.status.ifBlank { "-" }), Fact("last tool", s.tool.ifBlank { "-" }), Fact("model", s.model.ifBlank { "-" }),
            Fact("subagents", if (s.subagents.isEmpty()) "0" else STATES.joinToString(", ") { (id, word) -> "${s.subagents.count { it.state == id }} ${word.lowercase()}" })),
        meta = meta(s, s.kind, s.host, s.repo, s.id, s.agent, s.host, s.repo, s.state, s.name),
        children = subs.sortedByDescending { it.lastActivity }.map { child(s, it, nowS) },
    )

    private fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

    /** [page] is the state the declared page lists: active, idle or history. */
    fun board(page: String, reads: Map<String, Read>, nowMs: Long): Board {
        val read = reads[SOURCE]
        val all = parse(read?.body)
        val nowS = nowMs / 1000
        val mine = all.filter { s -> s.state == page || s.subagents.any { it.state == page } }.sortedByDescending { it.lastActivity }
        val word = STATES.firstOrNull { it.first == page }?.second ?: page
        val agents = mine.map { it.agent }.distinct().sorted().map { it to it }
        val sessions = mine.count { it.state == page }
        val subs = mine.sumOf { s -> s.subagents.count { it.state == page } }
        return Board(
            page = "agents_$page", headline = "$word ${sessions + subs} (${plural(sessions, "session")} \u00B7 ${plural(subs, "subagent")})", states = listOf(page to word),
            rows = mine.map { s -> row(s, nowS, s.subagents.filter { it.state == page }) },
            stamp = StoresBoard.stamp(listOf("agent sessions" to SOURCE), reads), chips = agents,
            views = listOf("all" to "All", "host" to "By host", "repo" to "By repo", "type" to "By type"), flatViews = setOf("type"), searchable = true,
            note = when {
                read?.body == null -> "the agent sessions are not read yet"
                all.isEmpty() -> "the c3 API knows no agent session yet: sessions appear when the usage beacon of a Claude Code, goose or hermes session reports"
                else -> ""
            },
        )
    }
}
