package com.diegonmarcos.capitalfinterm

import java.net.URLEncoder

/** Builds a request address from a declared source's endpoint, a declared path and declared parameters. No address is spelled here. */
object Requests {
    /** endpoint + path + the parameters, percent-encoded, in the order given; [path] may carry {name} slots filled from [slots]. */
    fun url(endpoint: String, path: String, params: List<Pair<String, String>>, slots: Map<String, String> = emptyMap()): String {
        var p = path
        slots.forEach { (k, v) -> p = p.replace("{$k}", v) }
        val q = params.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }
        return endpoint.trimEnd('/') + p + (if (q.isEmpty()) "" else (if (p.contains('?')) "&" else "?") + q)
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
