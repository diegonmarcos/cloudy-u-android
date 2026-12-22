package android.net

import com.diegonmarcos.fleet.platform.PureCodec

/** #2216 S3 android.net.Uri for the browser: parse, the parts screen files read, and Uri.encode / decode (RFC 3986, as Android's). */
class Uri private constructor(private val text: String) {
    val scheme: String? = Regex("^([A-Za-z][A-Za-z0-9+.-]*):").find(text)?.groupValues?.get(1)
    private val rest: String = scheme?.let { text.substring(it.length + 1) } ?: text
    private val hier: String = rest.substringBefore('#').substringBefore('?')
    val authority: String? = if (hier.startsWith("//")) hier.drop(2).substringBefore('/') else null
    val host: String? = authority?.substringAfterLast('@')?.let { a -> if (a.startsWith("[")) a.substringBefore(']') + "]" else a.substringBefore(':') }?.ifEmpty { null }
    val port: Int = authority?.substringAfterLast('@')?.substringAfterLast(']')?.let { a -> if (':' in a) a.substringAfterLast(':').toIntOrNull() else null } ?: -1
    val path: String? = (if (authority != null) hier.drop(2 + authority.length) else hier).let { decode(it) }
    val encodedPath: String? = if (authority != null) hier.drop(2 + authority.length) else hier
    val query: String? = rest.substringBefore('#').let { if ('?' in it) decode(it.substringAfter('?')) else null }
    val encodedQuery: String? = rest.substringBefore('#').let { if ('?' in it) it.substringAfter('?') else null }
    val fragment: String? = if ('#' in rest) decode(rest.substringAfter('#')) else null
    val pathSegments: List<String> get() = (encodedPath ?: "").split('/').filter { it.isNotEmpty() }.map { decode(it) }
    val lastPathSegment: String? get() = pathSegments.lastOrNull()

    fun getQueryParameter(key: String): String? = encodedQuery?.split('&')?.firstOrNull { decode(it.substringBefore('=')) == key }
        ?.let { if ('=' in it) PureCodec.decode(it.substringAfter('=')) else "" }
    fun getQueryParameterNames(): Set<String> = encodedQuery?.split('&')?.filter { it.isNotEmpty() }?.map { decode(it.substringBefore('=')) }?.toCollection(LinkedHashSet()) ?: emptySet()
    fun getScheme(): String? = scheme
    fun getHost(): String? = host
    fun getPath(): String? = path
    fun buildUpon(): Builder = Builder().also { b -> b.raw = text }

    override fun toString(): String = text
    override fun equals(other: Any?): Boolean = other is Uri && other.text == text
    override fun hashCode(): Int = text.hashCode()

    class Builder {
        internal var raw: String? = null
        private var scheme: String? = null
        private var authority: String? = null
        private val path = StringBuilder()
        private val query = mutableListOf<String>()
        private var fragment: String? = null
        fun scheme(s: String): Builder = apply { scheme = s }
        fun authority(a: String): Builder = apply { authority = a }
        fun encodedAuthority(a: String): Builder = apply { authority = a }
        fun path(p: String): Builder = apply { path.clear(); path.append(p.split('/').joinToString("/") { encode(it) }) }
        fun appendPath(seg: String): Builder = apply { if (!path.endsWith("/")) path.append('/'); path.append(encode(seg)) }
        fun appendEncodedPath(seg: String): Builder = apply { if (!path.endsWith("/") && !seg.startsWith("/")) path.append('/'); path.append(seg) }
        fun appendQueryParameter(k: String, v: String?): Builder = apply { query += encode(k) + "=" + encode(v ?: "") }
        fun fragment(f: String?): Builder = apply { fragment = f }
        fun build(): Uri {
            raw?.let { base -> if (scheme == null && authority == null && path.isEmpty()) {
                val q = if (query.isEmpty()) "" else (if ('?' in base) "&" else "?") + query.joinToString("&")
                return Uri(base.substringBefore('#') + q + (fragment?.let { "#" + encode(it) } ?: base.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }))
            } }
            val sb = StringBuilder()
            scheme?.let { sb.append(it).append(':') }
            authority?.let { sb.append("//").append(it) }
            if (path.isNotEmpty() && authority != null && !path.startsWith("/")) sb.append('/')
            sb.append(path)
            if (query.isNotEmpty()) sb.append('?').append(query.joinToString("&"))
            fragment?.let { sb.append('#').append(encode(it)) }
            return Uri(sb.toString())
        }
    }

    companion object {
        val EMPTY: Uri = Uri("")
        fun parse(s: String): Uri = Uri(s)
        fun fromParts(scheme: String, ssp: String, fragment: String?): Uri = Uri("$scheme:" + encode(ssp) + (fragment?.let { "#" + encode(it) } ?: ""))

        private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-!.~'()*"

        /** Android's Uri.encode: everything but the unreserved characters and [allow] as %XX of UTF-8. */
        fun encode(s: String?, allow: String? = null): String {
            if (s == null) return ""
            val sb = StringBuilder()
            for (b in s.encodeToByteArray()) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c.code < 0x80 && (c in UNRESERVED || (allow != null && c in allow))) sb.append(c)
                else sb.append('%').append("0123456789ABCDEF"[(b.toInt() shr 4) and 15]).append("0123456789ABCDEF"[b.toInt() and 15])
            }
            return sb.toString()
        }

        /** Android's Uri.decode: %XX of UTF-8; a '+' stays a '+' (unlike URLDecoder); a malformed escape is kept as is. */
        fun decode(s: String?): String {
            if (s == null) return ""
            val out = ArrayList<Byte>(s.length)
            var i = 0
            while (i < s.length) {
                val ch = s[i]
                val hex = "0123456789ABCDEF"
                if (ch == '%' && i + 2 < s.length && hex.indexOf(s[i + 1].uppercaseChar()) >= 0 && hex.indexOf(s[i + 2].uppercaseChar()) >= 0) {
                    out.add(((hex.indexOf(s[i + 1].uppercaseChar()) shl 4) or hex.indexOf(s[i + 2].uppercaseChar())).toByte()); i += 3
                } else { out.addAll(ch.toString().encodeToByteArray().toList()); i++ }
            }
            return out.toByteArray().decodeToString()
        }
    }
}
