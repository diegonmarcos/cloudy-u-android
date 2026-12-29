package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetIOException

/** A blocking GET that answers the body text or throws [FleetIOException]. The app's one network seam; the tests give it a fake. */
interface Http {
    fun get(url: String): String

    /** A bodiless POST (the container actions); the answer's text. */
    fun post(url: String): String

    /** #1416 a request with its own headers (a declared User-Agent, a key header) and an optional JSON body (POST when present). */
    fun send(url: String, headers: Map<String, String>, body: String?): String = if (body == null) get(url) else throw FleetIOException("no body support")
}
