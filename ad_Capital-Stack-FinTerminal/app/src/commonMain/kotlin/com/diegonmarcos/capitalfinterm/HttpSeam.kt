package com.diegonmarcos.capitalfinterm

import java.io.IOException

/** A blocking GET that answers the body text or throws IOException. The app's one network seam; the tests give it a fake. */
interface Http {
    @Throws(IOException::class)
    fun get(url: String): String

    /** A bodiless POST (the container actions); the answer's text. */
    @Throws(IOException::class)
    fun post(url: String): String

    /** #1416 a request with its own headers (a declared User-Agent, a key header) and an optional JSON body (POST when present). */
    @Throws(IOException::class)
    fun send(url: String, headers: Map<String, String>, body: String?): String = if (body == null) get(url) else throw IOException("no body support")
}
