package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.DeploysModel.Item
import com.diegonmarcos.cloudc3.pages.DeploysModel.Page
import kotlin.math.roundToLong
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2466 the pure half of the containers Map: the same rows as the table (same filters and grouping) nested into blocks whose area is
 * disk, RAM or CPU. Per Category: Project > Cat1 > Cat2 > Cat3 > container; Per Host: host > class > container; Per Repo: repo > container.
 * Every block's value is the sum of what is inside it, so the whole map equals the table's total.
 */
object DeployMapModel {
    enum class Metric(val id: String, val label: String) { DISK("disk", "Disk"), RAM("ram", "RAM"), CPU("cpu", "CPU") }

    data class Node(val name: String, val value: Double, val kids: List<Node>, val top: String, val key: String = "")

    data class Legend(val depth: Int, val name: String, val value: Double, val share: String, val path: List<String>, val node: Node)

    /** The containers among [items]: the only rows a map draws. */
    fun rows(items: List<Item>) = items.filter { it.kind == DeploysModel.Kind.CONTAINER || it.kind == DeploysModel.Kind.UNDECLARED }

    private fun levels(item: Item, view: String): List<String> = when (view) {
        "host" -> listOf(item.host, item.runClass.ifBlank { "class not declared" })
        "repo" -> listOf(item.repo.ifBlank { "(no repo)" })
        else -> item.path
    }

    fun tree(items: List<Item>, view: String, metric: Metric): Node {
        fun value(i: Item) = i.metrics[metric.id] ?: 0.0
        fun build(name: String, of: List<Item>, level: Int, top: String): Node {
            val (here, below) = of.partition { levels(it, view).size <= level }
            val kids = here.map { Node(it.name, value(it), emptyList(), top.ifBlank { it.name }, it.key) } +
                below.groupBy { levels(it, view)[level] }.map { (k, v) -> build(k, v, level + 1, top.ifBlank { k }) }
            return Node(name, kids.sumOf { it.value }, kids.sortedWith(compareBy({ -it.value }, { it.name.lowercase() })), top)
        }
        return build("All", rows(items), 0, "")
    }

    /** The path [zoom] as far as it still exists in [root]. */
    fun walk(root: Node, zoom: List<String>): List<Node> {
        val out = mutableListOf(root)
        for (name in zoom) out += out.last().kids.firstOrNull { it.name == name && it.kids.isNotEmpty() } ?: break
        return out
    }

    fun share(value: Double, whole: Double): String {
        val t = if (whole <= 0) 0L else (value * 1000 / whole).roundToLong()
        return "${t / 10}.${t % 10}%"
    }

    fun valueText(metric: Metric, page: Page, v: Double): String = when (metric) {
        Metric.CPU -> { val h = (v * 100).roundToLong(); "${h / 100}.${(h % 100).toString().padStart(2, '0')}" + if (page == Page.DECLARED) " cores" else "%" }
        else -> DeploysModel.bytes(v.roundToLong())
    }

    /** The legend: the shown block's children, each followed by everything inside it down to [levels] levels (#2482), zero ones included. */
    fun legend(shown: Node, levels: Int = ALL): List<Legend> {
        fun under(n: Node, path: List<String>): List<Legend> = n.kids.flatMap { k ->
            val p = path + k.name
            listOf(Legend(path.size, k.name, k.value, share(k.value, shown.value), p, k)) + if (p.size < levels) under(k, p) else emptyList()
        }
        return under(shown, emptyList())
    }

    const val ALL = Int.MAX_VALUE
    /** The depth control: how many levels the map and its legend draw. */
    val DEPTHS = listOf(2 to "2 levels", 3 to "3 levels", ALL to "All levels")

    fun grid(metric: Metric, page: Page, path: List<Node>): List<List<String>> = listOf(listOf("Metric", "Under", "Name", "Value", "Share")) +
        legend(path.last()).map { l -> listOf(metric.label, (path.map { it.name } + l.path.dropLast(1)).joinToString(" / "), l.name, valueText(metric, page, l.value), l.share) }

    fun markdown(metric: Metric, page: Page, path: List<Node>, asOf: String): String =
        "# ${page.title} map \u00B7 ${metric.label}\n\nas of $asOf\n\n" + RoutesExport.markdown(grid(metric, page, path)) + "\n"

    fun csv(metric: Metric, page: Page, path: List<Node>, asOf: String): String = RoutesExport.csv(listOf(listOf("As of", asOf)) + grid(metric, page, path))

    fun json(metric: Metric, page: Page, path: List<Node>, asOf: String): String {
        val g = grid(metric, page, path)
        return JsonObject(mapOf("page" to JsonPrimitive(page.id), "as_of" to JsonPrimitive(asOf), "rows" to JsonArray(g.drop(1).map { r -> JsonObject(g.first().zip(r).associate { (k, v) -> k to JsonPrimitive(v) }) }))).toString()
    }
}
