package app.sterna

import java.net.URLDecoder

/**
 * #2064 step 10: `cloudmail://message/<account>/<email id>`, the link back Cloud Tasks stores with a task or an event
 * made from a mail (its `Links.openMail`). The manifest filter is VIEW + DEFAULT only (never BROWSABLE: a web page
 * cannot fire it); this parser is the validation: exactly two segments, a configured account, an id of the JMAP form or
 * the IMAP `imap:` form. Anything else is [Result.Invalid], and the app opens on its Inbox with a short notice.
 */
object CloudMailLink {
    const val SCHEME = "cloudmail"
    const val HOST = "message"
    private val JMAP_ID = Regex("[A-Za-z0-9_-]{1,255}")
    private const val IMAP_ID_MAX = 1024

    sealed interface Result {
        data class Open(val accountId: String, val emailId: String) : Result
        data class Invalid(val why: String) : Result
        data object NotALink : Result
    }

    private fun dec(s: String): String = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")

    fun parse(scheme: String?, host: String?, rawPath: String?, knownAccounts: Set<String>): Result {
        if (!SCHEME.equals(scheme, ignoreCase = true)) return Result.NotALink
        if (!HOST.equals(host, ignoreCase = true)) return Result.Invalid("host")
        val segs = rawPath.orEmpty().trim('/').split('/')
        if (segs.size != 2 || segs.any { it.isEmpty() }) return Result.Invalid("path")
        val account = runCatching { dec(segs[0]) }.getOrElse { return Result.Invalid("encoding") }
        val id = runCatching { dec(segs[1]) }.getOrElse { return Result.Invalid("encoding") }
        if (account !in knownAccounts) return Result.Invalid("account")
        val idOk = JMAP_ID.matches(id) ||
            (id.startsWith("imap:") && id.length <= IMAP_ID_MAX && id.none { it.isISOControl() })
        if (!idOk) return Result.Invalid("id")
        return Result.Open(account, id)
    }
}
