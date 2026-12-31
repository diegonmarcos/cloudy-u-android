package com.diegonmarcos.cloudagenda.agent


/** One message as Cloud Mail's agent provider lists it. [ref] is the link a task stores: "mail:<account>/<id>". */
data class MailItem(
    val id: String,
    val accountId: String,
    val mailboxId: String,
    val subject: String,
    val fromName: String,
    val fromEmail: String,
    val receivedAt: Long,
    val seen: Boolean,
) {
    val ref: String get() = MailLink.build(accountId, id)
    val sender: String get() = fromName.ifBlank { fromEmail }
}

/** The task-side link to a mail: a string, not a copy. Cloud Mail keeps the message. */
object MailLink {
    private const val PREFIX = "mail:"

    private fun enc(s: String) = encodePercent(s)
    private fun dec(s: String) = decodePercent(s)

    fun build(account: String, id: String): String = PREFIX + enc(account) + "/" + enc(id)

    // java.net.URLEncoder's safe set, a space as %20: links already stored keep reading the same
    private fun encodePercent(s: String) = buildString {
        for (b in s.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_") append(c)
            else append('%').append(c.code.toString(16).uppercase().padStart(2, '0'))
        }
    }

    // URLDecoder's rules: '+' is a space, a broken escape throws
    private fun decodePercent(s: String): String {
        val out = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            when (val c = s[i]) {
                '%' -> { require(i + 2 < s.length) { "broken escape in $s" }; out.add(s.substring(i + 1, i + 3).toInt(16).toByte()); i += 3 }
                '+' -> { out.add(' '.code.toByte()); i++ }
                else -> { c.toString().encodeToByteArray().forEach { out.add(it) }; i++ }
            }
        }
        return out.toByteArray().decodeToString()
    }

    /** (account, id), or null when [ref] is not a mail link. */
    fun parse(ref: String): Pair<String, String>? {
        if (!ref.startsWith(PREFIX)) return null
        val rest = ref.removePrefix(PREFIX)
        val slash = rest.indexOf('/')
        if (slash <= 0 || slash == rest.length - 1) return null
        return dec(rest.substring(0, slash)) to dec(rest.substring(slash + 1))
    }
}

/** Where the agent and the editor's Mail picker read mail from. Read-only by construction. */
interface MailSource {
    /** Null when the source can be read, else the reason (not installed, provider refused...). */
    fun unavailableReason(): String?

    /** Newest first. [subject] filters by substring, [since] is epoch millis. */
    fun recent(since: Long, limit: Int, subject: String = ""): List<MailItem>

    /** The plain text of a message, "" when it has none or cannot be read. */
    fun bodyText(accountId: String, id: String): String
}
