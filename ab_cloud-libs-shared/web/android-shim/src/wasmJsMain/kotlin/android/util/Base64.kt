@file:OptIn(ExperimentalEncodingApi::class)

package android.util

import kotlin.io.encoding.Base64 as KBase64
import kotlin.io.encoding.ExperimentalEncodingApi

/** #2216 S3 android.util.Base64 for the browser: the same flags (DEFAULT wraps at 76 with \n, NO_WRAP, NO_PADDING, URL_SAFE). */
object Base64 {
    const val DEFAULT = 0; const val NO_PADDING = 1; const val NO_WRAP = 2; const val CRLF = 4; const val URL_SAFE = 8; const val NO_CLOSE = 16

    fun encodeToString(input: ByteArray, flags: Int): String {
        var s = (if (flags and URL_SAFE != 0) KBase64.UrlSafe else KBase64.Default).encode(input)
        if (flags and NO_PADDING != 0) s = s.trimEnd('=')
        if (flags and NO_WRAP == 0) {
            val nl = if (flags and CRLF != 0) "\r\n" else "\n"
            s = s.chunked(76).joinToString(nl) + if (s.isEmpty()) "" else nl
        }
        return s
    }

    fun encode(input: ByteArray, flags: Int): ByteArray = encodeToString(input, flags).encodeToByteArray()

    fun decode(str: String, flags: Int): ByteArray {
        var s = str.filterNot { it == '\n' || it == '\r' || it == ' ' || it == '\t' }
        s = s.replace('-', '+').replace('_', '/')
        while (s.length % 4 != 0) s += "="
        return try { KBase64.Default.decode(s) } catch (e: IllegalArgumentException) { throw IllegalArgumentException("bad base-64") }
    }

    fun decode(input: ByteArray, flags: Int): ByteArray = decode(input.decodeToString(), flags)
}
