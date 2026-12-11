package com.diegonmarcos.superapp.devtools

import android.content.Intent
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * #2093 THE ROW-TAP LINK every communication app understands: the SuperApp opens `extapp:<id>#page:<kind>/<seg>/<seg>` and
 * [com.diegonmarcos.superapp.launcher.ExternalAppLaunch] hands the part after `#` to the app as the intent extra `shortcut_action`
 * (`page:<kind>/<seg>/<seg>`). An app's `unread/report` names the same string as a row's `target`, so what the board shows and what a tap
 * opens are one grammar: [build] writes it (every segment percent-encoded, so a name with a slash or a space survives) and [parse] reads it.
 * Pure ([parse], [build]); [consume] reads and removes the extra from an intent so a rotation or a later launch does not reopen it.
 */
object PageLink {
    const val EXTRA = "shortcut_action"
    private const val PREFIX = "page:"

    data class Link(val kind: String, val segments: List<String>) {
        fun seg(i: Int): String = segments.getOrElse(i) { "" }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun dec(s: String): String = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")

    /** What a report row names as its `target`: `<kind>/<seg>/...` with every segment encoded (the SuperApp adds `#page:` in front); no segments gives `<kind>`. */
    fun target(kind: String, vararg segments: String): String = (listOf(kind) + segments.map { enc(it) }).joinToString("/")

    /** The intent extra value a tap delivers: `page:` + the [target]. */
    fun build(kind: String, vararg segments: String): String = PREFIX + target(kind, *segments)

    /** The link in [action], or null when it is not a `page:<kind>[/...]` link. */
    fun parse(action: String?): Link? {
        val a = action ?: return null
        if (!a.startsWith(PREFIX)) return null
        val parts = a.removePrefix(PREFIX).trim('/').split('/')
        val kind = parts.firstOrNull().orEmpty()
        if (kind.isBlank()) return null
        return runCatching { Link(kind, parts.drop(1).filter { it.isNotEmpty() }.map { dec(it) }) }.getOrNull()
    }

    /** Reads the link from [intent] and removes it (one-shot). */
    fun consume(intent: Intent?): Link? {
        val i = intent ?: return null
        val l = parse(i.getStringExtra(EXTRA)) ?: return null
        i.removeExtra(EXTRA)
        return l
    }
}
