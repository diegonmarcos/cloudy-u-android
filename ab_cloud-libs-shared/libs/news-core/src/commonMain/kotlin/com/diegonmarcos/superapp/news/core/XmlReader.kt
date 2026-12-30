package com.diegonmarcos.superapp.news.core

/**
 * A small forward-only XML reader for feeds: start tags with their attributes, text (CDATA included)
 * and end tags. Comments, processing instructions and the DOCTYPE are skipped. A document that stops
 * making sense (an unclosed tag, a wrong end tag) ends there, so what was read before it is kept.
 */
internal class XmlReader(source: String) {
    private val s = source.removePrefix("\uFEFF").replace("\r\n", "\n")
    private var i = 0
    private val open = ArrayList<String>()
    private var selfClosed = false

    var name = ""
        private set
    var text = ""
        private set
    var attributes: Map<String, String> = emptyMap()
        private set

    fun next(): Int {
        if (selfClosed) {
            selfClosed = false
            open.removeAt(open.lastIndex)
            return END_TAG
        }
        while (i < s.length) {
            if (s[i] != '<') {
                val end = s.indexOf('<', i).let { if (it < 0) s.length else it }
                text = decodeXmlEntities(s.substring(i, end))
                i = end
                return TEXT
            }
            when {
                s.startsWith("<!--", i) -> if (!skipPast("-->")) return END_DOCUMENT
                s.startsWith("<![CDATA[", i) -> {
                    val end = s.indexOf("]]>", i + 9)
                    if (end < 0) return END_DOCUMENT
                    text = s.substring(i + 9, end)
                    i = end + 3
                    return TEXT
                }
                s.startsWith("<?", i) -> if (!skipPast("?>")) return END_DOCUMENT
                s.startsWith("<!", i) -> if (!skipPast(">")) return END_DOCUMENT
                s.startsWith("</", i) -> {
                    val end = s.indexOf('>', i + 2)
                    if (end < 0) return END_DOCUMENT
                    name = s.substring(i + 2, end).trim()
                    if (open.lastOrNull() != name) return END_DOCUMENT
                    open.removeAt(open.lastIndex)
                    i = end + 1
                    return END_TAG
                }
                else -> return startTag()
            }
        }
        return END_DOCUMENT
    }

    private fun skipPast(mark: String): Boolean {
        val end = s.indexOf(mark, i + 2)
        if (end < 0) return false
        i = end + mark.length
        return true
    }

    private fun startTag(): Int {
        var j = i + 1
        while (j < s.length && !s[j].isWhitespace() && s[j] != '/' && s[j] != '>') j++
        name = s.substring(i + 1, j)
        if (name.isEmpty()) return END_DOCUMENT
        val attrs = LinkedHashMap<String, String>()
        while (j < s.length) {
            while (j < s.length && s[j].isWhitespace()) j++
            if (j >= s.length) break
            if (s[j] == '>' || s.startsWith("/>", j)) {
                selfClosed = s[j] == '/'
                i = j + if (selfClosed) 2 else 1
                open.add(name)
                attributes = attrs
                return START_TAG
            }
            val eq = s.indexOf('=', j)
            if (eq < 0) break
            var q = eq + 1
            while (q < s.length && s[q].isWhitespace()) q++
            if (q >= s.length || (s[q] != '"' && s[q] != '\'')) break
            val close = s.indexOf(s[q], q + 1)
            if (close < 0) break
            attrs[s.substring(j, eq).trim()] = decodeXmlEntities(s.substring(q + 1, close))
            j = close + 1
        }
        return END_DOCUMENT
    }

    companion object {
        const val END_DOCUMENT = 0
        const val START_TAG = 1
        const val END_TAG = 2
        const val TEXT = 3
    }
}

/** The named entities feeds use plus numeric ones; anything else stays as written. */
internal fun decodeXmlEntities(s: String): String {
    if (!s.contains('&')) return s
    val sb = StringBuilder(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '&') {
            val semi = s.indexOf(';', i + 1)
            if (semi in (i + 1)..(i + 10)) {
                val replacement = namedOrNumericEntity(s.substring(i + 1, semi))
                if (replacement != null) {
                    sb.append(replacement)
                    i = semi + 1
                    continue
                }
            }
        }
        sb.append(c)
        i++
    }
    return sb.toString()
}

private fun namedOrNumericEntity(entity: String): String? = when {
    entity == "amp" -> "&"
    entity == "lt" -> "<"
    entity == "gt" -> ">"
    entity == "quot" -> "\""
    entity == "apos" -> "'"
    entity == "nbsp" -> " "
    entity.startsWith("#x", ignoreCase = true) -> entity.substring(2).toIntOrNull(16)?.let(::codePoint)
    entity.startsWith("#") -> entity.substring(1).toIntOrNull()?.let(::codePoint)
    else -> null
}

/** A code point above the basic plane (an emoji) becomes its surrogate pair. */
private fun codePoint(n: Int): String? = when (n) {
    in 0..0xFFFF -> n.toChar().toString()
    in 0x10000..0x10FFFF -> charArrayOf((0xD800 + ((n - 0x10000) shr 10)).toChar(), (0xDC00 + ((n - 0x10000) and 0x3FF)).toChar()).concatToString()
    else -> null
}
