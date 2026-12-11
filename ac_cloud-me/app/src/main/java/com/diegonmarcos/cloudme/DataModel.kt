package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2058 the pure half of the Data page (bottom-nav page Data: Text, Media, Bin). A Data subpage is one `fleet_data` block in
 * data/ui/<section>/<page>.json: the source app (a ui.external_apps id), the routes it is read through and the routes that do not
 * exist yet. Nothing here touches Android beyond org.json, so DataModel2058Test holds every rule on the JVM.
 *
 * A source names HOW its rows are read (`via`):
 *   ipc         the fleet IPC door of the app (libs:devtools FleetIpc, `<pkg>.fleet`, signature permission CONSTELLATION_DATA): `op` with `query`
 *   provider    a read-only provider of the app: content://<pkg>.<authority>/<op>?<query> (Cloud Mail's agentmail)
 *   engine      the cal engine this app already binds (CalEngineClient): `op` cal/todos, the task mirror Cloud Tasks shares
 *   mediastore  the phone's MediaStore images and videos (Cloud Gallery's media; Gallery has no route of its own)
 *   drive_tree  Cloud Drive's documents provider, granted once through the system picker (a persisted tree grant)
 *   downloads   the shared Downloads folder (all files access)
 * and how the rows are turned into lines: `items` is the key of the list in the answer ("" = the answer is the list), `title` the
 * keys tried in order for a row's title, `subtitle` the keys joined under it, `time` the key of its time, `link` the key a row opens,
 * `open` what a tap does (url: the link in the source app; app: the source app; content: the link with the source app or a viewer;
 * downloads: the system Downloads screen), `ext` an optional list of file extensions the rows are cut to.
 * `missing` are string resource names (values/ and values-es/) of the routes that do not exist yet: the page shows each one.
 */
object DataDecl {
    const val FRAGMENT = "fleet_data"
    val VIAS = listOf("ipc", "provider", "engine", "mediastore", "drive_tree", "downloads")
    val OPENS = listOf("url", "app", "content", "downloads")

    data class Source(
        val label: String,
        val via: String,
        val op: String,
        val app: String = "",
        val authority: String = "",
        val query: Map<String, String> = emptyMap(),
        val items: String = "",
        val title: List<String> = emptyList(),
        val subtitle: List<String> = emptyList(),
        val time: String = "",
        val link: String = "",
        val open: String = "app",
        val ext: List<String> = emptyList(),
    ) {
        fun limit(default: Int = 500): Int = query["limit"]?.toIntOrNull()?.coerceIn(1, 5000) ?: default
        fun depth(default: Int = 4): Int = query["depth"]?.toIntOrNull()?.coerceIn(0, 12) ?: default
    }

    data class Page(val title: String, val app: String, val sources: List<Source>, val missing: List<String>)
    {   // brace on its own line: the lambda-position scanner (test-kotlin-lambda-arg-position) reads a same-line `) {` as a call of appstore's Page()
        /** A page with no source and no missing route would be an empty page: never declared (DataModel2058Test, test-data-page-2058.sh). */
        val empty: Boolean get() = sources.isEmpty() && missing.isEmpty()
    }

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }

    fun source(o: JSONObject): Source = Source(
        label = o.optString("label"),
        via = o.optString("via"),
        op = o.optString("op"),
        app = o.optString("app"),
        authority = o.optString("authority"),
        query = o.optJSONObject("query")?.let { q -> q.keys().asSequence().associateWith { q.optString(it) } } ?: emptyMap(),
        items = o.optString("items"),
        title = strings(o.optJSONArray("title")),
        subtitle = strings(o.optJSONArray("subtitle")),
        time = o.optString("time"),
        link = o.optString("link"),
        open = o.optString("open").ifBlank { "app" },
        ext = strings(o.optJSONArray("ext")).map { it.lowercase().trimStart('.') },
    )

    fun parse(o: JSONObject): Page = Page(
        title = o.optString("title"),
        app = o.optString("app"),
        sources = (o.optJSONArray("sources") ?: JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::source) } },
        missing = strings(o.optJSONArray("missing")),
    )

    /** What is wrong with a declaration (empty = fine); the build guard and the test read the same rules. */
    fun problems(p: Page): List<String> {
        val out = ArrayList<String>()
        if (p.app.isBlank()) out += "no source app"
        if (p.empty) out += "no source and no missing route: the page would be empty"
        p.sources.forEachIndexed { i, s ->
            if (s.label.isBlank()) out += "source $i has no label"
            if (s.via !in VIAS) out += "source $i reads through '${s.via}', not one of $VIAS"
            if (s.open !in OPENS) out += "source $i opens '${s.open}', not one of $OPENS"
            if (s.via == "provider" && s.authority.isBlank()) out += "source $i is a provider with no authority"
            if (s.via in listOf("ipc", "provider", "engine") && s.op.isBlank()) out += "source $i names no op"
            if (s.title.isEmpty()) out += "source $i names no title key"
            if (s.open == "url" && s.link.isBlank()) out += "source $i opens a url but names no link key"
        }
        return out
    }
}

/** One line of a Data subpage. [time] is epoch milliseconds (0 = none); [link] is what a tap opens (a url, a content uri; blank = the app). */
data class DataRow(val title: String, val subtitle: String, val time: Long, val link: String)

object DataRows {
    /** The rows of an answer [body] for [s]: the list at `items` (or the answer itself), each object a row; [s.ext] cuts them to file types. */
    fun rows(body: String, s: DataDecl.Source): List<DataRow> {
        val t = body.trim()
        val arr: JSONArray = when {
            t.startsWith("[") -> JSONArray(t)
            t.startsWith("{") -> JSONObject(t).let { o -> listAt(o, s.items) ?: throw IllegalArgumentException("the answer has no list at '${s.items}'") }
            else -> throw IllegalArgumentException("the answer is not JSON: ${t.take(80)}")
        }
        return fromArray(arr, s)
    }

    private fun listAt(o: JSONObject, path: String): JSONArray? {
        if (path.isBlank()) return null
        var cur: Any? = o
        for (k in path.split('.')) cur = (cur as? JSONObject)?.opt(k)
        return cur as? JSONArray
    }

    fun fromArray(arr: JSONArray, s: DataDecl.Source): List<DataRow> {
        val out = ArrayList<DataRow>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = s.title.asSequence().map { text(o.opt(it)) }.firstOrNull { it.isNotBlank() }.orEmpty()
            val link = if (s.link.isBlank()) "" else text(o.opt(s.link))
            if (s.ext.isNotEmpty() && !matches(title.ifBlank { link }, s.ext)) continue
            val sub = s.subtitle.map { k -> text(o.opt(k)) }.filter { it.isNotBlank() && it != title }.distinct().joinToString(" · ")
            out += DataRow(title.ifBlank { link.ifBlank { "(untitled)" } }, sub, time(o.opt(s.time)), link)
        }
        return out
    }

    /** Is [name] one of the file types [ext] (by its last extension, case-insensitive)? */
    fun matches(name: String, ext: List<String>): Boolean {
        val e = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return e.isNotEmpty() && e in ext
    }

    /** A value as one line: arrays become their elements' labels (label, city, name, or the value), at most six, then "+N". */
    fun text(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is JSONArray -> {
            val parts = (0 until v.length()).map { i ->
                when (val e = v.opt(i)) {
                    is JSONObject -> listOf("label", "city", "name", "title").map { e.optString(it) }.firstOrNull { it.isNotBlank() }.orEmpty()
                    else -> text(e)
                }
            }.filter { it.isNotBlank() }
            if (parts.size > 6) parts.take(6).joinToString(", ") + " +" + (parts.size - 6) else parts.joinToString(", ")
        }
        is JSONObject -> v.optString("label").ifBlank { v.optString("name") }
        is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
        else -> v.toString().trim()
    }

    /** A time value as epoch milliseconds: seconds are scaled up; an ISO date (yyyy-MM-dd[...]) is read as UTC midnight; anything else is 0. */
    fun time(v: Any?): Long {
        val n = when (v) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull() ?: return isoDay(v.trim())
            else -> return 0L
        }
        return when {
            n <= 0L -> 0L
            n < 100_000_000_000L -> n * 1000L
            else -> n
        }
    }

    private fun isoDay(s: String): Long {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(s) ?: return 0L
        val (y, mo, d) = m.destructured
        return runCatching { java.time.LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)
    }

    /** The rows whose title or subtitle holds [q] (case-insensitive); blank = all. */
    fun filter(rows: List<DataRow>, q: String): List<DataRow> {
        val n = q.trim().lowercase()
        return if (n.isEmpty()) rows else rows.filter { it.title.lowercase().contains(n) || it.subtitle.lowercase().contains(n) || it.link.lowercase().contains(n) }
    }

    /** A byte count as B, KB, MB or GB. */
    fun size(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024L * 1024 -> "%.1f KB".format(java.util.Locale.ROOT, bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1048576.0)
        else -> "%.2f GB".format(java.util.Locale.ROOT, bytes / 1073741824.0)
    }
}
