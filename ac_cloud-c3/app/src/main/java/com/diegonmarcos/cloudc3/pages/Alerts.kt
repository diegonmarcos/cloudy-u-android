package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2119 Obsv > Alerts, the pure half (no Android; AlertsModelTest runs it as it is): the page declaration (build.json ui.sections[ops]
 * pages[alerts]: source, messages and the three sub-pages Channels Apps | Channels Websites | Channels Infra), the live answer of
 * c3-infra-api GET /alerts/channels, the baked catalogue (data/alert_channels.json, the generated copy) as the fallback, the
 * messages of one channel, unread counts and the row fields. Nothing fleet-shaped is spelled here: every channel comes from the
 * catalogue the server generates from the fleet declarations.
 */
object Alerts {
    data class Page(val id: String, val label: String, val section: String)
    data class Decl(val source: String, val messages: String, val pages: List<Page>)
    data class Channel(
        val id: String, val section: String, val kind: String, val name: String, val label: String, val group: String, val desc: String, val source: String,
        val topic: String?, val rss: String?, val web: String?,
        val status: String, val statusReason: String?, val statusSince: Long?, val lastCheck: Long?,
        val latencyMs: Long?, val http: Long?, val tlsDays: Long?, val releaseAt: String?, val crashes: Long?, val probes: List<String>,
        val count7d: Long, val lastTime: Long?, val lastTitle: String?, val lastPriority: Long?, val times: List<Long>,
    )
    data class Skipped(val id: String, val source: String, val why: String)
    data class Snapshot(
        val live: Boolean, val why: String?, val generatedAt: String, val keyHeld: Boolean?, val readError: String?,
        val lastProbeRun: Long?, val lastReport: Long?, val channels: List<Channel>, val skipped: List<Skipped>,
    )
    data class Message(val id: String, val time: Long, val title: String?, val message: String, val priority: Long, val tags: List<String>)

    const val UP = "up"; const val DOWN = "down"; const val UNKNOWN = "unknown"
    /** Every field a channel row carries, in the order the detail lists them (the parity test proves each one is drawn). */
    val ROW_FIELDS = listOf("name", "unread", "last_time", "status", "status_reason", "status_since", "last_check", "count_7d", "last_title", "last_priority",
        "latency_ms", "http", "tls_days", "release_at", "crashes", "probes", "group", "kind", "desc", "source", "topic", "rss")

    private val json = Json { ignoreUnknownKeys = true }
    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.sn(k: String): String? = s(k).takeIf { it.isNotEmpty() }
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
    private fun JsonObject.a(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()

    fun decl(uiSections: JsonElement?): Decl {
        val ops = (uiSections as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.firstOrNull { it.s("id") == "ops" }
        val page = ops?.a("pages")?.mapNotNull { it as? JsonObject }?.firstOrNull { it.s("id") == "alerts" } ?: return Decl("", "", emptyList())
        return Decl(page.s("source"), page.s("messages"), page.a("pages").mapNotNull { it as? JsonObject }.map { Page(it.s("id"), it.s("label"), it.s("section")) })
    }

    fun messagesPath(d: Decl, id: String): String = d.messages.replace("{id}", java.net.URLEncoder.encode(id, "UTF-8"))

    private fun channel(o: JsonObject): Channel = Channel(
        o.s("id"), o.s("section"), o.s("kind"), o.s("name"), o.s("label").ifEmpty { o.s("name") }, o.s("group"), o.s("desc"), o.s("source"),
        o.sn("topic"), o.sn("rss"), o.sn("web"),
        o.sn("status") ?: UNKNOWN, o.sn("status_reason"), o.l("status_since"), o.l("last_check"),
        o.l("latency_ms"), o.l("http"), o.l("tls_days"), o.sn("release_at"), o.l("crashes"),
        o.a("probes").mapNotNull { (it as? JsonPrimitive)?.contentOrNull } .ifEmpty {
            o.a("probes").mapNotNull { p -> (p as? JsonObject)?.let { listOfNotNull(it.sn("kind"), it.sn("via")?.let { v -> "($v)" }, it.sn("url") ?: it.sn("host") ?: it.sn("app")).joinToString(" ") } }
        },
        o.l("count_7d") ?: 0, o.l("last_time"), o.sn("last_title"), o.l("last_priority"), o.a("times").mapNotNull { (it as? JsonPrimitive)?.longOrNull },
    )

    private fun skipped(root: JsonObject) = root.a("skipped").mapNotNull { it as? JsonObject }.map { Skipped(it.s("id"), it.s("source"), it.s("why")) }

    /** c3-infra-api GET /alerts/channels. */
    fun parseLive(body: String): Snapshot {
        val root = json.parseToJsonElement(body) as JsonObject
        return Snapshot(true, null, root.s("generated_at"), (root["key_held"] as? JsonPrimitive)?.booleanOrNull, root.sn("read_error"),
            root.l("last_probe_run"), root.l("last_report"), root.a("rows").mapNotNull { it as? JsonObject }.map(::channel), skipped(root))
    }

    /** The baked catalogue (no live state): every channel listed, status unknown with [why] (the live read's failure). */
    fun parseBaked(catalogue: JsonObject?, why: String): Snapshot {
        val chans = catalogue?.a("channels").orEmpty().mapNotNull { it as? JsonObject }.map { channel(it).copy(status = UNKNOWN, statusReason = why) }
        return Snapshot(false, why, "", null, null, null, null, chans, catalogue?.let(::skipped).orEmpty())
    }

    fun parseMessages(body: String): List<Message> {
        val root = json.parseToJsonElement(body) as JsonObject
        return root.a("messages").mapNotNull { it as? JsonObject }.map {
            Message(it.s("id"), it.l("time") ?: 0, it.sn("title"), it.s("message"), it.l("priority") ?: 3, it.a("tags").mapNotNull { t -> (t as? JsonPrimitive)?.contentOrNull })
        }
    }

    fun inSection(s: Snapshot, section: String): List<Channel> = s.channels.filter { it.section == section }

    /** Posts newer than this phone's last read of the channel (epoch seconds; never read = every post of the 7 days). */
    fun unread(c: Channel, lastReadS: Long?): Int = c.times.count { it > (lastReadS ?: 0L) }

    /** Status as a sortable number for the table: down first when sorted ascending. */
    fun statusCode(status: String): Double = when (status) { DOWN -> 0.0; UNKNOWN -> 1.0; else -> 2.0 }
    fun statusName(code: Double?): String = when (code) { 0.0 -> DOWN; 1.0 -> UNKNOWN; 2.0 -> UP; else -> "–" }

    /** "now", "5m", "3h", "2d" since [thenS] (epoch seconds), "–" for none. */
    fun age(nowS: Long, thenS: Long?): String {
        if (thenS == null || thenS <= 0) return "–"
        val d = (nowS - thenS).coerceAtLeast(0)
        return when { d < 60 -> "now"; d < 3600 -> "${d / 60}m"; d < 86_400 -> "${d / 3600}h"; else -> "${d / 86_400}d" }
    }

    /** Posts per day over the last [days] days (oldest first), for the section's sparkline. */
    fun perDay(channels: List<Channel>, nowS: Long, days: Int = 7): List<Double?> =
        (days - 1 downTo 0).map { back -> channels.sumOf { c -> c.times.count { (nowS - it) / 86_400 == back.toLong() } }.toDouble() }

    /** The status split of a section: up, down, unknown. */
    fun split(channels: List<Channel>): Triple<Int, Int, Int> =
        Triple(channels.count { it.status == UP }, channels.count { it.status == DOWN }, channels.count { it.status != UP && it.status != DOWN })

    /** Posts in 7 days per group, largest first. */
    fun byGroup(channels: List<Channel>): List<Pair<String, Long>> =
        channels.groupBy { it.group.ifEmpty { it.kind } }.map { (g, cs) -> g to cs.sumOf { it.count7d } }.sortedByDescending { it.second }
}
