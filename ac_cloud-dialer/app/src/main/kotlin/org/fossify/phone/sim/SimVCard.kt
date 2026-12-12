package org.fossify.phone.sim

/** #2102 the vCard 3.0 a SIM's QR carries: scanning it offers "Add contact". Pure, no android types. */
object SimVCard {
    /** RFC 2426 text escaping: backslash, semicolon, comma and line breaks. */
    fun escape(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n")

    /** A dialable number: digits, with one leading "+" kept; spaces, dashes, dots and brackets dropped. Blank in, blank out. */
    fun number(raw: String?): String {
        val t = raw?.trim().orEmpty()
        val digits = t.filter { it.isDigit() }
        return if (digits.isEmpty()) "" else (if (t.startsWith("+")) "+" else "") + digits
    }

    /** [name] missing = [fallbackName] (the SIM's label), else the number itself, so FN is never empty. Null when there is no number. */
    fun build(name: String?, rawNumber: String?, fallbackName: String? = null): String? {
        val tel = number(rawNumber).ifEmpty { return null }
        val fn = name?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName?.trim()?.takeIf { it.isNotEmpty() } ?: tel
        return listOf("BEGIN:VCARD", "VERSION:3.0", "N:;${escape(fn)};;;", "FN:${escape(fn)}", "TEL;TYPE=CELL:$tel", "END:VCARD").joinToString("\r\n") + "\r\n"
    }

    /** The owner name from the Line owner fields, else null. */
    fun ownerName(m: SimManual): String? = m["ownerName"].trim().takeIf { it.isNotEmpty() }

    /** The number to share: the subscription's, else the typed "Number (if hidden)" field; null = neither. */
    fun shareNumber(c: SimCard, m: SimManual): String? = number(c.number).ifEmpty { number(m["number"]) }.ifEmpty { null }
}
