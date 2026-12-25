package app.sterna.ui.settings

import app.sterna.core.data.filter.FilterRule
import app.sterna.core.data.filter.RuleField
import app.sterna.core.data.filter.RuleMatch
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * #2406 the pure half of the new Configs pages: what each parses or derives from its real source, unit tested without a device.
 * A value nothing reports is said to be not available, with the reason; none is invented.
 */
internal fun notAvailable(why: String) = "not available: $why"

/** The fingerprint of a fleet bearer, in the form the services log a caller (`bearer:<sha256 prefix>`). Never the token. */
internal fun tokenFingerprint(token: String?): String =
    if (token.isNullOrBlank()) notAvailable("this phone holds no fleet bearer for the public route")
    else "sha256 " + MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)

/** A streamable-HTTP MCP answers JSON or one SSE `data:` line; the JSON-RPC object either way, null when there is none. */
internal fun rpcObject(body: String): JSONObject? {
    val text = body.lineSequence().firstOrNull { it.startsWith("data:") }?.removePrefix("data:")?.trim() ?: body.trim()
    return runCatching { JSONObject(text) }.getOrNull()
}

/** `tools/list`'s tool names, in the server's order. */
internal fun toolNames(o: JSONObject?): List<String> {
    val tools = o?.optJSONObject("result")?.optJSONArray("tools") ?: return emptyList()
    return (0 until tools.length()).mapNotNull { tools.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
}

/** `initialize`'s server name and version. */
internal fun serverVersion(o: JSONObject?): String? {
    val info = o?.optJSONObject("result")?.optJSONObject("serverInfo") ?: return null
    return listOf(info.optString("name"), info.optString("version")).filter(String::isNotBlank).joinToString(" ").ifBlank { null }
}

/** The block rules of the server's script: a sender filed away on arrival. */
internal fun blockedSenders(rules: List<FilterRule>): List<FilterRule> =
    rules.filter { it.field == RuleField.FROM && it.match == RuleMatch.IS && it.moveTo != null }

/** Data export: every filter rule with every field. */
internal fun filtersExport(account: String, rules: List<FilterRule>): String =
    JSONObject().put("account", account).put(
        "rules",
        JSONArray(rules.map {
            JSONObject().put("name", it.name).put("enabled", it.enabled).put("field", it.field.name).put("match", it.match.name)
                .put("value", it.value).put("moveTo", it.moveTo ?: JSONObject.NULL).put("markRead", it.markRead).put("flag", it.flag)
        }),
    ).toString(2)

/** The TXT strings of a DNS answer packet (RFC 1035); empty when it carries none or does not parse. */
internal fun txtAnswers(packet: ByteArray): List<String> {
    fun u16(i: Int) = ((packet[i].toInt() and 0xff) shl 8) or (packet[i + 1].toInt() and 0xff)
    fun skipName(from: Int): Int {
        var i = from
        while (true) {
            val n = packet[i].toInt() and 0xff
            if (n == 0) return i + 1
            if (n and 0xc0 == 0xc0) return i + 2
            i += n + 1
        }
    }
    return runCatching {
        var at = 12
        repeat(u16(4)) { at = skipName(at) + 4 }
        val out = ArrayList<String>()
        repeat(u16(6)) {
            at = skipName(at)
            val type = u16(at)
            val len = u16(at + 8)
            var i = at + 10
            val end = i + len
            if (type == 16) {
                val sb = StringBuilder()
                while (i < end) {
                    val n = packet[i].toInt() and 0xff
                    sb.append(String(packet, i + 1, n, Charsets.UTF_8))
                    i += n + 1
                }
                out.add(sb.toString())
            }
            at = end
        }
        out
    }.getOrDefault(emptyList())
}
