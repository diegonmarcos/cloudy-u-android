package org.fossify.phone.nav

import java.net.URLEncoder

/** #2102 WhatsApp click-to-chat links (wa.me). Pure, no android types. */
object WhatsAppLink {
    /** Calling codes for the prefix picker: ISO region, name, code. */
    val PREFIXES: List<Triple<String, String, String>> = listOf(
        Triple("ES", "Spain", "34"), Triple("PT", "Portugal", "351"), Triple("FR", "France", "33"), Triple("DE", "Germany", "49"),
        Triple("IT", "Italy", "39"), Triple("GB", "United Kingdom", "44"), Triple("IE", "Ireland", "353"), Triple("NL", "Netherlands", "31"),
        Triple("BE", "Belgium", "32"), Triple("CH", "Switzerland", "41"), Triple("AT", "Austria", "43"), Triple("SE", "Sweden", "46"),
        Triple("NO", "Norway", "47"), Triple("DK", "Denmark", "45"), Triple("FI", "Finland", "358"), Triple("PL", "Poland", "48"),
        Triple("RO", "Romania", "40"), Triple("GR", "Greece", "30"), Triple("TR", "Turkey", "90"), Triple("UA", "Ukraine", "380"),
        Triple("RU", "Russia", "7"), Triple("US", "United States", "1"), Triple("CA", "Canada", "1"), Triple("MX", "Mexico", "52"),
        Triple("BR", "Brazil", "55"), Triple("AR", "Argentina", "54"), Triple("CL", "Chile", "56"), Triple("CO", "Colombia", "57"),
        Triple("PE", "Peru", "51"), Triple("VE", "Venezuela", "58"), Triple("UY", "Uruguay", "598"), Triple("EC", "Ecuador", "593"),
        Triple("MA", "Morocco", "212"), Triple("DZ", "Algeria", "213"), Triple("EG", "Egypt", "20"), Triple("NG", "Nigeria", "234"),
        Triple("ZA", "South Africa", "27"), Triple("KE", "Kenya", "254"), Triple("AO", "Angola", "244"), Triple("MZ", "Mozambique", "258"),
        Triple("AE", "United Arab Emirates", "971"), Triple("SA", "Saudi Arabia", "966"), Triple("IL", "Israel", "972"), Triple("IN", "India", "91"),
        Triple("PK", "Pakistan", "92"), Triple("BD", "Bangladesh", "880"), Triple("CN", "China", "86"), Triple("JP", "Japan", "81"),
        Triple("KR", "South Korea", "82"), Triple("ID", "Indonesia", "62"), Triple("PH", "Philippines", "63"), Triple("TH", "Thailand", "66"),
        Triple("VN", "Vietnam", "84"), Triple("AU", "Australia", "61"), Triple("NZ", "New Zealand", "64"),
        Triple("LK", "Sri Lanka", "94"), Triple("NP", "Nepal", "977"), Triple("MY", "Malaysia", "60"), Triple("SG", "Singapore", "65"),
        Triple("HK", "Hong Kong", "852"), Triple("TW", "Taiwan", "886"), Triple("QA", "Qatar", "974"), Triple("KW", "Kuwait", "965"),
        Triple("BH", "Bahrain", "973"), Triple("OM", "Oman", "968"), Triple("JO", "Jordan", "962"), Triple("LB", "Lebanon", "961"),
        Triple("IQ", "Iraq", "964"), Triple("IR", "Iran", "98"), Triple("TN", "Tunisia", "216"), Triple("GH", "Ghana", "233"),
        Triple("ET", "Ethiopia", "251"), Triple("TZ", "Tanzania", "255"), Triple("UG", "Uganda", "256"), Triple("SN", "Senegal", "221"),
        Triple("CI", "Ivory Coast", "225"), Triple("CM", "Cameroon", "237"), Triple("CZ", "Czechia", "420"), Triple("HU", "Hungary", "36"),
        Triple("BG", "Bulgaria", "359"), Triple("RS", "Serbia", "381"), Triple("HR", "Croatia", "385"), Triple("SK", "Slovakia", "421"),
        Triple("SI", "Slovenia", "386"), Triple("LT", "Lithuania", "370"), Triple("LV", "Latvia", "371"), Triple("EE", "Estonia", "372"),
        Triple("IS", "Iceland", "354"), Triple("LU", "Luxembourg", "352"), Triple("CU", "Cuba", "53"), Triple("DO", "Dominican Republic", "1"),
        Triple("PA", "Panama", "507"), Triple("CR", "Costa Rica", "506"), Triple("GT", "Guatemala", "502"), Triple("BO", "Bolivia", "591"),
        Triple("PY", "Paraguay", "595"), Triple("KZ", "Kazakhstan", "7"), Triple("UZ", "Uzbekistan", "998"), Triple("AF", "Afghanistan", "93"),
    )

    /** The flag emoji of an ISO region (two regional-indicator letters); empty for anything that is not two letters. */
    fun flag(iso: String?): String {
        val t = iso?.trim()?.uppercase().orEmpty()
        if (t.length != 2 || !t.all { it in 'A'..'Z' }) return ""
        return t.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    }

    /**
     * The country the picker starts on: the active SIM's country first, then the network's, then the device locale, each only when it has a calling
     * code in [PREFIXES]. Never a fixed region unless nothing is known ([FALLBACK]).
     */
    fun pickIso(simIsos: List<String?>, networkIso: String?, locale: String?): String =
        (simIsos + networkIso + locale).map { it?.trim()?.uppercase().orEmpty() }.firstOrNull { it.isNotEmpty() && prefixFor(it) != null } ?: FALLBACK

    const val FALLBACK = "ES"

    fun digits(s: String?): String = s.orEmpty().filter { it.isDigit() }

    /** The calling code for an ISO region ("es" or "ES"), else null. */
    fun prefixFor(iso: String?): String? = PREFIXES.firstOrNull { it.first.equals(iso?.trim(), ignoreCase = true) }?.third

    /**
     * The international digits of [number] under [prefix]: a "+" or "00" start means the number already carries its country code (the picker is
     * ignored); otherwise one leading trunk "0" is dropped and the digits of [prefix] go in front. Empty when there are no digits.
     */
    fun international(prefix: String?, number: String?): String {
        val raw = number.orEmpty().trim()
        val d = digits(raw)
        if (d.isEmpty()) return ""
        return when {
            raw.startsWith("+") -> d
            d.startsWith("00") -> d.drop(2)
            else -> digits(prefix) + d.removePrefix("0")
        }
    }

    /** `https://wa.me/<digits>` with `?text=<url-encoded message>` when there is a message; null without a number. */
    fun build(prefix: String?, number: String?, text: String?): String? {
        val n = international(prefix, number).ifEmpty { return null }
        val msg = text?.takeIf { it.isNotBlank() }?.let { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "https://wa.me/$n" + (msg?.let { "?text=$it" } ?: "")
    }
}

/** #2102 the saved WhatsApp numbers: one international digit string per entry, newest first, no duplicates. */
object WhatsAppSaved {
    const val MAX = 50
    fun decode(s: String?): List<String> = s.orEmpty().split('\n').map { WhatsAppLink.digits(it) }.filter { it.isNotEmpty() }.distinct()
    fun encode(l: List<String>): String = l.joinToString("\n")
    fun add(l: List<String>, intl: String): List<String> =
        if (WhatsAppLink.digits(intl).isEmpty()) l else (listOf(WhatsAppLink.digits(intl)) + l).distinct().take(MAX)
    fun remove(l: List<String>, intl: String): List<String> = l.filter { it != intl }
}

/** #2102 which app a wa.me link opens in: none installed = the browser, one = that app, both = a chooser of both (WhatsApp and WhatsApp Business). */
object WhatsAppOpen {
    val PACKAGES: List<String> = listOf("com.whatsapp", "com.whatsapp.w4b")
    sealed class Plan {
        object Browser : Plan()
        data class Direct(val pkg: String) : Plan()
        data class Chooser(val pkgs: List<String>) : Plan()
    }
    fun plan(installed: Collection<String>): Plan {
        val have = PACKAGES.filter { it in installed }
        return when (have.size) { 0 -> Plan.Browser; 1 -> Plan.Direct(have[0]); else -> Plan.Chooser(have) }
    }
}
