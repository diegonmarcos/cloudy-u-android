package app.sterna.core.jmap

/**
 * #2064 step 4 (design B.5.5, T14): what a response cut mid-stream still holds. A weak link drops a 1 MB `Email/get`
 * answer at 60 %; the objects of `list[]` that arrived whole are kept and stored, so the bytes already spent are not
 * spent again. Scans the raw text: the first `"list"` key, then each top-level `{...}` of that array that closes before
 * the cut (strings and escapes respected). Returns each complete object's text, in order.
 */
object PartialJmapList {
    fun completeObjects(text: String, key: String = "list"): List<String> {
        val start = keyArrayStart(text, key) ?: return emptyList()
        val out = ArrayList<String>()
        var i = start
        var depth = 0
        var objStart = -1
        var inString = false
        var escaped = false
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{', '[' -> {
                        if (depth == 0 && c == '{') objStart = i
                        depth++
                    }
                    '}', ']' -> {
                        if (depth == 0) return out // the end of the list itself
                        depth--
                        if (depth == 0 && c == '}' && objStart >= 0) {
                            out += text.substring(objStart, i + 1)
                            objStart = -1
                        }
                    }
                }
            }
            i++
        }
        return out
    }

    /** Index just after the `[` that opens [key]'s array, outside any string; null when not (yet) there. */
    private fun keyArrayStart(text: String, key: String): Int? {
        val needle = "\"$key\""
        var from = 0
        while (true) {
            val at = text.indexOf(needle, from)
            if (at < 0) return null
            var j = at + needle.length
            while (j < text.length && text[j].isWhitespace()) j++
            if (j < text.length && text[j] == ':') {
                j++
                while (j < text.length && text[j].isWhitespace()) j++
                if (j < text.length && text[j] == '[') return j + 1
                if (j >= text.length) return null
            }
            from = at + needle.length
        }
    }
}
