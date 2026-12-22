package org.json

/*
 * #2216 S3 org.json for the browser, with Android's semantics (libcore org.json): the same coercions (optInt of "12" is 12, getInt of 1.9 is 1), optString of a
 * JSON null is "null", numbers print without a fraction when they are whole, '/' is escaped as "\/", keys keep insertion order, and get* throw JSONException.
 * The parser is a strict JSON reader plus the leniencies Android's JSONTokener accepts (an array's empty slot or trailing comma is a null, single-quoted
 * strings, unquoted keys and values, '=' or '=>' after a key, ';' as a separator, hex and octal integers, # and // comments); an object's trailing comma fails.
 */

class JSONException(message: String?) : RuntimeException(message)

internal object Coerce {
    fun toBoolean(v: Any?): Boolean? = when (v) {
        is Boolean -> v
        is String -> when (v.lowercase()) { "true" -> true; "false" -> false; else -> null }
        else -> null
    }

    fun toDouble(v: Any?): Double? = when (v) {
        is Double -> v
        is Number -> v.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }

    fun toInt(v: Any?): Int? = when (v) {
        is Int -> v
        is Number -> v.toInt()
        is String -> v.trim().toDoubleOrNull()?.toInt()
        else -> null
    }

    fun toLong(v: Any?): Long? = when (v) {
        is Long -> v
        is Number -> v.toLong()
        is String -> v.trim().let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }
        else -> null
    }

    fun toStr(v: Any?): String? = when (v) {
        null -> null
        is String -> v
        else -> v.toString()
    }

    fun typeMismatch(index: Any, actual: Any?, required: String): JSONException =
        if (actual == null || actual === JSONObject.NULL) JSONException("Value at $index is null.")
        else JSONException("Value $actual at $index of type ${actual::class.simpleName} cannot be converted to $required")

    fun numberToString(n: Number): String {
        val d = n.toDouble()
        if (d.isNaN() || d.isInfinite()) throw JSONException("Forbidden numeric value: $n")
        if (n is Int || n is Long || n is Short || n is Byte) return n.toString()
        val l = d.toLong()
        return if (d == l.toDouble() && kotlin.math.abs(d) < 9.007199254740992E15) l.toString() else d.toString()
    }

    fun quote(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"', '\\', '/' -> sb.append('\\').append(c)
                '\t' -> sb.append("\\t"); '\b' -> sb.append("\\b"); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\u000C' -> sb.append("\\f")
                else -> if (c.code <= 0x1F) sb.append("\\u").append(c.code.toString(16).padStart(4, '0')) else sb.append(c)
            }
        }
        sb.append('"')
    }

    fun write(v: Any?, sb: StringBuilder, indent: Int, level: Int) {
        when (v) {
            null, JSONObject.NULL -> sb.append("null")
            is JSONObject -> v.write(sb, indent, level)
            is JSONArray -> v.write(sb, indent, level)
            is String -> quote(v, sb)
            is Boolean -> sb.append(v)
            is Number -> sb.append(numberToString(v))
            else -> quote(v.toString(), sb)
        }
    }

    fun wrap(v: Any?): Any? = when (v) {
        null -> JSONObject.NULL
        is JSONObject, is JSONArray, JSONObject.NULL, is String, is Boolean, is Number -> v
        is Char -> v.toString()
        is Map<*, *> -> JSONObject(v)
        is Collection<*> -> JSONArray(v)
        is Array<*> -> JSONArray(v.toList())
        else -> v.toString()
    }

    fun newline(sb: StringBuilder, indent: Int, level: Int) {
        if (indent <= 0) return
        sb.append('\n'); repeat(indent * level) { sb.append(' ') }
    }
}

class JSONTokener(private val s: String) {
    private var i = 0

    private fun fail(msg: String): Nothing = throw JSONException("$msg at character $i of $s")

    private fun skip() {
        while (i < s.length) {
            val c = s[i]
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') { i++; continue }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '/') { while (i < s.length && s[i] != '\n') i++; continue }
            if (c == '/' && i + 1 < s.length && s[i + 1] == '*') { val e = s.indexOf("*/", i + 2); if (e < 0) fail("Unterminated comment"); i = e + 2; continue }
            if (c == '#') { while (i < s.length && s[i] != '\n') i++; continue }
            break
        }
    }

    fun nextValue(): Any? {
        skip()
        if (i >= s.length) fail("End of input")
        return when (val c = s[i]) {
            '{' -> { i++; obj() }
            '[' -> { i++; arr() }
            '"', '\'' -> { i++; str(c) }
            else -> literal()
        }
    }

    private fun obj(): JSONObject {
        val o = JSONObject()
        skip()
        if (i < s.length && s[i] == '}') { i++; return o }
        while (true) {
            skip()
            val key = when (val k = nextValue()) { is String -> k; null, JSONObject.NULL -> "null"; else -> k.toString() }
            skip()
            if (i >= s.length) fail("Unterminated object")
            if (s[i] == ':') i++ else if (s[i] == '=') { i++; if (i < s.length && s[i] == '>') i++ } else fail("Expected ':' after $key")
            o.put(key, nextValue())
            skip()
            if (i >= s.length) fail("Unterminated object")
            when (s[i++]) {
                '}' -> return o
                ',', ';' -> {}
                else -> fail("Unterminated object")
            }
        }
    }

    private fun arr(): JSONArray {
        val a = JSONArray()
        var hasTrailingSep = false
        while (true) {
            skip()
            if (i >= s.length) fail("Unterminated array")
            when (s[i]) {
                ']' -> { i++; if (hasTrailingSep) a.put(JSONObject.NULL); return a }
                ',', ';' -> { i++; a.put(JSONObject.NULL); hasTrailingSep = true; continue }
            }
            a.put(nextValue())
            skip()
            if (i >= s.length) fail("Unterminated array")
            when (s[i++]) {
                ']' -> return a
                ',', ';' -> hasTrailingSep = true
                else -> fail("Unterminated array")
            }
        }
    }

    private fun str(q: Char): String {
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) fail("Unterminated string")
            val c = s[i++]
            when {
                c == q -> return sb.toString()
                c == '\\' -> {
                    if (i >= s.length) fail("Unterminated escape sequence")
                    when (val e = s[i++]) {
                        'u' -> { if (i + 4 > s.length) fail("Unterminated escape sequence"); sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        't' -> sb.append('\t'); 'b' -> sb.append('\b'); 'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 'f' -> sb.append('\u000C')
                        else -> sb.append(e)
                    }
                }
                else -> sb.append(c)
            }
        }
    }

    private fun literal(): Any? {
        val start = i
        while (i < s.length && s[i] !in " \t\n\r{}[]:,;=#/\"'") i++
        val t = s.substring(start, i)
        if (t.isEmpty()) fail("Expected literal value")
        when (t.lowercase()) { "null" -> return JSONObject.NULL; "true" -> return true; "false" -> return false }
        if (t[0].isDigit() || t[0] == '-') {
            if ('.' !in t && 'e' !in t && 'E' !in t) {
                val base = if (t.startsWith("0x") || t.startsWith("0X")) 16 else if (t.length > 1 && t.startsWith("0")) 8 else 10
                val digits = if (base == 16) t.substring(2) else t
                digits.toLongOrNull(base)?.let { l -> return if (l in Int.MIN_VALUE..Int.MAX_VALUE) l.toInt() else l }
            }
            t.toDoubleOrNull()?.let { return it }
        }
        return t
    }
}

class JSONObject() {
    private val map = LinkedHashMap<String, Any?>()

    constructor(json: String) : this() {
        val v = JSONTokener(json).nextValue()
        if (v !is JSONObject) throw Coerce.typeMismatch("", v, "JSONObject")
        map.putAll(v.map)
    }

    constructor(copyFrom: Map<*, *>) : this() {
        for ((k, v) in copyFrom) { if (k == null) throw NullPointerException("key == null"); map[k.toString()] = Coerce.wrap(v) }
    }

    constructor(copyFrom: JSONObject, names: Array<String>) : this() {
        for (n in names) copyFrom.opt(n)?.let { map[n] = it }
    }

    fun length(): Int = map.size
    fun has(name: String): Boolean = map.containsKey(name)
    fun isNull(name: String): Boolean = map[name].let { it == null || it === NULL }
    fun keys(): Iterator<String> = map.keys.toList().iterator()
    fun keySet(): MutableSet<String> = map.keys
    fun names(): JSONArray? = if (map.isEmpty()) null else JSONArray(map.keys.toList())

    fun put(name: String, value: Any?): JSONObject {
        if (value == null) { map.remove(name); return this }
        if (value is Number) Coerce.numberToString(value)
        map[name] = value; return this
    }
    fun put(name: String, value: Boolean): JSONObject = put(name, value as Any?)
    fun put(name: String, value: Int): JSONObject = put(name, value as Any?)
    fun put(name: String, value: Long): JSONObject = put(name, value as Any?)
    fun put(name: String, value: Double): JSONObject = put(name, value as Any?)
    fun putOpt(name: String?, value: Any?): JSONObject = if (name == null || value == null) this else put(name, value)
    fun accumulate(name: String, value: Any?): JSONObject {
        val cur = map[name] ?: return put(name, value)
        if (cur is JSONArray) cur.put(value) else map[name] = JSONArray().put(cur).put(value)
        return this
    }
    fun append(name: String, value: Any?): JSONObject {
        val cur = map[name]
        val a = when (cur) { null -> JSONArray().also { map[name] = it }; is JSONArray -> cur; else -> throw JSONException("Key $name is not a JSONArray") }
        a.put(value); return this
    }
    fun remove(name: String): Any? = map.remove(name)

    fun opt(name: String?): Any? = if (name == null) null else map[name]
    fun get(name: String): Any = map[name] ?: throw JSONException("No value for $name")

    fun optBoolean(name: String): Boolean = optBoolean(name, false)
    fun optBoolean(name: String, fallback: Boolean): Boolean = Coerce.toBoolean(opt(name)) ?: fallback
    fun getBoolean(name: String): Boolean = get(name).let { Coerce.toBoolean(it) ?: throw Coerce.typeMismatch(name, it, "boolean") }
    fun optDouble(name: String): Double = optDouble(name, Double.NaN)
    fun optDouble(name: String, fallback: Double): Double = Coerce.toDouble(opt(name)) ?: fallback
    fun getDouble(name: String): Double = get(name).let { Coerce.toDouble(it) ?: throw Coerce.typeMismatch(name, it, "double") }
    fun optInt(name: String): Int = optInt(name, 0)
    fun optInt(name: String, fallback: Int): Int = Coerce.toInt(opt(name)) ?: fallback
    fun getInt(name: String): Int = get(name).let { Coerce.toInt(it) ?: throw Coerce.typeMismatch(name, it, "int") }
    fun optLong(name: String): Long = optLong(name, 0L)
    fun optLong(name: String, fallback: Long): Long = Coerce.toLong(opt(name)) ?: fallback
    fun getLong(name: String): Long = get(name).let { Coerce.toLong(it) ?: throw Coerce.typeMismatch(name, it, "long") }
    fun optString(name: String): String = optString(name, "")
    fun optString(name: String, fallback: String): String = opt(name)?.let { if (it === NULL) "null" else Coerce.toStr(it) } ?: fallback
    fun getString(name: String): String = get(name).let { if (it === NULL) "null" else Coerce.toStr(it)!! }
    fun optJSONArray(name: String): JSONArray? = opt(name) as? JSONArray
    fun getJSONArray(name: String): JSONArray = get(name).let { it as? JSONArray ?: throw Coerce.typeMismatch(name, it, "JSONArray") }
    fun optJSONObject(name: String): JSONObject? = opt(name) as? JSONObject
    fun getJSONObject(name: String): JSONObject = get(name).let { it as? JSONObject ?: throw Coerce.typeMismatch(name, it, "JSONObject") }
    fun toJSONArray(names: JSONArray?): JSONArray? {
        if (names == null || names.length() == 0) return null
        val out = JSONArray(); for (k in 0 until names.length()) out.put(opt(names.getString(k))); return out
    }

    internal fun write(sb: StringBuilder, indent: Int, level: Int) {
        sb.append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) sb.append(',')
            first = false
            Coerce.newline(sb, indent, level + 1)
            Coerce.quote(k, sb); sb.append(':'); if (indent > 0) sb.append(' ')
            Coerce.write(v, sb, indent, level + 1)
        }
        if (!first) Coerce.newline(sb, indent, level)
        sb.append('}')
    }

    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indentSpaces: Int): String = StringBuilder().also { write(it, indentSpaces, 0) }.toString()

    companion object {
        /** JSONObject.NULL: equals null and itself, prints "null". */
        val NULL: Any = object {
            override fun equals(other: Any?): Boolean = other == null || other === this
            override fun hashCode(): Int = 0
            override fun toString(): String = "null"
        }

        fun quote(data: String?): String = if (data == null) "\"\"" else StringBuilder().also { Coerce.quote(data, it) }.toString()
        fun numberToString(number: Number?): String = if (number == null) throw JSONException("Number must be non-null") else Coerce.numberToString(number)
        fun wrap(o: Any?): Any? = Coerce.wrap(o)
    }
}

class JSONArray() {
    private val list = ArrayList<Any?>()

    constructor(json: String) : this() {
        val v = JSONTokener(json).nextValue()
        if (v !is JSONArray) throw Coerce.typeMismatch("", v, "JSONArray")
        list.addAll(v.list)
    }

    constructor(copyFrom: Collection<*>) : this() { copyFrom.forEach { list.add(Coerce.wrap(it)) } }

    fun length(): Int = list.size
    fun put(value: Any?): JSONArray { list.add(value); return this }
    fun put(value: Boolean): JSONArray = put(value as Any?)
    fun put(value: Int): JSONArray = put(value as Any?)
    fun put(value: Long): JSONArray = put(value as Any?)
    fun put(value: Double): JSONArray { Coerce.numberToString(value); return put(value as Any?) }
    fun put(index: Int, value: Any?): JSONArray {
        if (index < 0) throw JSONException("Index $index out of range")
        while (list.size <= index) list.add(null)
        list[index] = value; return this
    }
    fun remove(index: Int): Any? = if (index in list.indices) list.removeAt(index) else null
    fun isNull(index: Int): Boolean = opt(index).let { it == null || it === JSONObject.NULL }
    fun opt(index: Int): Any? = list.getOrNull(index)
    fun get(index: Int): Any {
        if (index !in list.indices) throw JSONException("Index $index out of range [0..${list.size})")
        return list[index] ?: throw JSONException("Value at $index is null.")
    }

    fun optBoolean(index: Int): Boolean = optBoolean(index, false)
    fun optBoolean(index: Int, fallback: Boolean): Boolean = Coerce.toBoolean(opt(index)) ?: fallback
    fun getBoolean(index: Int): Boolean = get(index).let { Coerce.toBoolean(it) ?: throw Coerce.typeMismatch(index, it, "boolean") }
    fun optDouble(index: Int): Double = optDouble(index, Double.NaN)
    fun optDouble(index: Int, fallback: Double): Double = Coerce.toDouble(opt(index)) ?: fallback
    fun getDouble(index: Int): Double = get(index).let { Coerce.toDouble(it) ?: throw Coerce.typeMismatch(index, it, "double") }
    fun optInt(index: Int): Int = optInt(index, 0)
    fun optInt(index: Int, fallback: Int): Int = Coerce.toInt(opt(index)) ?: fallback
    fun getInt(index: Int): Int = get(index).let { Coerce.toInt(it) ?: throw Coerce.typeMismatch(index, it, "int") }
    fun optLong(index: Int): Long = optLong(index, 0L)
    fun optLong(index: Int, fallback: Long): Long = Coerce.toLong(opt(index)) ?: fallback
    fun getLong(index: Int): Long = get(index).let { Coerce.toLong(it) ?: throw Coerce.typeMismatch(index, it, "long") }
    fun optString(index: Int): String = optString(index, "")
    fun optString(index: Int, fallback: String): String = opt(index)?.let { if (it === JSONObject.NULL) "null" else Coerce.toStr(it) } ?: fallback
    fun getString(index: Int): String = get(index).let { if (it === JSONObject.NULL) "null" else Coerce.toStr(it)!! }
    fun optJSONArray(index: Int): JSONArray? = opt(index) as? JSONArray
    fun getJSONArray(index: Int): JSONArray = get(index).let { it as? JSONArray ?: throw Coerce.typeMismatch(index, it, "JSONArray") }
    fun optJSONObject(index: Int): JSONObject? = opt(index) as? JSONObject
    fun getJSONObject(index: Int): JSONObject = get(index).let { it as? JSONObject ?: throw Coerce.typeMismatch(index, it, "JSONObject") }
    fun join(separator: String): String = list.joinToString(separator) { v -> StringBuilder().also { Coerce.write(v, it, 0, 0) }.toString() }

    internal fun write(sb: StringBuilder, indent: Int, level: Int) {
        sb.append('[')
        list.forEachIndexed { k, v ->
            if (k > 0) sb.append(',')
            Coerce.newline(sb, indent, level + 1)
            Coerce.write(v, sb, indent, level + 1)
        }
        if (list.isNotEmpty()) Coerce.newline(sb, indent, level)
        sb.append(']')
    }

    override fun toString(): String = StringBuilder().also { write(it, 0, 0) }.toString()
    fun toString(indentSpaces: Int): String = StringBuilder().also { write(it, indentSpaces, 0) }.toString()
    override fun equals(other: Any?): Boolean = other is JSONArray && other.list == list
    override fun hashCode(): Int = list.hashCode()
}
