package java.net

import com.diegonmarcos.fleet.platform.PureCodec

/** #2216 S3 java.net.URLEncoder / URLDecoder for the browser: PureCodec, which percent-encodes exactly as they do (UTF-8, a space is '+'). */
object URLEncoder {
    fun encode(s: String, enc: String): String { requireUtf8(enc); return PureCodec.encode(s) }
    fun encode(s: String): String = PureCodec.encode(s)
}

object URLDecoder {
    fun decode(s: String, enc: String): String { requireUtf8(enc); return PureCodec.decode(s) }
    fun decode(s: String): String = PureCodec.decode(s)
}

private fun requireUtf8(enc: String) {
    if (!enc.equals("UTF-8", ignoreCase = true) && !enc.equals("UTF8", ignoreCase = true))
        throw java.io.UnsupportedEncodingException(enc)
}
