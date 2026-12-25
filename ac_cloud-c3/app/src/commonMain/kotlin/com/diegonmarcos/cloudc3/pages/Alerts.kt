package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.PureCodec

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Obsv > Alerts, the catalogue half (no Android; AlertsModelTest runs it as it is): the page declaration (build.json ui.sections[ops]
 * pages[alerts]: source, messages, the sub-pages Channels Apps | Websites | Infra | Network | Stores | Obsv (#2206: placed by the declared layout) and the two detail views channel
 * and post), the channels (the live answer of c3-infra-api GET /alerts/channels?posts=0, or the baked catalogue data/alert_channels.json) and
 * the row fields. The posts themselves are read by [AlertsFeed] and shown by [AlertsReader]. The page is a channel READER: no uptime figure
 * (status, latency, HTTP, TLS, crashes) is read or drawn here; that belongs to Obsv > Health. Nothing fleet-shaped is spelled here.
 */
object Alerts {
    data class Page(val id: String, val label: String, val section: String)
    data class Decl(val source: String, val messages: String, val pages: List<Page>, val views: List<String> = emptyList())
    data class Channel(
        val id: String, val section: String, val kind: String, val name: String, val label: String, val group: String, val desc: String, val source: String,
        val topic: String?, val rss: String?, val web: String?,
    )
    /** #2206 where the declared layout (data/alert_layout.json, generated from notify-policy alert_layout) puts a channel: a page section and, for Obsv, the sub-group. */
    data class Dest(val section: String, val group: String)
    data class Layout(val channels: List<Pair<String, Dest>>, val legacy: Map<String, Dest>, val unrouted: Dest?) {
        /** The channel's destination: its legacy topic's owner, else the layout channel of that name (a template `c3-infra-host-<peer>` matches by its fixed part), else the unrouted channel. */
        fun destOf(name: String): Dest? = legacy[name]
            ?: channels.firstOrNull { (n, _) -> n == name }?.second
            ?: channels.firstOrNull { (n, _) -> n.contains('<') && name.startsWith(n.substringBefore('<')) }?.second
            ?: unrouted
        companion object { val NONE = Layout(emptyList(), emptyMap(), null) }
    }
    data class Skipped(val id: String, val source: String, val why: String)
    data class Snapshot(val live: Boolean, val why: String?, val generatedAt: String, val channels: List<Channel>, val skipped: List<Skipped>)

    /** Every field a channel row carries in the reader (the parity test proves each one is drawn). */
    val ROW_FIELDS = listOf("name", "group", "unread", "last_time", "last_title", "posts_7d")
    /** The columns of the Channels pages: the uptime ones are gone for good (Obsv > Health owns them); a test pins that none comes back. */
    val COLUMNS = listOf("name", "group", "unread", "last_time", "last_title")
    val UPTIME_WORDS = listOf("status", "latency", "http", "tls", "crash", "probe", "up", "down")

    private val json = Json { ignoreUnknownKeys = true }
    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.sn(k: String): String? = s(k).takeIf { it.isNotEmpty() }
    private fun JsonObject.a(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()

    fun decl(uiSections: JsonElement?): Decl {
        val ops = (uiSections as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.firstOrNull { it.s("id") == "ops" }
        val page = ops?.a("pages")?.mapNotNull { it as? JsonObject }?.firstOrNull { it.s("id") == "alerts" } ?: return Decl("", "", emptyList())
        return Decl(page.s("source"), page.s("messages"), page.a("pages").mapNotNull { it as? JsonObject }.map { Page(it.s("id"), it.s("label"), it.s("section")) },
            page.a("views").mapNotNull { (it as? JsonObject)?.s("id") })
    }

    /** The catalogue read: no ntfy read on the server (the phone reads ntfy itself), just the channels and their topics. */
    fun sourcePath(d: Decl): String = d.source + (if (d.source.contains('?')) "&" else "?") + "posts=0"

    fun messagesPath(d: Decl, id: String): String = d.messages.replace("{id}", PureCodec.encode(id))

    private fun channel(o: JsonObject, layout: Layout): Channel {
        val c = Channel(
            o.s("id"), o.s("section"), o.s("kind"), o.s("name"), o.s("label").ifEmpty { o.s("name") }, o.s("group"), o.s("desc"), o.s("source"),
            o.sn("topic"), o.sn("rss"), o.sn("web"),
        )
        // an app, a website, a web service and a Pages site keep the catalogue's section; every other channel (the ntfy topics and the c3_* channels) is placed by the layout
        if (c.kind in listOf("app", "website", "web-service", "pages")) return c
        val d = layout.destOf(c.name) ?: return c
        return c.copy(section = d.section, group = d.group.ifEmpty { c.group })
    }

    /** The layout the baked catalogue carries under "layout" (see build.gradle); none when absent. */
    fun layout(catalogue: JsonObject?): Layout {
        val l = catalogue?.get("layout") as? JsonObject ?: return Layout.NONE
        fun dest(o: JsonObject) = Dest(o.s("section"), o.s("group"))
        val chans = l.a("channels").mapNotNull { it as? JsonObject }.map { it.s("channel") to dest(it) }
        val legacy = (l["legacy"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to dest(it) } }.toMap()
        return Layout(chans, legacy, (l["unrouted"] as? JsonObject)?.let(::dest))
    }

    private fun skipped(root: JsonObject) = root.a("skipped").mapNotNull { it as? JsonObject }.map { Skipped(it.s("id"), it.s("source"), it.s("why")) }

    /** c3-infra-api GET /alerts/channels. */
    fun parseLive(body: String, layout: Layout = Layout.NONE): Snapshot {
        val root = json.parseToJsonElement(body) as JsonObject
        return Snapshot(true, null, root.s("generated_at"), root.a("rows").mapNotNull { it as? JsonObject }.map { channel(it, layout) }, skipped(root))
    }

    /** The baked catalogue (no topics: those live only inside the API): every channel listed, [why] says the live read did not answer. */
    fun parseBaked(catalogue: JsonObject?, why: String): Snapshot =
        layout(catalogue).let { l -> Snapshot(false, why, "", catalogue?.a("channels").orEmpty().mapNotNull { it as? JsonObject }.map { channel(it, l) }, catalogue?.let(::skipped).orEmpty()) }

    fun inSection(s: Snapshot, section: String): List<Channel> = s.channels.filter { it.section == section }

    /** "now", "5m", "3h", "2d" since [thenS] (epoch seconds), "–" for none. */
    fun age(nowS: Long, thenS: Long?): String {
        if (thenS == null || thenS <= 0) return "–"
        val d = (nowS - thenS).coerceAtLeast(0)
        return when { d < 60 -> "now"; d < 3600 -> "${d / 60}m"; d < 86_400 -> "${d / 3600}h"; else -> "${d / 86_400}d" }
    }

    /** Posts per day over the last [days] days (oldest first), for the section's sparkline. */
    fun perDay(times: List<Long>, nowS: Long, days: Int = 7): List<Double?> =
        (days - 1 downTo 0).map { back -> times.count { (nowS - it) / 86_400 == back.toLong() }.toDouble() }
}
