package app.sterna.ui.message

import app.sterna.core.jmap.model.Email

/**
 * #2064 step 8 (design B.7.4): what the reader says about a body it cannot show whole.
 *
 * - [waitsForLink]: the open failed only because no link could bring the bytes (a transport failure anywhere in the
 *   cause chain). The page then shows the header with "Not downloaded yet" and queues the fetch; a refused sign-in, a
 *   message gone from the server or the open path's own no-network tripwire are NOT that, and keep their error.
 * - [isCut]: a body value came back cut to the link's cap (JMAP `isTruncated`); the page offers "Load full message".
 */
object ReaderBodyState {
    fun waitsForLink(t: Throwable): Boolean {
        if (app.sterna.core.data.mail.AuthRetry.isAuthFailure(t)) return false
        var c: Throwable? = t
        var depth = 0
        while (c != null && depth < 8) {
            if (c is app.sterna.core.data.mail.MessageUnavailableException) return false
            if (c is app.sterna.core.data.mail.NetworkOnOpenPathException) return false
            if (c is java.io.IOException) return true
            c = c.cause
            depth++
        }
        return false
    }

    fun isCut(email: Email): Boolean = email.bodyValues.values.any { it.isTruncated }
}
