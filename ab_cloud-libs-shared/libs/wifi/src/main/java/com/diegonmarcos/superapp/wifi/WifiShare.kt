package com.diegonmarcos.superapp.wifi

/**
 * #2074 the Link page's share block, pure part: the `WIFI:` join URI another phone's camera understands
 * (`WIFI:T:<WPA|SAE|WEP|nopass>;S:<ssid>;P:<password>;H:<true|false>;;`) and the passphrase a host hands over.
 * A normal app cannot read a saved Wi-Fi passphrase, so it comes from a host-injected [WifiShare.pskReader]
 * (the SuperApp: the value the owner files in Cloud Account > App credentials > `wifi.psk.<ssid>`); with none the QR is SSID-only.
 */
object WifiShare {
    /** Escapes the characters the format reserves (`\ ; , : "`) with a backslash, backslash first. */
    fun escape(v: String): String = buildString { for (c in v) { if (c == '\\' || c == ';' || c == ',' || c == ':' || c == '"') append('\\'); append(c) } }

    /**
     * The `T:` token for the system's security name (LinkSnapshot.securityType, API 31+): SAE for WPA3-Personal, WEP, nopass for Open / OWE,
     * WPA for everything else (WPA/WPA2-Personal, and the unknown "" of an older Android, the common case).
     */
    fun token(securityType: String): String = when {
        securityType.equals("Open", true) || securityType.equals("OWE", true) -> "nopass"
        securityType.equals("WEP", true) -> "WEP"
        securityType.contains("SAE", true) || securityType.equals("WPA3-Personal", true) -> "SAE"
        else -> "WPA"
    }

    /** The join URI. No [password] (or an open network) leaves out the `P:` field: the SSID-only code. Never log the result when it carries a password. */
    fun uri(ssid: String, securityType: String, password: String, hidden: Boolean): String {
        val t = token(securityType)
        val p = if (t == "nopass" || password.isEmpty()) "" else "P:${escape(password)};"
        return "WIFI:T:$t;S:${escape(ssid)};${p}H:$hidden;;"
    }

    /** A passphrase and where it came from, or why there is none. [toString] never carries the value. */
    data class Psk(val value: String, val source: String, val reason: String, val fileAs: String) {
        val present: Boolean get() = value.isNotEmpty()
        override fun toString() = "Psk(value=${if (present) "<redacted>" else "none"}, source=$source)"
        companion object { fun none(reason: String, fileAs: String = "") = Psk("", "", reason, fileAs) }
    }

    /** Host-injected reader of the passphrase for an SSID. BLOCKS (a provider call): the page calls it off the main thread. Null = the host files none. */
    @Volatile var pskReader: ((String) -> Psk)? = null
}
