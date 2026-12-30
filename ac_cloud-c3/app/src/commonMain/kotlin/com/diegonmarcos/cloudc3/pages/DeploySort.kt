package com.diegonmarcos.cloudc3.pages

/**
 * #2481 the column sort of the Deploys tables: "col" ascending, "-col" descending, "" the grouped order. Sizes, percents and numbers
 * rank by value, ages and dates by time, the rest as text with its digit runs as numbers. A cell with no value is always last.
 */
object DeploySort {
    const val NAME = "name"
    const val STATE = "state_chip"
    const val DEPLOYS = "deploys"

    fun toggle(current: String, col: String): String = when (current) { col -> "-$col"; "-$col" -> ""; else -> col }

    fun arrow(sort: String, col: String): String = if (sort == col) " \u25B4" else if (sort == "-$col") " \u25BE" else ""

    private val SIZE = Regex("^(\\d+(?:\\.\\d+)?) ?([KMG])(?:i?B)?(?![A-Za-z])")
    private val AGE = Regex("^(?:req |idle )?(\\d+) ([smhd])(?![A-Za-z])")
    private val DATE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})(?:[ T](\\d{2}):(\\d{2}))?")
    private val NUMBER = Regex("^(-?\\d+(?:\\.\\d+)?)\\s*(?:%|min)?(?=$|\\s)")

    /** The value a cell ranks by; null = the text is not a quantity. */
    fun value(text: String): Double? {
        SIZE.find(text)?.let { m -> return m.groupValues[1].toDouble() * when (m.groupValues[2]) { "K" -> 1e3; "M" -> 1e6; else -> 1e9 } }
        AGE.find(text)?.let { m -> return m.groupValues[1].toDouble() * when (m.groupValues[2]) { "s" -> 1; "m" -> 60; "h" -> 3600; else -> 86_400 } }
        DATE.find(text)?.let { m -> return m.groupValues.drop(1).joinToString("") { it.ifEmpty { "00" } }.toDouble() }
        return NUMBER.find(text)?.groupValues?.get(1)?.toDouble()
    }

    fun missing(text: String) = text.isBlank() || text == "-" || text == "\u2014" || text.startsWith("n/a") || text.startsWith("not available")

    private val CHUNK = Regex("\\d+|\\D+")

    /** "1.9" before "1.10". */
    private fun natural(a: String, b: String): Int {
        val x = CHUNK.findAll(a.lowercase()).map { it.value }.toList()
        val y = CHUNK.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val c = if (x[i][0].isDigit() && y[i][0].isDigit()) x[i].trimStart('0').let { l -> y[i].trimStart('0').let { r -> if (l.length != r.length) l.length - r.length else l.compareTo(r) } } else x[i].compareTo(y[i])
            if (c != 0) return c
        }
        return x.size - y.size
    }

    private fun cells(a: String, b: String): Int {
        val x = value(a)
        val y = value(b)
        return if (x != null && y != null) x.compareTo(y) else if (x != null) -1 else if (y != null) 1 else natural(a, b)
    }

    /** [rows] ranked by the text [text] gives for each; missing values stay last in both directions. */
    fun <T> byText(rows: List<T>, descending: Boolean, text: (T) -> String): List<T> {
        val (none, some) = rows.partition { missing(text(it)) }
        val order = Comparator<T> { a, b -> cells(text(a), text(b)) }
        return some.sortedWith(if (descending) order.reversed() else order) + none
    }

    fun sorted(items: List<DeploysModel.Item>, sort: String): List<DeploysModel.Item> {
        val col = sort.removePrefix("-")
        val down = sort.startsWith("-")
        return when (col) {
            NAME -> byText(items, down) { it.name }
            // ascending = the worst state first
            STATE -> byText(items, down) { "${DeployConsole.severity(DeployConsole.stateTone(it.tone, it.flags))}" }
            // ascending = the oldest deploy first, as with every time column; rows never deployed last
            DEPLOYS -> byText(items, down) { it.history.maxOfOrNull { h -> h.first }?.toString().orEmpty() }
            else -> byText(items, down) { it.text(col) }
        }
    }
}
